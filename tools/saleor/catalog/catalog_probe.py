#!/usr/bin/env python3
"""Repeatable contract probe for Saleor public catalog read boundaries.

Reads configuration from environment variables and/or CLI flags, never requires
or sends authentication headers (such as Authorization or Cookie), paginates
the public CatalogProbe GraphQL query with strict cursor/ID/Decimal validation,
and optionally compares a secondary channel without mixing channel state.

Exit codes:
  0 - Contract verified.
  1 - Contract violation, transport error, GraphQL error, or unavailable channel.
  2 - Missing or invalid configuration / CLI arguments.
"""

from __future__ import annotations

import argparse
from collections.abc import Mapping, Sequence
from dataclasses import dataclass
from decimal import Decimal, InvalidOperation
from enum import Enum
import json
import math
import os
import socket
import sys
from typing import Any, Protocol
import urllib.error
import urllib.parse
import urllib.request

EXIT_OK = 0
EXIT_CONTRACT_ERROR = 1
EXIT_CONFIG_ERROR = 2

DEFAULT_PAGE_SIZE = 20
MAX_ALLOWED_PAGE_SIZE = 100
DEFAULT_MAX_PAGES = 20
DEFAULT_TIMEOUT_SECONDS = 15.0

ENV_GRAPHQL_URL = "SALEOR_GRAPHQL_URL"
ENV_CHANNEL_SLUG = "SALEOR_CHANNEL_SLUG"
ENV_SECONDARY_CHANNEL_SLUG = "SALEOR_SECONDARY_CHANNEL_SLUG"
ENV_PAGE_SIZE = "SALEOR_PAGE_SIZE"
ENV_MAX_PAGES = "SALEOR_MAX_PAGES"
ENV_TIMEOUT_SECONDS = "SALEOR_TIMEOUT_SECONDS"

FORBIDDEN_HEADER_NAMES = frozenset(
    {
        "authorization",
        "proxy-authorization",
        "cookie",
        "x-api-key",
        "x-auth-token",
        "saleor-api-token",
    }
)

CATALOG_PROBE_QUERY = """
query CatalogProbe($channel: String!, $first: Int!, $after: String) {
  shop {
    name
  }
  products(channel: $channel, first: $first, after: $after) {
    totalCount
    pageInfo {
      hasNextPage
      endCursor
    }
    edges {
      node {
        id
        name
        isAvailable
        thumbnail {
          url
        }
        variants {
          id
          name
          quantityAvailable
          pricing {
            price {
              gross {
                amount
                currency
              }
            }
          }
        }
      }
    }
  }
}
""".strip()


class ErrorCode(str, Enum):
    CONFIG_MISSING = "CONFIG_MISSING"
    CONFIG_INVALID = "CONFIG_INVALID"
    FORBIDDEN_AUTH_HEADER = "FORBIDDEN_AUTH_HEADER"
    NETWORK_ERROR = "NETWORK_ERROR"
    TIMEOUT_ERROR = "TIMEOUT_ERROR"
    HTTP_ERROR = "HTTP_ERROR"
    INVALID_JSON = "INVALID_JSON"
    CHANNEL_UNAVAILABLE = "CHANNEL_UNAVAILABLE"
    CHANNEL_EMPTY_OR_UNAVAILABLE = "CHANNEL_EMPTY_OR_UNAVAILABLE"
    GRAPHQL_NULL_DATA = "GRAPHQL_NULL_DATA"
    GRAPHQL_PARTIAL_RESPONSE = "GRAPHQL_PARTIAL_RESPONSE"
    GRAPHQL_ERROR = "GRAPHQL_ERROR"
    INVALID_RESPONSE_SHAPE = "INVALID_RESPONSE_SHAPE"
    CURSOR_MISSING = "CURSOR_MISSING"
    CURSOR_LOOP = "CURSOR_LOOP"
    MAX_PAGES_EXCEEDED = "MAX_PAGES_EXCEEDED"
    DUPLICATE_PRODUCT_ID = "DUPLICATE_PRODUCT_ID"
    DUPLICATE_VARIANT_ID = "DUPLICATE_VARIANT_ID"
    PRODUCT_VARIANT_ID_COLLISION = "PRODUCT_VARIANT_ID_COLLISION"
    TOTAL_COUNT_MISMATCH = "TOTAL_COUNT_MISMATCH"
    INVALID_PRICE = "INVALID_PRICE"
    INVALID_CURRENCY = "INVALID_CURRENCY"
    MIXED_CHANNEL_CURRENCY = "MIXED_CHANNEL_CURRENCY"


class ConfigError(Exception):
    def __init__(
        self,
        code: ErrorCode,
        message: str,
        details: dict[str, Any] | None = None,
    ) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.details = details or {}


class ProbeError(Exception):
    def __init__(
        self,
        code: ErrorCode,
        message: str,
        details: dict[str, Any] | None = None,
    ) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.details = details or {}


class PriceStatus(str, Enum):
    OK = "ok"
    MISSING_PRICING = "missing_pricing"
    MISSING_PRICE = "missing_price"
    MISSING_GROSS = "missing_gross"
    MISSING_AMOUNT = "missing_amount"
    MISSING_CURRENCY = "missing_currency"


class AvailabilityState(str, Enum):
    AVAILABLE = "available"
    UNAVAILABLE = "unavailable"
    UNKNOWN = "unknown"


class StockState(str, Enum):
    IN_STOCK = "in_stock"
    OUT_OF_STOCK = "out_of_stock"
    UNKNOWN = "unknown"


@dataclass(frozen=True)
class ProbeConfig:
    graphql_url: str
    channel_slug: str
    secondary_channel_slug: str | None = None
    page_size: int = DEFAULT_PAGE_SIZE
    max_pages: int = DEFAULT_MAX_PAGES
    timeout_seconds: float = DEFAULT_TIMEOUT_SECONDS
    output_format: str = "json"
    allow_empty: bool = False


@dataclass(frozen=True)
class NormalizedMoney:
    amount: Decimal
    currency: str


@dataclass(frozen=True)
class NormalizedVariant:
    channel_slug: str
    product_id: str
    variant_id: str
    name: str
    quantity_available: int | None
    stock_state: StockState
    price: NormalizedMoney | None
    price_status: PriceStatus


@dataclass(frozen=True)
class NormalizedProduct:
    channel_slug: str
    product_id: str
    name: str
    is_available: bool | None
    availability_state: AvailabilityState
    thumbnail_url: str | None
    variants_field_was_null: bool
    variants: tuple[NormalizedVariant, ...]


@dataclass(frozen=True)
class ChannelProbeResult:
    channel_slug: str
    shop_name: str
    pages_fetched: int
    total_count: int
    products: tuple[NormalizedProduct, ...]
    currencies: tuple[str, ...]
    auth_header_absent_verified: bool

    def to_anonymized_summary(self) -> dict[str, Any]:
        variants = [v for p in self.products for v in p.variants]
        multi_variant_products = sum(1 for p in self.products if len(p.variants) > 1)
        products_without_variants = sum(1 for p in self.products if len(p.variants) == 0)
        products_with_null_variants = sum(1 for p in self.products if p.variants_field_was_null)
        products_with_thumbnail = sum(1 for p in self.products if p.thumbnail_url is not None)
        products_without_thumbnail = len(self.products) - products_with_thumbnail

        availability_counts = {
            AvailabilityState.AVAILABLE.value: sum(
                1 for p in self.products if p.availability_state is AvailabilityState.AVAILABLE
            ),
            AvailabilityState.UNAVAILABLE.value: sum(
                1 for p in self.products if p.availability_state is AvailabilityState.UNAVAILABLE
            ),
            AvailabilityState.UNKNOWN.value: sum(
                1 for p in self.products if p.availability_state is AvailabilityState.UNKNOWN
            ),
        }

        stock_counts = {
            StockState.IN_STOCK.value: sum(
                1 for v in variants if v.stock_state is StockState.IN_STOCK
            ),
            StockState.OUT_OF_STOCK.value: sum(
                1 for v in variants if v.stock_state is StockState.OUT_OF_STOCK
            ),
            StockState.UNKNOWN.value: sum(
                1 for v in variants if v.stock_state is StockState.UNKNOWN
            ),
        }

        price_status_counts = {
            status.value: sum(1 for v in variants if v.price_status is status)
            for status in PriceStatus
        }

        priced_amounts = [v.price.amount for v in variants if v.price is not None]
        min_price = str(min(priced_amounts)) if priced_amounts else None
        max_price = str(max(priced_amounts)) if priced_amounts else None

        return {
            "channel_slug": self.channel_slug,
            "shop_name_present": bool(self.shop_name),
            "auth_header_absent_verified": self.auth_header_absent_verified,
            "pages_fetched": self.pages_fetched,
            "total_count": self.total_count,
            "product_count": len(self.products),
            "is_empty": len(self.products) == 0,
            "variant_count": len(variants),
            "multi_variant_product_count": multi_variant_products,
            "has_multi_variant_products": multi_variant_products > 0,
            "products_without_variants": products_without_variants,
            "products_with_null_variants": products_with_null_variants,
            "currencies": list(self.currencies),
            "priced_variant_count": len(priced_amounts),
            "missing_price_variant_count": len(variants) - len(priced_amounts),
            "price_status_counts": price_status_counts,
            "price_range": {"min": min_price, "max": max_price},
            "thumbnail_counts": {
                "present": products_with_thumbnail,
                "null": products_without_thumbnail,
            },
            "availability_counts": availability_counts,
            "stock_counts": stock_counts,
        }


@dataclass(frozen=True)
class ChannelComparison:
    primary_channel: str
    secondary_channel: str
    primary_currencies: tuple[str, ...]
    secondary_currencies: tuple[str, ...]
    currencies_disjoint: bool
    shared_product_count: int
    only_primary_product_count: int
    only_secondary_product_count: int
    shared_variant_count: int
    only_primary_variant_count: int
    only_secondary_variant_count: int
    shared_products_different_availability: int
    shared_variants_different_currency: int
    shared_variants_different_amount: int
    shared_variants_different_quantity: int
    shared_variants_different_price_presence: int
    channel_divergence_observed: bool

    def to_anonymized_summary(self) -> dict[str, Any]:
        return {
            "primary_channel": self.primary_channel,
            "secondary_channel": self.secondary_channel,
            "primary_currencies": list(self.primary_currencies),
            "secondary_currencies": list(self.secondary_currencies),
            "currencies_disjoint": self.currencies_disjoint,
            "shared_product_count": self.shared_product_count,
            "only_primary_product_count": self.only_primary_product_count,
            "only_secondary_product_count": self.only_secondary_product_count,
            "shared_variant_count": self.shared_variant_count,
            "only_primary_variant_count": self.only_primary_variant_count,
            "only_secondary_variant_count": self.only_secondary_variant_count,
            "shared_products_different_availability": self.shared_products_different_availability,
            "shared_variants_different_currency": self.shared_variants_different_currency,
            "shared_variants_different_amount": self.shared_variants_different_amount,
            "shared_variants_different_quantity": self.shared_variants_different_quantity,
            "shared_variants_different_price_presence": (
                self.shared_variants_different_price_presence
            ),
            "channel_divergence_observed": self.channel_divergence_observed,
        }


@dataclass(frozen=True)
class ProbeReport:
    endpoint: str
    primary: ChannelProbeResult
    secondary: ChannelProbeResult | None = None
    comparison: ChannelComparison | None = None

    def to_anonymized_dict(self) -> dict[str, Any]:
        data: dict[str, Any] = {
            "status": "ok",
            "endpoint": self.endpoint,
            "auth_header_absent_verified": (
                self.primary.auth_header_absent_verified
                and (
                    self.secondary.auth_header_absent_verified
                    if self.secondary is not None
                    else True
                )
            ),
            "primary": self.primary.to_anonymized_summary(),
        }
        if self.secondary is not None:
            data["secondary"] = self.secondary.to_anonymized_summary()
        if self.comparison is not None:
            data["channel_comparison"] = self.comparison.to_anonymized_summary()
        return data


@dataclass(frozen=True)
class TransportResponse:
    status_code: int
    body_bytes: bytes


class GraphQLTransport(Protocol):
    def send(
        self,
        request: urllib.request.Request,
        timeout_seconds: float,
    ) -> TransportResponse: ...


def sanitize_endpoint_url(url: str) -> str:
    """Return scheme://host[:port]/path without credentials, query, or fragment."""
    parsed = urllib.parse.urlsplit(url)
    host = parsed.hostname or ""
    if ":" in host and not host.startswith("["):
        host = f"[{host}]"
    netloc = f"{host}:{parsed.port}" if parsed.port is not None else host
    path = parsed.path or "/"
    return f"{parsed.scheme}://{netloc}{path}"


def validate_graphql_url(raw_url: str | None) -> str:
    if raw_url is None or not raw_url.strip():
        raise ConfigError(
            ErrorCode.CONFIG_MISSING,
            f"Missing required GraphQL URL ({ENV_GRAPHQL_URL} or --url).",
            {"parameter": ENV_GRAPHQL_URL},
        )
    url = raw_url.strip()
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{ENV_GRAPHQL_URL} must be an http:// or https:// URL with a valid host.",
            {"parameter": ENV_GRAPHQL_URL},
        )
    if parsed.username is not None or parsed.password is not None:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{ENV_GRAPHQL_URL} must not contain embedded credentials.",
            {"parameter": ENV_GRAPHQL_URL},
        )
    return url


def validate_channel_slug(raw_slug: str | None, param_name: str, *, required: bool) -> str | None:
    if raw_slug is None:
        if required:
            raise ConfigError(
                ErrorCode.CONFIG_MISSING,
                f"Missing required channel slug ({param_name}).",
                {"parameter": param_name},
            )
        return None
    if raw_slug == "":
        if required:
            raise ConfigError(
                ErrorCode.CONFIG_MISSING,
                f"Missing required channel slug ({param_name}).",
                {"parameter": param_name},
            )
        return None
    slug = raw_slug.strip()
    if not slug or any(ch.isspace() for ch in slug):
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{param_name} must be a non-empty slug without whitespace.",
            {"parameter": param_name},
        )
    return slug


def parse_positive_int(
    raw_value: str | int | None,
    param_name: str,
    default: int,
    *,
    max_value: int | None = None,
) -> int:
    if raw_value is None or raw_value == "":
        return default
    if isinstance(raw_value, bool):
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{param_name} must be an integer.",
            {"parameter": param_name},
        )
    try:
        value = int(raw_value)
    except (TypeError, ValueError) as exc:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{param_name} must be an integer.",
            {"parameter": param_name},
        ) from exc
    if value < 1:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{param_name} must be >= 1.",
            {"parameter": param_name},
        )
    if max_value is not None and value > max_value:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{param_name} must be <= {max_value}.",
            {"parameter": param_name},
        )
    return value


def parse_positive_float(
    raw_value: str | float | None,
    param_name: str,
    default: float,
) -> float:
    if raw_value is None or raw_value == "":
        return default
    if isinstance(raw_value, bool):
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{param_name} must be a finite positive number.",
            {"parameter": param_name},
        )
    try:
        value = float(raw_value)
    except (TypeError, ValueError) as exc:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{param_name} must be a finite positive number.",
            {"parameter": param_name},
        ) from exc
    if not math.isfinite(value) or value <= 0:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{param_name} must be > 0 and finite.",
            {"parameter": param_name},
        )
    return value


def load_config(
    env: Mapping[str, str],
    argv: Sequence[str] | None = None,
) -> ProbeConfig:
    parser = argparse.ArgumentParser(
        prog="catalog_probe.py",
        description="Repeatable contract probe for Saleor public catalog GraphQL read boundary.",
    )
    parser.add_argument("--url", help=f"Saleor GraphQL URL (env: {ENV_GRAPHQL_URL})")
    parser.add_argument("--channel", help=f"Primary channel slug (env: {ENV_CHANNEL_SLUG})")
    parser.add_argument(
        "--secondary-channel",
        help=f"Optional secondary channel slug (env: {ENV_SECONDARY_CHANNEL_SLUG})",
    )
    parser.add_argument(
        "--page-size",
        help=f"Items per page, 1..{MAX_ALLOWED_PAGE_SIZE} (env: {ENV_PAGE_SIZE})",
    )
    parser.add_argument(
        "--max-pages",
        help=f"Maximum pages to fetch per channel (env: {ENV_MAX_PAGES})",
    )
    parser.add_argument(
        "--timeout-seconds",
        help=f"HTTP timeout in seconds (env: {ENV_TIMEOUT_SECONDS})",
    )
    parser.add_argument(
        "--format",
        dest="output_format",
        choices=("json", "text"),
        default="json",
        help="Summary output format (default: json)",
    )
    parser.add_argument(
        "--allow-empty",
        action="store_true",
        default=False,
        help="Allow an empty catalog (totalCount=0) instead of treating it as an unavailable channel.",
    )

    try:
        args = parser.parse_args(list(argv) if argv is not None else [])
    except SystemExit as exc:
        code = exc.code if isinstance(exc.code, int) else EXIT_CONFIG_ERROR
        if code == 0:
            raise
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            "Invalid CLI arguments.",
            {"exit_code": code},
        ) from exc

    raw_url = args.url if args.url is not None else env.get(ENV_GRAPHQL_URL)
    raw_channel = args.channel if args.channel is not None else env.get(ENV_CHANNEL_SLUG)
    raw_secondary = (
        args.secondary_channel
        if args.secondary_channel is not None
        else env.get(ENV_SECONDARY_CHANNEL_SLUG)
    )
    raw_page_size = args.page_size if args.page_size is not None else env.get(ENV_PAGE_SIZE)
    raw_max_pages = args.max_pages if args.max_pages is not None else env.get(ENV_MAX_PAGES)
    raw_timeout = (
        args.timeout_seconds
        if args.timeout_seconds is not None
        else env.get(ENV_TIMEOUT_SECONDS)
    )

    graphql_url = validate_graphql_url(raw_url)
    channel_slug = validate_channel_slug(raw_channel, ENV_CHANNEL_SLUG, required=True)
    assert channel_slug is not None
    secondary_channel_slug = validate_channel_slug(
        raw_secondary,
        ENV_SECONDARY_CHANNEL_SLUG,
        required=False,
    )
    if secondary_channel_slug is not None and secondary_channel_slug == channel_slug:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{ENV_SECONDARY_CHANNEL_SLUG} must differ from {ENV_CHANNEL_SLUG}.",
            {"parameter": ENV_SECONDARY_CHANNEL_SLUG},
        )

    page_size = parse_positive_int(
        raw_page_size,
        ENV_PAGE_SIZE,
        DEFAULT_PAGE_SIZE,
        max_value=MAX_ALLOWED_PAGE_SIZE,
    )
    max_pages = parse_positive_int(raw_max_pages, ENV_MAX_PAGES, DEFAULT_MAX_PAGES)
    timeout_seconds = parse_positive_float(
        raw_timeout,
        ENV_TIMEOUT_SECONDS,
        DEFAULT_TIMEOUT_SECONDS,
    )

    return ProbeConfig(
        graphql_url=graphql_url,
        channel_slug=channel_slug,
        secondary_channel_slug=secondary_channel_slug,
        page_size=page_size,
        max_pages=max_pages,
        timeout_seconds=timeout_seconds,
        output_format=args.output_format,
        allow_empty=bool(args.allow_empty),
    )


def assert_no_forbidden_headers(headers: Mapping[str, str] | Sequence[tuple[str, str]]) -> None:
    items = headers.items() if isinstance(headers, Mapping) else headers
    found = sorted(
        {
            name.lower()
            for name, _ in items
            if name.strip().lower() in FORBIDDEN_HEADER_NAMES
        }
    )
    if found:
        raise ProbeError(
            ErrorCode.FORBIDDEN_AUTH_HEADER,
            "Public catalog request must not include authentication or cookie headers.",
            {"forbidden_headers": found},
        )


def assert_public_request(request: urllib.request.Request) -> None:
    parsed = urllib.parse.urlsplit(request.full_url)
    if parsed.username is not None or parsed.password is not None:
        raise ProbeError(
            ErrorCode.FORBIDDEN_AUTH_HEADER,
            "Public catalog request URL must not include embedded credentials.",
        )
    assert_no_forbidden_headers(request.header_items())


def build_public_graphql_request(
    url: str,
    query: str,
    variables: Mapping[str, Any],
    *,
    extra_headers: Mapping[str, str] | None = None,
) -> urllib.request.Request:
    """Create a POST GraphQL Request and guarantee no auth/cookie headers exist."""
    headers: dict[str, str] = {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "User-Agent": "1k-products-saleor-catalog-probe/1",
    }
    if extra_headers:
        headers.update(extra_headers)

    assert_no_forbidden_headers(headers)

    payload = {
        "operationName": "CatalogProbe",
        "query": query,
        "variables": dict(variables),
    }
    body = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    request = urllib.request.Request(
        url=url,
        data=body,
        headers=headers,
        method="POST",
    )
    assert_public_request(request)
    return request


class UrllibGraphQLTransport:
    """Standard-library HTTP transport without cookie jar or auth handlers."""

    def __init__(self) -> None:
        self._opener = urllib.request.build_opener(
            urllib.request.ProxyHandler(),
            urllib.request.HTTPHandler(),
            urllib.request.HTTPSHandler(),
        )

    def send(
        self,
        request: urllib.request.Request,
        timeout_seconds: float,
    ) -> TransportResponse:
        assert_public_request(request)
        try:
            with self._opener.open(request, timeout=timeout_seconds) as response:
                status_code = getattr(response, "status", response.getcode())
                body_bytes = response.read()
                return TransportResponse(status_code=int(status_code), body_bytes=body_bytes)
        except urllib.error.HTTPError as exc:
            body_bytes = b""
            try:
                body_bytes = exc.read()
            except OSError:
                body_bytes = b""
            return TransportResponse(status_code=int(exc.code), body_bytes=body_bytes)
        except (TimeoutError, socket.timeout) as exc:
            raise ProbeError(
                ErrorCode.TIMEOUT_ERROR,
                f"GraphQL request timed out after {timeout_seconds}s.",
                {"timeout_seconds": timeout_seconds},
            ) from exc
        except urllib.error.URLError as exc:
            if isinstance(exc.reason, (TimeoutError, socket.timeout)):
                raise ProbeError(
                    ErrorCode.TIMEOUT_ERROR,
                    f"GraphQL request timed out after {timeout_seconds}s.",
                    {"timeout_seconds": timeout_seconds},
                ) from exc
            raise ProbeError(
                ErrorCode.NETWORK_ERROR,
                f"Network error while contacting GraphQL endpoint: {type(exc.reason).__name__}.",
                {"reason_type": type(exc.reason).__name__},
            ) from exc
        except OSError as exc:
            raise ProbeError(
                ErrorCode.NETWORK_ERROR,
                f"OS/network error while contacting GraphQL endpoint: {type(exc).__name__}.",
                {"reason_type": type(exc).__name__},
            ) from exc


def decode_json_preserve_decimal(body_bytes: bytes) -> dict[str, Any]:
    try:
        text = body_bytes.decode("utf-8")
    except UnicodeDecodeError as exc:
        raise ProbeError(
            ErrorCode.INVALID_JSON,
            "Response body is not valid UTF-8.",
        ) from exc
    try:
        parsed = json.loads(text, parse_float=Decimal)
    except json.JSONDecodeError as exc:
        raise ProbeError(
            ErrorCode.INVALID_JSON,
            f"Response body is not valid JSON (line {exc.lineno}, col {exc.colno}).",
        ) from exc
    if not isinstance(parsed, dict):
        raise ProbeError(
            ErrorCode.INVALID_JSON,
            "GraphQL JSON payload root must be an object.",
        )
    return parsed


def _extract_error_metadata(errors: Sequence[Any]) -> dict[str, Any]:
    codes: list[str] = []
    paths: list[list[str | int]] = []
    channel_error_detected = False

    channel_error_codes = {
        "channelnotfound",
        "channel_not_found",
        "channel_inactive",
        "channelinactive",
    }
    channel_phrases = (
        "does not exist",
        "not found",
        "inactive",
        "unavailable",
        "invalid channel",
        "unknown channel",
        "no channel",
        "cannot resolve channel",
        "specify which channel",
        "more than one channel",
    )

    for item in errors:
        if not isinstance(item, dict):
            continue
        message = item.get("message")
        message_lower = message.lower() if isinstance(message, str) else ""

        extensions = item.get("extensions")
        if isinstance(extensions, dict):
            code = extensions.get("code")
            if isinstance(code, str) and code:
                codes.append(code)
                if code.lower() in channel_error_codes:
                    channel_error_detected = True
            exception_info = extensions.get("exception")
            if isinstance(exception_info, dict):
                exc_code = exception_info.get("code")
                if isinstance(exc_code, str) and exc_code:
                    codes.append(exc_code)
                    if exc_code.lower() in channel_error_codes:
                        channel_error_detected = True

        path = item.get("path")
        if isinstance(path, list) and all(isinstance(seg, (str, int)) for seg in path):
            paths.append(list(path))

        if "channel" in message_lower and any(phrase in message_lower for phrase in channel_phrases):
            channel_error_detected = True

    return {
        "error_count": len(errors),
        "error_codes": sorted(set(codes)),
        "error_paths": paths,
        "channel_error_detected": channel_error_detected,
    }


def _validate_graphql_envelope(
    payload: dict[str, Any],
    *,
    channel_slug: str,
    page_number: int,
) -> dict[str, Any]:
    raw_errors = payload.get("errors")
    if raw_errors is not None and not isinstance(raw_errors, list):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "GraphQL 'errors' field must be a list when present.",
            {"channel_slug": channel_slug, "page_number": page_number},
        )

    has_errors = isinstance(raw_errors, list) and len(raw_errors) > 0
    has_data_key = "data" in payload
    data = payload.get("data")

    if has_errors:
        meta = _extract_error_metadata(raw_errors)
        response_kind = (
            "null_data"
            if (not has_data_key or data is None)
            else ("partial_data" if isinstance(data, dict) else "invalid_data")
        )
        details: dict[str, Any] = {
            "channel_slug": channel_slug,
            "page_number": page_number,
            "response_kind": response_kind,
            "error_count": meta["error_count"],
            "error_codes": meta["error_codes"],
            "error_paths": meta["error_paths"],
        }
        if isinstance(data, dict):
            details["present_root_fields"] = sorted(
                key for key, value in data.items() if value is not None
            )
            details["null_root_fields"] = sorted(
                key for key, value in data.items() if value is None
            )

        if meta["channel_error_detected"]:
            raise ProbeError(
                ErrorCode.CHANNEL_UNAVAILABLE,
                f"Channel '{channel_slug}' is unavailable or does not exist.",
                details,
            )
        if response_kind == "null_data":
            raise ProbeError(
                ErrorCode.GRAPHQL_NULL_DATA,
                "HTTP 200 GraphQL response returned errors with data=null.",
                details,
            )
        if response_kind == "partial_data":
            raise ProbeError(
                ErrorCode.GRAPHQL_PARTIAL_RESPONSE,
                "HTTP 200 GraphQL response returned errors with partial data.",
                details,
            )
        raise ProbeError(
            ErrorCode.GRAPHQL_ERROR,
            "HTTP 200 GraphQL response returned errors.",
            details,
        )

    if not has_data_key or data is None:
        raise ProbeError(
            ErrorCode.GRAPHQL_NULL_DATA,
            "HTTP 200 GraphQL response returned data=null without errors.",
            {
                "channel_slug": channel_slug,
                "page_number": page_number,
                "response_kind": "null_data",
                "error_count": 0,
            },
        )
    if not isinstance(data, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "GraphQL 'data' field must be an object.",
            {"channel_slug": channel_slug, "page_number": page_number},
        )
    return data


def _validate_currency(raw_currency: Any, *, context: dict[str, Any]) -> str:
    if not isinstance(raw_currency, str):
        raise ProbeError(
            ErrorCode.INVALID_CURRENCY,
            "Currency code must be a 3-letter uppercase ISO-4217 string.",
            context,
        )
    if len(raw_currency) != 3 or not raw_currency.isascii() or not raw_currency.isalpha() or not raw_currency.isupper():
        raise ProbeError(
            ErrorCode.INVALID_CURRENCY,
            "Currency code must be a 3-letter uppercase ISO-4217 string.",
            context,
        )
    return raw_currency


def _parse_decimal_amount(raw_amount: Any, *, context: dict[str, Any]) -> Decimal:
    if isinstance(raw_amount, bool):
        raise ProbeError(
            ErrorCode.INVALID_PRICE,
            "Money amount must be a decimal number, not boolean.",
            context,
        )
    if isinstance(raw_amount, float):
        raise ProbeError(
            ErrorCode.INVALID_PRICE,
            "Money amount arrived as binary float instead of Decimal.",
            context,
        )
    if isinstance(raw_amount, Decimal):
        amount = raw_amount
    elif isinstance(raw_amount, int):
        amount = Decimal(raw_amount)
    elif isinstance(raw_amount, str):
        try:
            amount = Decimal(raw_amount)
        except InvalidOperation as exc:
            raise ProbeError(
                ErrorCode.INVALID_PRICE,
                "Money amount string is not a valid Decimal.",
                context,
            ) from exc
    else:
        raise ProbeError(
            ErrorCode.INVALID_PRICE,
            "Money amount has unsupported type.",
            context,
        )

    if not amount.is_finite():
        raise ProbeError(
            ErrorCode.INVALID_PRICE,
            "Money amount must be finite.",
            context,
        )
    if amount < Decimal("0"):
        raise ProbeError(
            ErrorCode.INVALID_PRICE,
            "Money amount must be non-negative.",
            context,
        )
    return amount


def parse_variant_pricing(
    raw_pricing: Any,
    *,
    channel_slug: str,
    product_index: int,
    variant_index: int,
) -> tuple[NormalizedMoney | None, PriceStatus]:
    context = {
        "channel_slug": channel_slug,
        "product_index": product_index,
        "variant_index": variant_index,
    }
    if raw_pricing is None:
        return None, PriceStatus.MISSING_PRICING
    if not isinstance(raw_pricing, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Variant 'pricing' must be an object or null.",
            context,
        )

    raw_price = raw_pricing.get("price")
    if raw_price is None:
        return None, PriceStatus.MISSING_PRICE
    if not isinstance(raw_price, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Variant 'pricing.price' must be an object or null.",
            context,
        )

    raw_gross = raw_price.get("gross")
    if raw_gross is None:
        return None, PriceStatus.MISSING_GROSS
    if not isinstance(raw_gross, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Variant 'pricing.price.gross' must be an object or null.",
            context,
        )

    raw_amount = raw_gross.get("amount")
    raw_currency = raw_gross.get("currency")

    if raw_currency is not None:
        validated_currency = _validate_currency(raw_currency, context=context)
    else:
        validated_currency = None

    if raw_amount is None:
        return None, PriceStatus.MISSING_AMOUNT

    amount = _parse_decimal_amount(raw_amount, context=context)
    if validated_currency is None:
        return None, PriceStatus.MISSING_CURRENCY

    return NormalizedMoney(amount=amount, currency=validated_currency), PriceStatus.OK


def _parse_thumbnail_url(raw_thumbnail: Any, *, context: dict[str, Any]) -> str | None:
    if raw_thumbnail is None:
        return None
    if not isinstance(raw_thumbnail, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Product 'thumbnail' must be an object or null.",
            context,
        )
    raw_url = raw_thumbnail.get("url")
    if raw_url is None:
        return None
    if not isinstance(raw_url, str):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Product 'thumbnail.url' must be a string or null.",
            context,
        )
    url = raw_url.strip()
    if not url:
        return None
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Product 'thumbnail.url' must be a valid http(s) URL when non-null.",
            context,
        )
    return url


def _parse_availability(raw_is_available: Any, *, context: dict[str, Any]) -> tuple[bool | None, AvailabilityState]:
    if raw_is_available is None:
        return None, AvailabilityState.UNKNOWN
    if not isinstance(raw_is_available, bool):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Product 'isAvailable' must be a boolean or null.",
            context,
        )
    return (
        raw_is_available,
        AvailabilityState.AVAILABLE if raw_is_available else AvailabilityState.UNAVAILABLE,
    )


def _parse_quantity_available(
    raw_quantity: Any,
    *,
    context: dict[str, Any],
) -> tuple[int | None, StockState]:
    if raw_quantity is None:
        return None, StockState.UNKNOWN
    if isinstance(raw_quantity, bool) or not isinstance(raw_quantity, int):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Variant 'quantityAvailable' must be an integer or null.",
            context,
        )
    if raw_quantity < 0:
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Variant 'quantityAvailable' must be >= 0 when present.",
            context,
        )
    if raw_quantity == 0:
        return 0, StockState.OUT_OF_STOCK
    return raw_quantity, StockState.IN_STOCK


def probe_channel(
    config: ProbeConfig,
    channel_slug: str,
    transport: GraphQLTransport,
    *,
    request_factory: Any = build_public_graphql_request,
) -> ChannelProbeResult:
    """Fetch and validate all pages of a single Saleor public catalog channel."""
    seen_cursors: set[str] = set()
    after_cursor: str | None = None
    pages_fetched = 0
    expected_total_count: int | None = None
    shop_name: str | None = None

    products: list[NormalizedProduct] = []
    seen_product_ids: set[str] = set()
    seen_variant_ids: set[str] = set()
    seen_currencies: set[str] = set()

    while True:
        pages_fetched += 1
        variables: dict[str, Any] = {
            "channel": channel_slug,
            "first": config.page_size,
            "after": after_cursor,
        }
        request = request_factory(
            config.graphql_url,
            CATALOG_PROBE_QUERY,
            variables,
        )
        assert_public_request(request)

        response = transport.send(request, config.timeout_seconds)
        if response.status_code != 200:
            raise ProbeError(
                ErrorCode.HTTP_ERROR,
                f"Unexpected HTTP status {response.status_code} from GraphQL endpoint.",
                {
                    "channel_slug": channel_slug,
                    "page_number": pages_fetched,
                    "status_code": response.status_code,
                },
            )

        payload = decode_json_preserve_decimal(response.body_bytes)
        data = _validate_graphql_envelope(
            payload,
            channel_slug=channel_slug,
            page_number=pages_fetched,
        )

        raw_shop = data.get("shop")
        if not isinstance(raw_shop, dict) or not isinstance(raw_shop.get("name"), str) or not raw_shop["name"].strip():
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "GraphQL response must include non-empty 'shop.name'.",
                {"channel_slug": channel_slug, "page_number": pages_fetched},
            )
        if shop_name is None:
            shop_name = raw_shop["name"]

        raw_products = data.get("products")
        if raw_products is None:
            raise ProbeError(
                ErrorCode.CHANNEL_UNAVAILABLE,
                f"GraphQL 'products' returned null for channel '{channel_slug}'.",
                {
                    "channel_slug": channel_slug,
                    "page_number": pages_fetched,
                    "response_kind": "null_products",
                },
            )
        if not isinstance(raw_products, dict):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "GraphQL 'products' must be a connection object.",
                {"channel_slug": channel_slug, "page_number": pages_fetched},
            )

        raw_total_count = raw_products.get("totalCount")
        if isinstance(raw_total_count, bool) or not isinstance(raw_total_count, int) or raw_total_count < 0:
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "GraphQL 'products.totalCount' must be a non-negative integer.",
                {"channel_slug": channel_slug, "page_number": pages_fetched},
            )
        if expected_total_count is None:
            expected_total_count = raw_total_count
        elif raw_total_count != expected_total_count:
            raise ProbeError(
                ErrorCode.TOTAL_COUNT_MISMATCH,
                "GraphQL 'products.totalCount' changed across pages.",
                {
                    "channel_slug": channel_slug,
                    "page_number": pages_fetched,
                    "initial_total_count": expected_total_count,
                    "page_total_count": raw_total_count,
                },
            )

        raw_page_info = raw_products.get("pageInfo")
        if not isinstance(raw_page_info, dict):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "GraphQL 'products.pageInfo' must be an object.",
                {"channel_slug": channel_slug, "page_number": pages_fetched},
            )
        has_next_page = raw_page_info.get("hasNextPage")
        if not isinstance(has_next_page, bool):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "GraphQL 'products.pageInfo.hasNextPage' must be a boolean.",
                {"channel_slug": channel_slug, "page_number": pages_fetched},
            )
        end_cursor = raw_page_info.get("endCursor")
        if end_cursor is not None and not isinstance(end_cursor, str):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "GraphQL 'products.pageInfo.endCursor' must be a string or null.",
                {"channel_slug": channel_slug, "page_number": pages_fetched},
            )

        raw_edges = raw_products.get("edges")
        if not isinstance(raw_edges, list):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "GraphQL 'products.edges' must be a list.",
                {"channel_slug": channel_slug, "page_number": pages_fetched},
            )
        if len(raw_edges) > config.page_size:
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "GraphQL 'products.edges' exceeded requested page size.",
                {
                    "channel_slug": channel_slug,
                    "page_number": pages_fetched,
                    "page_size": config.page_size,
                    "received_edges": len(raw_edges),
                },
            )

        for edge_idx, edge in enumerate(raw_edges):
            if not isinstance(edge, dict) or not isinstance(edge.get("node"), dict):
                raise ProbeError(
                    ErrorCode.INVALID_RESPONSE_SHAPE,
                    "Each item in 'products.edges' must contain a 'node' object.",
                    {
                        "channel_slug": channel_slug,
                        "page_number": pages_fetched,
                        "edge_index": edge_idx,
                    },
                )
            node = edge["node"]
            product_index = len(products)
            product_ctx = {
                "channel_slug": channel_slug,
                "page_number": pages_fetched,
                "product_index": product_index,
            }

            product_id = node.get("id")
            if not isinstance(product_id, str) or not product_id.strip():
                raise ProbeError(
                    ErrorCode.INVALID_RESPONSE_SHAPE,
                    "Product 'id' must be a non-empty string.",
                    product_ctx,
                )
            product_name = node.get("name")
            if not isinstance(product_name, str) or not product_name.strip():
                raise ProbeError(
                    ErrorCode.INVALID_RESPONSE_SHAPE,
                    "Product 'name' must be a non-empty string.",
                    product_ctx,
                )

            if product_id in seen_product_ids:
                raise ProbeError(
                    ErrorCode.DUPLICATE_PRODUCT_ID,
                    "Duplicate product ID encountered in catalog.",
                    product_ctx,
                )
            if product_id in seen_variant_ids:
                raise ProbeError(
                    ErrorCode.PRODUCT_VARIANT_ID_COLLISION,
                    "Product ID collides with an existing variant ID.",
                    product_ctx,
                )
            seen_product_ids.add(product_id)

            is_available, availability_state = _parse_availability(
                node.get("isAvailable"),
                context=product_ctx,
            )
            thumbnail_url = _parse_thumbnail_url(node.get("thumbnail"), context=product_ctx)

            raw_variants = node.get("variants")
            variants_field_was_null = raw_variants is None
            if raw_variants is None:
                variant_list: list[Any] = []
            elif isinstance(raw_variants, list):
                variant_list = raw_variants
            else:
                raise ProbeError(
                    ErrorCode.INVALID_RESPONSE_SHAPE,
                    "Product 'variants' must be a list or null.",
                    product_ctx,
                )

            normalized_variants: list[NormalizedVariant] = []
            for variant_idx, raw_variant in enumerate(variant_list):
                variant_ctx = {**product_ctx, "variant_index": variant_idx}
                if not isinstance(raw_variant, dict):
                    raise ProbeError(
                        ErrorCode.INVALID_RESPONSE_SHAPE,
                        "Each product variant must be an object.",
                        variant_ctx,
                    )
                variant_id = raw_variant.get("id")
                if not isinstance(variant_id, str) or not variant_id.strip():
                    raise ProbeError(
                        ErrorCode.INVALID_RESPONSE_SHAPE,
                        "Variant 'id' must be a non-empty string.",
                        variant_ctx,
                    )
                variant_name = raw_variant.get("name")
                if not isinstance(variant_name, str):
                    raise ProbeError(
                        ErrorCode.INVALID_RESPONSE_SHAPE,
                        "Variant 'name' must be a string.",
                        variant_ctx,
                    )

                if variant_id == product_id or variant_id in seen_product_ids:
                    raise ProbeError(
                        ErrorCode.PRODUCT_VARIANT_ID_COLLISION,
                        "Variant ID must differ from product ID.",
                        variant_ctx,
                    )
                if variant_id in seen_variant_ids:
                    raise ProbeError(
                        ErrorCode.DUPLICATE_VARIANT_ID,
                        "Duplicate variant ID encountered in catalog.",
                        variant_ctx,
                    )
                seen_variant_ids.add(variant_id)

                quantity_available, stock_state = _parse_quantity_available(
                    raw_variant.get("quantityAvailable"),
                    context=variant_ctx,
                )
                price, price_status = parse_variant_pricing(
                    raw_variant.get("pricing"),
                    channel_slug=channel_slug,
                    product_index=product_index,
                    variant_index=variant_idx,
                )
                if price is not None:
                    seen_currencies.add(price.currency)
                    if len(seen_currencies) > 1:
                        raise ProbeError(
                            ErrorCode.MIXED_CHANNEL_CURRENCY,
                            f"Channel '{channel_slug}' mixed multiple currencies.",
                            {
                                "channel_slug": channel_slug,
                                "currencies": sorted(seen_currencies),
                            },
                        )

                normalized_variants.append(
                    NormalizedVariant(
                        channel_slug=channel_slug,
                        product_id=product_id,
                        variant_id=variant_id,
                        name=variant_name,
                        quantity_available=quantity_available,
                        stock_state=stock_state,
                        price=price,
                        price_status=price_status,
                    )
                )

            products.append(
                NormalizedProduct(
                    channel_slug=channel_slug,
                    product_id=product_id,
                    name=product_name,
                    is_available=is_available,
                    availability_state=availability_state,
                    thumbnail_url=thumbnail_url,
                    variants_field_was_null=variants_field_was_null,
                    variants=tuple(normalized_variants),
                )
            )

        if not has_next_page:
            break

        if end_cursor is None or end_cursor == "":
            raise ProbeError(
                ErrorCode.CURSOR_MISSING,
                "Pagination returned hasNextPage=true without a non-empty endCursor.",
                {"channel_slug": channel_slug, "page_number": pages_fetched},
            )

        if end_cursor in seen_cursors:
            loop_kind = "adjacent" if end_cursor == after_cursor else "non_adjacent"
            raise ProbeError(
                ErrorCode.CURSOR_LOOP,
                f"Detected {loop_kind} pagination cursor loop.",
                {
                    "channel_slug": channel_slug,
                    "page_number": pages_fetched,
                    "loop_kind": loop_kind,
                },
            )

        if pages_fetched >= config.max_pages:
            raise ProbeError(
                ErrorCode.MAX_PAGES_EXCEEDED,
                f"Pagination exceeded max_pages={config.max_pages} while hasNextPage=true.",
                {
                    "channel_slug": channel_slug,
                    "pages_fetched": pages_fetched,
                    "max_pages": config.max_pages,
                },
            )

        seen_cursors.add(end_cursor)
        after_cursor = end_cursor

    assert expected_total_count is not None
    assert shop_name is not None
    if len(products) != expected_total_count:
        raise ProbeError(
            ErrorCode.TOTAL_COUNT_MISMATCH,
            "Collected product count does not match GraphQL totalCount.",
            {
                "channel_slug": channel_slug,
                "expected_total_count": expected_total_count,
                "collected_product_count": len(products),
            },
        )

    if len(products) == 0 and not config.allow_empty:
        raise ProbeError(
            ErrorCode.CHANNEL_EMPTY_OR_UNAVAILABLE,
            (
                f"Channel '{channel_slug}' returned 0 products; on Saleor public API a "
                "nonexistent or inactive channel returns an empty connection without GraphQL errors."
            ),
            {
                "channel_slug": channel_slug,
                "pages_fetched": pages_fetched,
                "total_count": expected_total_count,
                "response_kind": "empty_connection",
            },
        )

    return ChannelProbeResult(
        channel_slug=channel_slug,
        shop_name=shop_name,
        pages_fetched=pages_fetched,
        total_count=expected_total_count,
        products=tuple(products),
        currencies=tuple(sorted(seen_currencies)),
        auth_header_absent_verified=True,
    )


def compare_channels(
    primary: ChannelProbeResult,
    secondary: ChannelProbeResult,
) -> ChannelComparison:
    """Compare two independently probed channels without mixing their data."""
    primary_products = {p.product_id: p for p in primary.products}
    secondary_products = {p.product_id: p for p in secondary.products}

    primary_variants = {v.variant_id: v for p in primary.products for v in p.variants}
    secondary_variants = {v.variant_id: v for p in secondary.products for v in p.variants}

    shared_product_ids = set(primary_products) & set(secondary_products)
    shared_variant_ids = set(primary_variants) & set(secondary_variants)

    diff_availability = sum(
        1
        for pid in shared_product_ids
        if primary_products[pid].availability_state != secondary_products[pid].availability_state
    )

    diff_currency = 0
    diff_amount = 0
    diff_quantity = 0
    diff_price_presence = 0
    for vid in shared_variant_ids:
        v1 = primary_variants[vid]
        v2 = secondary_variants[vid]
        if v1.quantity_available != v2.quantity_available:
            diff_quantity += 1
        if (v1.price is None) != (v2.price is None):
            diff_price_presence += 1
        elif v1.price is not None and v2.price is not None:
            if v1.price.currency != v2.price.currency:
                diff_currency += 1
            if v1.price.amount != v2.price.amount:
                diff_amount += 1

    currencies_disjoint = set(primary.currencies).isdisjoint(set(secondary.currencies))
    divergence = any(
        (
            diff_availability > 0,
            diff_currency > 0,
            diff_amount > 0,
            diff_quantity > 0,
            diff_price_presence > 0,
            len(set(primary_products) ^ set(secondary_products)) > 0,
            len(set(primary_variants) ^ set(secondary_variants)) > 0,
        )
    )

    return ChannelComparison(
        primary_channel=primary.channel_slug,
        secondary_channel=secondary.channel_slug,
        primary_currencies=primary.currencies,
        secondary_currencies=secondary.currencies,
        currencies_disjoint=currencies_disjoint,
        shared_product_count=len(shared_product_ids),
        only_primary_product_count=len(set(primary_products) - set(secondary_products)),
        only_secondary_product_count=len(set(secondary_products) - set(primary_products)),
        shared_variant_count=len(shared_variant_ids),
        only_primary_variant_count=len(set(primary_variants) - set(secondary_variants)),
        only_secondary_variant_count=len(set(secondary_variants) - set(primary_variants)),
        shared_products_different_availability=diff_availability,
        shared_variants_different_currency=diff_currency,
        shared_variants_different_amount=diff_amount,
        shared_variants_different_quantity=diff_quantity,
        shared_variants_different_price_presence=diff_price_presence,
        channel_divergence_observed=divergence,
    )


def run_probe(
    config: ProbeConfig,
    transport: GraphQLTransport | None = None,
    *,
    request_factory: Any = build_public_graphql_request,
) -> ProbeReport:
    active_transport = transport if transport is not None else UrllibGraphQLTransport()
    primary_result = probe_channel(
        config,
        config.channel_slug,
        active_transport,
        request_factory=request_factory,
    )
    secondary_result: ChannelProbeResult | None = None
    comparison: ChannelComparison | None = None
    if config.secondary_channel_slug is not None:
        secondary_result = probe_channel(
            config,
            config.secondary_channel_slug,
            active_transport,
            request_factory=request_factory,
        )
        comparison = compare_channels(primary_result, secondary_result)

    return ProbeReport(
        endpoint=sanitize_endpoint_url(config.graphql_url),
        primary=primary_result,
        secondary=secondary_result,
        comparison=comparison,
    )


def format_report_text(report: ProbeReport) -> str:
    data = report.to_anonymized_dict()
    primary = data["primary"]
    lines = [
        f"STATUS: OK",
        f"ENDPOINT: {data['endpoint']}",
        f"AUTH_HEADER_ABSENT_VERIFIED: {data['auth_header_absent_verified']}",
        (
            f"PRIMARY [{primary['channel_slug']}]: "
            f"pages={primary['pages_fetched']} totalCount={primary['total_count']} "
            f"products={primary['product_count']} variants={primary['variant_count']} "
            f"multi_variant={primary['multi_variant_product_count']} "
            f"currencies={','.join(primary['currencies']) or 'none'} "
            f"missing_price={primary['missing_price_variant_count']}"
        ),
    ]
    if "secondary" in data:
        sec = data["secondary"]
        lines.append(
            f"SECONDARY [{sec['channel_slug']}]: "
            f"pages={sec['pages_fetched']} totalCount={sec['total_count']} "
            f"products={sec['product_count']} variants={sec['variant_count']} "
            f"multi_variant={sec['multi_variant_product_count']} "
            f"currencies={','.join(sec['currencies']) or 'none'} "
            f"missing_price={sec['missing_price_variant_count']}"
        )
    if "channel_comparison" in data:
        cmp_data = data["channel_comparison"]
        lines.append(
            f"COMPARISON [{cmp_data['primary_channel']} vs {cmp_data['secondary_channel']}]: "
            f"shared_products={cmp_data['shared_product_count']} "
            f"shared_variants={cmp_data['shared_variant_count']} "
            f"diff_currency={cmp_data['shared_variants_different_currency']} "
            f"diff_amount={cmp_data['shared_variants_different_amount']} "
            f"diff_availability={cmp_data['shared_products_different_availability']} "
            f"diff_quantity={cmp_data['shared_variants_different_quantity']} "
            f"divergence={cmp_data['channel_divergence_observed']}"
        )
    return "\n".join(lines)


def _format_error_payload(code: ErrorCode, message: str, details: dict[str, Any]) -> dict[str, Any]:
    return {
        "status": "error",
        "error": {
            "code": code.value,
            "message": message,
            "details": details,
        },
    }


def main(
    argv: Sequence[str] | None = None,
    env: Mapping[str, str] | None = None,
    transport: GraphQLTransport | None = None,
    stdout: Any = None,
    stderr: Any = None,
) -> int:
    active_env = env if env is not None else os.environ
    active_argv = list(argv) if argv is not None else sys.argv[1:]
    out = stdout if stdout is not None else sys.stdout
    err = stderr if stderr is not None else sys.stderr

    try:
        config = load_config(active_env, active_argv)
    except SystemExit as exc:
        return int(exc.code) if isinstance(exc.code, int) else EXIT_CONFIG_ERROR
    except ConfigError as exc:
        err.write(
            json.dumps(
                _format_error_payload(exc.code, exc.message, exc.details),
                ensure_ascii=False,
            )
            + "\n"
        )
        return EXIT_CONFIG_ERROR

    try:
        report = run_probe(config, transport=transport)
    except ProbeError as exc:
        err.write(
            json.dumps(
                _format_error_payload(exc.code, exc.message, exc.details),
                ensure_ascii=False,
            )
            + "\n"
        )
        return EXIT_CONTRACT_ERROR

    if config.output_format == "text":
        out.write(format_report_text(report) + "\n")
    else:
        out.write(json.dumps(report.to_anonymized_dict(), ensure_ascii=False, indent=2) + "\n")
    return EXIT_OK


if __name__ == "__main__":
    raise SystemExit(main())

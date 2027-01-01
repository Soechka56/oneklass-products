#!/usr/bin/env python3
"""Repeatable contract probe for Saleor checkout draft, lines, delivery, payment, and recovery.

Read-only mode is enforced by default: no checkout draft is created or modified unless
--allow-writes or SALEOR_ALLOW_CHECKOUT_WRITES=1 is explicitly provided.

Safety boundaries:
  - Never executes checkoutComplete, paymentGatewayInitialize, transactionInitialize,
    transactionProcess, checkoutPaymentCreate, or external courier / shop config mutations.
  - Parses all monetary values strictly with Decimal (json.loads(..., parse_float=Decimal)).
  - Never prints passwords, email, JWT, refreshToken, checkout.token, checkout.id,
    tokenized URLs, cookies, pickup codes, or raw auth payloads to stdout/stderr.
  - Optional --state-file writes only opaque checkout_id metadata with 0600 permissions
    strictly outside the git repository.

Exit codes:
  0 - Contract verified.
  1 - Contract violation, transport error, GraphQL error, auth failure, or security block.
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
from pathlib import Path
import re
import socket
import sys
from typing import Any, Protocol
import urllib.error
import urllib.parse
import urllib.request

EXIT_OK = 0
EXIT_CONTRACT_ERROR = 1
EXIT_CONFIG_ERROR = 2

DEFAULT_TIMEOUT_SECONDS = 15.0
DEFAULT_TEST_VARIANT_ID = "UHJvZHVjdFZhcmlhbnQ6Mzg0"

ENV_GRAPHQL_URL = "SALEOR_GRAPHQL_URL"
ENV_CHANNEL_SLUG = "SALEOR_CHANNEL_SLUG"
ENV_CHANNEL_FALLBACK = "SALEOR_CHANNEL"
ENV_BUYER_EMAIL = "SALEOR_BUYER_EMAIL"
ENV_BUYER_EMAIL_FALLBACK = "SALEOR_EMAIL"
ENV_BUYER_PASSWORD = "SALEOR_BUYER_PASSWORD"
ENV_BUYER_PASSWORD_FALLBACK = "SALEOR_PASSWORD"
ENV_TEST_VARIANT_ID = "SALEOR_TEST_VARIANT_ID"
ENV_ALLOW_WRITES = "SALEOR_ALLOW_CHECKOUT_WRITES"
ENV_TIMEOUT_SECONDS = "SALEOR_TIMEOUT_SECONDS"

FORBIDDEN_ANONYMOUS_HEADERS = frozenset(
    {
        "authorization",
        "proxy-authorization",
        "cookie",
        "x-api-key",
        "x-auth-token",
        "saleor-api-token",
    }
)

FORBIDDEN_AUTHENTICATED_HEADERS = frozenset(
    {
        "proxy-authorization",
        "cookie",
        "x-api-key",
        "x-auth-token",
        "saleor-api-token",
    }
)

READONLY_ALLOWED_MUTATIONS = frozenset(
    {
        "tokenCreate",
        "tokensDeactivateAll",
    }
)

WRITE_MODE_ALLOWED_MUTATIONS = frozenset(
    {
        "tokenCreate",
        "tokensDeactivateAll",
        "checkoutCreate",
        "checkoutLinesUpdate",
        "checkoutLinesDelete",
        "checkoutDelete",
    }
)

PERMANENTLY_FORBIDDEN_MUTATIONS = frozenset(
    {
        "checkoutComplete",
        "checkoutPaymentCreate",
        "paymentGatewayInitialize",
        "transactionInitialize",
        "transactionProcess",
        "orderCreateFromCheckout",
        "orderFulfill",
        "orderCancel",
        "channelUpdate",
        "shopSettingsUpdate",
        "productVariantChannelListingUpdate",
    }
)

REQUIRED_CHECKOUT_MUTATIONS = (
    "checkoutCreate",
    "checkoutLinesAdd",
    "checkoutLinesUpdate",
    "checkoutLinesDelete",
    "checkoutDeliveryMethodUpdate",
    "checkoutShippingAddressUpdate",
    "checkoutBillingAddressUpdate",
    "checkoutComplete",
)

OBSERVED_OPTIONAL_MUTATIONS = (
    "checkoutDelete",
    "paymentGatewayInitialize",
    "transactionInitialize",
    "transactionProcess",
    "checkoutPaymentCreate",
)

REQUIRED_CHECKOUT_FIELDS = (
    "id",
    "user",
    "channel",
    "lines",
    "subtotalPrice",
    "shippingPrice",
    "totalPrice",
    "discount",
    "discountName",
    "totalBalance",
    "shippingMethods",
    "availableCollectionPoints",
    "isShippingRequired",
    "authorizeStatus",
    "chargeStatus",
    "problems",
)

REQUIRED_ORDER_RECOVERY_FIELDS = (
    "id",
    "number",
    "status",
    "checkoutId",
)

REQUIRED_CHECKOUT_COMPLETE_PAYLOAD_FIELDS = (
    "order",
    "confirmationNeeded",
    "confirmationData",
    "errors",
)

TOKEN_CREATE_MUTATION = """
mutation BuyerTokenCreate($email: String!, $password: String!) {
  tokenCreate(email: $email, password: $password) {
    token
    user {
      id
    }
    errors {
      field
      code
      message
    }
  }
}
""".strip()

TOKENS_DEACTIVATE_ALL_MUTATION = """
mutation BuyerTokensDeactivateAll {
  tokensDeactivateAll {
    errors {
      field
      code
      message
    }
  }
}
""".strip()

BUYER_READ_ONLY_CONTEXT_QUERY = """
query BuyerReadOnlyContext {
  me {
    id
    checkouts(first: 5) {
      totalCount
      edges {
        node {
          id
        }
      }
    }
    orders(first: 5) {
      totalCount
      edges {
        node {
          id
          number
          status
          checkoutId
        }
      }
    }
  }
  shop {
    name
    availablePaymentGateways {
      id
      name
    }
  }
}
""".strip()

CHECKOUT_CONTRACT_INTROSPECTION_QUERY = """
query CheckoutContractIntrospection {
  mutationType: __type(name: "Mutation") {
    name
    fields {
      name
    }
  }
  checkoutType: __type(name: "Checkout") {
    name
    fields {
      name
      type {
        kind
        name
        ofType {
          kind
          name
        }
      }
    }
  }
  orderType: __type(name: "Order") {
    name
    fields {
      name
      type {
        kind
        name
        ofType {
          kind
          name
        }
      }
    }
  }
  checkoutCompletePayloadType: __type(name: "CheckoutComplete") {
    name
    fields {
      name
    }
  }
  deliveryType: __type(name: "Delivery") {
    name
    kind
    fields {
      name
    }
    possibleTypes {
      name
    }
  }
  deliveryMethodType: __type(name: "DeliveryMethod") {
    name
    kind
    fields {
      name
    }
    possibleTypes {
      name
    }
  }
}
""".strip()

# Note: Checkout.transactions requires HANDLE_PAYMENTS/MANAGE_ORDERS and
# Channel.currencyCode requires staff/app permissions in Saleor 3.20+,
# so buyer-scoped checkout reads intentionally omit both fields and read
# currency from taxed/money fields and payment state via authorizeStatus,
# chargeStatus, totalBalance, and shop.availablePaymentGateways.
CHECKOUT_FIELDS_FRAGMENT = """
fragment CheckoutProbeFields on Checkout {
  id
  created
  updatedAt
  user {
    id
  }
  channel {
    slug
  }
  lines {
    id
    quantity
    variant {
      id
      name
      quantityAvailable
    }
    unitPrice {
      gross {
        amount
        currency
      }
    }
    totalPrice {
      gross {
        amount
        currency
      }
    }
  }
  subtotalPrice {
    gross {
      amount
      currency
    }
  }
  shippingPrice {
    gross {
      amount
      currency
    }
  }
  totalPrice {
    gross {
      amount
      currency
    }
  }
  discount {
    amount
    currency
  }
  discountName
  totalBalance {
    amount
    currency
  }
  shippingMethods {
    id
    name
    price {
      amount
      currency
    }
  }
  availableCollectionPoints {
    id
    name
    isPrivate
    clickAndCollectOption
    address {
      city
      streetAddress1
    }
  }
  delivery {
    __typename
  }
  isShippingRequired
  authorizeStatus
  chargeStatus
  problems {
    __typename
  }
}
""".strip()

CHECKOUT_CREATE_MUTATION = f"""
mutation CheckoutProbeCreate($input: CheckoutCreateInput!) {{
  checkoutCreate(input: $input) {{
    checkout {{
      ...CheckoutProbeFields
    }}
    errors {{
      field
      code
      message
    }}
  }}
}}

{CHECKOUT_FIELDS_FRAGMENT}
""".strip()

CHECKOUT_READ_QUERY = f"""
query CheckoutProbeRead($id: ID!) {{
  checkout(id: $id) {{
    ...CheckoutProbeFields
  }}
}}

{CHECKOUT_FIELDS_FRAGMENT}
""".strip()

CHECKOUT_ANONYMOUS_ISOLATION_QUERY = """
query CheckoutAnonymousIsolationCheck($id: ID!) {
  checkout(id: $id) {
    id
    channel {
      slug
    }
    lines {
      id
      quantity
    }
  }
}
""".strip()

CHECKOUT_LINES_UPDATE_MUTATION = f"""
mutation CheckoutProbeLinesUpdate($id: ID!, $lines: [CheckoutLineUpdateInput!]!) {{
  checkoutLinesUpdate(id: $id, lines: $lines) {{
    checkout {{
      ...CheckoutProbeFields
    }}
    errors {{
      field
      code
      message
    }}
  }}
}}

{CHECKOUT_FIELDS_FRAGMENT}
""".strip()

CHECKOUT_LINES_DELETE_MUTATION = f"""
mutation CheckoutProbeLinesDelete($id: ID!, $linesIds: [ID!]!) {{
  checkoutLinesDelete(id: $id, linesIds: $linesIds) {{
    checkout {{
      ...CheckoutProbeFields
    }}
    errors {{
      field
      code
      message
    }}
  }}
}}

{CHECKOUT_FIELDS_FRAGMENT}
""".strip()

CHECKOUT_DELETE_MUTATION = """
mutation CheckoutProbeDelete($id: ID!) {
  checkoutDelete(id: $id) {
    errors {
      field
      code
      message
    }
  }
}
""".strip()


class ErrorCode(str, Enum):
    CONFIG_MISSING = "CONFIG_MISSING"
    CONFIG_INVALID = "CONFIG_INVALID"
    FORBIDDEN_AUTH_HEADER = "FORBIDDEN_AUTH_HEADER"
    FORBIDDEN_MUTATION = "FORBIDDEN_MUTATION"
    WRITES_NOT_ALLOWED = "WRITES_NOT_ALLOWED"
    NETWORK_ERROR = "NETWORK_ERROR"
    TIMEOUT_ERROR = "TIMEOUT_ERROR"
    HTTP_ERROR = "HTTP_ERROR"
    INVALID_JSON = "INVALID_JSON"
    GRAPHQL_NULL_DATA = "GRAPHQL_NULL_DATA"
    GRAPHQL_PARTIAL_RESPONSE = "GRAPHQL_PARTIAL_RESPONSE"
    GRAPHQL_ERROR = "GRAPHQL_ERROR"
    INVALID_RESPONSE_SHAPE = "INVALID_RESPONSE_SHAPE"
    AUTH_FAILED = "AUTH_FAILED"
    LOGOUT_FAILED = "LOGOUT_FAILED"
    SCHEMA_CONTRACT_MISMATCH = "SCHEMA_CONTRACT_MISMATCH"
    CHECKOUT_MUTATION_ERROR = "CHECKOUT_MUTATION_ERROR"
    CHECKOUT_NOT_FOUND = "CHECKOUT_NOT_FOUND"
    CHECKOUT_OWNER_MISMATCH = "CHECKOUT_OWNER_MISMATCH"
    CHECKOUT_CHANNEL_MISMATCH = "CHECKOUT_CHANNEL_MISMATCH"
    LINE_CONTRACT_MISMATCH = "LINE_CONTRACT_MISMATCH"
    TOTALS_MISMATCH = "TOTALS_MISMATCH"
    INVALID_PRICE = "INVALID_PRICE"
    INVALID_CURRENCY = "INVALID_CURRENCY"
    MIXED_CHECKOUT_CURRENCY = "MIXED_CHECKOUT_CURRENCY"
    LINE_REMOVAL_FAILED = "LINE_REMOVAL_FAILED"
    CLEANUP_FAILED = "CLEANUP_FAILED"
    STATE_FILE_ERROR = "STATE_FILE_ERROR"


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


@dataclass(frozen=True)
class ProbeConfig:
    graphql_url: str
    channel_slug: str
    buyer_email: str
    buyer_password: str
    test_variant_id: str = DEFAULT_TEST_VARIANT_ID
    allow_writes: bool = False
    keep_draft: bool = False
    state_file: Path | None = None
    timeout_seconds: float = DEFAULT_TIMEOUT_SECONDS
    output_format: str = "json"

    def __repr__(self) -> str:
        return (
            "ProbeConfig("
            f"graphql_url={sanitize_endpoint_url(self.graphql_url)!r}, "
            f"channel_slug={self.channel_slug!r}, "
            "buyer_email='[REDACTED]', "
            "buyer_password='[REDACTED]', "
            f"test_variant_id={self.test_variant_id!r}, "
            f"allow_writes={self.allow_writes!r}, "
            f"keep_draft={self.keep_draft!r}, "
            f"state_file_configured={self.state_file is not None!r}, "
            f"timeout_seconds={self.timeout_seconds!r}, "
            f"output_format={self.output_format!r})"
        )


@dataclass(frozen=True)
class NormalizedMoney:
    amount: Decimal
    currency: str


@dataclass(frozen=True)
class NormalizedCheckoutLine:
    line_id: str
    variant_id: str
    variant_name: str
    quantity: int
    quantity_available: int | None
    unit_price: NormalizedMoney
    total_price: NormalizedMoney


@dataclass(frozen=True)
class NormalizedShippingMethod:
    method_id: str
    name: str
    price: NormalizedMoney


@dataclass(frozen=True)
class NormalizedCollectionPoint:
    point_id: str
    name: str
    is_private: bool | None
    click_and_collect_option: str | None
    has_address: bool


@dataclass(frozen=True)
class NormalizedCheckout:
    checkout_id: str
    created: str | None
    updated_at: str | None
    user_id: str | None
    channel_slug: str
    channel_currency: str
    lines: tuple[NormalizedCheckoutLine, ...]
    subtotal_price: NormalizedMoney
    shipping_price: NormalizedMoney
    total_price: NormalizedMoney
    discount: NormalizedMoney
    discount_name: str | None
    total_balance: NormalizedMoney
    shipping_methods: tuple[NormalizedShippingMethod, ...]
    available_collection_points: tuple[NormalizedCollectionPoint, ...]
    delivery_type_name: str | None
    is_shipping_required: bool
    authorize_status: str | None
    charge_status: str | None
    problem_types: tuple[str, ...]


@dataclass(frozen=True)
class SchemaIntrospectionResult:
    mutations_present: dict[str, bool]
    legacy_checkout_payment_create_present: bool
    transaction_api_mutations_present: dict[str, bool]
    checkout_fields_present: dict[str, bool]
    checkout_transactions_in_schema: bool
    checkout_delivery_field_name: str | None
    checkout_delivery_field_type: str | None
    delivery_type_kind: str | None
    delivery_type_fields: tuple[str, ...]
    delivery_type_possible_types: tuple[str, ...]
    order_checkout_id_present: bool
    order_recovery_fields_present: dict[str, bool]
    checkout_complete_payload_fields_present: dict[str, bool]

    def to_anonymized_summary(self) -> dict[str, Any]:
        return {
            "mutations_present": dict(self.mutations_present),
            "legacy_checkout_payment_create_present": self.legacy_checkout_payment_create_present,
            "transaction_api_mutations_present": dict(self.transaction_api_mutations_present),
            "checkout_fields_present": dict(self.checkout_fields_present),
            "checkout_transactions_in_schema": self.checkout_transactions_in_schema,
            "checkout_delivery_field_name": self.checkout_delivery_field_name,
            "checkout_delivery_field_type": self.checkout_delivery_field_type,
            "delivery_type_kind": self.delivery_type_kind,
            "delivery_type_fields": list(self.delivery_type_fields),
            "delivery_type_possible_types": list(self.delivery_type_possible_types),
            "order_checkout_id_present": self.order_checkout_id_present,
            "order_recovery_fields_present": dict(self.order_recovery_fields_present),
            "checkout_complete_payload_fields_present": dict(
                self.checkout_complete_payload_fields_present
            ),
        }


@dataclass(frozen=True)
class ReadOnlyContextResult:
    buyer_id: str
    shop_name_present: bool
    existing_checkouts_total_count: int
    existing_orders_total_count: int
    sampled_orders_count: int
    sampled_orders_with_checkout_id_count: int
    available_payment_gateways: tuple[tuple[str, str], ...]

    @property
    def test_payment_available(self) -> bool:
        return len(self.available_payment_gateways) > 0

    def to_anonymized_summary(self) -> dict[str, Any]:
        return {
            "buyer_authenticated": True,
            "shop_name_present": self.shop_name_present,
            "existing_checkouts_total_count": self.existing_checkouts_total_count,
            "existing_orders_total_count": self.existing_orders_total_count,
            "sampled_orders_count": self.sampled_orders_count,
            "sampled_orders_with_checkout_id_count": self.sampled_orders_with_checkout_id_count,
            "available_payment_gateways_count": len(self.available_payment_gateways),
            "available_payment_gateways": [
                {"id": gw_id, "name": gw_name}
                for gw_id, gw_name in self.available_payment_gateways
            ],
            "test_payment_available": self.test_payment_available,
        }


@dataclass(frozen=True)
class WriteProbeResult:
    variant_id_tested: str
    initial_quantity: int
    updated_quantity: int
    currency: str
    unit_price_amount: Decimal
    line_total_qty_1_amount: Decimal
    line_total_qty_2_amount: Decimal
    subtotal_qty_1_amount: Decimal
    subtotal_qty_2_amount: Decimal
    shipping_price_amount: Decimal
    checkout_total_qty_1_amount: Decimal
    checkout_total_qty_2_amount: Decimal
    discount_amount: Decimal
    total_balance_qty_2_amount: Decimal
    line_id_stable_across_update: bool
    line_variant_binding_verified: bool
    decimal_recalculation_verified: bool
    is_shipping_required: bool
    shipping_delivery_available: bool
    shipping_methods_count: int
    shipping_methods_summary: tuple[dict[str, str], ...]
    click_and_collect_available: bool
    collection_points_count: int
    collection_point_options: tuple[str, ...]
    collection_points_private_count: int
    delivery_selected_type: str | None
    test_payment_available: bool
    available_payment_gateways_count: int
    authorize_status: str | None
    charge_status: str | None
    problem_types: tuple[str, ...]
    owner_matches_buyer: bool
    anonymous_request_auth_absent_verified: bool
    anonymous_read_by_id: str
    anonymous_lines_visible: bool
    line_removal_method: str
    lines_removed_verified: bool
    checkout_delete_attempted: bool
    checkout_delete_permission_denied: bool
    draft_cleanup_status: str
    state_file_written: bool
    checkout_complete_called: bool = False

    def to_anonymized_summary(self) -> dict[str, Any]:
        return {
            "variant_id_tested": self.variant_id_tested,
            "initial_quantity": self.initial_quantity,
            "updated_quantity": self.updated_quantity,
            "currency": self.currency,
            "totals": {
                "unit_price": str(self.unit_price_amount),
                "line_total_qty_1": str(self.line_total_qty_1_amount),
                "line_total_qty_2": str(self.line_total_qty_2_amount),
                "subtotal_qty_1": str(self.subtotal_qty_1_amount),
                "subtotal_qty_2": str(self.subtotal_qty_2_amount),
                "shipping_price": str(self.shipping_price_amount),
                "checkout_total_qty_1": str(self.checkout_total_qty_1_amount),
                "checkout_total_qty_2": str(self.checkout_total_qty_2_amount),
                "discount": str(self.discount_amount),
                "total_balance_qty_2": str(self.total_balance_qty_2_amount),
            },
            "line_id_stable_across_update": self.line_id_stable_across_update,
            "line_variant_binding_verified": self.line_variant_binding_verified,
            "decimal_recalculation_verified": self.decimal_recalculation_verified,
            "fulfillment": {
                "is_shipping_required": self.is_shipping_required,
                "shipping_delivery_available": self.shipping_delivery_available,
                "shipping_methods_count": self.shipping_methods_count,
                "shipping_methods": [dict(item) for item in self.shipping_methods_summary],
                "click_and_collect_available": self.click_and_collect_available,
                "collection_points_count": self.collection_points_count,
                "collection_point_options": list(self.collection_point_options),
                "collection_points_private_count": self.collection_points_private_count,
                "delivery_selected_type": self.delivery_selected_type,
            },
            "payment": {
                "test_payment_available": self.test_payment_available,
                "available_payment_gateways_count": self.available_payment_gateways_count,
                "authorize_status": self.authorize_status,
                "charge_status": self.charge_status,
            },
            "problem_types": list(self.problem_types),
            "isolation": {
                "owner_matches_buyer": self.owner_matches_buyer,
                "anonymous_request_auth_absent_verified": (
                    self.anonymous_request_auth_absent_verified
                ),
                "anonymous_read_by_id": self.anonymous_read_by_id,
                "anonymous_lines_visible": self.anonymous_lines_visible,
            },
            "cleanup": {
                "line_removal_method": self.line_removal_method,
                "lines_removed_verified": self.lines_removed_verified,
                "checkout_delete_attempted": self.checkout_delete_attempted,
                "checkout_delete_permission_denied": self.checkout_delete_permission_denied,
                "draft_cleanup_status": self.draft_cleanup_status,
                "state_file_written": self.state_file_written,
            },
            "checkout_complete_called": self.checkout_complete_called,
        }


@dataclass(frozen=True)
class CheckoutProbeReport:
    endpoint: str
    channel_slug: str
    mode: str
    buyer_authenticated: bool
    logout_succeeded: bool
    checkout_complete_called: bool
    write_mutations_executed: int
    read_only_context: ReadOnlyContextResult
    schema_contract: SchemaIntrospectionResult
    write_probe: WriteProbeResult | None = None
    v3_closed: bool = False

    def to_anonymized_dict(self) -> dict[str, Any]:
        data: dict[str, Any] = {
            "status": "ok",
            "endpoint": self.endpoint,
            "channel_slug": self.channel_slug,
            "mode": self.mode,
            "buyer_authenticated": self.buyer_authenticated,
            "logout_succeeded": self.logout_succeeded,
            "checkout_complete_called": self.checkout_complete_called,
            "write_mutations_executed": self.write_mutations_executed,
            "v3_closed": self.v3_closed,
            "read_only_context": self.read_only_context.to_anonymized_summary(),
            "order_recovery": {
                "order_checkout_id_in_schema": self.schema_contract.order_checkout_id_present,
                "me_orders_checkout_id_queryable": True,
                "existing_orders_total_count": self.read_only_context.existing_orders_total_count,
                "sampled_orders_with_checkout_id_count": (
                    self.read_only_context.sampled_orders_with_checkout_id_count
                ),
            },
            "schema_contract": self.schema_contract.to_anonymized_summary(),
        }
        if self.write_probe is not None:
            data["write_probe"] = self.write_probe.to_anonymized_summary()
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


def validate_non_empty_token(
    raw_value: str | None,
    param_name: str,
    *,
    allow_whitespace: bool = False,
) -> str:
    if raw_value is None or raw_value == "":
        raise ConfigError(
            ErrorCode.CONFIG_MISSING,
            f"Missing required configuration parameter ({param_name}).",
            {"parameter": param_name},
        )
    if allow_whitespace:
        if not raw_value.strip():
            raise ConfigError(
                ErrorCode.CONFIG_INVALID,
                f"{param_name} must not be blank.",
                {"parameter": param_name},
            )
        return raw_value
    value = raw_value.strip()
    if not value or any(ch.isspace() for ch in value):
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{param_name} must be a non-empty value without whitespace.",
            {"parameter": param_name},
        )
    return value


def parse_bool_env(raw_value: str | None, param_name: str) -> bool:
    if raw_value is None or raw_value == "":
        return False
    normalized = raw_value.strip().lower()
    if normalized in ("1", "true", "yes"):
        return True
    if normalized in ("0", "false", "no"):
        return False
    raise ConfigError(
        ErrorCode.CONFIG_INVALID,
        f"{param_name} must be one of 1/0/true/false/yes/no.",
        {"parameter": param_name},
    )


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


def _find_git_root(start: Path) -> Path | None:
    current = start.resolve()
    if current.is_file():
        current = current.parent
    for candidate in (current, *current.parents):
        if (candidate / ".git").exists():
            return candidate
    return None


def _default_repo_roots() -> tuple[Path, ...]:
    roots: list[Path] = []
    for probe_path in (Path(__file__), Path.cwd()):
        root = _find_git_root(probe_path)
        if root is not None and root not in roots:
            roots.append(root)
    return tuple(roots)


def validate_state_file_path(
    raw_path: str | None,
    *,
    allow_writes: bool,
    repo_roots: Sequence[Path] | None = None,
) -> Path | None:
    if raw_path is None or raw_path == "":
        return None
    if not allow_writes:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            "--state-file requires --allow-writes (or SALEOR_ALLOW_CHECKOUT_WRITES=1).",
            {"parameter": "--state-file", "reason": "requires_allow_writes"},
        )
    stripped = raw_path.strip()
    if not stripped:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            "--state-file must be a non-empty file path.",
            {"parameter": "--state-file"},
        )
    expanded = Path(stripped).expanduser()
    if expanded.is_symlink():
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            "--state-file must not be a symbolic link.",
            {"parameter": "--state-file", "reason": "symlink_forbidden"},
        )
    resolved = expanded.resolve()
    if resolved.exists() and resolved.is_dir():
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            "--state-file must point to a file, not a directory.",
            {"parameter": "--state-file", "reason": "directory_forbidden"},
        )
    forbidden_roots = tuple(r.resolve() for r in repo_roots) if repo_roots is not None else _default_repo_roots()
    for root in forbidden_roots:
        if resolved == root or resolved.is_relative_to(root):
            raise ConfigError(
                ErrorCode.CONFIG_INVALID,
                "--state-file must point strictly outside the git repository.",
                {"parameter": "--state-file", "reason": "state_file_inside_repo"},
            )
    return resolved


def write_private_state_file(
    path: Path,
    *,
    channel_slug: str,
    checkout_id: str,
    draft_cleanup_status: str,
) -> None:
    """Persist only opaque checkout_id metadata with 0600 permissions outside the repo."""
    if path.is_symlink():
        raise ProbeError(
            ErrorCode.STATE_FILE_ERROR,
            "Refusing to write --state-file through a symbolic link.",
        )
    payload = {
        "channel_slug": channel_slug,
        "checkout_id": checkout_id,
        "draft_cleanup_status": draft_cleanup_status,
    }
    encoded = (json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    try:
        path.parent.mkdir(parents=True, exist_ok=True)
        flags = os.O_WRONLY | os.O_CREAT | os.O_TRUNC | getattr(os, "O_NOFOLLOW", 0)
        fd = os.open(path, flags, 0o600)
        try:
            os.fchmod(fd, 0o600)
            os.write(fd, encoded)
        finally:
            os.close(fd)
    except OSError as exc:
        raise ProbeError(
            ErrorCode.STATE_FILE_ERROR,
            f"Failed to write private state file: {type(exc).__name__}.",
            {"reason_type": type(exc).__name__},
        ) from exc


def load_config(
    env: Mapping[str, str],
    argv: Sequence[str] | None = None,
    *,
    repo_roots: Sequence[Path] | None = None,
) -> ProbeConfig:
    parser = argparse.ArgumentParser(
        prog="checkout_probe.py",
        description=(
            "Repeatable contract probe for Saleor checkout draft, lines, delivery, "
            "payment capability, and lost-response recovery. Read-only by default; "
            "buyer credentials are read exclusively from environment variables."
        ),
    )
    parser.add_argument("--url", help=f"Saleor GraphQL URL (env: {ENV_GRAPHQL_URL})")
    parser.add_argument("--channel", help=f"Channel slug (env: {ENV_CHANNEL_SLUG})")
    parser.add_argument(
        "--variant-id",
        help=(
            f"Control ProductVariant ID for write probe "
            f"(env: {ENV_TEST_VARIANT_ID}, default: {DEFAULT_TEST_VARIANT_ID})"
        ),
    )
    parser.add_argument(
        "--allow-writes",
        action="store_true",
        default=False,
        help=(
            "Explicitly allow creating/updating/cleaning a single isolated test checkout draft "
            f"(env: {ENV_ALLOW_WRITES}=1). Never calls checkoutComplete."
        ),
    )
    parser.add_argument(
        "--keep-draft",
        action="store_true",
        default=False,
        help="Skip checkoutDelete after verifying line removal (requires --allow-writes).",
    )
    parser.add_argument(
        "--state-file",
        help=(
            "Optional local file strictly outside the git repository to persist opaque "
            "checkout_id with 0600 permissions (requires --allow-writes)."
        ),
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
    raw_channel = (
        args.channel
        if args.channel is not None
        else env.get(ENV_CHANNEL_SLUG) or env.get(ENV_CHANNEL_FALLBACK)
    )
    raw_email = env.get(ENV_BUYER_EMAIL) or env.get(ENV_BUYER_EMAIL_FALLBACK)
    raw_password = env.get(ENV_BUYER_PASSWORD) or env.get(ENV_BUYER_PASSWORD_FALLBACK)
    raw_variant = (
        args.variant_id
        if args.variant_id is not None
        else env.get(ENV_TEST_VARIANT_ID, DEFAULT_TEST_VARIANT_ID)
    )
    raw_timeout = (
        args.timeout_seconds
        if args.timeout_seconds is not None
        else env.get(ENV_TIMEOUT_SECONDS)
    )

    env_allow_writes = parse_bool_env(env.get(ENV_ALLOW_WRITES), ENV_ALLOW_WRITES)
    allow_writes = bool(args.allow_writes) or env_allow_writes

    graphql_url = validate_graphql_url(raw_url)
    channel_slug = validate_non_empty_token(raw_channel, ENV_CHANNEL_SLUG)
    buyer_email = validate_non_empty_token(raw_email, ENV_BUYER_EMAIL)
    buyer_password = validate_non_empty_token(
        raw_password,
        ENV_BUYER_PASSWORD,
        allow_whitespace=True,
    )
    test_variant_id = validate_non_empty_token(raw_variant, ENV_TEST_VARIANT_ID)
    timeout_seconds = parse_positive_float(
        raw_timeout,
        ENV_TIMEOUT_SECONDS,
        DEFAULT_TIMEOUT_SECONDS,
    )

    keep_draft = bool(args.keep_draft)
    if keep_draft and not allow_writes:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            "--keep-draft requires --allow-writes (or SALEOR_ALLOW_CHECKOUT_WRITES=1).",
            {"parameter": "--keep-draft", "reason": "requires_allow_writes"},
        )

    state_file = validate_state_file_path(
        args.state_file,
        allow_writes=allow_writes,
        repo_roots=repo_roots,
    )

    return ProbeConfig(
        graphql_url=graphql_url,
        channel_slug=channel_slug,
        buyer_email=buyer_email,
        buyer_password=buyer_password,
        test_variant_id=test_variant_id,
        allow_writes=allow_writes,
        keep_draft=keep_draft,
        state_file=state_file,
        timeout_seconds=timeout_seconds,
        output_format=args.output_format,
    )


def _strip_graphql_comments_and_strings(query: str) -> str:
    """Replace GraphQL comments and string literals with whitespace for safe token scanning."""
    out: list[str] = []
    i = 0
    n = len(query)
    while i < n:
        ch = query[i]
        if ch == "#":
            while i < n and query[i] != "\n":
                i += 1
            out.append("\n")
            continue
        if query[i : i + 3] == '"""':
            i += 3
            while i < n:
                if query[i : i + 3] == '"""' and query[i - 1] != "\\":
                    i += 3
                    break
                i += 1
            out.append(" ")
            continue
        if ch == '"':
            i += 1
            while i < n:
                if query[i] == "\\":
                    i += 2
                    continue
                if query[i] == '"':
                    i += 1
                    break
                i += 1
            out.append(" ")
            continue
        out.append(ch)
        i += 1
    return "".join(out)


def extract_mutation_root_fields(query: str) -> tuple[bool, set[str]]:
    """Inspect a GraphQL document and return (has_mutation, root_mutation_field_names)."""
    cleaned = _strip_graphql_comments_and_strings(query)
    tokens = re.findall(r"[A-Za-z_][A-Za-z0-9_]*|[{}():@\[\]!$,=]|\.\.\.", cleaned)

    has_mutation = False
    root_fields: set[str] = set()
    i = 0
    n = len(tokens)
    top_brace_depth = 0

    while i < n:
        tok = tokens[i]
        if tok == "{" and top_brace_depth >= 0:
            top_brace_depth += 1
            i += 1
            continue
        if tok == "}":
            top_brace_depth = max(0, top_brace_depth - 1)
            i += 1
            continue
        if tok == "mutation" and top_brace_depth == 0:
            has_mutation = True
            i += 1
            # Advance to opening brace of mutation selection set, skipping name/vars/directives.
            paren_depth = 0
            while i < n:
                if tokens[i] == "(":
                    paren_depth += 1
                elif tokens[i] == ")":
                    paren_depth = max(0, paren_depth - 1)
                elif tokens[i] == "{" and paren_depth == 0:
                    i += 1
                    break
                i += 1

            brace_depth = 1
            paren_depth = 0
            while i < n and brace_depth > 0:
                cur = tokens[i]
                if cur == "(":
                    paren_depth += 1
                elif cur == ")":
                    paren_depth = max(0, paren_depth - 1)
                elif cur == "{" and paren_depth == 0:
                    brace_depth += 1
                elif cur == "}" and paren_depth == 0:
                    brace_depth -= 1
                elif (
                    brace_depth == 1
                    and paren_depth == 0
                    and re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", cur)
                ):
                    # Handle GraphQL alias `alias: realField`.
                    if i + 2 < n and tokens[i + 1] == ":":
                        field_name = tokens[i + 2]
                        if re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", field_name):
                            root_fields.add(field_name)
                        i += 3
                        continue
                    # Ignore directive names following `@`.
                    if i > 0 and tokens[i - 1] == "@":
                        i += 1
                        continue
                    root_fields.add(cur)
                i += 1
            continue
        i += 1

    return has_mutation, root_fields


def assert_operation_allowed(query: str, *, allow_writes: bool) -> set[str]:
    """Enforce read-only default and permanent C1 denylist before any request is sent."""
    has_mutation, root_fields = extract_mutation_root_fields(query)
    if not has_mutation:
        return set()
    if not root_fields:
        raise ProbeError(
            ErrorCode.FORBIDDEN_MUTATION,
            "Refusing to execute an unparseable or empty GraphQL mutation.",
        )

    permanently_blocked = sorted(root_fields & PERMANENTLY_FORBIDDEN_MUTATIONS)
    if permanently_blocked:
        raise ProbeError(
            ErrorCode.FORBIDDEN_MUTATION,
            "Mutation is permanently forbidden in C1 checkout probe.",
            {"blocked_mutations": permanently_blocked},
        )

    if not allow_writes:
        disallowed = sorted(root_fields - READONLY_ALLOWED_MUTATIONS)
        if disallowed:
            raise ProbeError(
                ErrorCode.WRITES_NOT_ALLOWED,
                "Checkout write mutations are blocked in read-only mode; pass --allow-writes.",
                {"blocked_mutations": disallowed},
            )
    else:
        disallowed = sorted(root_fields - WRITE_MODE_ALLOWED_MUTATIONS)
        if disallowed:
            raise ProbeError(
                ErrorCode.FORBIDDEN_MUTATION,
                "Mutation is outside the C1 checkout probe allowlist.",
                {"blocked_mutations": disallowed},
            )

    return root_fields


def assert_no_forbidden_headers(
    headers: Mapping[str, str] | Sequence[tuple[str, str]],
    *,
    anonymous: bool,
) -> None:
    forbidden = FORBIDDEN_ANONYMOUS_HEADERS if anonymous else FORBIDDEN_AUTHENTICATED_HEADERS
    items = headers.items() if isinstance(headers, Mapping) else headers
    found = sorted(
        {
            name.lower()
            for name, _ in items
            if name.strip().lower() in forbidden
        }
    )
    if found:
        raise ProbeError(
            ErrorCode.FORBIDDEN_AUTH_HEADER,
            "Outgoing request includes forbidden authentication or cookie headers.",
            {"forbidden_headers": found, "anonymous": anonymous},
        )


def assert_request_headers_safe(request: urllib.request.Request, *, anonymous: bool) -> None:
    parsed = urllib.parse.urlsplit(request.full_url)
    if parsed.username is not None or parsed.password is not None:
        raise ProbeError(
            ErrorCode.FORBIDDEN_AUTH_HEADER,
            "Request URL must not contain embedded credentials.",
        )
    assert_no_forbidden_headers(request.header_items(), anonymous=anonymous)


def build_graphql_request(
    url: str,
    operation_name: str,
    query: str,
    variables: Mapping[str, Any],
    *,
    auth_token: str | None = None,
    allow_writes: bool = False,
    extra_headers: Mapping[str, str] | None = None,
) -> urllib.request.Request:
    """Create a POST GraphQL Request with header and mutation safety guards."""
    assert_operation_allowed(query, allow_writes=allow_writes)

    anonymous = auth_token is None
    headers: dict[str, str] = {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "User-Agent": "1k-products-saleor-checkout-probe/1",
    }
    if extra_headers:
        headers.update(extra_headers)
    if auth_token is not None:
        if not auth_token.strip() or "\r" in auth_token or "\n" in auth_token:
            raise ProbeError(
                ErrorCode.AUTH_FAILED,
                "Authentication token is empty or contains invalid header characters.",
            )
        headers["Authorization"] = f"Bearer {auth_token}"

    assert_no_forbidden_headers(headers, anonymous=anonymous)

    payload = {
        "operationName": operation_name,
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
    assert_request_headers_safe(request, anonymous=anonymous)
    return request


def _assert_request_body_operation_allowed(
    request: urllib.request.Request,
    *,
    allow_writes: bool,
) -> set[str]:
    raw_body = request.data
    if not isinstance(raw_body, (bytes, bytearray)):
        raise ProbeError(
            ErrorCode.INVALID_JSON,
            "Outgoing GraphQL request body must be UTF-8 JSON bytes.",
        )
    try:
        decoded = json.loads(bytes(raw_body).decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ProbeError(
            ErrorCode.INVALID_JSON,
            "Outgoing GraphQL request body is not valid JSON.",
        ) from exc
    if not isinstance(decoded, dict) or not isinstance(decoded.get("query"), str):
        raise ProbeError(
            ErrorCode.INVALID_JSON,
            "Outgoing GraphQL request body must contain a string 'query' field.",
        )
    return assert_operation_allowed(decoded["query"], allow_writes=allow_writes)


class UrllibGraphQLTransport:
    """Standard-library HTTP transport without cookie jar or ambient auth handlers."""

    def __init__(self, *, allow_writes: bool = False) -> None:
        self._allow_writes = allow_writes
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
        header_names = {k.lower() for k, _ in request.header_items()}
        assert_request_headers_safe(request, anonymous="authorization" not in header_names)
        _assert_request_body_operation_allowed(request, allow_writes=self._allow_writes)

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


class PolicyEnforcingTransport:
    """Defense-in-depth wrapper verifying policy and counting write mutations."""

    def __init__(self, inner: GraphQLTransport, *, allow_writes: bool) -> None:
        self._inner = inner
        self._allow_writes = allow_writes
        self.write_mutations_executed = 0
        self.checkout_complete_called = False

    def send(
        self,
        request: urllib.request.Request,
        timeout_seconds: float,
    ) -> TransportResponse:
        header_names = {k.lower() for k, _ in request.header_items()}
        assert_request_headers_safe(request, anonymous="authorization" not in header_names)
        mutation_fields = _assert_request_body_operation_allowed(
            request,
            allow_writes=self._allow_writes,
        )
        if "checkoutComplete" in mutation_fields:
            self.checkout_complete_called = True
        write_fields = mutation_fields - READONLY_ALLOWED_MUTATIONS
        if write_fields:
            self.write_mutations_executed += len(write_fields)
        return self._inner.send(request, timeout_seconds)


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


def _extract_graphql_error_metadata(errors: Sequence[Any]) -> dict[str, Any]:
    codes: list[str] = []
    paths: list[list[str | int]] = []
    permission_denied = False

    permission_codes = {
        "permissiondenied",
        "permission_denied",
        "forbidden",
    }

    for item in errors:
        if not isinstance(item, dict):
            continue
        message = item.get("message")
        message_lower = message.lower() if isinstance(message, str) else ""
        if "permission" in message_lower or "not authorized" in message_lower:
            permission_denied = True

        extensions = item.get("extensions")
        if isinstance(extensions, dict):
            code = extensions.get("code")
            if isinstance(code, str) and code:
                codes.append(code)
                if code.lower() in permission_codes:
                    permission_denied = True
            exception_info = extensions.get("exception")
            if isinstance(exception_info, dict):
                exc_code = exception_info.get("code")
                if isinstance(exc_code, str) and exc_code:
                    codes.append(exc_code)
                    if exc_code.lower() in permission_codes:
                        permission_denied = True

        path = item.get("path")
        if isinstance(path, list) and all(isinstance(seg, (str, int)) for seg in path):
            paths.append(list(path))

    return {
        "error_count": len(errors),
        "error_codes": sorted(set(codes)),
        "error_paths": paths,
        "permission_denied": permission_denied,
    }


def _extract_mutation_errors(raw_errors: Any, *, operation: str) -> tuple[list[str], list[str], bool]:
    if raw_errors is None:
        return [], [], False
    if not isinstance(raw_errors, list):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            f"Mutation '{operation}' returned non-list 'errors'.",
            {"operation": operation},
        )
    codes: list[str] = []
    fields: list[str] = []
    permission_denied = False
    for item in raw_errors:
        if not isinstance(item, dict):
            continue
        code = item.get("code")
        field = item.get("field")
        message = item.get("message")
        if isinstance(code, str) and code:
            codes.append(code)
            if code.lower() in ("permission_denied", "permissiondenied"):
                permission_denied = True
        if isinstance(field, str) and field:
            fields.append(field)
        if isinstance(message, str) and "permission" in message.lower():
            permission_denied = True
    return sorted(set(codes)), sorted(set(fields)), permission_denied


def _validate_graphql_envelope(
    payload: dict[str, Any],
    *,
    operation: str,
) -> dict[str, Any]:
    raw_errors = payload.get("errors")
    if raw_errors is not None and not isinstance(raw_errors, list):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "GraphQL 'errors' field must be a list when present.",
            {"operation": operation},
        )

    has_errors = isinstance(raw_errors, list) and len(raw_errors) > 0
    has_data_key = "data" in payload
    data = payload.get("data")

    if has_errors:
        meta = _extract_graphql_error_metadata(raw_errors)
        response_kind = (
            "null_data"
            if (not has_data_key or data is None)
            else ("partial_data" if isinstance(data, dict) else "invalid_data")
        )
        details: dict[str, Any] = {
            "operation": operation,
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
        if response_kind == "null_data":
            raise ProbeError(
                ErrorCode.GRAPHQL_NULL_DATA,
                f"GraphQL '{operation}' returned errors with data=null.",
                details,
            )
        if response_kind == "partial_data":
            raise ProbeError(
                ErrorCode.GRAPHQL_PARTIAL_RESPONSE,
                f"GraphQL '{operation}' returned errors with partial data.",
                details,
            )
        raise ProbeError(
            ErrorCode.GRAPHQL_ERROR,
            f"GraphQL '{operation}' returned errors.",
            details,
        )

    if not has_data_key or data is None:
        raise ProbeError(
            ErrorCode.GRAPHQL_NULL_DATA,
            f"GraphQL '{operation}' returned data=null without errors.",
            {"operation": operation, "response_kind": "null_data", "error_count": 0},
        )
    if not isinstance(data, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            f"GraphQL '{operation}' returned non-object 'data'.",
            {"operation": operation},
        )
    return data


def _validate_currency(raw_currency: Any, *, context: dict[str, Any]) -> str:
    if not isinstance(raw_currency, str):
        raise ProbeError(
            ErrorCode.INVALID_CURRENCY,
            "Currency code must be a 3-letter uppercase ISO-4217 string.",
            context,
        )
    if (
        len(raw_currency) != 3
        or not raw_currency.isascii()
        or not raw_currency.isalpha()
        or not raw_currency.isupper()
    ):
        raise ProbeError(
            ErrorCode.INVALID_CURRENCY,
            "Currency code must be a 3-letter uppercase ISO-4217 string.",
            context,
        )
    return raw_currency


def parse_decimal_amount(
    raw_amount: Any,
    *,
    context: dict[str, Any],
    allow_negative: bool = False,
) -> Decimal:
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
    if not allow_negative and amount < Decimal("0"):
        raise ProbeError(
            ErrorCode.INVALID_PRICE,
            "Money amount must be non-negative.",
            context,
        )
    return amount


def parse_money(
    raw_money: Any,
    *,
    field_name: str,
    allow_negative: bool = False,
) -> NormalizedMoney:
    context = {"field": field_name}
    if not isinstance(raw_money, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            f"Money field '{field_name}' must be an object.",
            context,
        )
    amount = parse_decimal_amount(
        raw_money.get("amount"),
        context=context,
        allow_negative=allow_negative,
    )
    currency = _validate_currency(raw_money.get("currency"), context=context)
    return NormalizedMoney(amount=amount, currency=currency)


def parse_taxed_money_gross(
    raw_taxed_money: Any,
    *,
    field_name: str,
    allow_negative: bool = False,
) -> NormalizedMoney:
    context = {"field": field_name}
    if not isinstance(raw_taxed_money, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            f"TaxedMoney field '{field_name}' must be an object.",
            context,
        )
    raw_gross = raw_taxed_money.get("gross")
    if not isinstance(raw_gross, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            f"TaxedMoney field '{field_name}.gross' must be an object.",
            context,
        )
    return parse_money(
        raw_gross,
        field_name=f"{field_name}.gross",
        allow_negative=allow_negative,
    )


def _extract_named_graphql_type(raw_type: Any) -> str | None:
    if not isinstance(raw_type, dict):
        return None
    name = raw_type.get("name")
    if isinstance(name, str) and name:
        return name
    of_type = raw_type.get("ofType")
    if isinstance(of_type, dict):
        return _extract_named_graphql_type(of_type)
    return None


def parse_schema_introspection(data: dict[str, Any]) -> SchemaIntrospectionResult:
    mutation_type = data.get("mutationType")
    checkout_type = data.get("checkoutType")
    order_type = data.get("orderType")
    complete_type = data.get("checkoutCompletePayloadType")

    if not isinstance(mutation_type, dict) or not isinstance(mutation_type.get("fields"), list):
        raise ProbeError(
            ErrorCode.SCHEMA_CONTRACT_MISMATCH,
            "Introspection did not return Mutation fields.",
            {"type": "Mutation"},
        )
    if not isinstance(checkout_type, dict) or not isinstance(checkout_type.get("fields"), list):
        raise ProbeError(
            ErrorCode.SCHEMA_CONTRACT_MISMATCH,
            "Introspection did not return Checkout fields.",
            {"type": "Checkout"},
        )
    if not isinstance(order_type, dict) or not isinstance(order_type.get("fields"), list):
        raise ProbeError(
            ErrorCode.SCHEMA_CONTRACT_MISMATCH,
            "Introspection did not return Order fields.",
            {"type": "Order"},
        )
    if not isinstance(complete_type, dict) or not isinstance(complete_type.get("fields"), list):
        raise ProbeError(
            ErrorCode.SCHEMA_CONTRACT_MISMATCH,
            "Introspection did not return CheckoutComplete payload fields.",
            {"type": "CheckoutComplete"},
        )

    mutation_names = {
        item["name"]
        for item in mutation_type["fields"]
        if isinstance(item, dict) and isinstance(item.get("name"), str)
    }
    checkout_fields_by_name = {
        item["name"]: item
        for item in checkout_type["fields"]
        if isinstance(item, dict) and isinstance(item.get("name"), str)
    }
    order_field_names = {
        item["name"]
        for item in order_type["fields"]
        if isinstance(item, dict) and isinstance(item.get("name"), str)
    }
    complete_field_names = {
        item["name"]
        for item in complete_type["fields"]
        if isinstance(item, dict) and isinstance(item.get("name"), str)
    }

    mutations_present = {
        name: name in mutation_names
        for name in (*REQUIRED_CHECKOUT_MUTATIONS, *OBSERVED_OPTIONAL_MUTATIONS)
    }
    missing_required_mutations = [
        name for name in REQUIRED_CHECKOUT_MUTATIONS if not mutations_present[name]
    ]
    if missing_required_mutations:
        raise ProbeError(
            ErrorCode.SCHEMA_CONTRACT_MISMATCH,
            "Required checkout mutations are missing from GraphQL Mutation schema.",
            {"missing_mutations": missing_required_mutations},
        )

    legacy_payment_present = "checkoutPaymentCreate" in mutation_names
    transaction_api_present = {
        "paymentGatewayInitialize": "paymentGatewayInitialize" in mutation_names,
        "transactionInitialize": "transactionInitialize" in mutation_names,
        "transactionProcess": "transactionProcess" in mutation_names,
    }
    if not transaction_api_present["transactionInitialize"]:
        raise ProbeError(
            ErrorCode.SCHEMA_CONTRACT_MISMATCH,
            "Expected Saleor Transaction API mutation 'transactionInitialize' is absent.",
            {
                "legacy_checkout_payment_create_present": legacy_payment_present,
                "transaction_api_mutations_present": transaction_api_present,
            },
        )

    checkout_fields_present = {
        name: name in checkout_fields_by_name for name in REQUIRED_CHECKOUT_FIELDS
    }
    missing_checkout_fields = [
        name for name in REQUIRED_CHECKOUT_FIELDS if not checkout_fields_present[name]
    ]
    if missing_checkout_fields:
        raise ProbeError(
            ErrorCode.SCHEMA_CONTRACT_MISMATCH,
            "Required fields are missing from Checkout GraphQL type.",
            {"missing_checkout_fields": missing_checkout_fields},
        )

    if "delivery" in checkout_fields_by_name:
        delivery_field_name: str | None = "delivery"
        delivery_field_type = _extract_named_graphql_type(
            checkout_fields_by_name["delivery"].get("type")
        )
    elif "deliveryMethod" in checkout_fields_by_name:
        delivery_field_name = "deliveryMethod"
        delivery_field_type = _extract_named_graphql_type(
            checkout_fields_by_name["deliveryMethod"].get("type")
        )
    else:
        raise ProbeError(
            ErrorCode.SCHEMA_CONTRACT_MISMATCH,
            "Checkout type has neither 'delivery' nor 'deliveryMethod' field.",
        )

    selected_delivery_type_meta: dict[str, Any] | None = None
    for candidate_key in ("deliveryType", "deliveryMethodType"):
        candidate = data.get(candidate_key)
        if isinstance(candidate, dict) and candidate.get("name") == delivery_field_type:
            selected_delivery_type_meta = candidate
            break
    if selected_delivery_type_meta is None:
        for candidate_key in ("deliveryType", "deliveryMethodType"):
            candidate = data.get(candidate_key)
            if isinstance(candidate, dict) and isinstance(candidate.get("name"), str):
                selected_delivery_type_meta = candidate
                break

    delivery_type_kind: str | None = None
    delivery_type_fields: tuple[str, ...] = ()
    delivery_type_possible_types: tuple[str, ...] = ()
    if selected_delivery_type_meta is not None:
        raw_kind = selected_delivery_type_meta.get("kind")
        if isinstance(raw_kind, str):
            delivery_type_kind = raw_kind
        raw_fields = selected_delivery_type_meta.get("fields")
        if isinstance(raw_fields, list):
            delivery_type_fields = tuple(
                sorted(
                    item["name"]
                    for item in raw_fields
                    if isinstance(item, dict) and isinstance(item.get("name"), str)
                )
            )
        raw_possible = selected_delivery_type_meta.get("possibleTypes")
        if isinstance(raw_possible, list):
            delivery_type_possible_types = tuple(
                sorted(
                    item["name"]
                    for item in raw_possible
                    if isinstance(item, dict) and isinstance(item.get("name"), str)
                )
            )

    order_recovery_fields_present = {
        name: name in order_field_names for name in REQUIRED_ORDER_RECOVERY_FIELDS
    }
    missing_order_fields = [
        name for name in REQUIRED_ORDER_RECOVERY_FIELDS if not order_recovery_fields_present[name]
    ]
    if missing_order_fields:
        raise ProbeError(
            ErrorCode.SCHEMA_CONTRACT_MISMATCH,
            "Required recovery fields (including Order.checkoutId) are missing from Order type.",
            {"missing_order_fields": missing_order_fields},
        )

    complete_fields_present = {
        name: name in complete_field_names
        for name in REQUIRED_CHECKOUT_COMPLETE_PAYLOAD_FIELDS
    }
    missing_complete_fields = [
        name
        for name in REQUIRED_CHECKOUT_COMPLETE_PAYLOAD_FIELDS
        if not complete_fields_present[name]
    ]
    if missing_complete_fields:
        raise ProbeError(
            ErrorCode.SCHEMA_CONTRACT_MISMATCH,
            "Required fields are missing from CheckoutComplete payload type.",
            {"missing_checkout_complete_fields": missing_complete_fields},
        )

    return SchemaIntrospectionResult(
        mutations_present=mutations_present,
        legacy_checkout_payment_create_present=legacy_payment_present,
        transaction_api_mutations_present=transaction_api_present,
        checkout_fields_present=checkout_fields_present,
        checkout_transactions_in_schema="transactions" in checkout_fields_by_name,
        checkout_delivery_field_name=delivery_field_name,
        checkout_delivery_field_type=delivery_field_type,
        delivery_type_kind=delivery_type_kind,
        delivery_type_fields=delivery_type_fields,
        delivery_type_possible_types=delivery_type_possible_types,
        order_checkout_id_present=order_recovery_fields_present["checkoutId"],
        order_recovery_fields_present=order_recovery_fields_present,
        checkout_complete_payload_fields_present=complete_fields_present,
    )


def parse_checkout(raw_checkout: Any, *, expected_channel: str) -> NormalizedCheckout:
    if not isinstance(raw_checkout, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Checkout object is missing or has invalid type.",
        )
    checkout_id = raw_checkout.get("id")
    if not isinstance(checkout_id, str) or not checkout_id.strip():
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Checkout 'id' must be a non-empty string.",
        )

    raw_channel = raw_checkout.get("channel")
    if not isinstance(raw_channel, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Checkout 'channel' must be an object.",
        )
    channel_slug = raw_channel.get("slug")
    if not isinstance(channel_slug, str) or not channel_slug.strip():
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Checkout 'channel.slug' must be a non-empty string.",
        )
    if channel_slug != expected_channel:
        raise ProbeError(
            ErrorCode.CHECKOUT_CHANNEL_MISMATCH,
            "Checkout channel slug does not match requested channel.",
            {"expected_channel": expected_channel, "actual_channel": channel_slug},
        )
    raw_channel_currency = raw_channel.get("currencyCode")
    channel_currency: str | None = (
        _validate_currency(
            raw_channel_currency,
            context={"field": "channel.currencyCode"},
        )
        if raw_channel_currency is not None
        else None
    )

    raw_user = raw_checkout.get("user")
    user_id: str | None = None
    if raw_user is not None:
        if not isinstance(raw_user, dict):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Checkout 'user' must be an object or null.",
            )
        raw_user_id = raw_user.get("id")
        if raw_user_id is not None:
            if not isinstance(raw_user_id, str) or not raw_user_id.strip():
                raise ProbeError(
                    ErrorCode.INVALID_RESPONSE_SHAPE,
                    "Checkout 'user.id' must be a non-empty string.",
                )
            user_id = raw_user_id

    currencies: set[str] = {channel_currency} if channel_currency is not None else set()

    raw_lines = raw_checkout.get("lines")
    if not isinstance(raw_lines, list):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Checkout 'lines' must be a list.",
        )
    lines: list[NormalizedCheckoutLine] = []
    for idx, raw_line in enumerate(raw_lines):
        if not isinstance(raw_line, dict):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Checkout line must be an object.",
                {"line_index": idx},
            )
        line_id = raw_line.get("id")
        if not isinstance(line_id, str) or not line_id.strip():
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Checkout line 'id' must be a non-empty string.",
                {"line_index": idx},
            )
        quantity = raw_line.get("quantity")
        if isinstance(quantity, bool) or not isinstance(quantity, int) or quantity < 0:
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Checkout line 'quantity' must be a non-negative integer.",
                {"line_index": idx},
            )
        raw_variant = raw_line.get("variant")
        if not isinstance(raw_variant, dict):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Checkout line 'variant' must be an object.",
                {"line_index": idx},
            )
        variant_id = raw_variant.get("id")
        if not isinstance(variant_id, str) or not variant_id.strip():
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Checkout line 'variant.id' must be a non-empty string.",
                {"line_index": idx},
            )
        variant_name = raw_variant.get("name")
        if not isinstance(variant_name, str):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Checkout line 'variant.name' must be a string.",
                {"line_index": idx},
            )
        raw_qty_avail = raw_variant.get("quantityAvailable")
        if raw_qty_avail is not None and (
            isinstance(raw_qty_avail, bool)
            or not isinstance(raw_qty_avail, int)
            or raw_qty_avail < 0
        ):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Checkout line 'variant.quantityAvailable' must be a non-negative int or null.",
                {"line_index": idx},
            )

        unit_price = parse_taxed_money_gross(
            raw_line.get("unitPrice"),
            field_name=f"lines[{idx}].unitPrice",
        )
        total_price = parse_taxed_money_gross(
            raw_line.get("totalPrice"),
            field_name=f"lines[{idx}].totalPrice",
        )
        currencies.add(unit_price.currency)
        currencies.add(total_price.currency)
        lines.append(
            NormalizedCheckoutLine(
                line_id=line_id,
                variant_id=variant_id,
                variant_name=variant_name,
                quantity=quantity,
                quantity_available=raw_qty_avail,
                unit_price=unit_price,
                total_price=total_price,
            )
        )

    subtotal_price = parse_taxed_money_gross(
        raw_checkout.get("subtotalPrice"),
        field_name="subtotalPrice",
    )
    shipping_price = parse_taxed_money_gross(
        raw_checkout.get("shippingPrice"),
        field_name="shippingPrice",
    )
    total_price = parse_taxed_money_gross(
        raw_checkout.get("totalPrice"),
        field_name="totalPrice",
    )
    effective_currency = channel_currency or total_price.currency

    raw_discount = raw_checkout.get("discount")
    if raw_discount is None:
        discount = NormalizedMoney(amount=Decimal("0"), currency=effective_currency)
    else:
        discount = parse_money(raw_discount, field_name="discount")

    raw_total_balance = raw_checkout.get("totalBalance")
    if raw_total_balance is None:
        total_balance = NormalizedMoney(amount=Decimal("0"), currency=effective_currency)
    else:
        # In Saleor 3.20+, unpaid checkout totalBalance is negative (-totalPrice).
        total_balance = parse_money(
            raw_total_balance,
            field_name="totalBalance",
            allow_negative=True,
        )

    currencies.update(
        {
            subtotal_price.currency,
            shipping_price.currency,
            total_price.currency,
            discount.currency,
            total_balance.currency,
        }
    )

    raw_shipping_methods = raw_checkout.get("shippingMethods")
    if raw_shipping_methods is None:
        raw_shipping_methods = []
    if not isinstance(raw_shipping_methods, list):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Checkout 'shippingMethods' must be a list.",
        )
    shipping_methods: list[NormalizedShippingMethod] = []
    for idx, raw_method in enumerate(raw_shipping_methods):
        if not isinstance(raw_method, dict):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Checkout shippingMethod entry must be an object.",
                {"shipping_method_index": idx},
            )
        method_id = raw_method.get("id")
        method_name = raw_method.get("name")
        if not isinstance(method_id, str) or not method_id.strip():
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "ShippingMethod 'id' must be a non-empty string.",
                {"shipping_method_index": idx},
            )
        if not isinstance(method_name, str):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "ShippingMethod 'name' must be a string.",
                {"shipping_method_index": idx},
            )
        method_price = parse_money(
            raw_method.get("price"),
            field_name=f"shippingMethods[{idx}].price",
        )
        currencies.add(method_price.currency)
        shipping_methods.append(
            NormalizedShippingMethod(
                method_id=method_id,
                name=method_name,
                price=method_price,
            )
        )

    if len(currencies) > 1:
        raise ProbeError(
            ErrorCode.MIXED_CHECKOUT_CURRENCY,
            "Checkout mixed multiple currencies within a single channel.",
            {"channel_slug": channel_slug, "currencies": sorted(currencies)},
        )

    raw_collection_points = raw_checkout.get("availableCollectionPoints")
    if raw_collection_points is None:
        raw_collection_points = []
    if not isinstance(raw_collection_points, list):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Checkout 'availableCollectionPoints' must be a list.",
        )
    collection_points: list[NormalizedCollectionPoint] = []
    for idx, raw_point in enumerate(raw_collection_points):
        if not isinstance(raw_point, dict):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Checkout collection point entry must be an object.",
                {"collection_point_index": idx},
            )
        point_id = raw_point.get("id")
        point_name = raw_point.get("name")
        if not isinstance(point_id, str) or not point_id.strip():
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Collection point 'id' must be a non-empty string.",
                {"collection_point_index": idx},
            )
        if not isinstance(point_name, str):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Collection point 'name' must be a string.",
                {"collection_point_index": idx},
            )
        is_private = raw_point.get("isPrivate")
        if is_private is not None and not isinstance(is_private, bool):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Collection point 'isPrivate' must be a boolean or null.",
                {"collection_point_index": idx},
            )
        cc_option = raw_point.get("clickAndCollectOption")
        if cc_option is not None and not isinstance(cc_option, str):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Collection point 'clickAndCollectOption' must be a string or null.",
                {"collection_point_index": idx},
            )
        raw_address = raw_point.get("address")
        if raw_address is not None and not isinstance(raw_address, dict):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Collection point 'address' must be an object or null.",
                {"collection_point_index": idx},
            )
        has_address = isinstance(raw_address, dict) and any(
            isinstance(raw_address.get(k), str) and bool(raw_address[k].strip())
            for k in ("city", "streetAddress1")
        )
        collection_points.append(
            NormalizedCollectionPoint(
                point_id=point_id,
                name=point_name,
                is_private=is_private,
                click_and_collect_option=cc_option,
                has_address=has_address,
            )
        )

    raw_delivery = raw_checkout.get("delivery")
    delivery_type_name: str | None = None
    if raw_delivery is not None:
        if not isinstance(raw_delivery, dict):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Checkout 'delivery' must be an object or null.",
            )
        raw_typename = raw_delivery.get("__typename")
        if isinstance(raw_typename, str) and raw_typename:
            delivery_type_name = raw_typename

    is_shipping_required = raw_checkout.get("isShippingRequired")
    if not isinstance(is_shipping_required, bool):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Checkout 'isShippingRequired' must be a boolean.",
        )

    authorize_status = raw_checkout.get("authorizeStatus")
    if authorize_status is not None and not isinstance(authorize_status, str):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Checkout 'authorizeStatus' must be a string or null.",
        )
    charge_status = raw_checkout.get("chargeStatus")
    if charge_status is not None and not isinstance(charge_status, str):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Checkout 'chargeStatus' must be a string or null.",
        )

    raw_problems = raw_checkout.get("problems")
    if raw_problems is None:
        raw_problems = []
    if not isinstance(raw_problems, list):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Checkout 'problems' must be a list.",
        )
    problem_types: list[str] = []
    for raw_problem in raw_problems:
        if isinstance(raw_problem, dict) and isinstance(raw_problem.get("__typename"), str):
            problem_types.append(raw_problem["__typename"])

    created = raw_checkout.get("created")
    updated_at = raw_checkout.get("updatedAt")
    discount_name = raw_checkout.get("discountName")

    return NormalizedCheckout(
        checkout_id=checkout_id,
        created=created if isinstance(created, str) else None,
        updated_at=updated_at if isinstance(updated_at, str) else None,
        user_id=user_id,
        channel_slug=channel_slug,
        channel_currency=effective_currency,
        lines=tuple(lines),
        subtotal_price=subtotal_price,
        shipping_price=shipping_price,
        total_price=total_price,
        discount=discount,
        discount_name=discount_name if isinstance(discount_name, str) else None,
        total_balance=total_balance,
        shipping_methods=tuple(shipping_methods),
        available_collection_points=tuple(collection_points),
        delivery_type_name=delivery_type_name,
        is_shipping_required=is_shipping_required,
        authorize_status=authorize_status,
        charge_status=charge_status,
        problem_types=tuple(sorted(set(problem_types))),
    )


def _execute_graphql(
    config: ProbeConfig,
    transport: GraphQLTransport,
    *,
    operation_name: str,
    query: str,
    variables: Mapping[str, Any],
    auth_token: str | None,
) -> dict[str, Any]:
    request = build_graphql_request(
        config.graphql_url,
        operation_name,
        query,
        variables,
        auth_token=auth_token,
        allow_writes=config.allow_writes,
    )
    response = transport.send(request, config.timeout_seconds)
    if response.status_code != 200:
        raise ProbeError(
            ErrorCode.HTTP_ERROR,
            f"Unexpected HTTP status {response.status_code} for '{operation_name}'.",
            {"operation": operation_name, "status_code": response.status_code},
        )
    payload = decode_json_preserve_decimal(response.body_bytes)
    return _validate_graphql_envelope(payload, operation=operation_name)


def _authenticate_buyer(
    config: ProbeConfig,
    transport: GraphQLTransport,
) -> tuple[str, str]:
    data = _execute_graphql(
        config,
        transport,
        operation_name="BuyerTokenCreate",
        query=TOKEN_CREATE_MUTATION,
        variables={
            "email": config.buyer_email,
            "password": config.buyer_password,
        },
        auth_token=None,
    )
    result = data.get("tokenCreate")
    if not isinstance(result, dict):
        raise ProbeError(
            ErrorCode.AUTH_FAILED,
            "GraphQL 'tokenCreate' returned missing or invalid payload.",
        )
    err_codes, err_fields, _ = _extract_mutation_errors(
        result.get("errors"),
        operation="tokenCreate",
    )
    if err_codes or err_fields or (isinstance(result.get("errors"), list) and result["errors"]):
        raise ProbeError(
            ErrorCode.AUTH_FAILED,
            "Buyer authentication via tokenCreate failed.",
            {"error_codes": err_codes, "error_fields": err_fields},
        )
    token = result.get("token")
    user = result.get("user")
    user_id = user.get("id") if isinstance(user, dict) else None
    if not isinstance(token, str) or not token.strip():
        raise ProbeError(
            ErrorCode.AUTH_FAILED,
            "Buyer authentication succeeded without returning an access token.",
        )
    if not isinstance(user_id, str) or not user_id.strip():
        raise ProbeError(
            ErrorCode.AUTH_FAILED,
            "Buyer authentication succeeded without returning 'user.id'.",
        )
    return token, user_id


def _deactivate_buyer_tokens(
    config: ProbeConfig,
    transport: GraphQLTransport,
    auth_token: str,
) -> None:
    data = _execute_graphql(
        config,
        transport,
        operation_name="BuyerTokensDeactivateAll",
        query=TOKENS_DEACTIVATE_ALL_MUTATION,
        variables={},
        auth_token=auth_token,
    )
    result = data.get("tokensDeactivateAll")
    if not isinstance(result, dict):
        raise ProbeError(
            ErrorCode.LOGOUT_FAILED,
            "GraphQL 'tokensDeactivateAll' returned invalid payload.",
        )
    err_codes, err_fields, _ = _extract_mutation_errors(
        result.get("errors"),
        operation="tokensDeactivateAll",
    )
    if err_codes or err_fields or (isinstance(result.get("errors"), list) and result["errors"]):
        raise ProbeError(
            ErrorCode.LOGOUT_FAILED,
            "Buyer logout via tokensDeactivateAll returned errors.",
            {"error_codes": err_codes, "error_fields": err_fields},
        )


def _probe_read_only_context(
    config: ProbeConfig,
    transport: GraphQLTransport,
    *,
    auth_token: str,
    expected_buyer_id: str,
) -> ReadOnlyContextResult:
    data = _execute_graphql(
        config,
        transport,
        operation_name="BuyerReadOnlyContext",
        query=BUYER_READ_ONLY_CONTEXT_QUERY,
        variables={},
        auth_token=auth_token,
    )
    raw_me = data.get("me")
    if not isinstance(raw_me, dict):
        raise ProbeError(
            ErrorCode.AUTH_FAILED,
            "Authenticated query 'me' returned null or invalid object.",
        )
    me_id = raw_me.get("id")
    if not isinstance(me_id, str) or me_id != expected_buyer_id:
        raise ProbeError(
            ErrorCode.AUTH_FAILED,
            "Authenticated 'me.id' does not match tokenCreate user ID.",
        )

    raw_checkouts = raw_me.get("checkouts")
    if raw_checkouts is None:
        checkouts_total = 0
    elif isinstance(raw_checkouts, dict):
        raw_tc = raw_checkouts.get("totalCount")
        if raw_tc is None:
            edges = raw_checkouts.get("edges")
            checkouts_total = len(edges) if isinstance(edges, list) else 0
        elif isinstance(raw_tc, bool) or not isinstance(raw_tc, int) or raw_tc < 0:
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "'me.checkouts.totalCount' must be a non-negative integer.",
            )
        else:
            checkouts_total = raw_tc
    else:
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "'me.checkouts' must be a connection object or null.",
        )

    raw_orders = raw_me.get("orders")
    sampled_orders_count = 0
    sampled_orders_with_checkout_id = 0
    if raw_orders is None:
        orders_total = 0
    elif isinstance(raw_orders, dict):
        raw_otc = raw_orders.get("totalCount")
        edges = raw_orders.get("edges")
        if edges is not None and not isinstance(edges, list):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "'me.orders.edges' must be a list.",
            )
        edge_list = edges if isinstance(edges, list) else []
        if raw_otc is None:
            orders_total = len(edge_list)
        elif isinstance(raw_otc, bool) or not isinstance(raw_otc, int) or raw_otc < 0:
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "'me.orders.totalCount' must be a non-negative integer.",
            )
        else:
            orders_total = raw_otc

        for edge in edge_list:
            if not isinstance(edge, dict) or not isinstance(edge.get("node"), dict):
                raise ProbeError(
                    ErrorCode.INVALID_RESPONSE_SHAPE,
                    "Each entry in 'me.orders.edges' must have a 'node' object.",
                )
            node = edge["node"]
            sampled_orders_count += 1
            if isinstance(node.get("checkoutId"), str) and node["checkoutId"].strip():
                sampled_orders_with_checkout_id += 1
    else:
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "'me.orders' must be a connection object or null.",
        )

    raw_shop = data.get("shop")
    if not isinstance(raw_shop, dict) or not isinstance(raw_shop.get("name"), str) or not raw_shop["name"].strip():
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "GraphQL 'shop' must include a non-empty 'name'.",
        )
    raw_gateways = raw_shop.get("availablePaymentGateways")
    if raw_gateways is None:
        raw_gateways = []
    if not isinstance(raw_gateways, list):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "GraphQL 'shop.availablePaymentGateways' must be a list.",
        )
    gateways: list[tuple[str, str]] = []
    for idx, gw in enumerate(raw_gateways):
        if not isinstance(gw, dict):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Payment gateway item must be an object.",
                {"gateway_index": idx},
            )
        gw_id = gw.get("id")
        gw_name = gw.get("name")
        if not isinstance(gw_id, str) or not gw_id.strip():
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Payment gateway 'id' must be a non-empty string.",
                {"gateway_index": idx},
            )
        if not isinstance(gw_name, str):
            raise ProbeError(
                ErrorCode.INVALID_RESPONSE_SHAPE,
                "Payment gateway 'name' must be a string.",
                {"gateway_index": idx},
            )
        gateways.append((gw_id, gw_name))

    return ReadOnlyContextResult(
        buyer_id=me_id,
        shop_name_present=True,
        existing_checkouts_total_count=checkouts_total,
        existing_orders_total_count=orders_total,
        sampled_orders_count=sampled_orders_count,
        sampled_orders_with_checkout_id_count=sampled_orders_with_checkout_id,
        available_payment_gateways=tuple(gateways),
    )


def _probe_schema_contract(
    config: ProbeConfig,
    transport: GraphQLTransport,
    *,
    auth_token: str,
) -> SchemaIntrospectionResult:
    data = _execute_graphql(
        config,
        transport,
        operation_name="CheckoutContractIntrospection",
        query=CHECKOUT_CONTRACT_INTROSPECTION_QUERY,
        variables={},
        auth_token=auth_token,
    )
    return parse_schema_introspection(data)


def _verify_single_line_totals(
    checkout: NormalizedCheckout,
    *,
    expected_variant_id: str,
    expected_quantity: int,
    expected_line_id: str | None = None,
) -> NormalizedCheckoutLine:
    if len(checkout.lines) != 1:
        raise ProbeError(
            ErrorCode.LINE_CONTRACT_MISMATCH,
            "Expected exactly one checkout line in isolated test draft.",
            {"expected_lines": 1, "actual_lines": len(checkout.lines)},
        )
    line = checkout.lines[0]
    if line.line_id == line.variant_id or line.line_id == checkout.checkout_id:
        raise ProbeError(
            ErrorCode.LINE_CONTRACT_MISMATCH,
            "Checkout line ID must be distinct from variant ID and checkout ID.",
        )
    if line.variant_id != expected_variant_id:
        raise ProbeError(
            ErrorCode.LINE_CONTRACT_MISMATCH,
            "Checkout line variant ID does not match requested variant.",
            {"expected_variant_id": expected_variant_id},
        )
    if expected_line_id is not None and line.line_id != expected_line_id:
        raise ProbeError(
            ErrorCode.LINE_CONTRACT_MISMATCH,
            "Checkout line ID changed unexpectedly on quantity update.",
        )
    if line.quantity != expected_quantity:
        raise ProbeError(
            ErrorCode.LINE_CONTRACT_MISMATCH,
            "Checkout line quantity does not match expected absolute quantity.",
            {"expected_quantity": expected_quantity, "actual_quantity": line.quantity},
        )

    expected_line_total = line.unit_price.amount * Decimal(expected_quantity)
    if line.total_price.amount != expected_line_total:
        raise ProbeError(
            ErrorCode.TOTALS_MISMATCH,
            "Checkout line totalPrice does not equal unitPrice * quantity (Decimal).",
            {
                "quantity": expected_quantity,
                "unit_price": str(line.unit_price.amount),
                "expected_line_total": str(expected_line_total),
                "actual_line_total": str(line.total_price.amount),
            },
        )

    if checkout.discount.amount == Decimal("0"):
        if checkout.subtotal_price.amount != line.total_price.amount:
            raise ProbeError(
                ErrorCode.TOTALS_MISMATCH,
                "Checkout subtotalPrice does not match single line totalPrice.",
                {
                    "expected_subtotal": str(line.total_price.amount),
                    "actual_subtotal": str(checkout.subtotal_price.amount),
                },
            )
        expected_checkout_total = checkout.subtotal_price.amount + checkout.shipping_price.amount
        if checkout.total_price.amount != expected_checkout_total:
            raise ProbeError(
                ErrorCode.TOTALS_MISMATCH,
                "Checkout totalPrice does not equal subtotalPrice + shippingPrice.",
                {
                    "expected_total": str(expected_checkout_total),
                    "actual_total": str(checkout.total_price.amount),
                },
            )
    else:
        if checkout.subtotal_price.amount > line.total_price.amount:
            raise ProbeError(
                ErrorCode.TOTALS_MISMATCH,
                "Checkout subtotalPrice exceeds line totalPrice despite discount.",
            )
        if checkout.total_price.amount > checkout.subtotal_price.amount + checkout.shipping_price.amount:
            raise ProbeError(
                ErrorCode.TOTALS_MISMATCH,
                "Checkout totalPrice exceeds subtotalPrice + shippingPrice despite discount.",
            )

    return line


def _check_anonymous_isolation(
    config: ProbeConfig,
    transport: GraphQLTransport,
    *,
    checkout_id: str,
) -> tuple[str, bool]:
    """Read checkout(id) without Authorization/Cookie headers and record actual Saleor behavior."""
    request = build_graphql_request(
        config.graphql_url,
        "CheckoutAnonymousIsolationCheck",
        CHECKOUT_ANONYMOUS_ISOLATION_QUERY,
        {"id": checkout_id},
        auth_token=None,
        allow_writes=config.allow_writes,
    )
    assert_request_headers_safe(request, anonymous=True)

    response = transport.send(request, config.timeout_seconds)
    if response.status_code in (401, 403):
        return "denied", False
    if response.status_code != 200:
        raise ProbeError(
            ErrorCode.HTTP_ERROR,
            f"Unexpected HTTP status {response.status_code} during anonymous isolation check.",
            {"operation": "CheckoutAnonymousIsolationCheck", "status_code": response.status_code},
        )

    payload = decode_json_preserve_decimal(response.body_bytes)
    raw_errors = payload.get("errors")
    if isinstance(raw_errors, list) and len(raw_errors) > 0:
        meta = _extract_graphql_error_metadata(raw_errors)
        if meta["permission_denied"]:
            return "denied", False
        _validate_graphql_envelope(payload, operation="CheckoutAnonymousIsolationCheck")

    data = _validate_graphql_envelope(payload, operation="CheckoutAnonymousIsolationCheck")
    raw_checkout = data.get("checkout")
    if raw_checkout is None:
        return "not_found", False
    if not isinstance(raw_checkout, dict):
        raise ProbeError(
            ErrorCode.INVALID_RESPONSE_SHAPE,
            "Anonymous checkout(id) query returned non-object 'checkout'.",
        )
    raw_lines = raw_checkout.get("lines")
    lines_visible = isinstance(raw_lines, list) and len(raw_lines) > 0
    return "readable_by_id", lines_visible


def _attempt_checkout_delete(
    config: ProbeConfig,
    transport: GraphQLTransport,
    *,
    auth_token: str,
    checkout_id: str,
) -> tuple[bool, str]:
    """Attempt checkoutDelete(id); gracefully catch PermissionDenied without failing."""
    request = build_graphql_request(
        config.graphql_url,
        "CheckoutProbeDelete",
        CHECKOUT_DELETE_MUTATION,
        {"id": checkout_id},
        auth_token=auth_token,
        allow_writes=config.allow_writes,
    )
    response = transport.send(request, config.timeout_seconds)
    if response.status_code in (401, 403):
        return True, "lines_cleared_delete_permission_denied"
    if response.status_code != 200:
        raise ProbeError(
            ErrorCode.CLEANUP_FAILED,
            f"Unexpected HTTP status {response.status_code} during checkoutDelete.",
            {"status_code": response.status_code},
        )

    payload = decode_json_preserve_decimal(response.body_bytes)
    raw_errors = payload.get("errors")
    if isinstance(raw_errors, list) and len(raw_errors) > 0:
        meta = _extract_graphql_error_metadata(raw_errors)
        if meta["permission_denied"]:
            return True, "lines_cleared_delete_permission_denied"
        _validate_graphql_envelope(payload, operation="CheckoutProbeDelete")

    data = _validate_graphql_envelope(payload, operation="CheckoutProbeDelete")
    delete_payload = data.get("checkoutDelete")
    if not isinstance(delete_payload, dict):
        raise ProbeError(
            ErrorCode.CLEANUP_FAILED,
            "GraphQL 'checkoutDelete' returned missing or invalid payload.",
        )
    err_codes, err_fields, perm_denied = _extract_mutation_errors(
        delete_payload.get("errors"),
        operation="checkoutDelete",
    )
    if perm_denied:
        return True, "lines_cleared_delete_permission_denied"
    if err_codes or err_fields or (
        isinstance(delete_payload.get("errors"), list) and delete_payload["errors"]
    ):
        raise ProbeError(
            ErrorCode.CLEANUP_FAILED,
            "GraphQL 'checkoutDelete' returned unexpected errors.",
            {"error_codes": err_codes, "error_fields": err_fields},
        )
    return False, "deleted"


def _remove_checkout_line(
    config: ProbeConfig,
    transport: GraphQLTransport,
    *,
    auth_token: str,
    checkout_id: str,
    line_id: str,
) -> str:
    """Remove line via checkoutLinesUpdate(quantity=0) with fallback to checkoutLinesDelete."""
    update_data = _execute_graphql(
        config,
        transport,
        operation_name="CheckoutProbeLinesUpdate",
        query=CHECKOUT_LINES_UPDATE_MUTATION,
        variables={
            "id": checkout_id,
            "lines": [{"lineId": line_id, "quantity": 0}],
        },
        auth_token=auth_token,
    )
    update_payload = update_data.get("checkoutLinesUpdate")
    if isinstance(update_payload, dict):
        err_codes, err_fields, _ = _extract_mutation_errors(
            update_payload.get("errors"),
            operation="checkoutLinesUpdate",
        )
        has_mutation_errors = bool(
            err_codes
            or err_fields
            or (isinstance(update_payload.get("errors"), list) and update_payload["errors"])
        )
        if not has_mutation_errors and update_payload.get("checkout") is not None:
            updated_checkout = parse_checkout(
                update_payload["checkout"],
                expected_channel=config.channel_slug,
            )
            if len(updated_checkout.lines) == 0:
                return "checkoutLinesUpdate_quantity_0"

    delete_data = _execute_graphql(
        config,
        transport,
        operation_name="CheckoutProbeLinesDelete",
        query=CHECKOUT_LINES_DELETE_MUTATION,
        variables={
            "id": checkout_id,
            "linesIds": [line_id],
        },
        auth_token=auth_token,
    )
    delete_payload = delete_data.get("checkoutLinesDelete")
    if not isinstance(delete_payload, dict):
        raise ProbeError(
            ErrorCode.LINE_REMOVAL_FAILED,
            "GraphQL 'checkoutLinesDelete' returned invalid payload.",
        )
    err_codes, err_fields, _ = _extract_mutation_errors(
        delete_payload.get("errors"),
        operation="checkoutLinesDelete",
    )
    if err_codes or err_fields or (
        isinstance(delete_payload.get("errors"), list) and delete_payload["errors"]
    ):
        raise ProbeError(
            ErrorCode.LINE_REMOVAL_FAILED,
            "Failed to remove checkout line via checkoutLinesUpdate(quantity=0) and checkoutLinesDelete.",
            {"error_codes": err_codes, "error_fields": err_fields},
        )
    if delete_payload.get("checkout") is None:
        raise ProbeError(
            ErrorCode.LINE_REMOVAL_FAILED,
            "GraphQL 'checkoutLinesDelete' returned null checkout.",
        )
    deleted_checkout = parse_checkout(
        delete_payload["checkout"],
        expected_channel=config.channel_slug,
    )
    if len(deleted_checkout.lines) != 0:
        raise ProbeError(
            ErrorCode.LINE_REMOVAL_FAILED,
            "Checkout line remained present after checkoutLinesDelete.",
            {"remaining_lines": len(deleted_checkout.lines)},
        )
    return "checkoutLinesDelete"


def _read_authenticated_checkout(
    config: ProbeConfig,
    transport: GraphQLTransport,
    *,
    auth_token: str,
    checkout_id: str,
) -> NormalizedCheckout:
    data = _execute_graphql(
        config,
        transport,
        operation_name="CheckoutProbeRead",
        query=CHECKOUT_READ_QUERY,
        variables={"id": checkout_id},
        auth_token=auth_token,
    )
    raw_checkout = data.get("checkout")
    if raw_checkout is None:
        raise ProbeError(
            ErrorCode.CHECKOUT_NOT_FOUND,
            "Authenticated reread of test checkout returned null.",
        )
    return parse_checkout(raw_checkout, expected_channel=config.channel_slug)


def _best_effort_cleanup(
    config: ProbeConfig,
    transport: GraphQLTransport,
    *,
    auth_token: str,
    checkout_id: str,
    line_id: str | None,
    can_call_checkout_delete: bool,
) -> None:
    if config.keep_draft:
        return
    if line_id is not None:
        try:
            _execute_graphql(
                config,
                transport,
                operation_name="CheckoutProbeLinesDelete",
                query=CHECKOUT_LINES_DELETE_MUTATION,
                variables={"id": checkout_id, "linesIds": [line_id]},
                auth_token=auth_token,
            )
        except ProbeError:
            pass
    if can_call_checkout_delete:
        try:
            _attempt_checkout_delete(
                config,
                transport,
                auth_token=auth_token,
                checkout_id=checkout_id,
            )
        except ProbeError:
            pass


def _probe_write_draft(
    config: ProbeConfig,
    transport: GraphQLTransport,
    *,
    auth_token: str,
    read_only_context: ReadOnlyContextResult,
    schema_contract: SchemaIntrospectionResult,
) -> WriteProbeResult:
    created_checkout_id: str | None = None
    created_line_id: str | None = None
    cleanup_completed = False
    can_call_checkout_delete = bool(schema_contract.mutations_present.get("checkoutDelete", False))

    try:
        # Step 1: checkoutCreate (quantity = 1).
        create_data = _execute_graphql(
            config,
            transport,
            operation_name="CheckoutProbeCreate",
            query=CHECKOUT_CREATE_MUTATION,
            variables={
                "input": {
                    "channel": config.channel_slug,
                    "lines": [
                        {
                            "variantId": config.test_variant_id,
                            "quantity": 1,
                        }
                    ],
                }
            },
            auth_token=auth_token,
        )
        create_payload = create_data.get("checkoutCreate")
        if not isinstance(create_payload, dict):
            raise ProbeError(
                ErrorCode.CHECKOUT_MUTATION_ERROR,
                "GraphQL 'checkoutCreate' returned invalid payload.",
            )
        err_codes, err_fields, _ = _extract_mutation_errors(
            create_payload.get("errors"),
            operation="checkoutCreate",
        )
        if err_codes or err_fields or (
            isinstance(create_payload.get("errors"), list) and create_payload["errors"]
        ):
            raise ProbeError(
                ErrorCode.CHECKOUT_MUTATION_ERROR,
                "GraphQL 'checkoutCreate' returned errors.",
                {"error_codes": err_codes, "error_fields": err_fields},
            )
        if create_payload.get("checkout") is None:
            raise ProbeError(
                ErrorCode.CHECKOUT_MUTATION_ERROR,
                "GraphQL 'checkoutCreate' returned null checkout.",
            )

        created_checkout = parse_checkout(
            create_payload["checkout"],
            expected_channel=config.channel_slug,
        )
        created_checkout_id = created_checkout.checkout_id
        created_line = _verify_single_line_totals(
            created_checkout,
            expected_variant_id=config.test_variant_id,
            expected_quantity=1,
        )
        created_line_id = created_line.line_id

        # Step 2: Authenticated reread of checkout(id) and verify qty=1 + owner binding.
        reread_qty_1 = _read_authenticated_checkout(
            config,
            transport,
            auth_token=auth_token,
            checkout_id=created_checkout_id,
        )
        if reread_qty_1.user_id != read_only_context.buyer_id:
            raise ProbeError(
                ErrorCode.CHECKOUT_OWNER_MISMATCH,
                "Checkout owner user.id does not match authenticated buyer ID.",
                {"user_present": reread_qty_1.user_id is not None},
            )
        line_qty_1 = _verify_single_line_totals(
            reread_qty_1,
            expected_variant_id=config.test_variant_id,
            expected_quantity=1,
            expected_line_id=created_line_id,
        )

        # Step 3: Absolute quantity update (1 -> 2) via checkoutLinesUpdate(lineId, quantity=2).
        update_data = _execute_graphql(
            config,
            transport,
            operation_name="CheckoutProbeLinesUpdate",
            query=CHECKOUT_LINES_UPDATE_MUTATION,
            variables={
                "id": created_checkout_id,
                "lines": [
                    {
                        "lineId": created_line_id,
                        "quantity": 2,
                    }
                ],
            },
            auth_token=auth_token,
        )
        update_payload = update_data.get("checkoutLinesUpdate")
        if not isinstance(update_payload, dict):
            raise ProbeError(
                ErrorCode.CHECKOUT_MUTATION_ERROR,
                "GraphQL 'checkoutLinesUpdate' returned invalid payload.",
            )
        err_codes, err_fields, _ = _extract_mutation_errors(
            update_payload.get("errors"),
            operation="checkoutLinesUpdate",
        )
        if err_codes or err_fields or (
            isinstance(update_payload.get("errors"), list) and update_payload["errors"]
        ):
            raise ProbeError(
                ErrorCode.CHECKOUT_MUTATION_ERROR,
                "GraphQL 'checkoutLinesUpdate' returned errors.",
                {"error_codes": err_codes, "error_fields": err_fields},
            )
        if update_payload.get("checkout") is None:
            raise ProbeError(
                ErrorCode.CHECKOUT_MUTATION_ERROR,
                "GraphQL 'checkoutLinesUpdate' returned null checkout.",
            )

        # Independent reread after quantity update to verify persistence and Decimal totals.
        reread_qty_2 = _read_authenticated_checkout(
            config,
            transport,
            auth_token=auth_token,
            checkout_id=created_checkout_id,
        )
        if reread_qty_2.user_id != read_only_context.buyer_id:
            raise ProbeError(
                ErrorCode.CHECKOUT_OWNER_MISMATCH,
                "Checkout owner user.id changed or disappeared after line update.",
            )
        line_qty_2 = _verify_single_line_totals(
            reread_qty_2,
            expected_variant_id=config.test_variant_id,
            expected_quantity=2,
            expected_line_id=created_line_id,
        )

        # Step 4: Inspect fulfillment (delivery vs Click and Collect) and payment status.
        shipping_methods_summary = tuple(
            {
                "name": method.name,
                "amount": str(method.price.amount),
                "currency": method.price.currency,
            }
            for method in reread_qty_2.shipping_methods
        )
        collection_point_options = tuple(
            sorted(
                {
                    point.click_and_collect_option
                    for point in reread_qty_2.available_collection_points
                    if point.click_and_collect_option is not None
                }
            )
        )
        collection_points_private_count = sum(
            1 for point in reread_qty_2.available_collection_points if point.is_private is True
        )

        # Step 5: Isolation check (anonymous checkout(id) without auth/cookie headers).
        anonymous_read_by_id, anonymous_lines_visible = _check_anonymous_isolation(
            config,
            transport,
            checkout_id=created_checkout_id,
        )

        # Step 6: Remove line (quantity=0 with fallback to checkoutLinesDelete) and verify empty.
        line_removal_method = _remove_checkout_line(
            config,
            transport,
            auth_token=auth_token,
            checkout_id=created_checkout_id,
            line_id=created_line_id,
        )
        reread_after_remove = _read_authenticated_checkout(
            config,
            transport,
            auth_token=auth_token,
            checkout_id=created_checkout_id,
        )
        if len(reread_after_remove.lines) != 0:
            raise ProbeError(
                ErrorCode.LINE_REMOVAL_FAILED,
                "Checkout reread after line removal still contains lines.",
                {"remaining_lines": len(reread_after_remove.lines)},
            )
        if reread_after_remove.subtotal_price.amount != Decimal("0"):
            raise ProbeError(
                ErrorCode.TOTALS_MISMATCH,
                "Empty checkout subtotalPrice is not 0 after line removal.",
                {"subtotal": str(reread_after_remove.subtotal_price.amount)},
            )

        # Draft cleanup (unless --keep-draft).
        checkout_delete_attempted = False
        checkout_delete_permission_denied = False
        if config.keep_draft:
            draft_cleanup_status = "kept_by_flag"
        elif not can_call_checkout_delete:
            draft_cleanup_status = "lines_cleared_delete_unavailable"
        else:
            checkout_delete_attempted = True
            (
                checkout_delete_permission_denied,
                draft_cleanup_status,
            ) = _attempt_checkout_delete(
                config,
                transport,
                auth_token=auth_token,
                checkout_id=created_checkout_id,
            )
        cleanup_completed = True

        state_file_written = False
        if config.state_file is not None:
            write_private_state_file(
                config.state_file,
                channel_slug=config.channel_slug,
                checkout_id=created_checkout_id,
                draft_cleanup_status=draft_cleanup_status,
            )
            state_file_written = True

        return WriteProbeResult(
            variant_id_tested=config.test_variant_id,
            initial_quantity=line_qty_1.quantity,
            updated_quantity=line_qty_2.quantity,
            currency=reread_qty_2.channel_currency,
            unit_price_amount=line_qty_2.unit_price.amount,
            line_total_qty_1_amount=line_qty_1.total_price.amount,
            line_total_qty_2_amount=line_qty_2.total_price.amount,
            subtotal_qty_1_amount=reread_qty_1.subtotal_price.amount,
            subtotal_qty_2_amount=reread_qty_2.subtotal_price.amount,
            shipping_price_amount=reread_qty_2.shipping_price.amount,
            checkout_total_qty_1_amount=reread_qty_1.total_price.amount,
            checkout_total_qty_2_amount=reread_qty_2.total_price.amount,
            discount_amount=reread_qty_2.discount.amount,
            total_balance_qty_2_amount=reread_qty_2.total_balance.amount,
            line_id_stable_across_update=(line_qty_1.line_id == line_qty_2.line_id),
            line_variant_binding_verified=(
                line_qty_1.variant_id == config.test_variant_id
                and line_qty_2.variant_id == config.test_variant_id
            ),
            decimal_recalculation_verified=(
                line_qty_2.total_price.amount == line_qty_2.unit_price.amount * Decimal(2)
            ),
            is_shipping_required=reread_qty_2.is_shipping_required,
            shipping_delivery_available=len(reread_qty_2.shipping_methods) > 0,
            shipping_methods_count=len(reread_qty_2.shipping_methods),
            shipping_methods_summary=shipping_methods_summary,
            click_and_collect_available=len(reread_qty_2.available_collection_points) > 0,
            collection_points_count=len(reread_qty_2.available_collection_points),
            collection_point_options=collection_point_options,
            collection_points_private_count=collection_points_private_count,
            delivery_selected_type=reread_qty_2.delivery_type_name,
            test_payment_available=read_only_context.test_payment_available,
            available_payment_gateways_count=len(read_only_context.available_payment_gateways),
            authorize_status=reread_qty_2.authorize_status,
            charge_status=reread_qty_2.charge_status,
            problem_types=reread_qty_2.problem_types,
            owner_matches_buyer=True,
            anonymous_request_auth_absent_verified=True,
            anonymous_read_by_id=anonymous_read_by_id,
            anonymous_lines_visible=anonymous_lines_visible,
            line_removal_method=line_removal_method,
            lines_removed_verified=True,
            checkout_delete_attempted=checkout_delete_attempted,
            checkout_delete_permission_denied=checkout_delete_permission_denied,
            draft_cleanup_status=draft_cleanup_status,
            state_file_written=state_file_written,
            checkout_complete_called=False,
        )
    except Exception:
        if created_checkout_id is not None and not cleanup_completed:
            _best_effort_cleanup(
                config,
                transport,
                auth_token=auth_token,
                checkout_id=created_checkout_id,
                line_id=created_line_id,
                can_call_checkout_delete=can_call_checkout_delete,
            )
        raise


def run_probe(
    config: ProbeConfig,
    transport: GraphQLTransport | None = None,
) -> CheckoutProbeReport:
    raw_transport = (
        transport
        if transport is not None
        else UrllibGraphQLTransport(allow_writes=config.allow_writes)
    )
    guarded_transport = PolicyEnforcingTransport(
        raw_transport,
        allow_writes=config.allow_writes,
    )

    auth_token: str | None = None
    logout_succeeded = False
    primary_exc: BaseException | None = None

    try:
        auth_token, buyer_id = _authenticate_buyer(config, guarded_transport)
        read_only_context = _probe_read_only_context(
            config,
            guarded_transport,
            auth_token=auth_token,
            expected_buyer_id=buyer_id,
        )
        schema_contract = _probe_schema_contract(
            config,
            guarded_transport,
            auth_token=auth_token,
        )

        write_probe: WriteProbeResult | None = None
        if config.allow_writes:
            write_probe = _probe_write_draft(
                config,
                guarded_transport,
                auth_token=auth_token,
                read_only_context=read_only_context,
                schema_contract=schema_contract,
            )
    except BaseException as exc:
        primary_exc = exc
        raise
    finally:
        if auth_token is not None:
            try:
                _deactivate_buyer_tokens(config, guarded_transport, auth_token)
                logout_succeeded = True
            except ProbeError as logout_exc:
                if primary_exc is None:
                    raise logout_exc
                if isinstance(primary_exc, ProbeError):
                    primary_exc.details["logout_succeeded"] = False

    return CheckoutProbeReport(
        endpoint=sanitize_endpoint_url(config.graphql_url),
        channel_slug=config.channel_slug,
        mode="write_draft" if config.allow_writes else "read_only",
        buyer_authenticated=True,
        logout_succeeded=logout_succeeded,
        checkout_complete_called=guarded_transport.checkout_complete_called,
        write_mutations_executed=guarded_transport.write_mutations_executed,
        read_only_context=read_only_context,
        schema_contract=schema_contract,
        write_probe=write_probe,
        v3_closed=False,
    )


def format_report_text(report: CheckoutProbeReport) -> str:
    data = report.to_anonymized_dict()
    ctx = data["read_only_context"]
    schema = data["schema_contract"]
    lines = [
        "STATUS: OK",
        f"ENDPOINT: {data['endpoint']}",
        f"CHANNEL: {data['channel_slug']}",
        f"MODE: {data['mode']}",
        f"WRITE_MUTATIONS_EXECUTED: {data['write_mutations_executed']}",
        f"CHECKOUT_COMPLETE_CALLED: {data['checkout_complete_called']}",
        f"LOGOUT_SUCCEEDED: {data['logout_succeeded']}",
        f"V3_CLOSED: {data['v3_closed']}",
        (
            "READ_ONLY_CONTEXT: "
            f"existing_checkouts={ctx['existing_checkouts_total_count']} "
            f"existing_orders={ctx['existing_orders_total_count']} "
            f"payment_gateways={ctx['available_payment_gateways_count']} "
            f"test_payment_available={ctx['test_payment_available']}"
        ),
        (
            "SCHEMA_CONTRACT: "
            f"order_checkout_id={schema['order_checkout_id_present']} "
            f"legacy_checkoutPaymentCreate={schema['legacy_checkout_payment_create_present']} "
            f"transactionInitialize={schema['transaction_api_mutations_present']['transactionInitialize']} "
            f"delivery_field={schema['checkout_delivery_field_name']}:{schema['checkout_delivery_field_type']}"
        ),
    ]
    if "write_probe" in data:
        wp = data["write_probe"]
        totals = wp["totals"]
        fulfillment = wp["fulfillment"]
        payment = wp["payment"]
        isolation = wp["isolation"]
        cleanup = wp["cleanup"]
        lines.extend(
            [
                (
                    "WRITE_TOTALS: "
                    f"currency={wp['currency']} unit={totals['unit_price']} "
                    f"qty1={totals['line_total_qty_1']} qty2={totals['line_total_qty_2']} "
                    f"subtotal2={totals['subtotal_qty_2']} shipping={totals['shipping_price']} "
                    f"total2={totals['checkout_total_qty_2']} discount={totals['discount']} "
                    f"balance2={totals['total_balance_qty_2']}"
                ),
                (
                    "FULFILLMENT: "
                    f"is_shipping_required={fulfillment['is_shipping_required']} "
                    f"shipping_methods={fulfillment['shipping_methods_count']} "
                    f"click_and_collect_available={fulfillment['click_and_collect_available']} "
                    f"collection_points={fulfillment['collection_points_count']} "
                    f"options={','.join(fulfillment['collection_point_options']) or 'none'}"
                ),
                (
                    "PAYMENT: "
                    f"test_payment_available={payment['test_payment_available']} "
                    f"authorizeStatus={payment['authorize_status']} "
                    f"chargeStatus={payment['charge_status']}"
                ),
                (
                    "ISOLATION: "
                    f"owner_matches_buyer={isolation['owner_matches_buyer']} "
                    f"anonymous_read_by_id={isolation['anonymous_read_by_id']} "
                    f"anonymous_lines_visible={isolation['anonymous_lines_visible']}"
                ),
                (
                    "CLEANUP: "
                    f"line_removal={cleanup['line_removal_method']} "
                    f"lines_removed={cleanup['lines_removed_verified']} "
                    f"status={cleanup['draft_cleanup_status']} "
                    f"delete_permission_denied={cleanup['checkout_delete_permission_denied']} "
                    f"state_file_written={cleanup['state_file_written']}"
                ),
            ]
        )
    return "\n".join(lines)


def _format_error_payload(
    code: ErrorCode,
    message: str,
    details: dict[str, Any],
) -> dict[str, Any]:
    return {
        "status": "error",
        "error": {
            "code": code.value,
            "message": message,
            "details": details,
        },
    }


def _redact_sensitive_values(text: str, secrets: Sequence[str]) -> str:
    redacted = text
    for secret in secrets:
        if secret:
            redacted = redacted.replace(secret, "[REDACTED]")
    return redacted


def _collect_env_secrets(env: Mapping[str, str]) -> tuple[str, ...]:
    keys = (
        ENV_BUYER_EMAIL,
        ENV_BUYER_EMAIL_FALLBACK,
        ENV_BUYER_PASSWORD,
        ENV_BUYER_PASSWORD_FALLBACK,
        "SALEOR_AUTH_TOKEN",
        "SALEOR_REFRESH_TOKEN",
        "AUTHORIZATION",
    )
    values = [env[k] for k in keys if k in env and env[k]]
    return tuple(sorted(set(values), key=len, reverse=True))


def main(
    argv: Sequence[str] | None = None,
    env: Mapping[str, str] | None = None,
    transport: GraphQLTransport | None = None,
    stdout: Any = None,
    stderr: Any = None,
    repo_roots: Sequence[Path] | None = None,
) -> int:
    active_env = env if env is not None else os.environ
    active_argv = list(argv) if argv is not None else sys.argv[1:]
    out = stdout if stdout is not None else sys.stdout
    err = stderr if stderr is not None else sys.stderr
    secrets = _collect_env_secrets(active_env)

    try:
        config = load_config(active_env, active_argv, repo_roots=repo_roots)
    except SystemExit as exc:
        return int(exc.code) if isinstance(exc.code, int) else EXIT_CONFIG_ERROR
    except ConfigError as exc:
        payload = json.dumps(
            _format_error_payload(exc.code, exc.message, exc.details),
            ensure_ascii=False,
        )
        err.write(_redact_sensitive_values(payload, secrets) + "\n")
        return EXIT_CONFIG_ERROR

    try:
        report = run_probe(config, transport=transport)
    except ProbeError as exc:
        payload = json.dumps(
            _format_error_payload(exc.code, exc.message, exc.details),
            ensure_ascii=False,
        )
        err.write(_redact_sensitive_values(payload, secrets) + "\n")
        return EXIT_CONTRACT_ERROR

    if config.output_format == "text":
        rendered = format_report_text(report)
    else:
        rendered = json.dumps(report.to_anonymized_dict(), ensure_ascii=False, indent=2)
    out.write(_redact_sensitive_values(rendered, secrets) + "\n")
    return EXIT_OK


if __name__ == "__main__":
    raise SystemExit(main())

#!/usr/bin/env python3
"""Repeatable CLI probe for Saleor authentication lifecycle and RBAC matrix (A3).

Reads configuration strictly from environment variables (never executes .env files
and never accepts credentials via CLI flags), validates anonymous, buyer, and
optional staff/picker access boundaries, verifies token revocation on
tokensDeactivateAll, and guarantees zero leakage of credentials, tokens, cookies,
headers, or raw auth bodies in stdout/stderr.

Exit codes:
  0 - All available matrix checks passed (picker=BLOCKED allowed unless --require-picker).
  1 - Security/contract/transport failure (or picker=BLOCKED with --require-picker).
  2 - Missing or invalid configuration (e.g. missing SALEOR_GRAPHQL_URL or buyer credentials).
"""

from __future__ import annotations

import argparse
from collections.abc import Mapping, Sequence
from dataclasses import dataclass, field
from enum import Enum
import json
import math
import os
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

ENV_GRAPHQL_URL = "SALEOR_GRAPHQL_URL"
ENV_BUYER_EMAIL = "SALEOR_BUYER_EMAIL"
ENV_BUYER_PASSWORD = "SALEOR_BUYER_PASSWORD"
ENV_PICKER_EMAIL = "SALEOR_PICKER_EMAIL"
ENV_PICKER_PASSWORD = "SALEOR_PICKER_PASSWORD"
ENV_FOREIGN_ORDER_ID = "SALEOR_FOREIGN_ORDER_ID"
ENV_CHANNEL_SLUG = "SALEOR_CHANNEL_SLUG"
ENV_SECONDARY_CHANNEL_SLUG = "SALEOR_SECONDARY_CHANNEL_SLUG"
ENV_TIMEOUT_SECONDS = "SALEOR_TIMEOUT_SECONDS"

FORBIDDEN_ANON_HEADERS = frozenset(
    {
        "authorization",
        "proxy-authorization",
        "cookie",
        "x-api-key",
        "x-auth-token",
        "saleor-api-token",
    }
)

DENIED_ERROR_CODES = frozenset({"PERMISSIONDENIED", "PERMISSION_DENIED", "FORBIDDEN"})
UNAUTHORIZED_ERROR_CODES = frozenset(
    {
        "INVALIDTOKENERROR",
        "INVALID_TOKEN_ERROR",
        "EXPIREDSIGNATUREERROR",
        "EXPIRED_SIGNATURE_ERROR",
        "JSONWEBTOKENEXPIRED",
        "JSONWEBTOKENERROR",
        "INVALIDSIGNATUREERROR",
        "DECODEERROR",
        "UNAUTHENTICATED",
        "JWT_INVALID_TOKEN",
        "JWT_SIGNATURE_EXPIRED",
        "JWT_DECODE_ERROR",
        "JWT_MISSING_TOKEN",
        "JWT_INVALID_CSRF_TOKEN",
    }
)

RAW_JWT_RE = re.compile(r"\beyJ[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\b")
BEARER_RE = re.compile(r"(?i)\b(?:Bearer|JWT)\s+[^\s,;\"'{}]+")
EMAIL_RE = re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b")

USER_SELECTION = """
  id
  isStaff
  isActive
  userPermissions {
    code
    name
  }
  accessibleChannels {
    slug
    name
    currencyCode
  }
  permissionGroups {
    name
  }
""".strip()

MUTATION_TOKEN_CREATE = f"""
mutation SessionProbeTokenCreate($email: String!, $password: String!) {{
  tokenCreate(email: $email, password: $password) {{
    token
    refreshToken
    csrfToken
    errors {{
      field
      code
      message
    }}
    user {{
      {USER_SELECTION}
    }}
  }}
}}
""".strip()

MUTATION_TOKEN_VERIFY = f"""
mutation SessionProbeTokenVerify($token: String!) {{
  tokenVerify(token: $token) {{
    isValid
    user {{
      {USER_SELECTION}
    }}
    errors {{
      field
      code
      message
    }}
  }}
}}
""".strip()

MUTATION_TOKEN_REFRESH = f"""
mutation SessionProbeTokenRefresh($refreshToken: String!) {{
  tokenRefresh(refreshToken: $refreshToken) {{
    token
    user {{
      {USER_SELECTION}
    }}
    errors {{
      field
      code
      message
    }}
  }}
}}
""".strip()

MUTATION_TOKENS_DEACTIVATE_ALL = """
mutation SessionProbeTokensDeactivateAll {
  tokensDeactivateAll {
    errors {
      field
      code
      message
    }
  }
}
""".strip()

QUERY_ANON_ME = """
query SessionProbeAnonymousMe {
  me {
    id
    isStaff
    isActive
  }
}
""".strip()

QUERY_BUYER_ME = f"""
query SessionProbeBuyerMe {{
  me {{
    {USER_SELECTION}
    orders(first: 5) {{
      totalCount
    }}
    checkouts(first: 5) {{
      totalCount
    }}
  }}
}}
""".strip()

QUERY_STAFF_ME = f"""
query SessionProbeStaffMe {{
  me {{
    {USER_SELECTION}
  }}
}}
""".strip()

QUERY_REVOKED_ME = """
query SessionProbeRevokedMe {
  me {
    id
  }
}
""".strip()

QUERY_ORDERS_BOUNDARY = """
query SessionProbeOrdersBoundary {
  orders(first: 1) {
    totalCount
    edges {
      node {
        id
      }
    }
  }
}
""".strip()

QUERY_WAREHOUSES_BOUNDARY = """
query SessionProbeWarehousesBoundary {
  warehouses(first: 5) {
    edges {
      node {
        id
        slug
      }
    }
  }
}
""".strip()

QUERY_CHANNELS_BOUNDARY = """
query SessionProbeChannelsBoundary {
  channels {
    slug
    name
    currencyCode
  }
}
""".strip()

QUERY_FOREIGN_ORDER = """
query SessionProbeForeignOrder($id: ID!) {
  order(id: $id) {
    id
    status
  }
}
""".strip()

QUERY_PICKER_CHANNELS = """
query SessionProbePickerChannels {
  channels {
    slug
    name
    currencyCode
    warehouses {
      id
      slug
    }
  }
}
""".strip()

QUERY_PICKER_WAREHOUSES = """
query SessionProbePickerWarehouses {
  warehouses(first: 20) {
    edges {
      node {
        id
        slug
      }
    }
  }
}
""".strip()

QUERY_PICKER_ORDERS = """
query SessionProbePickerOrders {
  orders(first: 10) {
    totalCount
    edges {
      node {
        id
        channel {
          slug
        }
        deliveryMethod {
          __typename
          ... on Warehouse {
            id
            slug
          }
        }
      }
    }
  }
}
""".strip()

QUERY_PICKER_CHANNEL_ORDERS = """
query SessionProbePickerChannelOrders($channel: String!) {
  orders(first: 1, channel: $channel) {
    totalCount
    edges {
      node {
        id
        channel {
          slug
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
    REDIRECT_BLOCKED = "REDIRECT_BLOCKED"
    INVALID_JSON = "INVALID_JSON"
    INVALID_CREDENTIALS = "INVALID_CREDENTIALS"
    AUTH_CONTRACT_ERROR = "AUTH_CONTRACT_ERROR"
    REVOCATION_FAILED = "REVOCATION_FAILED"
    ISOLATION_VIOLATION = "ISOLATION_VIOLATION"
    CHANNEL_ISOLATION_VIOLATION = "CHANNEL_ISOLATION_VIOLATION"
    WAREHOUSE_ISOLATION_RISK = "WAREHOUSE_ISOLATION_RISK"
    PICKER_BLOCKED = "PICKER_BLOCKED"
    SECRET_LEAK_GUARD = "SECRET_LEAK_GUARD"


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
class Credentials:
    email: str
    password: str

    def __repr__(self) -> str:
        return "Credentials(email=[REDACTED], password=[REDACTED])"


@dataclass(frozen=True)
class SessionProbeConfig:
    graphql_url: str
    buyer: Credentials
    picker: Credentials | None = None
    foreign_order_id: str | None = None
    channel_slug: str | None = None
    secondary_channel_slug: str | None = None
    timeout_seconds: float = DEFAULT_TIMEOUT_SECONDS
    output_format: str = "json"
    require_picker: bool = False
    fail_on_warehouse_risk: bool = False

    def __repr__(self) -> str:
        return (
            "SessionProbeConfig("
            f"graphql_url={sanitize_endpoint_url(self.graphql_url)!r}, "
            f"has_picker={self.picker is not None}, "
            f"has_foreign_order_id={self.foreign_order_id is not None}, "
            f"channel_slug={self.channel_slug!r}, "
            f"secondary_channel_slug={self.secondary_channel_slug!r}, "
            f"require_picker={self.require_picker}, "
            f"fail_on_warehouse_risk={self.fail_on_warehouse_risk}"
            ")"
        )


@dataclass(frozen=True)
class TransportResponse:
    status_code: int
    body_bytes: bytes
    headers: tuple[tuple[str, str], ...] = ()


class GraphQLTransport(Protocol):
    def send(
        self,
        request: urllib.request.Request,
        timeout_seconds: float,
    ) -> TransportResponse: ...


class SecretRegistry:
    """Tracks secrets and runtime tokens to guarantee they never enter output."""

    def __init__(self) -> None:
        self._secrets: set[str] = set()

    def register(self, value: str | None) -> None:
        if value is None:
            return
        trimmed = value.strip()
        if len(trimmed) >= 4:
            self._secrets.add(trimmed)

    def assert_clean(self, rendered: str) -> None:
        for secret in self._secrets:
            if secret in rendered:
                raise ProbeError(
                    ErrorCode.SECRET_LEAK_GUARD,
                    "Internal redaction guard blocked sensitive value from output.",
                )
        if RAW_JWT_RE.search(rendered) or BEARER_RE.search(rendered) or EMAIL_RE.search(rendered):
            raise ProbeError(
                ErrorCode.SECRET_LEAK_GUARD,
                "Internal redaction guard detected token or email pattern in output.",
            )


@dataclass(frozen=True)
class ParsedUser:
    user_id: str
    is_staff: bool
    is_active: bool
    permissions: tuple[str, ...]
    accessible_channels: tuple[dict[str, str], ...]
    permission_groups: tuple[str, ...]

    @property
    def accessible_channel_slugs(self) -> tuple[str, ...]:
        return tuple(ch["slug"] for ch in self.accessible_channels)

    @property
    def has_manage_orders(self) -> bool:
        return "MANAGE_ORDERS" in {p.upper() for p in self.permissions}

    def to_safe_summary(self) -> dict[str, Any]:
        return {
            "user_id_present": bool(self.user_id),
            "is_staff": self.is_staff,
            "is_active": self.is_active,
            "resolved_role": "EMPLOYEE" if (self.is_staff and self.is_active) else "CUSTOMER",
            "permissions": list(self.permissions),
            "permission_count": len(self.permissions),
            "has_manage_orders": self.has_manage_orders,
            "accessible_channels": [dict(ch) for ch in self.accessible_channels],
            "accessible_channel_slugs": list(self.accessible_channel_slugs),
            "permission_groups": list(self.permission_groups),
        }


@dataclass(frozen=True)
class LoginOutcome:
    access_token: str
    refresh_token: str | None
    csrf_token: str | None
    user: ParsedUser

    def __repr__(self) -> str:
        return (
            "LoginOutcome("
            "access_token=[REDACTED], "
            f"has_refresh_token={self.refresh_token is not None}, "
            f"has_csrf_token={self.csrf_token is not None})"
        )


@dataclass
class GraphQLCallResult:
    status_code: int
    data: dict[str, Any] | None
    error_codes: tuple[str, ...]
    error_paths: tuple[tuple[str | int, ...], ...]
    error_count: int


@dataclass
class SessionProbeReport:
    endpoint: str
    anonymous: dict[str, Any]
    buyer: dict[str, Any]
    picker: dict[str, Any]
    boundary_summary: dict[str, Any]
    warnings: list[str] = field(default_factory=list)

    def to_anonymized_dict(self) -> dict[str, Any]:
        return {
            "status": "ok",
            "endpoint": self.endpoint,
            "anonymous": self.anonymous,
            "buyer": self.buyer,
            "picker": self.picker,
            "boundary_summary": self.boundary_summary,
            "warnings": list(self.warnings),
        }


def sanitize_endpoint_url(url: str) -> str:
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
            f"Missing required environment variable {ENV_GRAPHQL_URL}.",
            {"parameter": ENV_GRAPHQL_URL},
        )
    url = raw_url.strip()
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{ENV_GRAPHQL_URL} must be a valid http:// or https:// URL.",
            {"parameter": ENV_GRAPHQL_URL},
        )
    if parsed.username is not None or parsed.password is not None:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{ENV_GRAPHQL_URL} must not contain embedded credentials.",
            {"parameter": ENV_GRAPHQL_URL},
        )
    return url


def _validate_optional_slug(raw_value: str | None, env_name: str) -> str | None:
    if raw_value is None or raw_value == "":
        return None
    slug = raw_value.strip()
    if not slug or any(ch.isspace() for ch in slug):
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{env_name} must be a non-empty slug without whitespace.",
            {"parameter": env_name},
        )
    return slug


def _parse_timeout(raw_value: str | float | None) -> float:
    if raw_value is None or raw_value == "":
        return DEFAULT_TIMEOUT_SECONDS
    if isinstance(raw_value, bool):
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{ENV_TIMEOUT_SECONDS} must be a finite positive number.",
            {"parameter": ENV_TIMEOUT_SECONDS},
        )
    try:
        value = float(raw_value)
    except (TypeError, ValueError) as exc:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{ENV_TIMEOUT_SECONDS} must be a finite positive number.",
            {"parameter": ENV_TIMEOUT_SECONDS},
        ) from exc
    if not math.isfinite(value) or value <= 0:
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{ENV_TIMEOUT_SECONDS} must be > 0 and finite.",
            {"parameter": ENV_TIMEOUT_SECONDS},
        )
    return value


def load_config(
    env: Mapping[str, str],
    argv: Sequence[str] | None = None,
) -> SessionProbeConfig:
    parser = argparse.ArgumentParser(
        prog="session_probe.py",
        description=(
            "Repeatable Saleor session and RBAC matrix probe (credentials are read "
            "exclusively from environment variables)."
        ),
    )
    parser.add_argument(
        "--format",
        dest="output_format",
        choices=("json", "text"),
        default="json",
        help="Output format (default: json)",
    )
    parser.add_argument(
        "--timeout-seconds",
        help=f"HTTP timeout in seconds (env: {ENV_TIMEOUT_SECONDS})",
    )
    parser.add_argument(
        "--require-picker",
        action="store_true",
        default=False,
        help="Fail with exit 1 if picker credentials are missing (BLOCKED).",
    )
    parser.add_argument(
        "--fail-on-warehouse-risk",
        action="store_true",
        default=False,
        help="Fail with exit 1 if picker sees multiple warehouses inside a single channel.",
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

    graphql_url = validate_graphql_url(env.get(ENV_GRAPHQL_URL))

    buyer_email = (env.get(ENV_BUYER_EMAIL) or "").strip()
    buyer_password = env.get(ENV_BUYER_PASSWORD) or ""
    if not buyer_email or not buyer_password.strip():
        missing = [
            name
            for name, val in (
                (ENV_BUYER_EMAIL, buyer_email),
                (ENV_BUYER_PASSWORD, buyer_password.strip()),
            )
            if not val
        ]
        raise ConfigError(
            ErrorCode.CONFIG_MISSING,
            "Missing required buyer credentials in environment.",
            {"missing_parameters": missing},
        )

    picker_email = (env.get(ENV_PICKER_EMAIL) or "").strip()
    picker_password = env.get(ENV_PICKER_PASSWORD) or ""
    if bool(picker_email) != bool(picker_password.strip()):
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"Both {ENV_PICKER_EMAIL} and {ENV_PICKER_PASSWORD} must be set together or omitted together.",
            {"parameters": [ENV_PICKER_EMAIL, ENV_PICKER_PASSWORD]},
        )
    picker_creds = Credentials(email=picker_email, password=picker_password) if picker_email else None

    foreign_order_id = (env.get(ENV_FOREIGN_ORDER_ID) or "").strip() or None
    channel_slug = _validate_optional_slug(env.get(ENV_CHANNEL_SLUG), ENV_CHANNEL_SLUG)
    secondary_channel_slug = _validate_optional_slug(
        env.get(ENV_SECONDARY_CHANNEL_SLUG),
        ENV_SECONDARY_CHANNEL_SLUG,
    )
    if (
        channel_slug is not None
        and secondary_channel_slug is not None
        and channel_slug == secondary_channel_slug
    ):
        raise ConfigError(
            ErrorCode.CONFIG_INVALID,
            f"{ENV_SECONDARY_CHANNEL_SLUG} must differ from {ENV_CHANNEL_SLUG}.",
            {"parameter": ENV_SECONDARY_CHANNEL_SLUG},
        )

    raw_timeout = args.timeout_seconds if args.timeout_seconds is not None else env.get(ENV_TIMEOUT_SECONDS)
    timeout_seconds = _parse_timeout(raw_timeout)

    return SessionProbeConfig(
        graphql_url=graphql_url,
        buyer=Credentials(email=buyer_email, password=buyer_password),
        picker=picker_creds,
        foreign_order_id=foreign_order_id,
        channel_slug=channel_slug,
        secondary_channel_slug=secondary_channel_slug,
        timeout_seconds=timeout_seconds,
        output_format=args.output_format,
        require_picker=bool(args.require_picker),
        fail_on_warehouse_risk=bool(args.fail_on_warehouse_risk),
    )


def assert_request_headers(
    request: urllib.request.Request,
    *,
    expect_auth: bool,
) -> None:
    parsed = urllib.parse.urlsplit(request.full_url)
    if parsed.username is not None or parsed.password is not None:
        raise ProbeError(
            ErrorCode.FORBIDDEN_AUTH_HEADER,
            "GraphQL request URL must not contain embedded credentials.",
        )
    header_names = {name.strip().lower() for name, _ in request.header_items()}
    if "cookie" in header_names:
        raise ProbeError(
            ErrorCode.FORBIDDEN_AUTH_HEADER,
            "Session probe requests must never send Cookie headers.",
        )
    if not expect_auth:
        forbidden = sorted(header_names & FORBIDDEN_ANON_HEADERS)
        if forbidden:
            raise ProbeError(
                ErrorCode.FORBIDDEN_AUTH_HEADER,
                "Anonymous/public auth request must not include authentication headers.",
                {"forbidden_headers": forbidden},
            )
    elif "authorization" not in header_names:
        raise ProbeError(
            ErrorCode.AUTH_CONTRACT_ERROR,
            "Authenticated GraphQL request is missing Authorization header.",
        )


def build_graphql_request(
    url: str,
    operation_name: str,
    query: str,
    variables: Mapping[str, Any] | None = None,
    *,
    access_token: str | None = None,
) -> urllib.request.Request:
    headers: dict[str, str] = {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "User-Agent": "1k-products-saleor-session-probe/1",
    }
    if access_token is not None:
        cleaned = access_token.strip()
        if not cleaned or "\r" in cleaned or "\n" in cleaned:
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                "Access token must be non-empty single-line value.",
            )
        headers["Authorization"] = f"Bearer {cleaned}"

    payload = {
        "operationName": operation_name,
        "query": query,
        "variables": dict(variables) if variables else {},
    }
    body = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    request = urllib.request.Request(
        url=url,
        data=body,
        headers=headers,
        method="POST",
    )
    assert_request_headers(request, expect_auth=access_token is not None)
    return request


class _NoRedirectHandler(urllib.request.HTTPRedirectHandler):
    def redirect_request(
        self,
        req: urllib.request.Request,
        fp: Any,
        code: int,
        msg: str,
        headers: Any,
        newurl: str,
    ) -> urllib.request.Request | None:
        raise ProbeError(
            ErrorCode.REDIRECT_BLOCKED,
            f"HTTP redirect ({code}) blocked to protect credentials and tokens.",
            {"status_code": int(code)},
        )


class UrllibSessionTransport:
    """Standard-library HTTP transport with cookies and redirects strictly disabled."""

    def __init__(self) -> None:
        self._opener = urllib.request.build_opener(
            urllib.request.ProxyHandler(),
            urllib.request.HTTPHandler(),
            urllib.request.HTTPSHandler(),
            _NoRedirectHandler(),
        )

    def send(
        self,
        request: urllib.request.Request,
        timeout_seconds: float,
    ) -> TransportResponse:
        try:
            with self._opener.open(request, timeout=timeout_seconds) as response:
                status_code = getattr(response, "status", response.getcode())
                body_bytes = response.read()
                resp_headers = tuple((k, v) for k, v in response.headers.items()) if response.headers else ()
                return TransportResponse(
                    status_code=int(status_code),
                    body_bytes=body_bytes,
                    headers=resp_headers,
                )
        except ProbeError:
            raise
        except urllib.error.HTTPError as exc:
            body_bytes = b""
            try:
                body_bytes = exc.read()
            except OSError:
                body_bytes = b""
            resp_headers = tuple((k, v) for k, v in exc.headers.items()) if exc.headers else ()
            return TransportResponse(
                status_code=int(exc.code),
                body_bytes=body_bytes,
                headers=resp_headers,
            )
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
                f"Network error contacting GraphQL endpoint: {type(exc.reason).__name__}.",
                {"reason_type": type(exc.reason).__name__},
            ) from exc
        except OSError as exc:
            raise ProbeError(
                ErrorCode.NETWORK_ERROR,
                f"OS/network error contacting GraphQL endpoint: {type(exc).__name__}.",
                {"reason_type": type(exc).__name__},
            ) from exc


def _decode_json_object(body_bytes: bytes) -> dict[str, Any]:
    try:
        text = body_bytes.decode("utf-8")
    except UnicodeDecodeError as exc:
        raise ProbeError(ErrorCode.INVALID_JSON, "Response body is not valid UTF-8.") from exc
    try:
        parsed = json.loads(text)
    except json.JSONDecodeError as exc:
        raise ProbeError(
            ErrorCode.INVALID_JSON,
            f"Response body is not valid JSON (line {exc.lineno}, col {exc.colno}).",
        ) from exc
    if not isinstance(parsed, dict):
        raise ProbeError(ErrorCode.INVALID_JSON, "GraphQL JSON root must be an object.")
    return parsed


def _extract_graphql_errors(raw_errors: Any) -> tuple[tuple[str, ...], tuple[tuple[str | int, ...], ...], int]:
    if raw_errors is None:
        return (), (), 0
    if not isinstance(raw_errors, list):
        raise ProbeError(ErrorCode.INVALID_JSON, "GraphQL errors field must be an array.")

    codes: list[str] = []
    paths: list[tuple[str | int, ...]] = []
    for item in raw_errors:
        if not isinstance(item, dict):
            continue
        extensions = item.get("extensions")
        if isinstance(extensions, dict):
            direct = extensions.get("code")
            if isinstance(direct, str) and direct.strip():
                codes.append(direct.strip())
            exc_info = extensions.get("exception")
            if isinstance(exc_info, dict):
                exc_code = exc_info.get("code")
                if isinstance(exc_code, str) and exc_code.strip():
                    codes.append(exc_code.strip())
        path = item.get("path")
        if isinstance(path, list) and all(isinstance(seg, (str, int)) for seg in path):
            paths.append(tuple(path))

    return tuple(codes), tuple(paths), len(raw_errors)


def _extract_mutation_error_codes(raw_errors: Any) -> tuple[tuple[str | None, str | None], ...]:
    if raw_errors is None:
        return ()
    if not isinstance(raw_errors, list):
        raise ProbeError(ErrorCode.INVALID_JSON, "Mutation errors field must be an array.")
    extracted: list[tuple[str | None, str | None]] = []
    for item in raw_errors:
        if not isinstance(item, dict):
            continue
        field_name = item.get("field")
        code = item.get("code")
        extracted.append(
            (
                field_name.strip() if isinstance(field_name, str) and field_name.strip() else None,
                code.strip() if isinstance(code, str) and code.strip() else None,
            )
        )
    return tuple(extracted)


def _parse_user(raw_user: Any, secrets: SecretRegistry) -> ParsedUser:
    if not isinstance(raw_user, dict):
        raise ProbeError(ErrorCode.AUTH_CONTRACT_ERROR, "User object missing or invalid in response.")
    user_id = raw_user.get("id")
    is_staff = raw_user.get("isStaff")
    is_active = raw_user.get("isActive")
    if not isinstance(user_id, str) or not user_id.strip():
        raise ProbeError(ErrorCode.AUTH_CONTRACT_ERROR, "User id must be a non-empty string.")
    if not isinstance(is_staff, bool) or not isinstance(is_active, bool):
        raise ProbeError(ErrorCode.AUTH_CONTRACT_ERROR, "User isStaff/isActive must be booleans.")
    secrets.register(user_id)

    raw_perms = raw_user.get("userPermissions") or []
    perms: list[str] = []
    if isinstance(raw_perms, list):
        for entry in raw_perms:
            if isinstance(entry, dict) and isinstance(entry.get("code"), str) and entry["code"].strip():
                perms.append(entry["code"].strip())

    raw_channels = raw_user.get("accessibleChannels") or []
    channels: list[dict[str, str]] = []
    if isinstance(raw_channels, list):
        for entry in raw_channels:
            if (
                isinstance(entry, dict)
                and isinstance(entry.get("slug"), str)
                and entry["slug"].strip()
                and isinstance(entry.get("currencyCode"), str)
                and entry["currencyCode"].strip()
            ):
                channels.append(
                    {
                        "slug": entry["slug"].strip(),
                        "currency_code": entry["currencyCode"].strip(),
                    }
                )

    raw_groups = raw_user.get("permissionGroups") or []
    groups: list[str] = []
    if isinstance(raw_groups, list):
        for entry in raw_groups:
            if isinstance(entry, dict) and isinstance(entry.get("name"), str) and entry["name"].strip():
                groups.append(entry["name"].strip())

    return ParsedUser(
        user_id=user_id.strip(),
        is_staff=is_staff,
        is_active=is_active,
        permissions=tuple(sorted(set(perms))),
        accessible_channels=tuple(channels),
        permission_groups=tuple(sorted(set(groups))),
    )


class _SessionProbeRunner:
    def __init__(
        self,
        config: SessionProbeConfig,
        transport: GraphQLTransport,
        secrets: SecretRegistry,
    ) -> None:
        self._config = config
        self._transport = transport
        self._secrets = secrets

    def _call(
        self,
        operation_name: str,
        query: str,
        variables: Mapping[str, Any] | None = None,
        *,
        access_token: str | None = None,
        allow_non_200: bool = False,
    ) -> GraphQLCallResult:
        req = build_graphql_request(
            self._config.graphql_url,
            operation_name,
            query,
            variables,
            access_token=access_token,
        )
        resp = self._transport.send(req, self._config.timeout_seconds)
        for header_name, header_val in resp.headers:
            if header_name.lower() in ("set-cookie", "authorization"):
                self._secrets.register(header_val)

        if 300 <= resp.status_code < 400:
            raise ProbeError(
                ErrorCode.REDIRECT_BLOCKED,
                f"HTTP redirect ({resp.status_code}) blocked for {operation_name}.",
                {"operation": operation_name, "status_code": resp.status_code},
            )

        if resp.status_code != 200:
            if allow_non_200:
                codes: tuple[str, ...] = ()
                paths: tuple[tuple[str | int, ...], ...] = ()
                err_count = 0
                try:
                    parsed = _decode_json_object(resp.body_bytes)
                    codes, paths, err_count = _extract_graphql_errors(parsed.get("errors"))
                except ProbeError:
                    pass
                return GraphQLCallResult(
                    status_code=resp.status_code,
                    data=None,
                    error_codes=codes,
                    error_paths=paths,
                    error_count=err_count,
                )
            raise ProbeError(
                ErrorCode.HTTP_ERROR,
                f"Unexpected HTTP status {resp.status_code} for {operation_name}.",
                {"operation": operation_name, "status_code": resp.status_code},
            )

        parsed = _decode_json_object(resp.body_bytes)
        if "data" not in parsed and "errors" not in parsed:
            raise ProbeError(
                ErrorCode.INVALID_JSON,
                f"Response for {operation_name} is missing both data and errors.",
                {"operation": operation_name},
            )
        raw_data = parsed.get("data")
        if raw_data is not None and not isinstance(raw_data, dict):
            raise ProbeError(
                ErrorCode.INVALID_JSON,
                f"Response data for {operation_name} must be an object or null.",
                {"operation": operation_name},
            )
        codes, paths, err_count = _extract_graphql_errors(parsed.get("errors"))
        return GraphQLCallResult(
            status_code=resp.status_code,
            data=raw_data,
            error_codes=codes,
            error_paths=paths,
            error_count=err_count,
        )

    def _expect_denied(
        self,
        *,
        actor: str,
        field_name: str,
        operation_name: str,
        query: str,
        variables: Mapping[str, Any] | None = None,
        access_token: str | None = None,
        require_permission_denied_code: bool = True,
    ) -> dict[str, Any]:
        result = self._call(
            operation_name,
            query,
            variables,
            access_token=access_token,
            allow_non_200=True,
        )
        field_value = result.data.get(field_name) if result.data is not None else None
        if field_value is not None:
            raise ProbeError(
                ErrorCode.ISOLATION_VIOLATION,
                f"{actor} unexpectedly received non-null data for restricted field '{field_name}'.",
                {
                    "actor": actor,
                    "field": field_name,
                    "operation": operation_name,
                    "status_code": result.status_code,
                },
            )

        upper_codes = {code.upper() for code in result.error_codes}
        has_denied_code = bool(upper_codes & DENIED_ERROR_CODES) or result.status_code == 403
        if require_permission_denied_code and not has_denied_code:
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"{actor} call to '{field_name}' returned null without PermissionDenied / HTTP 403.",
                {
                    "actor": actor,
                    "field": field_name,
                    "status_code": result.status_code,
                    "error_codes": list(result.error_codes),
                },
            )

        return {
            "status": "DENIED",
            "field_is_null": True,
            "http_status": result.status_code,
            "error_codes": list(result.error_codes),
        }

    def _token_create(self, actor: str, creds: Credentials) -> LoginOutcome:
        result = self._call(
            "SessionProbeTokenCreate",
            MUTATION_TOKEN_CREATE,
            {"email": creds.email, "password": creds.password},
            access_token=None,
        )
        if result.error_count > 0 or result.data is None:
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenCreate failed at GraphQL level for {actor}.",
                {"actor": actor, "error_codes": list(result.error_codes)},
            )
        payload = result.data.get("tokenCreate")
        if not isinstance(payload, dict):
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenCreate payload missing for {actor}.",
                {"actor": actor},
            )
        mutation_errors = _extract_mutation_error_codes(payload.get("errors"))
        if mutation_errors:
            error_codes = [code for _, code in mutation_errors if code]
            fields = [f for f, _ in mutation_errors if f]
            if any(code.upper() == "INVALID_CREDENTIALS" for code in error_codes):
                raise ProbeError(
                    ErrorCode.INVALID_CREDENTIALS,
                    f"Authentication rejected with INVALID_CREDENTIALS for {actor}.",
                    {"actor": actor, "fields": fields, "error_codes": error_codes},
                )
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenCreate returned mutation errors for {actor}.",
                {"actor": actor, "fields": fields, "error_codes": error_codes},
            )

        token = payload.get("token")
        refresh_token = payload.get("refreshToken")
        csrf_token = payload.get("csrfToken")
        self._secrets.register(token if isinstance(token, str) else None)
        self._secrets.register(refresh_token if isinstance(refresh_token, str) else None)
        self._secrets.register(csrf_token if isinstance(csrf_token, str) else None)

        if not isinstance(token, str) or not token.strip():
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenCreate returned empty access token for {actor}.",
                {"actor": actor},
            )
        user = _parse_user(payload.get("user"), self._secrets)
        return LoginOutcome(
            access_token=token.strip(),
            refresh_token=refresh_token.strip() if isinstance(refresh_token, str) and refresh_token.strip() else None,
            csrf_token=csrf_token.strip() if isinstance(csrf_token, str) and csrf_token.strip() else None,
            user=user,
        )

    def _token_verify(self, actor: str, token: str, expected_user_id: str) -> dict[str, Any]:
        result = self._call(
            "SessionProbeTokenVerify",
            MUTATION_TOKEN_VERIFY,
            {"token": token},
            access_token=None,
        )
        if result.error_count > 0 or result.data is None:
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenVerify failed at GraphQL level for {actor}.",
                {"actor": actor, "error_codes": list(result.error_codes)},
            )
        payload = result.data.get("tokenVerify")
        if not isinstance(payload, dict):
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenVerify payload missing for {actor}.",
                {"actor": actor},
            )
        mutation_errors = _extract_mutation_error_codes(payload.get("errors"))
        if mutation_errors or payload.get("isValid") is not True:
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenVerify did not confirm active token for {actor}.",
                {
                    "actor": actor,
                    "is_valid": payload.get("isValid"),
                    "error_codes": [code for _, code in mutation_errors if code],
                },
            )
        user = _parse_user(payload.get("user"), self._secrets)
        if user.user_id != expected_user_id:
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenVerify returned a different user than tokenCreate for {actor}.",
                {"actor": actor},
            )
        return {"status": "PASSED", "is_valid": True, "same_user_id": True}

    def _token_refresh(self, actor: str, refresh_token: str | None, expected_user_id: str) -> str:
        if not refresh_token:
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenCreate did not issue a refreshToken for {actor}.",
                {"actor": actor},
            )
        result = self._call(
            "SessionProbeTokenRefresh",
            MUTATION_TOKEN_REFRESH,
            {"refreshToken": refresh_token},
            access_token=None,
        )
        if result.error_count > 0 or result.data is None:
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenRefresh failed at GraphQL level for {actor}.",
                {"actor": actor, "error_codes": list(result.error_codes)},
            )
        payload = result.data.get("tokenRefresh")
        if not isinstance(payload, dict):
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenRefresh payload missing for {actor}.",
                {"actor": actor},
            )
        mutation_errors = _extract_mutation_error_codes(payload.get("errors"))
        if mutation_errors:
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenRefresh returned mutation errors for {actor}.",
                {"actor": actor, "error_codes": [code for _, code in mutation_errors if code]},
            )
        new_token = payload.get("token")
        self._secrets.register(new_token if isinstance(new_token, str) else None)
        if not isinstance(new_token, str) or not new_token.strip():
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokenRefresh returned empty access token for {actor}.",
                {"actor": actor},
            )
        if payload.get("user") is not None:
            refreshed_user = _parse_user(payload["user"], self._secrets)
            if refreshed_user.user_id != expected_user_id:
                raise ProbeError(
                    ErrorCode.AUTH_CONTRACT_ERROR,
                    f"tokenRefresh returned a different user than tokenCreate for {actor}.",
                    {"actor": actor},
                )
        return new_token.strip()

    def _tokens_deactivate_all(self, actor: str, access_token: str) -> None:
        result = self._call(
            "SessionProbeTokensDeactivateAll",
            MUTATION_TOKENS_DEACTIVATE_ALL,
            access_token=access_token,
        )
        if result.error_count > 0 or result.data is None:
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokensDeactivateAll failed at GraphQL level for {actor}.",
                {"actor": actor, "error_codes": list(result.error_codes)},
            )
        payload = result.data.get("tokensDeactivateAll")
        if not isinstance(payload, dict):
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokensDeactivateAll payload missing for {actor}.",
                {"actor": actor},
            )
        mutation_errors = _extract_mutation_error_codes(payload.get("errors"))
        if mutation_errors:
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                f"tokensDeactivateAll returned mutation errors for {actor}.",
                {"actor": actor, "error_codes": [code for _, code in mutation_errors if code]},
            )

    def _best_effort_deactivate(self, access_token: str | None) -> None:
        if not access_token:
            return
        try:
            self._call(
                "SessionProbeTokensDeactivateAll",
                MUTATION_TOKENS_DEACTIVATE_ALL,
                access_token=access_token,
                allow_non_200=True,
            )
        except ProbeError:
            pass

    def _verify_revocation(
        self,
        actor: str,
        revoked_access_token: str,
        revoked_refresh_token: str | None,
    ) -> dict[str, Any]:
        me_result = self._call(
            "SessionProbeRevokedMe",
            QUERY_REVOKED_ME,
            access_token=revoked_access_token,
            allow_non_200=True,
        )
        me_value = me_result.data.get("me") if me_result.data is not None else None
        if me_value is not None:
            raise ProbeError(
                ErrorCode.REVOCATION_FAILED,
                f"Revoked access token was still accepted by 'me' for {actor}.",
                {"actor": actor},
            )
        upper_me_codes = {code.upper() for code in me_result.error_codes}
        access_rejected = (
            me_result.status_code == 401
            or bool(upper_me_codes & UNAUTHORIZED_ERROR_CODES)
            or me_value is None
        )
        if not access_rejected:
            raise ProbeError(
                ErrorCode.REVOCATION_FAILED,
                f"Revoked access token did not fail cleanly on 'me' for {actor}.",
                {"actor": actor, "error_codes": list(me_result.error_codes)},
            )

        refresh_error_codes: list[str] = []
        if revoked_refresh_token is not None:
            ref_result = self._call(
                "SessionProbeTokenRefresh",
                MUTATION_TOKEN_REFRESH,
                {"refreshToken": revoked_refresh_token},
                access_token=None,
                allow_non_200=True,
            )
            ref_payload = ref_result.data.get("tokenRefresh") if ref_result.data is not None else None
            issued_token = ref_payload.get("token") if isinstance(ref_payload, dict) else None
            self._secrets.register(issued_token if isinstance(issued_token, str) else None)
            if isinstance(issued_token, str) and issued_token.strip():
                raise ProbeError(
                    ErrorCode.REVOCATION_FAILED,
                    f"Revoked refreshToken still minted a new access token for {actor}.",
                    {"actor": actor},
                )
            mutation_errors = (
                _extract_mutation_error_codes(ref_payload.get("errors"))
                if isinstance(ref_payload, dict)
                else ()
            )
            refresh_error_codes = [code for _, code in mutation_errors if code] + list(ref_result.error_codes)
            upper_ref_codes = {code.upper() for code in refresh_error_codes}
            if ref_result.status_code != 401 and not (upper_ref_codes & UNAUTHORIZED_ERROR_CODES):
                raise ProbeError(
                    ErrorCode.REVOCATION_FAILED,
                    f"Revoked refreshToken did not return JWT auth error for {actor}.",
                    {"actor": actor, "error_codes": refresh_error_codes},
                )

        return {
            "status": "PASSED",
            "old_access_token_rejected": True,
            "old_access_error_codes": list(me_result.error_codes),
            "old_refresh_token_rejected": revoked_refresh_token is not None,
            "old_refresh_error_codes": refresh_error_codes,
        }

    def run_anonymous_checks(self) -> dict[str, Any]:
        orders_check = self._expect_denied(
            actor="anonymous",
            field_name="orders",
            operation_name="SessionProbeOrdersBoundary",
            query=QUERY_ORDERS_BOUNDARY,
            access_token=None,
        )
        warehouses_check = self._expect_denied(
            actor="anonymous",
            field_name="warehouses",
            operation_name="SessionProbeWarehousesBoundary",
            query=QUERY_WAREHOUSES_BOUNDARY,
            access_token=None,
        )
        channels_check = self._expect_denied(
            actor="anonymous",
            field_name="channels",
            operation_name="SessionProbeChannelsBoundary",
            query=QUERY_CHANNELS_BOUNDARY,
            access_token=None,
        )
        me_check = self._expect_denied(
            actor="anonymous",
            field_name="me",
            operation_name="SessionProbeAnonymousMe",
            query=QUERY_ANON_ME,
            access_token=None,
            require_permission_denied_code=False,
        )
        return {
            "status": "PASSED",
            "auth_header_absent_verified": True,
            "checks": {
                "orders": orders_check,
                "warehouses": warehouses_check,
                "channels": channels_check,
                "me": me_check,
            },
        }

    def run_buyer_checks(self) -> tuple[dict[str, Any], str]:
        active_token: str | None = None
        deactivated = False
        try:
            login1 = self._token_create("buyer", self._config.buyer)
            active_token = login1.access_token

            me_res = self._call("SessionProbeBuyerMe", QUERY_BUYER_ME, access_token=login1.access_token)
            if me_res.error_count > 0 or me_res.data is None or not isinstance(me_res.data.get("me"), dict):
                raise ProbeError(
                    ErrorCode.AUTH_CONTRACT_ERROR,
                    "Authenticated buyer 'me' query failed or returned null.",
                    {"error_codes": list(me_res.error_codes)},
                )
            me_raw = me_res.data["me"]
            me_user = _parse_user(me_raw, self._secrets)
            if me_user.user_id != login1.user.user_id:
                raise ProbeError(
                    ErrorCode.AUTH_CONTRACT_ERROR,
                    "Buyer 'me' user id did not match tokenCreate user id.",
                )
            if me_user.is_staff or not me_user.is_active or len(me_user.permissions) > 0:
                raise ProbeError(
                    ErrorCode.ISOLATION_VIOLATION,
                    "Buyer account must have isStaff=false, isActive=true, and empty userPermissions.",
                    {
                        "is_staff": me_user.is_staff,
                        "is_active": me_user.is_active,
                        "permission_count": len(me_user.permissions),
                    },
                )

            orders_conn = me_raw.get("orders")
            checkouts_conn = me_raw.get("checkouts")
            if not isinstance(orders_conn, dict) or not isinstance(orders_conn.get("totalCount"), int):
                raise ProbeError(
                    ErrorCode.AUTH_CONTRACT_ERROR,
                    "Buyer me.orders.totalCount is missing or non-integer.",
                )
            if not isinstance(checkouts_conn, dict) or not isinstance(checkouts_conn.get("totalCount"), int):
                raise ProbeError(
                    ErrorCode.AUTH_CONTRACT_ERROR,
                    "Buyer me.checkouts.totalCount is missing or non-integer.",
                )

            verify_check = self._token_verify("buyer", login1.access_token, login1.user.user_id)
            refreshed_token = self._token_refresh("buyer", login1.refresh_token, login1.user.user_id)
            active_token = refreshed_token

            orders_denied = self._expect_denied(
                actor="buyer",
                field_name="orders",
                operation_name="SessionProbeOrdersBoundary",
                query=QUERY_ORDERS_BOUNDARY,
                access_token=refreshed_token,
            )
            warehouses_denied = self._expect_denied(
                actor="buyer",
                field_name="warehouses",
                operation_name="SessionProbeWarehousesBoundary",
                query=QUERY_WAREHOUSES_BOUNDARY,
                access_token=refreshed_token,
            )
            channels_denied = self._expect_denied(
                actor="buyer",
                field_name="channels",
                operation_name="SessionProbeChannelsBoundary",
                query=QUERY_CHANNELS_BOUNDARY,
                access_token=refreshed_token,
            )

            if self._config.foreign_order_id is not None:
                foreign_order_check = self._expect_denied(
                    actor="buyer",
                    field_name="order",
                    operation_name="SessionProbeForeignOrder",
                    query=QUERY_FOREIGN_ORDER,
                    variables={"id": self._config.foreign_order_id},
                    access_token=refreshed_token,
                    require_permission_denied_code=False,
                )
            else:
                foreign_order_check = {
                    "status": "BLOCKED",
                    "reason": f"{ENV_FOREIGN_ORDER_ID} is not configured",
                }

            self._tokens_deactivate_all("buyer", refreshed_token)
            deactivated = True
            revocation_check = self._verify_revocation("buyer", refreshed_token, login1.refresh_token)

            login2 = self._token_create("buyer", self._config.buyer)
            deactivated = False
            active_token = login2.access_token
            same_user_id = login2.user.user_id == login1.user.user_id
            if not same_user_id:
                raise ProbeError(
                    ErrorCode.AUTH_CONTRACT_ERROR,
                    "Buyer re-login returned a different user id.",
                )

            self._tokens_deactivate_all("buyer", login2.access_token)
            deactivated = True
            active_token = None

            summary = {
                "status": "PASSED",
                "profile": me_user.to_safe_summary(),
                "own_history": {
                    "orders_total_count": orders_conn["totalCount"],
                    "checkouts_total_count": checkouts_conn["totalCount"],
                },
                "lifecycle": {
                    "login": {"status": "PASSED", "has_refresh_token": login1.refresh_token is not None},
                    "token_verify": verify_check,
                    "token_refresh": {"status": "PASSED", "new_token_issued": True},
                    "tokens_deactivate_all": {"status": "PASSED"},
                    "revocation": revocation_check,
                    "relogin": {"status": "PASSED", "same_user_id": same_user_id},
                    "final_logout": {"status": "PASSED"},
                },
                "negative_checks": {
                    "orders": orders_denied,
                    "warehouses": warehouses_denied,
                    "channels": channels_denied,
                    "foreign_order": foreign_order_check,
                },
            }
            return summary, login1.user.user_id
        finally:
            if not deactivated and active_token:
                self._best_effort_deactivate(active_token)

    def run_picker_checks(self, buyer_user_id: str) -> tuple[dict[str, Any], list[str]]:
        if self._config.picker is None:
            blocked_summary = {
                "status": "BLOCKED",
                "reason": (
                    f"{ENV_PICKER_EMAIL} and {ENV_PICKER_PASSWORD} are not provided; "
                    "staff verification is blocked and never falls back to owner account."
                ),
                "warehouse_isolation_status": "UNVERIFIED_PICKER_BLOCKED",
                "warehouse_isolation_risk": None,
                "channels_with_multiple_warehouses": [],
            }
            if self._config.require_picker:
                raise ProbeError(
                    ErrorCode.PICKER_BLOCKED,
                    "Picker verification was required (--require-picker) but picker credentials are not configured.",
                    {"picker_status": "BLOCKED"},
                )
            return blocked_summary, ["PICKER_BLOCKED"]

        active_token: str | None = None
        deactivated = False
        warnings: list[str] = []
        try:
            login1 = self._token_create("picker", self._config.picker)
            active_token = login1.access_token
            distinct_from_buyer = login1.user.user_id != buyer_user_id
            if not distinct_from_buyer:
                raise ProbeError(
                    ErrorCode.ISOLATION_VIOLATION,
                    "Picker credentials resolved to the same user id as buyer.",
                )

            me_res = self._call("SessionProbeStaffMe", QUERY_STAFF_ME, access_token=login1.access_token)
            if me_res.error_count > 0 or me_res.data is None or not isinstance(me_res.data.get("me"), dict):
                raise ProbeError(
                    ErrorCode.AUTH_CONTRACT_ERROR,
                    "Authenticated picker 'me' query failed or returned null.",
                    {"error_codes": list(me_res.error_codes)},
                )
            me_user = _parse_user(me_res.data["me"], self._secrets)
            if not me_user.is_staff or not me_user.is_active:
                raise ProbeError(
                    ErrorCode.AUTH_CONTRACT_ERROR,
                    "Picker account must have isStaff=true and isActive=true.",
                    {"is_staff": me_user.is_staff, "is_active": me_user.is_active},
                )

            verify_check = self._token_verify("picker", login1.access_token, login1.user.user_id)
            refreshed_token = self._token_refresh("picker", login1.refresh_token, login1.user.user_id)
            active_token = refreshed_token

            channel_warehouses, channels_meta = self._inspect_picker_channels(refreshed_token)
            visible_warehouse_ids, warehouses_meta = self._inspect_picker_warehouses(
                refreshed_token,
                expect_allowed=me_user.has_manage_orders,
            )
            orders_meta, order_warehouses_by_channel = self._inspect_picker_orders(
                refreshed_token,
                me_user=me_user,
            )
            secondary_channel_check = self._inspect_picker_secondary_channel(
                refreshed_token,
                me_user=me_user,
            )

            isolation = self._evaluate_warehouse_isolation(
                accessible_channels=me_user.accessible_channel_slugs,
                channel_warehouses=channel_warehouses,
                visible_warehouse_ids=visible_warehouse_ids,
                order_warehouses_by_channel=order_warehouses_by_channel,
            )
            if isolation["warehouse_isolation_risk"]:
                warnings.append("MULTI_WAREHOUSE_SAME_CHANNEL_RISK")

            self._tokens_deactivate_all("picker", refreshed_token)
            deactivated = True
            revocation_check = self._verify_revocation("picker", refreshed_token, login1.refresh_token)

            login2 = self._token_create("picker", self._config.picker)
            deactivated = False
            active_token = login2.access_token
            same_user_id = login2.user.user_id == login1.user.user_id
            if not same_user_id:
                raise ProbeError(
                    ErrorCode.AUTH_CONTRACT_ERROR,
                    "Picker re-login returned a different user id.",
                )

            self._tokens_deactivate_all("picker", login2.access_token)
            deactivated = True
            active_token = None

            if isolation["warehouse_isolation_risk"] and self._config.fail_on_warehouse_risk:
                raise ProbeError(
                    ErrorCode.WAREHOUSE_ISOLATION_RISK,
                    "Picker has visibility across multiple warehouses within a single channel.",
                    {
                        "channels_with_multiple_warehouses": isolation["channels_with_multiple_warehouses"],
                        "warehouses_per_accessible_channel": isolation["warehouses_per_accessible_channel"],
                    },
                )

            summary = {
                "status": "PASSED",
                "distinct_from_buyer": distinct_from_buyer,
                "profile": me_user.to_safe_summary(),
                "lifecycle": {
                    "login": {"status": "PASSED", "has_refresh_token": login1.refresh_token is not None},
                    "token_verify": verify_check,
                    "token_refresh": {"status": "PASSED", "new_token_issued": True},
                    "tokens_deactivate_all": {"status": "PASSED"},
                    "revocation": revocation_check,
                    "relogin": {"status": "PASSED", "same_user_id": same_user_id},
                    "final_logout": {"status": "PASSED"},
                },
                "access_checks": {
                    "channels": channels_meta,
                    "warehouses": warehouses_meta,
                    "orders": orders_meta,
                    "secondary_channel_orders": secondary_channel_check,
                },
                "warehouse_isolation_status": isolation["warehouse_isolation_status"],
                "warehouse_isolation_risk": isolation["warehouse_isolation_risk"],
                "channels_with_multiple_warehouses": isolation["channels_with_multiple_warehouses"],
                "warehouses_per_accessible_channel": isolation["warehouses_per_accessible_channel"],
            }
            return summary, warnings
        finally:
            if not deactivated and active_token:
                self._best_effort_deactivate(active_token)

    def _inspect_picker_channels(
        self,
        access_token: str,
    ) -> tuple[dict[str, set[str]], dict[str, Any]]:
        res = self._call("SessionProbePickerChannels", QUERY_PICKER_CHANNELS, access_token=access_token)
        if res.error_count > 0 or res.data is None or not isinstance(res.data.get("channels"), list):
            raise ProbeError(
                ErrorCode.AUTH_CONTRACT_ERROR,
                "Picker 'channels' query failed unexpectedly.",
                {"error_codes": list(res.error_codes)},
            )
        mapping: dict[str, set[str]] = {}
        for ch in res.data["channels"]:
            if not isinstance(ch, dict) or not isinstance(ch.get("slug"), str):
                continue
            slug = ch["slug"].strip()
            wh_ids: set[str] = set()
            for wh in ch.get("warehouses") or []:
                if isinstance(wh, dict) and isinstance(wh.get("id"), str) and wh["id"].strip():
                    wh_ids.add(wh["id"].strip())
            mapping[slug] = wh_ids
        return mapping, {"status": "ALLOWED", "channel_count": len(mapping), "channel_slugs": sorted(mapping)}

    def _inspect_picker_warehouses(
        self,
        access_token: str,
        *,
        expect_allowed: bool,
    ) -> tuple[set[str], dict[str, Any]]:
        res = self._call(
            "SessionProbePickerWarehouses",
            QUERY_PICKER_WAREHOUSES,
            access_token=access_token,
            allow_non_200=True,
        )
        warehouses_conn = res.data.get("warehouses") if res.data is not None else None
        if warehouses_conn is None:
            if expect_allowed:
                raise ProbeError(
                    ErrorCode.AUTH_CONTRACT_ERROR,
                    "Picker with MANAGE_ORDERS could not read 'warehouses'.",
                    {"error_codes": list(res.error_codes)},
                )
            return set(), {"status": "DENIED", "visible_warehouse_count": 0, "error_codes": list(res.error_codes)}

        edges = warehouses_conn.get("edges") if isinstance(warehouses_conn, dict) else None
        wh_ids: set[str] = set()
        if isinstance(edges, list):
            for edge in edges:
                node = edge.get("node") if isinstance(edge, dict) else None
                if isinstance(node, dict) and isinstance(node.get("id"), str) and node["id"].strip():
                    wh_ids.add(node["id"].strip())
        return wh_ids, {"status": "ALLOWED", "visible_warehouse_count": len(wh_ids)}

    def _inspect_picker_orders(
        self,
        access_token: str,
        *,
        me_user: ParsedUser,
    ) -> tuple[dict[str, Any], dict[str, set[str]]]:
        res = self._call(
            "SessionProbePickerOrders",
            QUERY_PICKER_ORDERS,
            access_token=access_token,
            allow_non_200=True,
        )
        orders_conn = res.data.get("orders") if res.data is not None else None
        if orders_conn is None:
            if me_user.has_manage_orders:
                raise ProbeError(
                    ErrorCode.AUTH_CONTRACT_ERROR,
                    "Picker with MANAGE_ORDERS was denied access to 'orders'.",
                    {"error_codes": list(res.error_codes)},
                )
            return (
                {"status": "DENIED", "error_codes": list(res.error_codes)},
                {},
            )

        if not me_user.has_manage_orders:
            raise ProbeError(
                ErrorCode.ISOLATION_VIOLATION,
                "Staff user without MANAGE_ORDERS received non-null 'orders' data.",
            )

        allowed_channels = set(me_user.accessible_channel_slugs)
        observed_channels: set[str] = set()
        warehouses_by_channel: dict[str, set[str]] = {}
        edges = orders_conn.get("edges") if isinstance(orders_conn, dict) else []
        for edge in edges if isinstance(edges, list) else []:
            node = edge.get("node") if isinstance(edge, dict) else None
            if not isinstance(node, dict):
                continue
            ch_obj = node.get("channel")
            ch_slug = ch_obj.get("slug").strip() if isinstance(ch_obj, dict) and isinstance(ch_obj.get("slug"), str) else None
            if ch_slug:
                observed_channels.add(ch_slug)
                if allowed_channels and ch_slug not in allowed_channels:
                    raise ProbeError(
                        ErrorCode.CHANNEL_ISOLATION_VIOLATION,
                        "Picker received an order from a channel outside accessibleChannels.",
                        {
                            "unexpected_channel": ch_slug,
                            "accessible_channels": sorted(allowed_channels),
                        },
                    )
            delivery = node.get("deliveryMethod")
            if (
                ch_slug
                and isinstance(delivery, dict)
                and delivery.get("__typename") == "Warehouse"
                and isinstance(delivery.get("id"), str)
                and delivery["id"].strip()
            ):
                warehouses_by_channel.setdefault(ch_slug, set()).add(delivery["id"].strip())

        total_count = orders_conn.get("totalCount") if isinstance(orders_conn, dict) else None
        return (
            {
                "status": "ALLOWED",
                "total_count": total_count if isinstance(total_count, int) else len(edges or []),
                "sampled_order_count": len(edges) if isinstance(edges, list) else 0,
                "observed_channels": sorted(observed_channels),
            },
            warehouses_by_channel,
        )

    def _inspect_picker_secondary_channel(
        self,
        access_token: str,
        *,
        me_user: ParsedUser,
    ) -> dict[str, Any]:
        secondary = self._config.secondary_channel_slug
        if secondary is None:
            return {"status": "SKIPPED", "reason": f"{ENV_SECONDARY_CHANNEL_SLUG} is not set"}
        if secondary in set(me_user.accessible_channel_slugs):
            return {
                "status": "IN_ACCESSIBLE_CHANNELS",
                "channel_slug": secondary,
            }
        res = self._call(
            "SessionProbePickerChannelOrders",
            QUERY_PICKER_CHANNEL_ORDERS,
            {"channel": secondary},
            access_token=access_token,
            allow_non_200=True,
        )
        orders_conn = res.data.get("orders") if res.data is not None else None
        edges = orders_conn.get("edges") if isinstance(orders_conn, dict) else None
        if isinstance(edges, list) and len(edges) > 0:
            raise ProbeError(
                ErrorCode.CHANNEL_ISOLATION_VIOLATION,
                "Picker read orders from secondary channel outside accessibleChannels.",
                {"channel_slug": secondary, "returned_order_count": len(edges)},
            )
        return {
            "status": "RESTRICTED",
            "channel_slug": secondary,
            "error_codes": list(res.error_codes),
        }

    def _evaluate_warehouse_isolation(
        self,
        *,
        accessible_channels: tuple[str, ...],
        channel_warehouses: dict[str, set[str]],
        visible_warehouse_ids: set[str],
        order_warehouses_by_channel: dict[str, set[str]],
    ) -> dict[str, Any]:
        warehouses_per_channel: dict[str, int] = {}
        multi_warehouse_channels: list[str] = []

        target_channels = list(accessible_channels) or sorted(channel_warehouses)
        for slug in target_channels:
            linked = set(channel_warehouses.get(slug, set()))
            if visible_warehouse_ids and linked:
                effective = linked & visible_warehouse_ids
            else:
                effective = linked
            effective |= order_warehouses_by_channel.get(slug, set())
            if len(target_channels) == 1 and len(visible_warehouse_ids) > len(effective):
                effective |= visible_warehouse_ids
            warehouses_per_channel[slug] = len(effective)
            if len(effective) > 1:
                multi_warehouse_channels.append(slug)

        risk = len(multi_warehouse_channels) > 0
        status = (
            "RISK_MULTI_WAREHOUSE_IN_SAME_CHANNEL"
            if risk
            else "UNCONFIRMED_SINGLE_OR_ZERO_WAREHOUSE"
        )
        return {
            "warehouse_isolation_risk": risk,
            "warehouse_isolation_status": status,
            "channels_with_multiple_warehouses": sorted(multi_warehouse_channels),
            "warehouses_per_accessible_channel": warehouses_per_channel,
        }


def run_probe(
    config: SessionProbeConfig,
    transport: GraphQLTransport | None = None,
    *,
    secrets: SecretRegistry | None = None,
) -> tuple[SessionProbeReport, SecretRegistry]:
    active_transport = transport if transport is not None else UrllibSessionTransport()
    active_secrets = secrets if secrets is not None else SecretRegistry()
    active_secrets.register(config.buyer.email)
    active_secrets.register(config.buyer.password)
    if config.picker is not None:
        active_secrets.register(config.picker.email)
        active_secrets.register(config.picker.password)
    active_secrets.register(config.foreign_order_id)

    runner = _SessionProbeRunner(config, active_transport, active_secrets)
    anonymous = runner.run_anonymous_checks()
    buyer, buyer_user_id = runner.run_buyer_checks()
    picker, warnings = runner.run_picker_checks(buyer_user_id)

    foreign_status = buyer["negative_checks"]["foreign_order"]["status"]
    boundary_summary = {
        "saleor_permission_scope": "channel",
        "warehouse_isolation_confirmed": False,
        "picker_status": picker["status"],
        "foreign_order_check_status": foreign_status,
        "warehouse_isolation_risk": picker.get("warehouse_isolation_risk"),
    }

    report = SessionProbeReport(
        endpoint=sanitize_endpoint_url(config.graphql_url),
        anonymous=anonymous,
        buyer=buyer,
        picker=picker,
        boundary_summary=boundary_summary,
        warnings=warnings,
    )
    return report, active_secrets


def format_report_text(report: SessionProbeReport) -> str:
    data = report.to_anonymized_dict()
    buyer = data["buyer"]
    picker = data["picker"]
    lines = [
        "STATUS: OK",
        f"ENDPOINT: {data['endpoint']}",
        f"ANONYMOUS: {data['anonymous']['status']} (auth_header_absent={data['anonymous']['auth_header_absent_verified']})",
        (
            f"BUYER: {buyer['status']} role={buyer['profile']['resolved_role']} "
            f"perms={buyer['profile']['permission_count']} "
            f"orders_total={buyer['own_history']['orders_total_count']} "
            f"relogin_same_user={buyer['lifecycle']['relogin']['same_user_id']} "
            f"foreign_order={buyer['negative_checks']['foreign_order']['status']}"
        ),
        (
            f"PICKER: {picker['status']} "
            f"warehouse_isolation_status={picker['warehouse_isolation_status']} "
            f"warehouse_isolation_risk={picker['warehouse_isolation_risk']}"
        ),
        f"WARNINGS: {', '.join(data['warnings']) if data['warnings'] else 'none'}",
    ]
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


def _emit_checked(stream: Any, content: str, secrets: SecretRegistry) -> None:
    secrets.assert_clean(content)
    stream.write(content)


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

    guard = SecretRegistry()
    for secret_env in (
        ENV_BUYER_EMAIL,
        ENV_BUYER_PASSWORD,
        ENV_PICKER_EMAIL,
        ENV_PICKER_PASSWORD,
        ENV_FOREIGN_ORDER_ID,
    ):
        guard.register(active_env.get(secret_env))

    try:
        config = load_config(active_env, active_argv)
    except SystemExit as exc:
        return int(exc.code) if isinstance(exc.code, int) else EXIT_CONFIG_ERROR
    except ConfigError as exc:
        payload = json.dumps(
            _format_error_payload(exc.code, exc.message, exc.details),
            ensure_ascii=False,
        ) + "\n"
        _emit_checked(err, payload, guard)
        return EXIT_CONFIG_ERROR

    try:
        report, secrets = run_probe(config, transport=transport, secrets=guard)
    except ProbeError as exc:
        payload = json.dumps(
            _format_error_payload(exc.code, exc.message, exc.details),
            ensure_ascii=False,
        ) + "\n"
        try:
            _emit_checked(err, payload, guard)
        except ProbeError as leak_exc:
            fallback = json.dumps(
                _format_error_payload(leak_exc.code, leak_exc.message, {}),
                ensure_ascii=False,
            ) + "\n"
            err.write(fallback)
        return EXIT_CONTRACT_ERROR

    if config.output_format == "text":
        rendered = format_report_text(report) + "\n"
    else:
        rendered = json.dumps(report.to_anonymized_dict(), ensure_ascii=False, indent=2) + "\n"

    try:
        _emit_checked(out, rendered, secrets)
    except ProbeError as exc:
        fallback = json.dumps(
            _format_error_payload(exc.code, exc.message, {}),
            ensure_ascii=False,
        ) + "\n"
        err.write(fallback)
        return EXIT_CONTRACT_ERROR

    return EXIT_OK


if __name__ == "__main__":
    raise SystemExit(main())

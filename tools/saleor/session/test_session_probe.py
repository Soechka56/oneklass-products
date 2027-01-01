#!/usr/bin/env python3
"""Offline unit tests for Saleor session and RBAC matrix CLI probe (A3)."""

from __future__ import annotations

import io
import json
from pathlib import Path
import sys
import unittest
from unittest import mock
import urllib.error
import urllib.request

_THIS_DIR = str(Path(__file__).resolve().parent)
if _THIS_DIR not in sys.path:
    sys.path.insert(0, _THIS_DIR)

import session_probe as sp  # noqa: E402


TEST_URL = "https://session-stub.example.test/graphql/"

CANARY_BUYER_EMAIL = "canary.buyer.a3@example.test"
CANARY_BUYER_PASS = "BuyerCanarySecret!2027"
CANARY_PICKER_EMAIL = "canary.picker.a3@example.test"
CANARY_PICKER_PASS = "PickerCanarySecret!2027"
CANARY_FOREIGN_ORDER_ID = "T3JkZXI6OTk5OTk="
CANARY_COOKIE = "sessionid=super-secret-cookie-canary-9876"


def _json_response(
    payload: object,
    status_code: int = 200,
    headers: tuple[tuple[str, str], ...] = (),
) -> sp.TransportResponse:
    return sp.TransportResponse(
        status_code=status_code,
        body_bytes=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
        headers=headers,
    )


class FakeSaleorServer:
    """In-memory deterministic Saleor GraphQL stub simulating auth and RBAC boundaries."""

    def __init__(
        self,
        *,
        buyer_sees_orders: bool = False,
        buyer_sees_foreign_order: bool = False,
        anon_sees_orders: bool = False,
        revoke_access_broken: bool = False,
        revoke_refresh_broken: bool = False,
        picker_warehouses_in_default_channel: list[tuple[str, str]] | None = None,
        picker_order_channels: list[tuple[str, str | None]] | None = None,
        picker_same_user_as_buyer: bool = False,
    ) -> None:
        self.buyer_sees_orders = buyer_sees_orders
        self.buyer_sees_foreign_order = buyer_sees_foreign_order
        self.anon_sees_orders = anon_sees_orders
        self.revoke_access_broken = revoke_access_broken
        self.revoke_refresh_broken = revoke_refresh_broken
        self.picker_warehouses_in_default_channel = (
            picker_warehouses_in_default_channel
            if picker_warehouses_in_default_channel is not None
            else [("V2FyZWhvdXNlOjE=", "store-1")]
        )
        self.picker_order_channels = (
            picker_order_channels
            if picker_order_channels is not None
            else [("default-channel", "V2FyZWhvdXNlOjE=")]
        )
        self.picker_same_user_as_buyer = picker_same_user_as_buyer

        self.buyer_user_id = "VXNlcjoxMDAx"
        self.picker_user_id = self.buyer_user_id if picker_same_user_as_buyer else "VXNlcjoyMDAy"

        self._token_counter = 0
        self._active_access: dict[str, str] = {}
        self._active_refresh: dict[str, str] = {}
        self.issued_secrets: list[str] = [
            CANARY_BUYER_EMAIL,
            CANARY_BUYER_PASS,
            CANARY_PICKER_EMAIL,
            CANARY_PICKER_PASS,
            CANARY_FOREIGN_ORDER_ID,
            CANARY_COOKIE,
            self.buyer_user_id,
            self.picker_user_id,
        ]
        self.requests: list[tuple[str, str | None]] = []

    def _mint_jwt(self, actor: str, kind: str) -> str:
        self._token_counter += 1
        token = f"eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ7YWN0b3J9In0.{actor}{kind}Sig{self._token_counter:04d}"
        self.issued_secrets.append(token)
        return token

    def _buyer_user_obj(self) -> dict[str, object]:
        return {
            "id": self.buyer_user_id,
            "isStaff": False,
            "isActive": True,
            "userPermissions": [],
            "accessibleChannels": [],
            "permissionGroups": [],
        }

    def _picker_user_obj(self) -> dict[str, object]:
        return {
            "id": self.picker_user_id,
            "isStaff": True,
            "isActive": True,
            "userPermissions": [{"code": "MANAGE_ORDERS", "name": "Manage orders."}],
            "accessibleChannels": [
                {
                    "slug": "default-channel",
                    "name": "Default Channel",
                    "currencyCode": "USD",
                }
            ],
            "permissionGroups": [{"name": "OneKlass Picker"}],
        }

    def _resolve_actor(self, auth_header: str | None) -> tuple[str | None, bool]:
        if not auth_header:
            return None, False
        if not auth_header.startswith("Bearer "):
            return None, True
        token = auth_header[len("Bearer ") :]
        actor = self._active_access.get(token)
        if actor is not None:
            return actor, False
        return None, True

    def send(
        self,
        request: urllib.request.Request,
        timeout_seconds: float,
    ) -> sp.TransportResponse:
        del timeout_seconds
        raw_body = request.data or b"{}"
        payload = json.loads(raw_body.decode("utf-8"))
        op_name = payload.get("operationName", "")
        variables = payload.get("variables") or {}
        auth_header = request.get_header("Authorization")
        self.requests.append((op_name, auth_header))

        if op_name == "SessionProbeTokenCreate":
            return self._handle_token_create(variables)
        if op_name == "SessionProbeTokenVerify":
            return self._handle_token_verify(variables)
        if op_name == "SessionProbeTokenRefresh":
            return self._handle_token_refresh(variables)

        actor, invalid_token = self._resolve_actor(auth_header)
        if invalid_token:
            if op_name == "SessionProbeRevokedMe" and self.revoke_access_broken:
                return _json_response({"data": {"me": {"id": self.buyer_user_id}}})
            return _json_response(
                {
                    "data": {"me": None} if "Me" in op_name else None,
                    "errors": [
                        {
                            "message": "Invalid token",
                            "extensions": {"exception": {"code": "InvalidTokenError"}},
                        }
                    ],
                }
            )

        if op_name == "SessionProbeTokensDeactivateAll":
            return self._handle_deactivate_all(actor)
        if op_name == "SessionProbeAnonymousMe":
            return _json_response({"data": {"me": None}})
        if op_name == "SessionProbeRevokedMe":
            return _json_response({"data": {"me": {"id": self.buyer_user_id if actor == "buyer" else self.picker_user_id}}})
        if op_name == "SessionProbeBuyerMe":
            user = self._buyer_user_obj()
            user["orders"] = {"totalCount": 0}
            user["checkouts"] = {"totalCount": 0}
            return _json_response({"data": {"me": user}})
        if op_name == "SessionProbeStaffMe":
            return _json_response({"data": {"me": self._picker_user_obj()}})
        if op_name == "SessionProbeOrdersBoundary":
            return self._handle_orders_boundary(actor)
        if op_name == "SessionProbeWarehousesBoundary":
            return self._permission_denied("warehouses", "MANAGE_PRODUCTS, MANAGE_ORDERS, MANAGE_SHIPPING")
        if op_name == "SessionProbeChannelsBoundary":
            return self._permission_denied("channels", "AUTHENTICATED_APP, AUTHENTICATED_STAFF_USER")
        if op_name == "SessionProbeForeignOrder":
            if self.buyer_sees_foreign_order:
                return _json_response({"data": {"order": {"id": CANARY_FOREIGN_ORDER_ID, "status": "UNFULFILLED"}}})
            return self._permission_denied("order", "MANAGE_ORDERS")
        if op_name == "SessionProbePickerChannels":
            return self._handle_picker_channels()
        if op_name == "SessionProbePickerWarehouses":
            return self._handle_picker_warehouses()
        if op_name == "SessionProbePickerOrders":
            return self._handle_picker_orders()
        if op_name == "SessionProbePickerChannelOrders":
            return self._permission_denied("orders", "MANAGE_ORDERS")

        raise AssertionError(f"Unhandled operation: {op_name}")

    def _permission_denied(self, field_name: str, needed: str) -> sp.TransportResponse:
        return _json_response(
            {
                "data": {field_name: None},
                "errors": [
                    {
                        "message": f"You need one of the following permissions: {needed}",
                        "path": [field_name],
                        "extensions": {"exception": {"code": "PermissionDenied"}},
                    }
                ],
            }
        )

    def _handle_token_create(self, variables: dict[str, object]) -> sp.TransportResponse:
        email = variables.get("email")
        password = variables.get("password")
        if email == CANARY_BUYER_EMAIL and password == CANARY_BUYER_PASS:
            actor = "buyer"
            user_obj = self._buyer_user_obj()
        elif email == CANARY_PICKER_EMAIL and password == CANARY_PICKER_PASS:
            actor = "picker"
            user_obj = self._picker_user_obj()
        else:
            return _json_response(
                {
                    "data": {
                        "tokenCreate": {
                            "token": None,
                            "refreshToken": None,
                            "csrfToken": None,
                            "user": None,
                            "errors": [
                                {
                                    "field": "email",
                                    "code": "INVALID_CREDENTIALS",
                                    "message": f"Invalid credentials for {email} with {password}",
                                }
                            ],
                        }
                    }
                }
            )

        access = self._mint_jwt(actor, "Access")
        refresh = self._mint_jwt(actor, "Refresh")
        csrf = f"csrf-secret-{self._token_counter:04d}"
        self.issued_secrets.append(csrf)
        self._active_access[access] = actor
        self._active_refresh[refresh] = actor
        return _json_response(
            {
                "data": {
                    "tokenCreate": {
                        "token": access,
                        "refreshToken": refresh,
                        "csrfToken": csrf,
                        "errors": [],
                        "user": user_obj,
                    }
                }
            },
            headers=(("Set-Cookie", CANARY_COOKIE),),
        )

    def _handle_token_verify(self, variables: dict[str, object]) -> sp.TransportResponse:
        token = str(variables.get("token") or "")
        actor = self._active_access.get(token)
        if actor is None:
            return _json_response(
                {
                    "data": {
                        "tokenVerify": {
                            "isValid": False,
                            "user": None,
                            "errors": [{"field": "token", "code": "JWT_INVALID_TOKEN", "message": "Invalid token"}],
                        }
                    }
                }
            )
        user_obj = self._buyer_user_obj() if actor == "buyer" else self._picker_user_obj()
        return _json_response({"data": {"tokenVerify": {"isValid": True, "user": user_obj, "errors": []}}})

    def _handle_token_refresh(self, variables: dict[str, object]) -> sp.TransportResponse:
        refresh = str(variables.get("refreshToken") or "")
        actor = self._active_refresh.get(refresh)
        if actor is None:
            if self.revoke_refresh_broken:
                leaked = self._mint_jwt("buyer", "Zombie")
                return _json_response({"data": {"tokenRefresh": {"token": leaked, "user": self._buyer_user_obj(), "errors": []}}})
            return _json_response(
                {
                    "data": {
                        "tokenRefresh": {
                            "token": None,
                            "user": None,
                            "errors": [
                                {
                                    "field": "refreshToken",
                                    "code": "JWT_INVALID_TOKEN",
                                    "message": "Invalid refresh token",
                                }
                            ],
                        }
                    }
                }
            )
        new_access = self._mint_jwt(actor, "Refreshed")
        self._active_access[new_access] = actor
        user_obj = self._buyer_user_obj() if actor == "buyer" else self._picker_user_obj()
        return _json_response({"data": {"tokenRefresh": {"token": new_access, "user": user_obj, "errors": []}}})

    def _handle_deactivate_all(self, actor: str | None) -> sp.TransportResponse:
        if actor is None:
            return self._permission_denied("tokensDeactivateAll", "AUTHENTICATED_USER")
        self._active_access = {t: a for t, a in self._active_access.items() if a != actor}
        self._active_refresh = {t: a for t, a in self._active_refresh.items() if a != actor}
        return _json_response({"data": {"tokensDeactivateAll": {"errors": []}}})

    def _handle_orders_boundary(self, actor: str | None) -> sp.TransportResponse:
        if actor is None and self.anon_sees_orders:
            return _json_response({"data": {"orders": {"totalCount": 1, "edges": [{"node": {"id": "T3JkZXI6MQ=="}}]}}})
        if actor == "buyer" and self.buyer_sees_orders:
            return _json_response({"data": {"orders": {"totalCount": 2, "edges": [{"node": {"id": "T3JkZXI6Mg=="}}]}}})
        return self._permission_denied("orders", "MANAGE_ORDERS")

    def _handle_picker_channels(self) -> sp.TransportResponse:
        return _json_response(
            {
                "data": {
                    "channels": [
                        {
                            "slug": "default-channel",
                            "name": "Default Channel",
                            "currencyCode": "USD",
                            "warehouses": [
                                {"id": wh_id, "slug": wh_slug}
                                for wh_id, wh_slug in self.picker_warehouses_in_default_channel
                            ],
                        },
                        {
                            "slug": "channel-pln",
                            "name": "Poland",
                            "currencyCode": "PLN",
                            "warehouses": [{"id": "V2FyZWhvdXNlOjk5", "slug": "pln-warehouse"}],
                        },
                    ]
                }
            }
        )

    def _handle_picker_warehouses(self) -> sp.TransportResponse:
        edges = [
            {"node": {"id": wh_id, "slug": wh_slug}}
            for wh_id, wh_slug in self.picker_warehouses_in_default_channel
        ]
        return _json_response({"data": {"warehouses": {"edges": edges}}})

    def _handle_picker_orders(self) -> sp.TransportResponse:
        edges = []
        for idx, (ch_slug, wh_id) in enumerate(self.picker_order_channels, start=1):
            delivery = {"__typename": "Warehouse", "id": wh_id, "slug": f"wh-{idx}"} if wh_id else None
            edges.append(
                {
                    "node": {
                        "id": f"T3JkZXI6MTAw{idx}",
                        "channel": {"slug": ch_slug},
                        "deliveryMethod": delivery,
                    }
                }
            )
        return _json_response({"data": {"orders": {"totalCount": len(edges), "edges": edges}}})


def _buyer_env(**overrides: str) -> dict[str, str]:
    env = {
        sp.ENV_GRAPHQL_URL: TEST_URL,
        sp.ENV_BUYER_EMAIL: CANARY_BUYER_EMAIL,
        sp.ENV_BUYER_PASSWORD: CANARY_BUYER_PASS,
    }
    env.update(overrides)
    return env


class ConfigAndExitCodeTests(unittest.TestCase):
    def test_missing_url_or_buyer_credentials_returns_exit_2(self) -> None:
        cases = [
            {},
            {sp.ENV_GRAPHQL_URL: TEST_URL},
            {sp.ENV_GRAPHQL_URL: TEST_URL, sp.ENV_BUYER_EMAIL: CANARY_BUYER_EMAIL},
            {sp.ENV_BUYER_EMAIL: CANARY_BUYER_EMAIL, sp.ENV_BUYER_PASSWORD: CANARY_BUYER_PASS},
            {
                sp.ENV_GRAPHQL_URL: "https://user:pass@session-stub.example.test/graphql/",
                sp.ENV_BUYER_EMAIL: CANARY_BUYER_EMAIL,
                sp.ENV_BUYER_PASSWORD: CANARY_BUYER_PASS,
            },
            _buyer_env(**{sp.ENV_PICKER_EMAIL: CANARY_PICKER_EMAIL}),
            _buyer_env(
                **{
                    sp.ENV_CHANNEL_SLUG: "default-channel",
                    sp.ENV_SECONDARY_CHANNEL_SLUG: "default-channel",
                }
            ),
        ]
        for env in cases:
            with self.subTest(keys=sorted(env)):
                out = io.StringIO()
                err = io.StringIO()
                exit_code = sp.main(argv=[], env=env, stdout=out, stderr=err)
                self.assertEqual(exit_code, sp.EXIT_CONFIG_ERROR)
                self.assertEqual(out.getvalue(), "")
                payload = json.loads(err.getvalue())
                self.assertEqual(payload["status"], "error")
                self.assertIn(payload["error"]["code"], ("CONFIG_MISSING", "CONFIG_INVALID"))

    def test_credentials_and_config_repr_never_expose_secrets(self) -> None:
        cfg = sp.load_config(
            _buyer_env(
                **{
                    sp.ENV_PICKER_EMAIL: CANARY_PICKER_EMAIL,
                    sp.ENV_PICKER_PASSWORD: CANARY_PICKER_PASS,
                    sp.ENV_FOREIGN_ORDER_ID: CANARY_FOREIGN_ORDER_ID,
                }
            )
        )
        rendered = repr(cfg) + repr(cfg.buyer) + repr(cfg.picker)
        for secret in (
            CANARY_BUYER_EMAIL,
            CANARY_BUYER_PASS,
            CANARY_PICKER_EMAIL,
            CANARY_PICKER_PASS,
            CANARY_FOREIGN_ORDER_ID,
        ):
            self.assertNotIn(secret, rendered)


class BuyerLifecycleAndPickerBlockedTests(unittest.TestCase):
    def test_full_buyer_pass_with_picker_blocked_returns_exit_0_and_zero_secret_leaks(self) -> None:
        server = FakeSaleorServer()
        out = io.StringIO()
        err = io.StringIO()

        exit_code = sp.main(argv=[], env=_buyer_env(), transport=server, stdout=out, stderr=err)
        self.assertEqual(exit_code, sp.EXIT_OK)
        self.assertEqual(err.getvalue(), "")

        report = json.loads(out.getvalue())
        self.assertEqual(report["status"], "ok")
        self.assertEqual(report["anonymous"]["status"], "PASSED")
        self.assertTrue(report["anonymous"]["auth_header_absent_verified"])
        self.assertEqual(report["buyer"]["status"], "PASSED")
        self.assertEqual(report["buyer"]["profile"]["resolved_role"], "CUSTOMER")
        self.assertEqual(report["buyer"]["profile"]["permission_count"], 0)
        self.assertEqual(report["buyer"]["own_history"]["orders_total_count"], 0)
        self.assertTrue(report["buyer"]["lifecycle"]["relogin"]["same_user_id"])
        self.assertTrue(report["buyer"]["lifecycle"]["revocation"]["old_access_token_rejected"])
        self.assertTrue(report["buyer"]["lifecycle"]["revocation"]["old_refresh_token_rejected"])
        self.assertEqual(report["buyer"]["negative_checks"]["orders"]["status"], "DENIED")
        self.assertEqual(report["buyer"]["negative_checks"]["warehouses"]["status"], "DENIED")
        self.assertEqual(report["buyer"]["negative_checks"]["channels"]["status"], "DENIED")
        self.assertEqual(report["buyer"]["negative_checks"]["foreign_order"]["status"], "BLOCKED")
        self.assertEqual(report["picker"]["status"], "BLOCKED")
        self.assertEqual(report["boundary_summary"]["saleor_permission_scope"], "channel")
        self.assertFalse(report["boundary_summary"]["warehouse_isolation_confirmed"])

        # Canary leak check across stdout and stderr for all credentials, tokens, cookies, and IDs.
        combined = out.getvalue() + err.getvalue()
        for secret in server.issued_secrets:
            self.assertNotIn(secret, combined)
        self.assertIsNone(sp.RAW_JWT_RE.search(combined))
        self.assertIsNone(sp.EMAIL_RE.search(combined))

    def test_require_picker_flag_returns_exit_1_when_picker_is_blocked(self) -> None:
        server = FakeSaleorServer()
        out = io.StringIO()
        err = io.StringIO()

        exit_code = sp.main(
            argv=["--require-picker"],
            env=_buyer_env(),
            transport=server,
            stdout=out,
            stderr=err,
        )
        self.assertEqual(exit_code, sp.EXIT_CONTRACT_ERROR)
        self.assertEqual(out.getvalue(), "")
        payload = json.loads(err.getvalue())
        self.assertEqual(payload["error"]["code"], sp.ErrorCode.PICKER_BLOCKED.value)

    def test_wrong_password_returns_exit_1_without_leaking_email_or_password(self) -> None:
        wrong_password = "TotallyWrongCanaryPassword!999"
        server = FakeSaleorServer()
        out = io.StringIO()
        err = io.StringIO()

        exit_code = sp.main(
            argv=[],
            env=_buyer_env(**{sp.ENV_BUYER_PASSWORD: wrong_password}),
            transport=server,
            stdout=out,
            stderr=err,
        )
        self.assertEqual(exit_code, sp.EXIT_CONTRACT_ERROR)
        self.assertEqual(out.getvalue(), "")
        payload = json.loads(err.getvalue())
        self.assertEqual(payload["error"]["code"], sp.ErrorCode.INVALID_CREDENTIALS.value)
        self.assertIn("INVALID_CREDENTIALS", payload["error"]["details"]["error_codes"])

        combined = out.getvalue() + err.getvalue()
        self.assertNotIn(CANARY_BUYER_EMAIL, combined)
        self.assertNotIn(wrong_password, combined)

    def test_buyer_foreign_order_id_configured_and_denied_passes_without_leaking_order_id(self) -> None:
        server = FakeSaleorServer()
        out = io.StringIO()
        err = io.StringIO()

        exit_code = sp.main(
            argv=["--format", "text"],
            env=_buyer_env(**{sp.ENV_FOREIGN_ORDER_ID: CANARY_FOREIGN_ORDER_ID}),
            transport=server,
            stdout=out,
            stderr=err,
        )
        self.assertEqual(exit_code, sp.EXIT_OK)
        self.assertIn("STATUS: OK", out.getvalue())
        self.assertIn("foreign_order=DENIED", out.getvalue())
        self.assertNotIn(CANARY_FOREIGN_ORDER_ID, out.getvalue())


class ActivePickerAndIsolationDetectionTests(unittest.TestCase):
    def test_active_picker_single_warehouse_passes_with_channel_boundary(self) -> None:
        server = FakeSaleorServer(
            picker_warehouses_in_default_channel=[("V2FyZWhvdXNlOjE=", "store-1")],
            picker_order_channels=[("default-channel", "V2FyZWhvdXNlOjE=")],
        )
        out = io.StringIO()
        err = io.StringIO()

        exit_code = sp.main(
            argv=["--require-picker"],
            env=_buyer_env(
                **{
                    sp.ENV_PICKER_EMAIL: CANARY_PICKER_EMAIL,
                    sp.ENV_PICKER_PASSWORD: CANARY_PICKER_PASS,
                    sp.ENV_CHANNEL_SLUG: "default-channel",
                    sp.ENV_SECONDARY_CHANNEL_SLUG: "channel-pln",
                }
            ),
            transport=server,
            stdout=out,
            stderr=err,
        )
        self.assertEqual(exit_code, sp.EXIT_OK)
        report = json.loads(out.getvalue())
        self.assertEqual(report["picker"]["status"], "PASSED")
        self.assertTrue(report["picker"]["distinct_from_buyer"])
        self.assertEqual(report["picker"]["profile"]["resolved_role"], "EMPLOYEE")
        self.assertTrue(report["picker"]["profile"]["has_manage_orders"])
        self.assertEqual(report["picker"]["profile"]["accessible_channel_slugs"], ["default-channel"])
        self.assertEqual(report["picker"]["profile"]["permission_groups"], ["OneKlass Picker"])
        self.assertFalse(report["picker"]["warehouse_isolation_risk"])
        self.assertEqual(
            report["picker"]["access_checks"]["secondary_channel_orders"]["status"],
            "RESTRICTED",
        )
        self.assertTrue(report["picker"]["lifecycle"]["relogin"]["same_user_id"])

        combined = out.getvalue() + err.getvalue()
        for secret in server.issued_secrets:
            self.assertNotIn(secret, combined)

    def test_picker_seeing_multiple_warehouses_in_same_channel_sets_isolation_risk_and_optional_fail(self) -> None:
        server = FakeSaleorServer(
            picker_warehouses_in_default_channel=[
                ("V2FyZWhvdXNlOjE=", "store-1"),
                ("V2FyZWhvdXNlOjI=", "store-2"),
            ],
            picker_order_channels=[
                ("default-channel", "V2FyZWhvdXNlOjE="),
                ("default-channel", "V2FyZWhvdXNlOjI="),
            ],
        )
        env = _buyer_env(
            **{
                sp.ENV_PICKER_EMAIL: CANARY_PICKER_EMAIL,
                sp.ENV_PICKER_PASSWORD: CANARY_PICKER_PASS,
            }
        )

        # Default mode: reports explicit risk flag & warning cleanly.
        out = io.StringIO()
        err = io.StringIO()
        exit_code = sp.main(argv=["--require-picker"], env=env, transport=server, stdout=out, stderr=err)
        self.assertEqual(exit_code, sp.EXIT_OK)
        report = json.loads(out.getvalue())
        self.assertTrue(report["picker"]["warehouse_isolation_risk"])
        self.assertEqual(
            report["picker"]["warehouse_isolation_status"],
            "RISK_MULTI_WAREHOUSE_IN_SAME_CHANNEL",
        )
        self.assertEqual(report["picker"]["channels_with_multiple_warehouses"], ["default-channel"])
        self.assertIn("MULTI_WAREHOUSE_SAME_CHANNEL_RISK", report["warnings"])

        # Strict mode (--fail-on-warehouse-risk): fails with exit 1.
        out_strict = io.StringIO()
        err_strict = io.StringIO()
        strict_exit = sp.main(
            argv=["--require-picker", "--fail-on-warehouse-risk"],
            env=env,
            transport=server,
            stdout=out_strict,
            stderr=err_strict,
        )
        self.assertEqual(strict_exit, sp.EXIT_CONTRACT_ERROR)
        err_payload = json.loads(err_strict.getvalue())
        self.assertEqual(err_payload["error"]["code"], sp.ErrorCode.WAREHOUSE_ISOLATION_RISK.value)

    def test_buyer_receiving_orders_data_fails_with_isolation_violation_exit_1(self) -> None:
        server = FakeSaleorServer(buyer_sees_orders=True)
        out = io.StringIO()
        err = io.StringIO()

        exit_code = sp.main(argv=[], env=_buyer_env(), transport=server, stdout=out, stderr=err)
        self.assertEqual(exit_code, sp.EXIT_CONTRACT_ERROR)
        payload = json.loads(err.getvalue())
        self.assertEqual(payload["error"]["code"], sp.ErrorCode.ISOLATION_VIOLATION.value)
        self.assertEqual(payload["error"]["details"]["actor"], "buyer")
        self.assertEqual(payload["error"]["details"]["field"], "orders")

        combined = out.getvalue() + err.getvalue()
        for secret in server.issued_secrets:
            self.assertNotIn(secret, combined)

    def test_buyer_receiving_foreign_order_fails_with_isolation_violation_exit_1(self) -> None:
        server = FakeSaleorServer(buyer_sees_foreign_order=True)
        out = io.StringIO()
        err = io.StringIO()

        exit_code = sp.main(
            argv=[],
            env=_buyer_env(**{sp.ENV_FOREIGN_ORDER_ID: CANARY_FOREIGN_ORDER_ID}),
            transport=server,
            stdout=out,
            stderr=err,
        )
        self.assertEqual(exit_code, sp.EXIT_CONTRACT_ERROR)
        payload = json.loads(err.getvalue())
        self.assertEqual(payload["error"]["code"], sp.ErrorCode.ISOLATION_VIOLATION.value)
        self.assertNotIn(CANARY_FOREIGN_ORDER_ID, err.getvalue())

    def test_picker_receiving_order_outside_accessible_channels_fails_exit_1(self) -> None:
        server = FakeSaleorServer(
            picker_order_channels=[("channel-pln", "V2FyZWhvdXNlOjk5")],
        )
        out = io.StringIO()
        err = io.StringIO()

        exit_code = sp.main(
            argv=[],
            env=_buyer_env(
                **{
                    sp.ENV_PICKER_EMAIL: CANARY_PICKER_EMAIL,
                    sp.ENV_PICKER_PASSWORD: CANARY_PICKER_PASS,
                }
            ),
            transport=server,
            stdout=out,
            stderr=err,
        )
        self.assertEqual(exit_code, sp.EXIT_CONTRACT_ERROR)
        payload = json.loads(err.getvalue())
        self.assertEqual(payload["error"]["code"], sp.ErrorCode.CHANNEL_ISOLATION_VIOLATION.value)

    def test_broken_revocation_on_access_or_refresh_token_fails_exit_1(self) -> None:
        for kwargs in ({"revoke_access_broken": True}, {"revoke_refresh_broken": True}):
            with self.subTest(**kwargs):
                server = FakeSaleorServer(**kwargs)
                out = io.StringIO()
                err = io.StringIO()
                exit_code = sp.main(argv=[], env=_buyer_env(), transport=server, stdout=out, stderr=err)
                self.assertEqual(exit_code, sp.EXIT_CONTRACT_ERROR)
                payload = json.loads(err.getvalue())
                self.assertEqual(payload["error"]["code"], sp.ErrorCode.REVOCATION_FAILED.value)


class TransportSecurityAndGuardTests(unittest.TestCase):
    def test_urllib_transport_blocks_redirects_and_classifies_timeout(self) -> None:
        transport = sp.UrllibSessionTransport()
        req = sp.build_graphql_request(
            TEST_URL,
            "SessionProbeBuyerMe",
            sp.QUERY_BUYER_ME,
            access_token="eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ0In0.sig1234",
        )
        with mock.patch.object(
            transport._opener,
            "open",
            side_effect=urllib.error.URLError(TimeoutError("timed out")),
        ):
            with self.assertRaises(sp.ProbeError) as ctx:
                transport.send(req, timeout_seconds=3.0)
        self.assertEqual(ctx.exception.code, sp.ErrorCode.TIMEOUT_ERROR)

        redirect_handler = sp._NoRedirectHandler()
        with self.assertRaises(sp.ProbeError) as ctx:
            redirect_handler.redirect_request(req, None, 307, "Temporary Redirect", {}, "https://evil.example/")
        self.assertEqual(ctx.exception.code, sp.ErrorCode.REDIRECT_BLOCKED)

    def test_secret_registry_guard_blocks_accidental_token_or_email_emission(self) -> None:
        registry = sp.SecretRegistry()
        registry.register(CANARY_BUYER_PASS)
        with self.assertRaises(sp.ProbeError) as ctx:
            registry.assert_clean(f"leaked {CANARY_BUYER_PASS}")
        self.assertEqual(ctx.exception.code, sp.ErrorCode.SECRET_LEAK_GUARD)

        with self.assertRaises(sp.ProbeError) as ctx:
            registry.assert_clean("leaked eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4In0.abcdef12345")
        self.assertEqual(ctx.exception.code, sp.ErrorCode.SECRET_LEAK_GUARD)

        with self.assertRaises(sp.ProbeError) as ctx:
            registry.assert_clean("leaked buyer@example.test")
        self.assertEqual(ctx.exception.code, sp.ErrorCode.SECRET_LEAK_GUARD)

    def test_anonymous_receiving_orders_fails_and_picker_same_user_as_buyer_fails(self) -> None:
        anon_leak = FakeSaleorServer(anon_sees_orders=True)
        out = io.StringIO()
        err = io.StringIO()
        self.assertEqual(sp.main(argv=[], env=_buyer_env(), transport=anon_leak, stdout=out, stderr=err), sp.EXIT_CONTRACT_ERROR)
        self.assertEqual(json.loads(err.getvalue())["error"]["code"], sp.ErrorCode.ISOLATION_VIOLATION.value)

        same_user = FakeSaleorServer(picker_same_user_as_buyer=True)
        out2 = io.StringIO()
        err2 = io.StringIO()
        exit_code = sp.main(
            argv=[],
            env=_buyer_env(
                **{
                    sp.ENV_PICKER_EMAIL: CANARY_PICKER_EMAIL,
                    sp.ENV_PICKER_PASSWORD: CANARY_PICKER_PASS,
                }
            ),
            transport=same_user,
            stdout=out2,
            stderr=err2,
        )
        self.assertEqual(exit_code, sp.EXIT_CONTRACT_ERROR)
        self.assertEqual(json.loads(err2.getvalue())["error"]["code"], sp.ErrorCode.ISOLATION_VIOLATION.value)

    def test_request_header_guard_rejects_cookie_and_anon_authorization(self) -> None:
        req_with_auth = urllib.request.Request(
            TEST_URL,
            data=b"{}",
            headers={"Authorization": "Bearer forbidden"},
            method="POST",
        )
        with self.assertRaises(sp.ProbeError) as ctx:
            sp.assert_request_headers(req_with_auth, expect_auth=False)
        self.assertEqual(ctx.exception.code, sp.ErrorCode.FORBIDDEN_AUTH_HEADER)

        req_with_cookie = urllib.request.Request(
            TEST_URL,
            data=b"{}",
            headers={"Authorization": "Bearer ok", "Cookie": CANARY_COOKIE},
            method="POST",
        )
        with self.assertRaises(sp.ProbeError) as ctx:
            sp.assert_request_headers(req_with_cookie, expect_auth=True)
        self.assertEqual(ctx.exception.code, sp.ErrorCode.FORBIDDEN_AUTH_HEADER)


if __name__ == "__main__":
    unittest.main()

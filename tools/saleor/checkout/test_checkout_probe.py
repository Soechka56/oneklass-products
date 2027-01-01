#!/usr/bin/env python3
"""Offline unit tests for Saleor checkout contract probe (zero network calls)."""

from __future__ import annotations

from collections.abc import Callable
from decimal import Decimal
import io
import json
import os
from pathlib import Path
import stat
import sys
import tempfile
import unittest
from unittest import mock
import urllib.error
import urllib.request

# Ensure sibling module import works regardless of unittest invocation working directory.
_THIS_DIR = str(Path(__file__).resolve().parent)
if _THIS_DIR not in sys.path:
    sys.path.insert(0, _THIS_DIR)

import checkout_probe as cp  # noqa: E402


TEST_URL = "https://checkout-stub.example.test/graphql/"
TEST_CHANNEL = "default-channel"
TEST_VARIANT_ID = "UHJvZHVjdFZhcmlhbnQ6Mzg0"
TEST_BUYER_ID = "VXNlcjo1MDE="
TEST_CHECKOUT_ID = "Q2hlY2tvdXQ6Y2hlY2tvdXQtZHJhZnQtMQ=="
TEST_LINE_ID = "Q2hlY2tvdXRMaW5lOjEwMQ=="

CANARY_EMAIL = "canary.buyer+secret@example.test"
CANARY_PASSWORD = "CANARY_SUPER_SECRET_PASS_42!"
CANARY_JWT = "eyJhbGciOiJIUzI1NiJ9.CANARY_ACCESS_JWT_TOKEN.sig"
CANARY_REFRESH = "eyJhbGciOiJIUzI1NiJ9.CANARY_REFRESH_JWT_TOKEN.sig"
CANARY_CHECKOUT_TOKEN = "11111111-2222-3333-4444-CANARYTOKEN9"


def _json_response(payload: object, status_code: int = 200) -> cp.TransportResponse:
    body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    return cp.TransportResponse(status_code=status_code, body_bytes=body)


def _raw_response(raw_json: str, status_code: int = 200) -> cp.TransportResponse:
    return cp.TransportResponse(status_code=status_code, body_bytes=raw_json.encode("utf-8"))


def _base_env(**overrides: str) -> dict[str, str]:
    env = {
        cp.ENV_GRAPHQL_URL: TEST_URL,
        cp.ENV_CHANNEL_SLUG: TEST_CHANNEL,
        cp.ENV_BUYER_EMAIL: CANARY_EMAIL,
        cp.ENV_BUYER_PASSWORD: CANARY_PASSWORD,
    }
    env.update(overrides)
    return env


def _make_introspection_data(
    *,
    include_legacy_payment: bool = False,
    include_transaction_initialize: bool = True,
    include_checkout_delete: bool = True,
    include_order_checkout_id: bool = True,
    delivery_field_name: str | None = "delivery",
) -> dict[str, object]:
    mutations = [
        "checkoutCreate",
        "checkoutLinesAdd",
        "checkoutLinesUpdate",
        "checkoutLinesDelete",
        "checkoutDeliveryMethodUpdate",
        "checkoutShippingAddressUpdate",
        "checkoutBillingAddressUpdate",
        "checkoutComplete",
        "paymentGatewayInitialize",
        "transactionProcess",
    ]
    if include_checkout_delete:
        mutations.append("checkoutDelete")
    if include_transaction_initialize:
        mutations.append("transactionInitialize")
    if include_legacy_payment:
        mutations.append("checkoutPaymentCreate")

    checkout_fields: list[dict[str, object]] = [
        {"name": name, "type": {"kind": "OBJECT", "name": "String", "ofType": None}}
        for name in (*cp.REQUIRED_CHECKOUT_FIELDS, "transactions")
    ]
    if delivery_field_name is not None:
        checkout_fields.append(
            {
                "name": delivery_field_name,
                "type": {"kind": "OBJECT", "name": "Delivery", "ofType": None},
            }
        )

    order_fields = ["id", "number", "status"]
    if include_order_checkout_id:
        order_fields.append("checkoutId")

    return {
        "data": {
            "mutationType": {
                "name": "Mutation",
                "fields": [{"name": name} for name in mutations],
            },
            "checkoutType": {
                "name": "Checkout",
                "fields": checkout_fields,
            },
            "orderType": {
                "name": "Order",
                "fields": [
                    {"name": name, "type": {"kind": "SCALAR", "name": "String", "ofType": None}}
                    for name in order_fields
                ],
            },
            "checkoutCompletePayloadType": {
                "name": "CheckoutComplete",
                "fields": [
                    {"name": name} for name in cp.REQUIRED_CHECKOUT_COMPLETE_PAYLOAD_FIELDS
                ],
            },
            "deliveryType": {
                "name": "Delivery",
                "kind": "OBJECT",
                "fields": [{"name": "id"}, {"name": "shippingMethod"}, {"name": "warehouse"}],
                "possibleTypes": None,
            },
            "deliveryMethodType": None,
        }
    }


def _make_checkout_raw_json(
    *,
    checkout_id: str = TEST_CHECKOUT_ID,
    user_id: str | None = TEST_BUYER_ID,
    channel_slug: str = TEST_CHANNEL,
    currency: str = "USD",
    quantity: int = 1,
    unit_price_literal: str = "1.99",
    line_total_literal: str | None = None,
    subtotal_literal: str | None = None,
    shipping_literal: str = "0.00",
    total_literal: str | None = None,
    discount_literal: str = "0.00",
    total_balance_literal: str | None = None,
    include_line: bool = True,
    shipping_methods: list[dict[str, object]] | None = None,
    collection_points: list[dict[str, object]] | None = None,
    is_shipping_required: bool = True,
    authorize_status: str = "NONE",
    charge_status: str = "NONE",
    delivery: dict[str, object] | None = None,
    include_canary_token: bool = False,
) -> str:
    unit_dec = Decimal(unit_price_literal)
    computed_line_total = unit_dec * Decimal(quantity) if include_line else Decimal("0.00")
    line_total_str = line_total_literal if line_total_literal is not None else str(computed_line_total)
    subtotal_str = subtotal_literal if subtotal_literal is not None else line_total_str
    shipping_dec = Decimal(shipping_literal)
    computed_total = Decimal(subtotal_str) + shipping_dec
    total_str = total_literal if total_literal is not None else str(computed_total)
    balance_str = total_balance_literal if total_balance_literal is not None else str(-Decimal(total_str))

    lines_json = "[]"
    if include_line:
        lines_json = f"""[{{
            "id": {json.dumps(TEST_LINE_ID)},
            "quantity": {quantity},
            "variant": {{
                "id": {json.dumps(TEST_VARIANT_ID)},
                "name": "Apple Juice 1L",
                "quantityAvailable": 50
            }},
            "unitPrice": {{"gross": {{"amount": {unit_price_literal}, "currency": {json.dumps(currency)}}}}},
            "totalPrice": {{"gross": {{"amount": {line_total_str}, "currency": {json.dumps(currency)}}}}}
        }}]"""

    shipping_methods_json = json.dumps(shipping_methods or [])
    collection_points_json = json.dumps(collection_points or [])
    user_json = json.dumps({"id": user_id}) if user_id is not None else "null"
    delivery_json = json.dumps(delivery) if delivery is not None else "null"
    token_field = f'"token": {json.dumps(CANARY_CHECKOUT_TOKEN)},' if include_canary_token else ""
    email_field = f'"email": {json.dumps(CANARY_EMAIL)},' if include_canary_token else ""

    return f"""{{
        "id": {json.dumps(checkout_id)},
        {token_field}
        {email_field}
        "created": "2027-01-01T12:00:00+00:00",
        "updatedAt": "2027-01-01T12:00:01+00:00",
        "user": {user_json},
        "channel": {{"slug": {json.dumps(channel_slug)}, "currencyCode": {json.dumps(currency)}}},
        "lines": {lines_json},
        "subtotalPrice": {{"gross": {{"amount": {subtotal_str}, "currency": {json.dumps(currency)}}}}},
        "shippingPrice": {{"gross": {{"amount": {shipping_literal}, "currency": {json.dumps(currency)}}}}},
        "totalPrice": {{"gross": {{"amount": {total_str}, "currency": {json.dumps(currency)}}}}},
        "discount": {{"amount": {discount_literal}, "currency": {json.dumps(currency)}}},
        "discountName": null,
        "totalBalance": {{"amount": {balance_str}, "currency": {json.dumps(currency)}}},
        "shippingMethods": {shipping_methods_json},
        "availableCollectionPoints": {collection_points_json},
        "delivery": {delivery_json},
        "isShippingRequired": {json.dumps(is_shipping_required)},
        "authorizeStatus": {json.dumps(authorize_status)},
        "chargeStatus": {json.dumps(charge_status)},
        "problems": []
    }}"""


class StubTransport:
    """In-memory offline transport recording every request and returning deterministic stubs."""

    def __init__(
        self,
        handler: Callable[[urllib.request.Request, dict[str, object], float], cp.TransportResponse],
    ) -> None:
        self._handler = handler
        self.requests: list[urllib.request.Request] = []
        self.payloads: list[dict[str, object]] = []
        self.timeouts: list[float] = []

    def send(
        self,
        request: urllib.request.Request,
        timeout_seconds: float,
    ) -> cp.TransportResponse:
        self.requests.append(request)
        self.timeouts.append(timeout_seconds)
        raw_body = request.data or b"{}"
        decoded = json.loads(raw_body.decode("utf-8")) if isinstance(raw_body, bytes) else {}
        self.payloads.append(decoded)
        return self._handler(request, decoded, timeout_seconds)


class StatefulCheckoutStub:
    """Offline Saleor GraphQL simulator covering auth, context, introspection, and draft lifecycle."""

    def __init__(
        self,
        *,
        payment_gateways: list[dict[str, str]] | None = None,
        shipping_methods: list[dict[str, object]] | None = None,
        collection_points: list[dict[str, object]] | None = None,
        anonymous_mode: str = "readable_by_id",
        delete_permission_denied_mode: str | None = None,
        reject_zero_quantity_update: bool = False,
        owner_user_id: str | None = TEST_BUYER_ID,
        include_canary_fields: bool = False,
        introspection_kwargs: dict[str, object] | None = None,
        fail_on_operation: str | None = None,
        tamper_qty2_total: str | None = None,
    ) -> None:
        self.payment_gateways = payment_gateways if payment_gateways is not None else []
        self.shipping_methods = shipping_methods if shipping_methods is not None else []
        self.collection_points = collection_points if collection_points is not None else []
        self.anonymous_mode = anonymous_mode
        self.delete_permission_denied_mode = delete_permission_denied_mode
        self.reject_zero_quantity_update = reject_zero_quantity_update
        self.owner_user_id = owner_user_id
        self.include_canary_fields = include_canary_fields
        self.introspection_kwargs = introspection_kwargs or {}
        self.fail_on_operation = fail_on_operation
        self.tamper_qty2_total = tamper_qty2_total

        self.draft_quantity: int | None = None
        self.draft_has_line = False
        self.draft_deleted = False
        self.operations_seen: list[str] = []

    def _checkout_json(self) -> str:
        qty = self.draft_quantity or 0
        tampered = self.tamper_qty2_total if (qty == 2 and self.tamper_qty2_total) else None
        return _make_checkout_raw_json(
            user_id=self.owner_user_id,
            quantity=qty,
            include_line=self.draft_has_line,
            line_total_literal=tampered,
            shipping_methods=self.shipping_methods,
            collection_points=self.collection_points,
            include_canary_token=self.include_canary_fields,
        )

    def handle(
        self,
        request: urllib.request.Request,
        payload: dict[str, object],
        _timeout: float,
    ) -> cp.TransportResponse:
        op = str(payload.get("operationName") or "")
        self.operations_seen.append(op)
        variables = payload.get("variables")
        assert isinstance(variables, dict)

        if self.fail_on_operation == op:
            return _raw_response("Internal Server Error", status_code=500)

        headers = {k.lower(): v for k, v in request.header_items()}
        auth_header = headers.get("authorization")

        if op == "BuyerTokenCreate":
            token_payload: dict[str, object] = {
                "token": CANARY_JWT,
                "user": {"id": TEST_BUYER_ID},
                "errors": [],
            }
            if self.include_canary_fields:
                token_payload["refreshToken"] = CANARY_REFRESH
                token_payload["csrfToken"] = "CANARY_CSRF_TOKEN"
            return _json_response({"data": {"tokenCreate": token_payload}})

        if op == "BuyerTokensDeactivateAll":
            assert auth_header == f"Bearer {CANARY_JWT}"
            return _json_response({"data": {"tokensDeactivateAll": {"errors": []}}})

        if op == "BuyerReadOnlyContext":
            assert auth_header == f"Bearer {CANARY_JWT}"
            return _json_response(
                {
                    "data": {
                        "me": {
                            "id": TEST_BUYER_ID,
                            "checkouts": {"totalCount": 0, "edges": []},
                            "orders": {
                                "totalCount": 1,
                                "edges": [
                                    {
                                        "node": {
                                            "id": "T3JkZXI6MQ==",
                                            "number": "1001",
                                            "status": "UNFULFILLED",
                                            "checkoutId": "Q2hlY2tvdXQ6cHJldmlvdXM=",
                                        }
                                    }
                                ],
                            },
                        },
                        "shop": {
                            "name": "Saleor Sandbox",
                            "availablePaymentGateways": self.payment_gateways,
                        },
                    }
                }
            )

        if op == "CheckoutContractIntrospection":
            assert auth_header == f"Bearer {CANARY_JWT}"
            return _json_response(_make_introspection_data(**self.introspection_kwargs))

        if op == "CheckoutProbeCreate":
            assert auth_header == f"Bearer {CANARY_JWT}"
            inp = variables["input"]
            assert isinstance(inp, dict)
            lines = inp["lines"]
            assert isinstance(lines, list) and len(lines) == 1
            self.draft_quantity = int(lines[0]["quantity"])
            self.draft_has_line = True
            return _raw_response(
                f'{{"data": {{"checkoutCreate": {{"checkout": {self._checkout_json()}, "errors": []}}}}}}'
            )

        if op == "CheckoutProbeRead":
            assert auth_header == f"Bearer {CANARY_JWT}"
            return _raw_response(f'{{"data": {{"checkout": {self._checkout_json()}}}}}')

        if op == "CheckoutAnonymousIsolationCheck":
            assert auth_header is None
            if self.anonymous_mode == "denied":
                return _json_response(
                    {
                        "data": {"checkout": None},
                        "errors": [
                            {
                                "message": "You do not have permission to perform this action",
                                "path": ["checkout"],
                                "extensions": {"exception": {"code": "PermissionDenied"}},
                            }
                        ],
                    }
                )
            if self.anonymous_mode == "not_found":
                return _json_response({"data": {"checkout": None}})
            return _json_response(
                {
                    "data": {
                        "checkout": {
                            "id": TEST_CHECKOUT_ID,
                            "channel": {"slug": TEST_CHANNEL},
                            "lines": (
                                [{"id": TEST_LINE_ID, "quantity": self.draft_quantity}]
                                if self.draft_has_line
                                else []
                            ),
                        }
                    }
                }
            )

        if op == "CheckoutProbeLinesUpdate":
            assert auth_header == f"Bearer {CANARY_JWT}"
            lines_input = variables["lines"]
            assert isinstance(lines_input, list) and len(lines_input) == 1
            line_item = lines_input[0]
            # Saleor 3.20+ forbids combining lineId and variantId in CheckoutLineUpdateInput.
            assert "lineId" in line_item and "variantId" not in line_item
            new_qty = int(line_item["quantity"])
            if new_qty == 0:
                if self.reject_zero_quantity_update:
                    return _json_response(
                        {
                            "data": {
                                "checkoutLinesUpdate": {
                                    "checkout": None,
                                    "errors": [
                                        {
                                            "field": "quantity",
                                            "code": "ZERO_QUANTITY",
                                            "message": "Quantity cannot be zero.",
                                        }
                                    ],
                                }
                            }
                        }
                    )
                self.draft_quantity = 0
                self.draft_has_line = False
            else:
                self.draft_quantity = new_qty
                self.draft_has_line = True
            return _raw_response(
                f'{{"data": {{"checkoutLinesUpdate": {{"checkout": {self._checkout_json()}, "errors": []}}}}}}'
            )

        if op == "CheckoutProbeLinesDelete":
            assert auth_header == f"Bearer {CANARY_JWT}"
            lines_ids = variables["linesIds"]
            assert lines_ids == [TEST_LINE_ID]
            self.draft_quantity = 0
            self.draft_has_line = False
            return _raw_response(
                f'{{"data": {{"checkoutLinesDelete": {{"checkout": {self._checkout_json()}, "errors": []}}}}}}'
            )

        if op == "CheckoutProbeDelete":
            assert auth_header == f"Bearer {CANARY_JWT}"
            if self.delete_permission_denied_mode == "graphql_error":
                return _json_response(
                    {
                        "data": {"checkoutDelete": None},
                        "errors": [
                            {
                                "message": "To access this path, you need one of the following permissions: MANAGE_CHECKOUTS",
                                "path": ["checkoutDelete"],
                                "extensions": {"exception": {"code": "PermissionDenied"}},
                            }
                        ],
                    }
                )
            if self.delete_permission_denied_mode == "mutation_error":
                return _json_response(
                    {
                        "data": {
                            "checkoutDelete": {
                                "errors": [
                                    {
                                        "field": None,
                                        "code": "PERMISSION_DENIED",
                                        "message": "Permission denied.",
                                    }
                                ]
                            }
                        }
                    }
                )
            self.draft_deleted = True
            return _json_response({"data": {"checkoutDelete": {"errors": []}}})

        raise AssertionError(f"Unexpected GraphQL operation in stub: {op!r}")


class ReadOnlyModeTests(unittest.TestCase):
    def test_default_read_only_mode_sends_zero_checkout_write_mutations(self) -> None:
        stub = StatefulCheckoutStub()
        transport = StubTransport(stub.handle)
        config = cp.load_config(_base_env(), argv=[])

        self.assertFalse(config.allow_writes)
        report = cp.run_probe(config, transport=transport)

        self.assertEqual(report.mode, "read_only")
        self.assertEqual(report.write_mutations_executed, 0)
        self.assertFalse(report.checkout_complete_called)
        self.assertFalse(report.v3_closed)
        self.assertTrue(report.logout_succeeded)
        self.assertIsNone(report.write_probe)
        self.assertEqual(
            stub.operations_seen,
            [
                "BuyerTokenCreate",
                "BuyerReadOnlyContext",
                "CheckoutContractIntrospection",
                "BuyerTokensDeactivateAll",
            ],
        )
        for payload in transport.payloads:
            _, root_fields = cp.extract_mutation_root_fields(str(payload["query"]))
            self.assertTrue(root_fields <= cp.READONLY_ALLOWED_MUTATIONS)

    def test_read_only_policy_blocks_checkout_write_mutations_before_socket(self) -> None:
        write_mutations = [
            cp.CHECKOUT_CREATE_MUTATION,
            cp.CHECKOUT_LINES_UPDATE_MUTATION,
            cp.CHECKOUT_LINES_DELETE_MUTATION,
            cp.CHECKOUT_DELETE_MUTATION,
        ]
        for query in write_mutations:
            with self.subTest(query=query[:40]):
                with self.assertRaises(cp.ProbeError) as ctx:
                    cp.build_graphql_request(
                        TEST_URL,
                        "WriteOp",
                        query,
                        {},
                        auth_token=CANARY_JWT,
                        allow_writes=False,
                    )
                self.assertEqual(ctx.exception.code, cp.ErrorCode.WRITES_NOT_ALLOWED)

        # Verify transport-layer defense blocks a handcrafted request before opening a socket.
        urllib_transport = cp.UrllibGraphQLTransport(allow_writes=False)
        handcrafted_body = json.dumps(
            {
                "operationName": "Bypass",
                "query": cp.CHECKOUT_CREATE_MUTATION,
                "variables": {},
            }
        ).encode("utf-8")
        req = urllib.request.Request(
            TEST_URL,
            data=handcrafted_body,
            headers={
                "Content-Type": "application/json",
                "Authorization": f"Bearer {CANARY_JWT}",
            },
            method="POST",
        )
        with mock.patch.object(urllib_transport._opener, "open") as open_mock:
            with self.assertRaises(cp.ProbeError) as ctx:
                urllib_transport.send(req, timeout_seconds=5.0)
        self.assertEqual(ctx.exception.code, cp.ErrorCode.WRITES_NOT_ALLOWED)
        open_mock.assert_not_called()


class MutationPolicyGuardTests(unittest.TestCase):
    def test_checkout_complete_and_payment_mutations_permanently_blocked(self) -> None:
        forbidden_queries = [
            'mutation Complete($id: ID!) { checkoutComplete(id: $id) { order { id } } }',
            'mutation AliasedComplete($id: ID!) { sneaky: checkoutComplete(id: $id) { order { id } } }',
            'mutation Pay($id: ID!) { transactionInitialize(id: $id) { errors { code } } }',
            'mutation Process($id: ID!) { transactionProcess(id: $id) { errors { code } } }',
            'mutation InitGw($id: ID!) { paymentGatewayInitialize(id: $id) { errors { code } } }',
            'mutation LegacyPay($id: ID!) { checkoutPaymentCreate(id: $id, input: {}) { errors { code } } }',
            'mutation Fulfill($id: ID!) { orderFulfill(order: $id, input: {}) { errors { code } } }',
            'mutation ChangeChannel($id: ID!) { channelUpdate(id: $id, input: {}) { errors { code } } }',
        ]
        for query in forbidden_queries:
            with self.subTest(query=query[:45]):
                for allow_writes in (False, True):
                    with self.assertRaises(cp.ProbeError) as ctx:
                        cp.assert_operation_allowed(query, allow_writes=allow_writes)
                    self.assertEqual(ctx.exception.code, cp.ErrorCode.FORBIDDEN_MUTATION)

        # Transport refuses checkoutComplete even when allow_writes=True without opening socket.
        urllib_transport = cp.UrllibGraphQLTransport(allow_writes=True)
        body = json.dumps(
            {
                "operationName": "Complete",
                "query": "mutation Complete($id: ID!) { checkoutComplete(id: $id) { order { id } } }",
                "variables": {"id": TEST_CHECKOUT_ID},
            }
        ).encode("utf-8")
        req = urllib.request.Request(
            TEST_URL,
            data=body,
            headers={"Authorization": f"Bearer {CANARY_JWT}"},
            method="POST",
        )
        with mock.patch.object(urllib_transport._opener, "open") as open_mock:
            with self.assertRaises(cp.ProbeError) as ctx:
                urllib_transport.send(req, timeout_seconds=5.0)
        self.assertEqual(ctx.exception.code, cp.ErrorCode.FORBIDDEN_MUTATION)
        open_mock.assert_not_called()

    def test_cookie_header_and_embedded_credentials_always_blocked(self) -> None:
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.build_graphql_request(
                TEST_URL,
                "Ctx",
                cp.BUYER_READ_ONLY_CONTEXT_QUERY,
                {},
                auth_token=CANARY_JWT,
                extra_headers={"Cookie": "sessionid=forbidden"},
            )
        self.assertEqual(ctx.exception.code, cp.ErrorCode.FORBIDDEN_AUTH_HEADER)

        with self.assertRaises(cp.ProbeError) as ctx:
            cp.build_graphql_request(
                TEST_URL,
                "Anon",
                cp.CHECKOUT_ANONYMOUS_ISOLATION_QUERY,
                {"id": TEST_CHECKOUT_ID},
                auth_token=None,
                extra_headers={"Authorization": "Bearer leaked"},
            )
        self.assertEqual(ctx.exception.code, cp.ErrorCode.FORBIDDEN_AUTH_HEADER)

    def test_query_with_mutation_word_in_comment_string_or_field_is_allowed(self) -> None:
        query = '''
        # mutation checkoutComplete should be ignored inside comment
        query SafeQuery {
          __type(name: "CheckoutComplete") {
            name
          }
          mutation {
            checkoutComplete
          }
        }
        '''
        has_mut, fields = cp.extract_mutation_root_fields(query)
        self.assertFalse(has_mut)
        self.assertEqual(fields, set())
        self.assertEqual(cp.assert_operation_allowed(query, allow_writes=False), set())


class WriteModeLifecycleTests(unittest.TestCase):
    def test_full_write_lifecycle_with_decimal_recalculation_and_cleanup(self) -> None:
        stub = StatefulCheckoutStub(
            payment_gateways=[],
            shipping_methods=[],
            collection_points=[],
            anonymous_mode="readable_by_id",
        )
        transport = StubTransport(stub.handle)
        config = cp.load_config(_base_env(), argv=["--allow-writes"])

        report = cp.run_probe(config, transport=transport)
        self.assertEqual(report.mode, "write_draft")
        self.assertFalse(report.checkout_complete_called)
        self.assertFalse(report.v3_closed)
        self.assertTrue(report.logout_succeeded)
        self.assertEqual(report.write_mutations_executed, 4)

        self.assertEqual(
            stub.operations_seen,
            [
                "BuyerTokenCreate",
                "BuyerReadOnlyContext",
                "CheckoutContractIntrospection",
                "CheckoutProbeCreate",
                "CheckoutProbeRead",
                "CheckoutProbeLinesUpdate",
                "CheckoutProbeRead",
                "CheckoutAnonymousIsolationCheck",
                "CheckoutProbeLinesUpdate",
                "CheckoutProbeRead",
                "CheckoutProbeDelete",
                "BuyerTokensDeactivateAll",
            ],
        )

        # Verify checkoutComplete was NEVER sent in any payload.
        for payload in transport.payloads:
            _, mutations = cp.extract_mutation_root_fields(str(payload["query"]))
            self.assertNotIn("checkoutComplete", mutations)

        wp = report.write_probe
        assert wp is not None
        self.assertEqual(wp.initial_quantity, 1)
        self.assertEqual(wp.updated_quantity, 2)
        self.assertEqual(wp.unit_price_amount, Decimal("1.99"))
        self.assertEqual(wp.line_total_qty_1_amount, Decimal("1.99"))
        self.assertEqual(wp.line_total_qty_2_amount, Decimal("3.98"))
        self.assertEqual(wp.subtotal_qty_2_amount, Decimal("3.98"))
        self.assertEqual(wp.total_balance_qty_2_amount, Decimal("-3.98"))
        self.assertTrue(wp.line_id_stable_across_update)
        self.assertTrue(wp.line_variant_binding_verified)
        self.assertTrue(wp.decimal_recalculation_verified)
        self.assertTrue(wp.owner_matches_buyer)
        self.assertTrue(wp.anonymous_request_auth_absent_verified)
        self.assertEqual(wp.anonymous_read_by_id, "readable_by_id")
        self.assertTrue(wp.anonymous_lines_visible)
        self.assertEqual(wp.line_removal_method, "checkoutLinesUpdate_quantity_0")
        self.assertTrue(wp.lines_removed_verified)
        self.assertEqual(wp.draft_cleanup_status, "deleted")
        self.assertFalse(wp.checkout_delete_permission_denied)
        self.assertTrue(stub.draft_deleted)

    def test_write_mode_can_be_enabled_via_env_var(self) -> None:
        stub = StatefulCheckoutStub()
        transport = StubTransport(stub.handle)
        config = cp.load_config(
            _base_env(**{cp.ENV_ALLOW_WRITES: "1"}),
            argv=[],
        )
        self.assertTrue(config.allow_writes)
        report = cp.run_probe(config, transport=transport)
        self.assertEqual(report.mode, "write_draft")
        self.assertIsNotNone(report.write_probe)

    def test_decimal_parser_rejects_binary_float_and_negative_prices_but_allows_negative_balance(
        self,
    ) -> None:
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.parse_decimal_amount(1.99, context={"field": "unitPrice"})
        self.assertEqual(ctx.exception.code, cp.ErrorCode.INVALID_PRICE)

        with self.assertRaises(cp.ProbeError) as ctx:
            cp.parse_decimal_amount(Decimal("-0.01"), context={"field": "unitPrice"})
        self.assertEqual(ctx.exception.code, cp.ErrorCode.INVALID_PRICE)

        balance = cp.parse_decimal_amount(
            Decimal("-3.98"),
            context={"field": "totalBalance"},
            allow_negative=True,
        )
        self.assertEqual(balance, Decimal("-3.98"))

    def test_totals_recalculation_mismatch_fails_contract_and_runs_cleanup_and_logout(
        self,
    ) -> None:
        stub = StatefulCheckoutStub(tamper_qty2_total="3.99")
        transport = StubTransport(stub.handle)
        config = cp.load_config(_base_env(), argv=["--allow-writes"])

        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=transport)
        self.assertEqual(ctx.exception.code, cp.ErrorCode.TOTALS_MISMATCH)
        self.assertIn("CheckoutProbeLinesDelete", stub.operations_seen)
        self.assertIn("CheckoutProbeDelete", stub.operations_seen)
        self.assertEqual(stub.operations_seen[-1], "BuyerTokensDeactivateAll")


class CapabilitiesHonestyTests(unittest.TestCase):
    def test_empty_click_and_collect_and_empty_payment_gateways_reported_as_false(self) -> None:
        stub = StatefulCheckoutStub(
            payment_gateways=[],
            shipping_methods=[],
            collection_points=[],
        )
        config = cp.load_config(_base_env(), argv=["--allow-writes"])
        report = cp.run_probe(config, transport=StubTransport(stub.handle))

        self.assertFalse(report.read_only_context.test_payment_available)
        assert report.write_probe is not None
        self.assertFalse(report.write_probe.click_and_collect_available)
        self.assertEqual(report.write_probe.collection_points_count, 0)
        self.assertEqual(report.write_probe.collection_point_options, ())
        self.assertFalse(report.write_probe.shipping_delivery_available)
        self.assertEqual(report.write_probe.shipping_methods_count, 0)
        self.assertFalse(report.write_probe.test_payment_available)
        self.assertEqual(report.write_probe.available_payment_gateways_count, 0)

        summary = report.to_anonymized_dict()
        self.assertFalse(summary["read_only_context"]["test_payment_available"])
        self.assertFalse(summary["write_probe"]["fulfillment"]["click_and_collect_available"])
        self.assertFalse(summary["write_probe"]["payment"]["test_payment_available"])

    def test_click_and_collect_and_shipping_methods_are_cleanly_separated(self) -> None:
        stub = StatefulCheckoutStub(
            payment_gateways=[{"id": "app.saleor.dummy", "name": "Dummy Payment"}],
            shipping_methods=[
                {
                    "id": "U2hpcHBpbmdNZXRob2Q6MQ==",
                    "name": "Standard Delivery",
                    "price": {"amount": Decimal("4.50"), "currency": "USD"},
                },
                {
                    "id": "U2hpcHBpbmdNZXRob2Q6Mg==",
                    "name": "Express Delivery",
                    "price": {"amount": Decimal("9.99"), "currency": "USD"},
                },
            ],
            collection_points=[
                {
                    "id": "V2FyZWhvdXNlOjE=",
                    "name": "Store #1",
                    "isPrivate": False,
                    "clickAndCollectOption": "LOCAL",
                    "address": {"city": "Kazan", "streetAddress1": "Bauman 1"},
                },
                {
                    "id": "V2FyZWhvdXNlOjI=",
                    "name": "Hub #2",
                    "isPrivate": True,
                    "clickAndCollectOption": "ALL",
                    "address": {"city": "Kazan", "streetAddress1": "Kremlin 2"},
                },
            ],
        )

        # Ensure Decimal values serialize cleanly in JSON stub by using string-encoded floats in raw JSON.
        stub.shipping_methods = [
            {
                "id": "U2hpcHBpbmdNZXRob2Q6MQ==",
                "name": "Standard Delivery",
                "price": {"amount": 4.5, "currency": "USD"},
            },
            {
                "id": "U2hpcHBpbmdNZXRob2Q6Mg==",
                "name": "Express Delivery",
                "price": {"amount": 9.99, "currency": "USD"},
            },
        ]

        config = cp.load_config(_base_env(), argv=["--allow-writes"])
        report = cp.run_probe(config, transport=StubTransport(stub.handle))

        assert report.write_probe is not None
        self.assertTrue(report.write_probe.shipping_delivery_available)
        self.assertEqual(report.write_probe.shipping_methods_count, 2)
        self.assertEqual(
            report.write_probe.shipping_methods_summary,
            (
                {"name": "Standard Delivery", "amount": "4.5", "currency": "USD"},
                {"name": "Express Delivery", "amount": "9.99", "currency": "USD"},
            ),
        )
        self.assertTrue(report.write_probe.click_and_collect_available)
        self.assertEqual(report.write_probe.collection_points_count, 2)
        self.assertEqual(report.write_probe.collection_point_options, ("ALL", "LOCAL"))
        self.assertEqual(report.write_probe.collection_points_private_count, 1)
        self.assertTrue(report.write_probe.test_payment_available)

        # Street address PII must never appear in anonymized output.
        rendered = json.dumps(report.to_anonymized_dict(), ensure_ascii=False)
        self.assertNotIn("Bauman 1", rendered)
        self.assertNotIn("Kremlin 2", rendered)


class SchemaAndRecoveryTests(unittest.TestCase):
    def test_order_checkout_id_and_transaction_api_verified_in_schema(self) -> None:
        stub = StatefulCheckoutStub()
        config = cp.load_config(_base_env(), argv=[])
        report = cp.run_probe(config, transport=StubTransport(stub.handle))

        self.assertTrue(report.schema_contract.order_checkout_id_present)
        self.assertFalse(report.schema_contract.legacy_checkout_payment_create_present)
        self.assertTrue(report.schema_contract.transaction_api_mutations_present["transactionInitialize"])
        self.assertEqual(report.schema_contract.checkout_delivery_field_name, "delivery")
        self.assertEqual(report.schema_contract.checkout_delivery_field_type, "Delivery")
        self.assertEqual(
            report.schema_contract.delivery_type_fields,
            ("id", "shippingMethod", "warehouse"),
        )
        self.assertEqual(report.read_only_context.sampled_orders_with_checkout_id_count, 1)

    def test_missing_order_checkout_id_fails_schema_contract(self) -> None:
        stub = StatefulCheckoutStub(introspection_kwargs={"include_order_checkout_id": False})
        config = cp.load_config(_base_env(), argv=[])
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(stub.handle))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.SCHEMA_CONTRACT_MISMATCH)
        self.assertEqual(stub.operations_seen[-1], "BuyerTokensDeactivateAll")

    def test_missing_transaction_initialize_fails_schema_contract(self) -> None:
        stub = StatefulCheckoutStub(introspection_kwargs={"include_transaction_initialize": False})
        config = cp.load_config(_base_env(), argv=[])
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(stub.handle))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.SCHEMA_CONTRACT_MISMATCH)

    def test_buyer_checkout_fragment_omits_staff_only_fields_and_derives_currency(self) -> None:
        # Saleor 3.20+ returns PermissionDenied for customer tokens on Channel.currencyCode
        # and Checkout.transactions, so buyer queries must omit both fields.
        self.assertNotIn("currencyCode", cp.CHECKOUT_FIELDS_FRAGMENT)
        self.assertNotIn("transactions", cp.CHECKOUT_FIELDS_FRAGMENT)

        raw = json.loads(
            _make_checkout_raw_json(currency="USD", quantity=2),
            parse_float=Decimal,
        )
        raw["channel"] = {"slug": TEST_CHANNEL}

        parsed = cp.parse_checkout(raw, expected_channel=TEST_CHANNEL)
        self.assertEqual(parsed.channel_slug, TEST_CHANNEL)
        self.assertEqual(parsed.channel_currency, "USD")
        self.assertEqual(parsed.total_price.amount, Decimal("3.98"))
        self.assertEqual(parsed.total_balance.amount, Decimal("-3.98"))

        # Mixed currency detection still enforces consistency when channel.currencyCode is absent.
        raw_mixed = json.loads(
            _make_checkout_raw_json(currency="USD", quantity=1),
            parse_float=Decimal,
        )
        raw_mixed["channel"] = {"slug": TEST_CHANNEL}
        raw_mixed["lines"][0]["unitPrice"]["gross"]["currency"] = "PLN"
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.parse_checkout(raw_mixed, expected_channel=TEST_CHANNEL)
        self.assertEqual(ctx.exception.code, cp.ErrorCode.MIXED_CHECKOUT_CURRENCY)


class CleanupAndIsolationTests(unittest.TestCase):
    def test_checkout_delete_permission_denied_graphql_error_falls_back_gracefully(self) -> None:
        for mode in ("graphql_error", "mutation_error"):
            with self.subTest(mode=mode):
                stub = StatefulCheckoutStub(delete_permission_denied_mode=mode)
                config = cp.load_config(_base_env(), argv=["--allow-writes"])
                report = cp.run_probe(config, transport=StubTransport(stub.handle))

                assert report.write_probe is not None
                self.assertTrue(report.write_probe.lines_removed_verified)
                self.assertTrue(report.write_probe.checkout_delete_attempted)
                self.assertTrue(report.write_probe.checkout_delete_permission_denied)
                self.assertEqual(
                    report.write_probe.draft_cleanup_status,
                    "lines_cleared_delete_permission_denied",
                )
                self.assertTrue(report.logout_succeeded)

    def test_line_removal_falls_back_to_checkout_lines_delete_when_qty_zero_rejected(self) -> None:
        stub = StatefulCheckoutStub(reject_zero_quantity_update=True)
        config = cp.load_config(_base_env(), argv=["--allow-writes"])
        report = cp.run_probe(config, transport=StubTransport(stub.handle))

        assert report.write_probe is not None
        self.assertEqual(report.write_probe.line_removal_method, "checkoutLinesDelete")
        self.assertTrue(report.write_probe.lines_removed_verified)
        self.assertIn("CheckoutProbeLinesDelete", stub.operations_seen)

    def test_keep_draft_flag_skips_checkout_delete(self) -> None:
        stub = StatefulCheckoutStub()
        config = cp.load_config(_base_env(), argv=["--allow-writes", "--keep-draft"])
        report = cp.run_probe(config, transport=StubTransport(stub.handle))

        assert report.write_probe is not None
        self.assertFalse(report.write_probe.checkout_delete_attempted)
        self.assertEqual(report.write_probe.draft_cleanup_status, "kept_by_flag")
        self.assertNotIn("CheckoutProbeDelete", stub.operations_seen)

    def test_anonymous_isolation_modes_denied_and_not_found(self) -> None:
        for mode in ("denied", "not_found"):
            with self.subTest(mode=mode):
                stub = StatefulCheckoutStub(anonymous_mode=mode)
                transport = StubTransport(stub.handle)
                config = cp.load_config(_base_env(), argv=["--allow-writes"])
                report = cp.run_probe(config, transport=transport)

                assert report.write_probe is not None
                self.assertEqual(report.write_probe.anonymous_read_by_id, mode)
                self.assertFalse(report.write_probe.anonymous_lines_visible)
                # Ensure the anonymous isolation request had no Authorization header.
                anon_idx = stub.operations_seen.index("CheckoutAnonymousIsolationCheck")
                anon_headers = {k.lower() for k, _ in transport.requests[anon_idx].header_items()}
                self.assertNotIn("authorization", anon_headers)
                self.assertNotIn("cookie", anon_headers)

    def test_owner_mismatch_fails_and_still_runs_cleanup_and_logout(self) -> None:
        stub = StatefulCheckoutStub(owner_user_id="VXNlcjo5OTk=")
        config = cp.load_config(_base_env(), argv=["--allow-writes"])
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(stub.handle))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.CHECKOUT_OWNER_MISMATCH)
        self.assertEqual(stub.operations_seen[-1], "BuyerTokensDeactivateAll")


class SecurityAndCanaryTests(unittest.TestCase):
    def test_canary_secrets_never_leak_to_stdout_stderr_or_state_file(self) -> None:
        with tempfile.TemporaryDirectory() as external_dir:
            state_path = Path(external_dir) / "checkout-state.json"
            stub = StatefulCheckoutStub(include_canary_fields=True)
            transport = StubTransport(stub.handle)

            stdout = io.StringIO()
            stderr = io.StringIO()
            code = cp.main(
                argv=[
                    "--allow-writes",
                    "--format",
                    "json",
                    "--state-file",
                    str(state_path),
                ],
                env=_base_env(
                    **{
                        cp.ENV_GRAPHQL_URL: f"{TEST_URL}?token=CANARY_URL_SECRET#frag",
                    }
                ),
                transport=transport,
                stdout=stdout,
                stderr=stderr,
                repo_roots=[Path("/nonexistent-repo-root-for-test")],
            )
            self.assertEqual(code, cp.EXIT_OK)
            self.assertEqual(stderr.getvalue(), "")

            out_text = stdout.getvalue()
            canaries_forbidden_everywhere_in_streams = (
                CANARY_EMAIL,
                CANARY_PASSWORD,
                CANARY_JWT,
                CANARY_REFRESH,
                CANARY_CHECKOUT_TOKEN,
                TEST_CHECKOUT_ID,
                TEST_BUYER_ID,
                "CANARY_URL_SECRET",
                "CANARY_CSRF_TOKEN",
            )
            for canary in canaries_forbidden_everywhere_in_streams:
                self.assertNotIn(canary, out_text)
                self.assertNotIn(canary, stderr.getvalue())

            # Check state file permissions (0600) and minimal opaque contents.
            self.assertTrue(state_path.exists())
            file_mode = stat.S_IMODE(os.stat(state_path).st_mode)
            self.assertEqual(file_mode, 0o600)
            state_raw = state_path.read_text(encoding="utf-8")
            state_data = json.loads(state_raw)
            self.assertEqual(
                set(state_data.keys()),
                {"channel_slug", "checkout_id", "draft_cleanup_status"},
            )
            self.assertEqual(state_data["checkout_id"], TEST_CHECKOUT_ID)
            for secret in (
                CANARY_EMAIL,
                CANARY_PASSWORD,
                CANARY_JWT,
                CANARY_REFRESH,
                CANARY_CHECKOUT_TOKEN,
                TEST_URL,
                "CANARY_URL_SECRET",
            ):
                self.assertNotIn(secret, state_raw)

            # Text output format also contains zero canaries.
            stdout_text = io.StringIO()
            stderr_text = io.StringIO()
            code_text = cp.main(
                argv=["--allow-writes", "--format", "text"],
                env=_base_env(),
                transport=StubTransport(StatefulCheckoutStub(include_canary_fields=True).handle),
                stdout=stdout_text,
                stderr=stderr_text,
                repo_roots=[Path("/nonexistent-repo-root-for-test")],
            )
            self.assertEqual(code_text, cp.EXIT_OK)
            self.assertIn("STATUS: OK", stdout_text.getvalue())
            for canary in canaries_forbidden_everywhere_in_streams:
                self.assertNotIn(canary, stdout_text.getvalue())

    def test_canary_secrets_never_leak_on_auth_or_graphql_errors(self) -> None:
        def error_handler(
            _req: urllib.request.Request,
            _payload: dict[str, object],
            _timeout: float,
        ) -> cp.TransportResponse:
            return _json_response(
                {
                    "data": {
                        "tokenCreate": {
                            "token": None,
                            "user": None,
                            "errors": [
                                {
                                    "field": "email",
                                    "code": "INVALID_CREDENTIALS",
                                    "message": (
                                        f"Failed login for {CANARY_EMAIL} "
                                        f"password={CANARY_PASSWORD} token={CANARY_CHECKOUT_TOKEN}"
                                    ),
                                }
                            ],
                        }
                    }
                }
            )

        stdout = io.StringIO()
        stderr = io.StringIO()
        code = cp.main(
            argv=[],
            env=_base_env(),
            transport=StubTransport(error_handler),
            stdout=stdout,
            stderr=stderr,
        )
        self.assertEqual(code, cp.EXIT_CONTRACT_ERROR)
        self.assertEqual(stdout.getvalue(), "")
        err_text = stderr.getvalue()
        for canary in (CANARY_EMAIL, CANARY_PASSWORD, CANARY_CHECKOUT_TOKEN):
            self.assertNotIn(canary, err_text)
        err_json = json.loads(err_text)
        self.assertEqual(err_json["error"]["code"], cp.ErrorCode.AUTH_FAILED.value)

    def test_state_file_inside_repo_and_symlink_are_rejected_with_exit_2(self) -> None:
        with tempfile.TemporaryDirectory() as fake_repo:
            repo_root = Path(fake_repo)
            inside_file = repo_root / "leak-state.json"

            stdout = io.StringIO()
            stderr = io.StringIO()
            code = cp.main(
                argv=["--allow-writes", "--state-file", str(inside_file)],
                env=_base_env(),
                stdout=stdout,
                stderr=stderr,
                repo_roots=[repo_root],
            )
            self.assertEqual(code, cp.EXIT_CONFIG_ERROR)
            self.assertFalse(inside_file.exists())
            err = json.loads(stderr.getvalue())
            self.assertEqual(err["error"]["code"], cp.ErrorCode.CONFIG_INVALID.value)
            self.assertEqual(err["error"]["details"]["reason"], "state_file_inside_repo")

        with tempfile.TemporaryDirectory() as ext_dir:
            target = Path(ext_dir) / "target.json"
            target.write_text("{}", encoding="utf-8")
            link = Path(ext_dir) / "link.json"
            link.symlink_to(target)

            stdout = io.StringIO()
            stderr = io.StringIO()
            code = cp.main(
                argv=["--allow-writes", "--state-file", str(link)],
                env=_base_env(),
                stdout=stdout,
                stderr=stderr,
                repo_roots=[Path("/nonexistent-repo-root-for-test")],
            )
            self.assertEqual(code, cp.EXIT_CONFIG_ERROR)
            err = json.loads(stderr.getvalue())
            self.assertEqual(err["error"]["details"]["reason"], "symlink_forbidden")

    def test_probe_config_repr_redacts_credentials(self) -> None:
        config = cp.load_config(_base_env(), argv=[])
        rendered = repr(config)
        self.assertNotIn(CANARY_EMAIL, rendered)
        self.assertNotIn(CANARY_PASSWORD, rendered)
        self.assertIn("[REDACTED]", rendered)


class CliExitCodeTests(unittest.TestCase):
    def test_missing_required_env_vars_return_exit_2(self) -> None:
        missing_cases = [
            {},
            {cp.ENV_GRAPHQL_URL: TEST_URL},
            {cp.ENV_GRAPHQL_URL: TEST_URL, cp.ENV_CHANNEL_SLUG: TEST_CHANNEL},
            {
                cp.ENV_GRAPHQL_URL: TEST_URL,
                cp.ENV_CHANNEL_SLUG: TEST_CHANNEL,
                cp.ENV_BUYER_EMAIL: CANARY_EMAIL,
            },
            {
                cp.ENV_GRAPHQL_URL: TEST_URL,
                cp.ENV_CHANNEL_SLUG: TEST_CHANNEL,
                cp.ENV_BUYER_PASSWORD: CANARY_PASSWORD,
            },
        ]
        for env in missing_cases:
            with self.subTest(keys=sorted(env.keys())):
                stdout = io.StringIO()
                stderr = io.StringIO()
                code = cp.main(argv=[], env=env, stdout=stdout, stderr=stderr)
                self.assertEqual(code, cp.EXIT_CONFIG_ERROR)
                self.assertEqual(stdout.getvalue(), "")
                err = json.loads(stderr.getvalue())
                self.assertEqual(err["error"]["code"], cp.ErrorCode.CONFIG_MISSING.value)
                self.assertNotIn(CANARY_EMAIL, stderr.getvalue())
                self.assertNotIn(CANARY_PASSWORD, stderr.getvalue())

    def test_invalid_config_values_return_exit_2(self) -> None:
        invalid_cases: list[tuple[list[str], dict[str, str]]] = [
            ([], _base_env(**{cp.ENV_GRAPHQL_URL: "ftp://bad.example/graphql/"})),
            ([], _base_env(**{cp.ENV_GRAPHQL_URL: "https://u:p@bad.example/graphql/"})),
            ([], _base_env(**{cp.ENV_CHANNEL_SLUG: "bad channel"})),
            ([], _base_env(**{cp.ENV_ALLOW_WRITES: "maybe"})),
            ([], _base_env(**{cp.ENV_TIMEOUT_SECONDS: "nan"})),
            (["--keep-draft"], _base_env()),
            (["--state-file", "/tmp/oneklass-test-state.json"], _base_env()),
        ]
        for argv, env in invalid_cases:
            with self.subTest(argv=argv, env_diff=set(env.items()) - set(_base_env().items())):
                stdout = io.StringIO()
                stderr = io.StringIO()
                code = cp.main(argv=argv, env=env, stdout=stdout, stderr=stderr)
                self.assertEqual(code, cp.EXIT_CONFIG_ERROR)
                err = json.loads(stderr.getvalue())
                self.assertEqual(err["error"]["code"], cp.ErrorCode.CONFIG_INVALID.value)

    def test_http_500_and_timeout_return_exit_1_and_logout_still_executes(self) -> None:
        stub = StatefulCheckoutStub(fail_on_operation="CheckoutProbeLinesUpdate")
        stdout = io.StringIO()
        stderr = io.StringIO()
        code = cp.main(
            argv=["--allow-writes"],
            env=_base_env(),
            transport=StubTransport(stub.handle),
            stdout=stdout,
            stderr=stderr,
        )
        self.assertEqual(code, cp.EXIT_CONTRACT_ERROR)
        err = json.loads(stderr.getvalue())
        self.assertEqual(err["error"]["code"], cp.ErrorCode.HTTP_ERROR.value)
        self.assertEqual(stub.operations_seen[-1], "BuyerTokensDeactivateAll")

        urllib_transport = cp.UrllibGraphQLTransport(allow_writes=False)
        req = cp.build_graphql_request(
            TEST_URL,
            "BuyerTokenCreate",
            cp.TOKEN_CREATE_MUTATION,
            {"email": CANARY_EMAIL, "password": CANARY_PASSWORD},
            auth_token=None,
            allow_writes=False,
        )
        with mock.patch.object(
            urllib_transport._opener,
            "open",
            side_effect=urllib.error.URLError(TimeoutError("timed out")),
        ):
            with self.assertRaises(cp.ProbeError) as ctx:
                urllib_transport.send(req, timeout_seconds=1.5)
        self.assertEqual(ctx.exception.code, cp.ErrorCode.TIMEOUT_ERROR)

    def test_fallback_env_var_aliases_and_mixed_currency_and_logout_failure(self) -> None:
        fallback_env = {
            cp.ENV_GRAPHQL_URL: TEST_URL,
            cp.ENV_CHANNEL_FALLBACK: TEST_CHANNEL,
            cp.ENV_BUYER_EMAIL_FALLBACK: CANARY_EMAIL,
            cp.ENV_BUYER_PASSWORD_FALLBACK: CANARY_PASSWORD,
        }
        cfg = cp.load_config(fallback_env, argv=[])
        self.assertEqual(cfg.channel_slug, TEST_CHANNEL)
        self.assertFalse(cfg.allow_writes)

        # Mixed currency inside a checkout draft fails strictly with MIXED_CHECKOUT_CURRENCY.
        raw_mixed = json.loads(
            _make_checkout_raw_json(currency="USD", quantity=1),
            parse_float=Decimal,
        )
        raw_mixed["lines"][0]["unitPrice"]["gross"]["currency"] = "PLN"
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.parse_checkout(raw_mixed, expected_channel=TEST_CHANNEL)
        self.assertEqual(ctx.exception.code, cp.ErrorCode.MIXED_CHECKOUT_CURRENCY)

        # Logout error surfaces as LOGOUT_FAILED (exit 1) when primary run succeeded.
        stub = StatefulCheckoutStub()

        def failing_logout_handler(
            req: urllib.request.Request,
            payload: dict[str, object],
            timeout: float,
        ) -> cp.TransportResponse:
            if payload.get("operationName") == "BuyerTokensDeactivateAll":
                return _json_response(
                    {
                        "data": {
                            "tokensDeactivateAll": {
                                "errors": [
                                    {
                                        "field": None,
                                        "code": "JWT_INVALID_TOKEN",
                                        "message": "Token expired.",
                                    }
                                ]
                            }
                        }
                    }
                )
            return stub.handle(req, payload, timeout)

        stdout = io.StringIO()
        stderr = io.StringIO()
        code = cp.main(
            argv=[],
            env=_base_env(),
            transport=StubTransport(failing_logout_handler),
            stdout=stdout,
            stderr=stderr,
        )
        self.assertEqual(code, cp.EXIT_CONTRACT_ERROR)
        err = json.loads(stderr.getvalue())
        self.assertEqual(err["error"]["code"], cp.ErrorCode.LOGOUT_FAILED.value)


if __name__ == "__main__":
    unittest.main()

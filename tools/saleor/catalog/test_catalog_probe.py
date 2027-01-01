#!/usr/bin/env python3
"""Offline unit tests for Saleor public catalog contract probe."""

from __future__ import annotations

from collections.abc import Callable
from decimal import Decimal
import io
import json
from pathlib import Path
import sys
import unittest
from unittest import mock
import urllib.error
import urllib.request

# Ensure sibling module import works regardless of unittest invocation working directory.
_THIS_DIR = str(Path(__file__).resolve().parent)
if _THIS_DIR not in sys.path:
    sys.path.insert(0, _THIS_DIR)

import catalog_probe as cp  # noqa: E402


TEST_URL = "https://catalog-stub.example.test/graphql/"


def _json_response(payload: object, status_code: int = 200) -> cp.TransportResponse:
    body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    return cp.TransportResponse(status_code=status_code, body_bytes=body)


def _raw_response(raw_json: str, status_code: int = 200) -> cp.TransportResponse:
    return cp.TransportResponse(status_code=status_code, body_bytes=raw_json.encode("utf-8"))


def _make_variant(
    variant_id: str,
    name: str = "1L",
    quantity_available: int | None = 10,
    amount: str | int | None = "1.99",
    currency: str | None = "USD",
    pricing_override: object = ...,
) -> dict[str, object]:
    if pricing_override is not ...:
        pricing = pricing_override
    else:
        pricing = {
            "price": {
                "gross": {
                    "amount": amount,
                    "currency": currency,
                }
            }
        }
    return {
        "id": variant_id,
        "name": name,
        "quantityAvailable": quantity_available,
        "pricing": pricing,
    }


def _make_product(
    product_id: str,
    name: str,
    *,
    is_available: bool | None = True,
    thumbnail_url: str | None = "https://cdn.example.test/img.jpg",
    thumbnail_override: object = ...,
    variants: list[dict[str, object]] | None = None,
) -> dict[str, object]:
    if thumbnail_override is not ...:
        thumbnail = thumbnail_override
    else:
        thumbnail = {"url": thumbnail_url} if thumbnail_url is not None else None
    return {
        "id": product_id,
        "name": name,
        "isAvailable": is_available,
        "thumbnail": thumbnail,
        "variants": variants,
    }


def _make_page_payload(
    *,
    shop_name: str = "Stub Market",
    total_count: int,
    has_next_page: bool,
    end_cursor: str | None,
    products: list[dict[str, object]],
) -> dict[str, object]:
    return {
        "data": {
            "shop": {"name": shop_name},
            "products": {
                "totalCount": total_count,
                "pageInfo": {
                    "hasNextPage": has_next_page,
                    "endCursor": end_cursor,
                },
                "edges": [{"node": product} for product in products],
            },
        }
    }


class StubTransport:
    """In-memory offline transport recording requests and returning stub responses."""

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
        if isinstance(raw_body, bytes):
            decoded = json.loads(raw_body.decode("utf-8"))
        else:
            decoded = {}
        self.payloads.append(decoded)
        return self._handler(request, decoded, timeout_seconds)


class RequestAuthBoundaryTests(unittest.TestCase):
    def test_public_request_factory_omits_authorization_and_cookie_headers(self) -> None:
        req = cp.build_public_graphql_request(
            TEST_URL,
            cp.CATALOG_PROBE_QUERY,
            {"channel": "default-channel", "first": 10, "after": None},
        )
        header_names = {k.lower() for k, _ in req.header_items()}
        self.assertNotIn("authorization", header_names)
        self.assertNotIn("proxy-authorization", header_names)
        self.assertNotIn("cookie", header_names)
        self.assertEqual(req.get_method(), "POST")
        self.assertIn("content-type", header_names)

    def test_public_request_factory_rejects_authorization_header_case_insensitively(self) -> None:
        for header_name in ("Authorization", "authorization", "AUTHORIZATION", "Cookie", "X-Api-Key"):
            with self.subTest(header_name=header_name):
                with self.assertRaises(cp.ProbeError) as ctx:
                    cp.build_public_graphql_request(
                        TEST_URL,
                        cp.CATALOG_PROBE_QUERY,
                        {"channel": "default-channel", "first": 10, "after": None},
                        extra_headers={header_name: "Bearer should-never-pass"},
                    )
                self.assertEqual(ctx.exception.code, cp.ErrorCode.FORBIDDEN_AUTH_HEADER)

    def test_assert_public_request_rejects_embedded_url_credentials(self) -> None:
        req = urllib.request.Request(
            "https://user:secret@catalog-stub.example.test/graphql/",
            method="POST",
        )
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.assert_public_request(req)
        self.assertEqual(ctx.exception.code, cp.ErrorCode.FORBIDDEN_AUTH_HEADER)

    def test_urllib_transport_blocks_auth_header_before_opening_socket(self) -> None:
        transport = cp.UrllibGraphQLTransport()
        req = urllib.request.Request(
            TEST_URL,
            data=b"{}",
            headers={"Authorization": "Bearer forbidden"},
            method="POST",
        )
        with mock.patch.object(transport._opener, "open") as open_mock:
            with self.assertRaises(cp.ProbeError) as ctx:
                transport.send(req, timeout_seconds=5.0)
        self.assertEqual(ctx.exception.code, cp.ErrorCode.FORBIDDEN_AUTH_HEADER)
        open_mock.assert_not_called()

    def test_urllib_transport_classifies_timeout_and_network_errors(self) -> None:
        transport = cp.UrllibGraphQLTransport()
        req = cp.build_public_graphql_request(
            TEST_URL,
            cp.CATALOG_PROBE_QUERY,
            {"channel": "default-channel", "first": 1, "after": None},
        )
        with mock.patch.object(
            transport._opener,
            "open",
            side_effect=urllib.error.URLError(TimeoutError("timed out")),
        ):
            with self.assertRaises(cp.ProbeError) as ctx:
                transport.send(req, timeout_seconds=2.5)
        self.assertEqual(ctx.exception.code, cp.ErrorCode.TIMEOUT_ERROR)

        with mock.patch.object(
            transport._opener,
            "open",
            side_effect=urllib.error.URLError(OSError("dns failure")),
        ):
            with self.assertRaises(cp.ProbeError) as ctx:
                transport.send(req, timeout_seconds=2.5)
        self.assertEqual(ctx.exception.code, cp.ErrorCode.NETWORK_ERROR)


class MultipageAndDataContractTests(unittest.TestCase):
    def test_multipage_catalog_exact_cursor_forwarding_and_no_auth_header(self) -> None:
        # Cursor intentionally contains leading/trailing spaces and symbols to verify zero mutation.
        opaque_cursor = "  cursor+page1/==\t "
        page1_json = """
        {
          "data": {
            "shop": {"name": "Stub Market"},
            "products": {
              "totalCount": 3,
              "pageInfo": {"hasNextPage": true, "endCursor": "  cursor+page1/==\\t "},
              "edges": [
                {
                  "node": {
                    "id": "UHJvZHVjdDox",
                    "name": "Milk 1L",
                    "isAvailable": true,
                    "thumbnail": {"url": "https://cdn.example.test/milk.jpg"},
                    "variants": [
                      {
                        "id": "UHJvZHVjdFZhcmlhbnQ6MTA=",
                        "name": "1L",
                        "quantityAvailable": 12,
                        "pricing": {"price": {"gross": {"amount": 1.99, "currency": "USD"}}}
                      },
                      {
                        "id": "UHJvZHVjdFZhcmlhbnQ6MTE=",
                        "name": "2L",
                        "quantityAvailable": 0,
                        "pricing": {"price": {"gross": {"amount": 3.49, "currency": "USD"}}}
                      }
                    ]
                  }
                },
                {
                  "node": {
                    "id": "UHJvZHVjdDoy",
                    "name": "Bread",
                    "isAvailable": null,
                    "thumbnail": null,
                    "variants": [
                      {
                        "id": "UHJvZHVjdFZhcmlhbnQ6MjA=",
                        "name": "Loaf",
                        "quantityAvailable": null,
                        "pricing": {"price": {"gross": {"amount": 2, "currency": "USD"}}}
                      }
                    ]
                  }
                }
              ]
            }
          }
        }
        """
        page2_json = """
        {
          "data": {
            "shop": {"name": "Stub Market"},
            "products": {
              "totalCount": 3,
              "pageInfo": {"hasNextPage": false, "endCursor": "cursor-end"},
              "edges": [
                {
                  "node": {
                    "id": "UHJvZHVjdDoz",
                    "name": "Cheese",
                    "isAvailable": false,
                    "thumbnail": {"url": null},
                    "variants": [
                      {
                        "id": "UHJvZHVjdFZhcmlhbnQ6MzA=",
                        "name": "200g",
                        "quantityAvailable": 5,
                        "pricing": {"price": {"gross": {"amount": 4.50, "currency": "USD"}}}
                      }
                    ]
                  }
                }
              ]
            }
          }
        }
        """

        def handler(
            _req: urllib.request.Request,
            payload: dict[str, object],
            _timeout: float,
        ) -> cp.TransportResponse:
            variables = payload["variables"]
            assert isinstance(variables, dict)
            if variables["after"] is None:
                return _raw_response(page1_json)
            if variables["after"] == opaque_cursor:
                return _raw_response(page2_json)
            raise AssertionError(f"Unexpected cursor: {variables['after']!r}")

        transport = StubTransport(handler)
        config = cp.ProbeConfig(
            graphql_url=TEST_URL,
            channel_slug="default-channel",
            page_size=2,
            max_pages=5,
            timeout_seconds=7.5,
        )
        report = cp.run_probe(config, transport=transport)

        # Verify 2 pages fetched, exact cursor forwarded, timeout forwarded, no Authorization header.
        self.assertEqual(len(transport.requests), 2)
        self.assertEqual(transport.timeouts, [7.5, 7.5])
        self.assertIsNone(transport.payloads[0]["variables"]["after"])
        self.assertEqual(transport.payloads[1]["variables"]["after"], opaque_cursor)
        for req in transport.requests:
            header_names = {k.lower() for k, _ in req.header_items()}
            self.assertNotIn("authorization", header_names)
            self.assertNotIn("cookie", header_names)

        result = report.primary
        self.assertTrue(result.auth_header_absent_verified)
        self.assertEqual(result.pages_fetched, 2)
        self.assertEqual(result.total_count, 3)
        self.assertEqual(len(result.products), 3)
        self.assertEqual(result.currencies, ("USD",))

        # Verify exact Decimal parsing of 1.99 (no float rounding drift).
        milk = result.products[0]
        self.assertEqual(milk.product_id, "UHJvZHVjdDox")
        self.assertEqual(len(milk.variants), 2)
        v1, v2 = milk.variants
        self.assertNotEqual(milk.product_id, v1.variant_id)
        self.assertEqual(v1.price, cp.NormalizedMoney(amount=Decimal("1.99"), currency="USD"))
        self.assertEqual(str(v1.price.amount), "1.99")
        self.assertEqual(v1.stock_state, cp.StockState.IN_STOCK)
        self.assertEqual(v2.quantity_available, 0)
        self.assertEqual(v2.stock_state, cp.StockState.OUT_OF_STOCK)

        # Verify null semantics: quantityAvailable=null is UNKNOWN (not 0 and not infinity),
        # isAvailable=null is UNKNOWN, thumbnail=null -> None.
        bread = result.products[1]
        self.assertIsNone(bread.is_available)
        self.assertEqual(bread.availability_state, cp.AvailabilityState.UNKNOWN)
        self.assertIsNone(bread.thumbnail_url)
        bread_v = bread.variants[0]
        self.assertIsNone(bread_v.quantity_available)
        self.assertEqual(bread_v.stock_state, cp.StockState.UNKNOWN)
        self.assertEqual(bread_v.price, cp.NormalizedMoney(amount=Decimal("2"), currency="USD"))

        # Verify summary metrics and anonymization (no raw product names, URLs, or cursors).
        summary = report.to_anonymized_dict()
        summary_json = json.dumps(summary)
        self.assertEqual(summary["primary"]["multi_variant_product_count"], 1)
        self.assertEqual(summary["primary"]["stock_counts"], {"in_stock": 2, "out_of_stock": 1, "unknown": 1})
        self.assertEqual(summary["primary"]["availability_counts"], {"available": 1, "unavailable": 1, "unknown": 1})
        self.assertEqual(summary["primary"]["thumbnail_counts"], {"present": 1, "null": 2})
        self.assertNotIn("Milk 1L", summary_json)
        self.assertNotIn("cdn.example.test", summary_json)
        self.assertNotIn("cursor+page1", summary_json)

    def test_empty_catalog_fails_by_default_as_unavailable_channel_and_succeeds_with_allow_empty(
        self,
    ) -> None:
        payload = _make_page_payload(
            total_count=0,
            has_next_page=False,
            end_cursor=None,
            products=[],
        )
        strict_config = cp.ProbeConfig(
            graphql_url=TEST_URL,
            channel_slug="nonexistent-channel-probe",
        )
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(strict_config, transport=StubTransport(lambda *_: _json_response(payload)))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.CHANNEL_EMPTY_OR_UNAVAILABLE)
        self.assertEqual(ctx.exception.details["response_kind"], "empty_connection")

        allow_empty_config = cp.ProbeConfig(
            graphql_url=TEST_URL,
            channel_slug="empty-channel",
            allow_empty=True,
        )
        report = cp.run_probe(
            allow_empty_config,
            transport=StubTransport(lambda *_: _json_response(payload)),
        )
        summary = report.primary.to_anonymized_summary()
        self.assertTrue(summary["is_empty"])
        self.assertEqual(summary["product_count"], 0)
        self.assertEqual(summary["total_count"], 0)
        self.assertEqual(summary["variant_count"], 0)
        self.assertEqual(summary["currencies"], [])
        self.assertEqual(summary["price_range"], {"min": None, "max": None})

    def test_missing_price_null_levels_are_normalized_without_defaulting_to_zero(self) -> None:
        products = [
            _make_product(
                "prod-1",
                "Null Prices",
                variants=[
                    _make_variant("var-1", name="A", pricing_override=None),
                    _make_variant("var-2", name="B", pricing_override={"price": None}),
                    _make_variant("var-3", name="C", pricing_override={"price": {"gross": None}}),
                    _make_variant(
                        "var-4",
                        name="D",
                        pricing_override={"price": {"gross": {"amount": None, "currency": "USD"}}},
                    ),
                    _make_variant(
                        "var-5",
                        name="E",
                        pricing_override={"price": {"gross": {"amount": "1.99", "currency": None}}},
                    ),
                ],
            )
        ]
        payload = _make_page_payload(
            total_count=1,
            has_next_page=False,
            end_cursor=None,
            products=products,
        )
        transport = StubTransport(lambda *_: _json_response(payload))
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")

        report = cp.run_probe(config, transport=transport)
        variants = report.primary.products[0].variants
        expected_statuses = [
            cp.PriceStatus.MISSING_PRICING,
            cp.PriceStatus.MISSING_PRICE,
            cp.PriceStatus.MISSING_GROSS,
            cp.PriceStatus.MISSING_AMOUNT,
            cp.PriceStatus.MISSING_CURRENCY,
        ]
        for variant, expected_status in zip(variants, expected_statuses, strict=True):
            self.assertIsNone(variant.price)
            self.assertEqual(variant.price_status, expected_status)

        summary = report.primary.to_anonymized_summary()
        self.assertEqual(summary["priced_variant_count"], 0)
        self.assertEqual(summary["missing_price_variant_count"], 5)
        self.assertEqual(summary["price_status_counts"]["missing_pricing"], 1)
        self.assertEqual(summary["price_status_counts"]["missing_price"], 1)
        self.assertEqual(summary["price_status_counts"]["missing_gross"], 1)
        self.assertEqual(summary["price_status_counts"]["missing_amount"], 1)
        self.assertEqual(summary["price_status_counts"]["missing_currency"], 1)

    def test_binary_float_amount_rejected_by_decimal_parser(self) -> None:
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.parse_variant_pricing(
                {"price": {"gross": {"amount": 1.99, "currency": "USD"}}},
                channel_slug="default-channel",
                product_index=0,
                variant_index=0,
            )
        self.assertEqual(ctx.exception.code, cp.ErrorCode.INVALID_PRICE)

    def test_negative_price_and_invalid_currency_fail_contract(self) -> None:
        bad_price_raw = """
        {
          "data": {
            "shop": {"name": "Stub Market"},
            "products": {
              "totalCount": 1,
              "pageInfo": {"hasNextPage": false, "endCursor": null},
              "edges": [{
                "node": {
                  "id": "p1",
                  "name": "Item",
                  "isAvailable": true,
                  "thumbnail": null,
                  "variants": [{
                    "id": "v1",
                    "name": "Unit",
                    "quantityAvailable": 1,
                    "pricing": {"price": {"gross": {"amount": -0.01, "currency": "USD"}}}
                  }]
                }
              }]
            }
          }
        }
        """
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(lambda *_: _raw_response(bad_price_raw)))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.INVALID_PRICE)

        bad_currency_payload = _make_page_payload(
            total_count=1,
            has_next_page=False,
            end_cursor=None,
            products=[
                _make_product(
                    "p1",
                    "Item",
                    variants=[_make_variant("v1", amount=1, currency="usd")],
                )
            ],
        )
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(
                config,
                transport=StubTransport(lambda *_: _json_response(bad_currency_payload)),
            )
        self.assertEqual(ctx.exception.code, cp.ErrorCode.INVALID_CURRENCY)


class PaginationFailureTests(unittest.TestCase):
    def test_adjacent_cursor_loop_detected(self) -> None:
        def handler(
            _req: urllib.request.Request,
            payload: dict[str, object],
            _timeout: float,
        ) -> cp.TransportResponse:
            variables = payload["variables"]
            assert isinstance(variables, dict)
            page_idx = 1 if variables["after"] is None else 2
            return _json_response(
                _make_page_payload(
                    total_count=4,
                    has_next_page=True,
                    end_cursor="cursor-repeat",
                    products=[
                        _make_product(
                            f"p-{page_idx}",
                            f"Product {page_idx}",
                            variants=[_make_variant(f"v-{page_idx}", amount=1)],
                        )
                    ],
                )
            )

        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel", page_size=1)
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(handler))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.CURSOR_LOOP)
        self.assertEqual(ctx.exception.details["loop_kind"], "adjacent")

    def test_non_adjacent_cursor_loop_detected(self) -> None:
        responses = [
            _make_page_payload(
                total_count=10,
                has_next_page=True,
                end_cursor="cursor-1",
                products=[_make_product("p1", "P1", variants=[_make_variant("v1", amount=1)])],
            ),
            _make_page_payload(
                total_count=10,
                has_next_page=True,
                end_cursor="cursor-2",
                products=[_make_product("p2", "P2", variants=[_make_variant("v2", amount=2)])],
            ),
            _make_page_payload(
                total_count=10,
                has_next_page=True,
                end_cursor="cursor-1",
                products=[_make_product("p3", "P3", variants=[_make_variant("v3", amount=3)])],
            ),
        ]
        index = 0

        def handler(*_args: object) -> cp.TransportResponse:
            nonlocal index
            payload = responses[index]
            index += 1
            return _json_response(payload)

        config = cp.ProbeConfig(
            graphql_url=TEST_URL,
            channel_slug="default-channel",
            page_size=1,
            max_pages=10,
        )
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(handler))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.CURSOR_LOOP)
        self.assertEqual(ctx.exception.details["loop_kind"], "non_adjacent")

    def test_has_next_page_without_end_cursor_fails(self) -> None:
        for missing_cursor in (None, ""):
            with self.subTest(missing_cursor=missing_cursor):
                payload = _make_page_payload(
                    total_count=2,
                    has_next_page=True,
                    end_cursor=missing_cursor,
                    products=[_make_product("p1", "P1", variants=[_make_variant("v1", amount=1)])],
                )
                config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
                with self.assertRaises(cp.ProbeError) as ctx:
                    cp.run_probe(config, transport=StubTransport(lambda *_: _json_response(payload)))
                self.assertEqual(ctx.exception.code, cp.ErrorCode.CURSOR_MISSING)

    def test_max_pages_limit_stops_pagination(self) -> None:
        calls = 0

        def handler(*_args: object) -> cp.TransportResponse:
            nonlocal calls
            calls += 1
            return _json_response(
                _make_page_payload(
                    total_count=5,
                    has_next_page=True,
                    end_cursor=f"cursor-{calls}",
                    products=[
                        _make_product(
                            f"p-{calls}",
                            f"P{calls}",
                            variants=[_make_variant(f"v-{calls}", amount=1)],
                        )
                    ],
                )
            )

        config = cp.ProbeConfig(
            graphql_url=TEST_URL,
            channel_slug="default-channel",
            page_size=1,
            max_pages=2,
        )
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(handler))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.MAX_PAGES_EXCEEDED)
        self.assertEqual(calls, 2)


class IdentityAndCountFailureTests(unittest.TestCase):
    def test_duplicate_product_id_fails(self) -> None:
        payload = _make_page_payload(
            total_count=2,
            has_next_page=False,
            end_cursor=None,
            products=[
                _make_product("dup-p", "Item A", variants=[_make_variant("v1", amount=1)]),
                _make_product("dup-p", "Item B", variants=[_make_variant("v2", amount=2)]),
            ],
        )
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(lambda *_: _json_response(payload)))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.DUPLICATE_PRODUCT_ID)

    def test_duplicate_variant_id_fails(self) -> None:
        payload = _make_page_payload(
            total_count=2,
            has_next_page=False,
            end_cursor=None,
            products=[
                _make_product("p1", "Item A", variants=[_make_variant("dup-v", amount=1)]),
                _make_product("p2", "Item B", variants=[_make_variant("dup-v", amount=2)]),
            ],
        )
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(lambda *_: _json_response(payload)))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.DUPLICATE_VARIANT_ID)

    def test_product_and_variant_id_collision_fails(self) -> None:
        payload = _make_page_payload(
            total_count=1,
            has_next_page=False,
            end_cursor=None,
            products=[
                _make_product("same-id", "Item A", variants=[_make_variant("same-id", amount=1)]),
            ],
        )
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(lambda *_: _json_response(payload)))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.PRODUCT_VARIANT_ID_COLLISION)

    def test_total_count_mismatch_fails(self) -> None:
        payload = _make_page_payload(
            total_count=5,
            has_next_page=False,
            end_cursor=None,
            products=[
                _make_product("p1", "Item A", variants=[_make_variant("v1", amount=1)]),
            ],
        )
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(lambda *_: _json_response(payload)))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.TOTAL_COUNT_MISMATCH)


class GraphQLErrorAndChannelFailureTests(unittest.TestCase):
    def test_http_200_partial_response_classified_separately(self) -> None:
        payload = {
            "data": {
                "shop": {"name": "Stub Market"},
                "products": None,
            },
            "errors": [
                {
                    "message": "Internal resolver timeout",
                    "path": ["products"],
                    "extensions": {"code": "INTERNAL_SERVER_ERROR"},
                }
            ],
        }
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(lambda *_: _json_response(payload)))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.GRAPHQL_PARTIAL_RESPONSE)
        self.assertEqual(ctx.exception.details["response_kind"], "partial_data")
        self.assertEqual(ctx.exception.details["present_root_fields"], ["shop"])
        self.assertEqual(ctx.exception.details["null_root_fields"], ["products"])

    def test_http_200_errors_with_data_null_classified_separately(self) -> None:
        payload = {
            "data": None,
            "errors": [
                {
                    "message": "Cannot query field 'products' on type 'Query'.",
                    "extensions": {"code": "GRAPHQL_VALIDATION_FAILED"},
                }
            ],
        }
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(lambda *_: _json_response(payload)))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.GRAPHQL_NULL_DATA)
        self.assertEqual(ctx.exception.details["response_kind"], "null_data")
        self.assertEqual(ctx.exception.details["error_count"], 1)

    def test_http_200_data_null_without_errors_fails(self) -> None:
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(lambda *_: _json_response({"data": None})))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.GRAPHQL_NULL_DATA)
        self.assertEqual(ctx.exception.details["error_count"], 0)

    def test_unavailable_channel_graphql_error_classified(self) -> None:
        payload = {
            "data": {"shop": {"name": "Stub Market"}, "products": None},
            "errors": [
                {
                    "message": "Channel with 'nonexistent-channel-probe' slug does not exist.",
                    "path": ["products"],
                    "extensions": {"exception": {"code": "ChannelNotFound"}},
                }
            ],
        }
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="nonexistent-channel-probe")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(lambda *_: _json_response(payload)))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.CHANNEL_UNAVAILABLE)
        self.assertEqual(ctx.exception.details["channel_slug"], "nonexistent-channel-probe")

    def test_unavailable_channel_products_null_without_errors_classified(self) -> None:
        payload = {"data": {"shop": {"name": "Stub Market"}, "products": None}}
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="inactive-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(lambda *_: _json_response(payload)))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.CHANNEL_UNAVAILABLE)

    def test_http_500_and_timeout_classified(self) -> None:
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(
                config,
                transport=StubTransport(lambda *_: _raw_response("Internal error", status_code=500)),
            )
        self.assertEqual(ctx.exception.code, cp.ErrorCode.HTTP_ERROR)
        self.assertEqual(ctx.exception.details["status_code"], 500)

        class TimeoutTransport:
            def send(
                self,
                request: urllib.request.Request,
                timeout_seconds: float,
            ) -> cp.TransportResponse:
                raise cp.ProbeError(
                    cp.ErrorCode.TIMEOUT_ERROR,
                    f"Timed out after {timeout_seconds}s",
                )

        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=TimeoutTransport())
        self.assertEqual(ctx.exception.code, cp.ErrorCode.TIMEOUT_ERROR)

    def test_invalid_json_classified(self) -> None:
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(
                config,
                transport=StubTransport(lambda *_: _raw_response("<html>not json</html>")),
            )
        self.assertEqual(ctx.exception.code, cp.ErrorCode.INVALID_JSON)


class MultiChannelBoundaryTests(unittest.TestCase):
    def test_two_channels_do_not_mix_currencies_prices_or_availability(self) -> None:
        usd_payload = """
        {
          "data": {
            "shop": {"name": "Stub Market"},
            "products": {
              "totalCount": 2,
              "pageInfo": {"hasNextPage": false, "endCursor": null},
              "edges": [
                {
                  "node": {
                    "id": "prod-shared",
                    "name": "Coffee Beans",
                    "isAvailable": true,
                    "thumbnail": {"url": "https://cdn.example.test/coffee.jpg"},
                    "variants": [
                      {
                        "id": "var-shared-1",
                        "name": "250g",
                        "quantityAvailable": 20,
                        "pricing": {"price": {"gross": {"amount": 9.99, "currency": "USD"}}}
                      }
                    ]
                  }
                },
                {
                  "node": {
                    "id": "prod-only-usd",
                    "name": "US Exclusive",
                    "isAvailable": true,
                    "thumbnail": null,
                    "variants": [
                      {
                        "id": "var-usd-only",
                        "name": "1pc",
                        "quantityAvailable": 4,
                        "pricing": {"price": {"gross": {"amount": 5.00, "currency": "USD"}}}
                      }
                    ]
                  }
                }
              ]
            }
          }
        }
        """
        pln_payload = """
        {
          "data": {
            "shop": {"name": "Stub Market"},
            "products": {
              "totalCount": 1,
              "pageInfo": {"hasNextPage": false, "endCursor": null},
              "edges": [
                {
                  "node": {
                    "id": "prod-shared",
                    "name": "Coffee Beans",
                    "isAvailable": false,
                    "thumbnail": {"url": "https://cdn.example.test/coffee.jpg"},
                    "variants": [
                      {
                        "id": "var-shared-1",
                        "name": "250g",
                        "quantityAvailable": 0,
                        "pricing": {"price": {"gross": {"amount": 39.99, "currency": "PLN"}}}
                      }
                    ]
                  }
                }
              ]
            }
          }
        }
        """

        def handler(
            _req: urllib.request.Request,
            payload: dict[str, object],
            _timeout: float,
        ) -> cp.TransportResponse:
            variables = payload["variables"]
            assert isinstance(variables, dict)
            if variables["channel"] == "default-channel":
                return _raw_response(usd_payload)
            if variables["channel"] == "channel-pln":
                return _raw_response(pln_payload)
            raise AssertionError(f"Unexpected channel: {variables['channel']!r}")

        config = cp.ProbeConfig(
            graphql_url=TEST_URL,
            channel_slug="default-channel",
            secondary_channel_slug="channel-pln",
        )
        report = cp.run_probe(config, transport=StubTransport(handler))

        self.assertEqual(report.primary.currencies, ("USD",))
        assert report.secondary is not None
        self.assertEqual(report.secondary.currencies, ("PLN",))
        self.assertEqual(report.primary.products[0].variants[0].price, cp.NormalizedMoney(Decimal("9.99"), "USD"))
        self.assertEqual(report.secondary.products[0].variants[0].price, cp.NormalizedMoney(Decimal("39.99"), "PLN"))
        self.assertEqual(report.primary.products[0].channel_slug, "default-channel")
        self.assertEqual(report.secondary.products[0].channel_slug, "channel-pln")

        assert report.comparison is not None
        self.assertTrue(report.comparison.currencies_disjoint)
        self.assertEqual(report.comparison.shared_product_count, 1)
        self.assertEqual(report.comparison.only_primary_product_count, 1)
        self.assertEqual(report.comparison.only_secondary_product_count, 0)
        self.assertEqual(report.comparison.shared_variant_count, 1)
        self.assertEqual(report.comparison.shared_products_different_availability, 1)
        self.assertEqual(report.comparison.shared_variants_different_currency, 1)
        self.assertEqual(report.comparison.shared_variants_different_amount, 1)
        self.assertEqual(report.comparison.shared_variants_different_quantity, 1)
        self.assertTrue(report.comparison.channel_divergence_observed)

    def test_mixed_currencies_within_single_channel_fail(self) -> None:
        payload = _make_page_payload(
            total_count=2,
            has_next_page=False,
            end_cursor=None,
            products=[
                _make_product("p1", "Item 1", variants=[_make_variant("v1", amount=1, currency="USD")]),
                _make_product("p2", "Item 2", variants=[_make_variant("v2", amount=2, currency="PLN")]),
            ],
        )
        config = cp.ProbeConfig(graphql_url=TEST_URL, channel_slug="default-channel")
        with self.assertRaises(cp.ProbeError) as ctx:
            cp.run_probe(config, transport=StubTransport(lambda *_: _json_response(payload)))
        self.assertEqual(ctx.exception.code, cp.ErrorCode.MIXED_CHANNEL_CURRENCY)


class CliExitCodeTests(unittest.TestCase):
    def test_missing_required_env_returns_exit_code_2(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        code = cp.main(argv=[], env={}, stdout=stdout, stderr=stderr)
        self.assertEqual(code, cp.EXIT_CONFIG_ERROR)
        self.assertEqual(stdout.getvalue(), "")
        err_payload = json.loads(stderr.getvalue())
        self.assertEqual(err_payload["error"]["code"], cp.ErrorCode.CONFIG_MISSING.value)

    def test_missing_channel_slug_returns_exit_code_2(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        code = cp.main(
            argv=[],
            env={cp.ENV_GRAPHQL_URL: TEST_URL},
            stdout=stdout,
            stderr=stderr,
        )
        self.assertEqual(code, cp.EXIT_CONFIG_ERROR)
        err_payload = json.loads(stderr.getvalue())
        self.assertEqual(err_payload["error"]["code"], cp.ErrorCode.CONFIG_MISSING.value)

    def test_invalid_env_values_return_exit_code_2(self) -> None:
        invalid_envs = [
            {cp.ENV_GRAPHQL_URL: "ftp://example.test/graphql/", cp.ENV_CHANNEL_SLUG: "default"},
            {cp.ENV_GRAPHQL_URL: "https://user:pass@example.test/graphql/", cp.ENV_CHANNEL_SLUG: "default"},
            {cp.ENV_GRAPHQL_URL: TEST_URL, cp.ENV_CHANNEL_SLUG: "bad slug"},
            {
                cp.ENV_GRAPHQL_URL: TEST_URL,
                cp.ENV_CHANNEL_SLUG: "default-channel",
                cp.ENV_SECONDARY_CHANNEL_SLUG: "default-channel",
            },
            {
                cp.ENV_GRAPHQL_URL: TEST_URL,
                cp.ENV_CHANNEL_SLUG: "default-channel",
                cp.ENV_PAGE_SIZE: "0",
            },
            {
                cp.ENV_GRAPHQL_URL: TEST_URL,
                cp.ENV_CHANNEL_SLUG: "default-channel",
                cp.ENV_MAX_PAGES: "-1",
            },
            {
                cp.ENV_GRAPHQL_URL: TEST_URL,
                cp.ENV_CHANNEL_SLUG: "default-channel",
                cp.ENV_TIMEOUT_SECONDS: "nan",
            },
        ]
        for env in invalid_envs:
            with self.subTest(env=env):
                stdout = io.StringIO()
                stderr = io.StringIO()
                code = cp.main(argv=[], env=env, stdout=stdout, stderr=stderr)
                self.assertEqual(code, cp.EXIT_CONFIG_ERROR)
                err_payload = json.loads(stderr.getvalue())
                self.assertEqual(err_payload["error"]["code"], cp.ErrorCode.CONFIG_INVALID.value)

    def test_contract_failure_returns_exit_code_1(self) -> None:
        payload = {
            "data": {"shop": {"name": "Stub Market"}, "products": None},
            "errors": [
                {
                    "message": "Channel with 'bad-channel' slug does not exist.",
                    "path": ["products"],
                    "extensions": {"exception": {"code": "ChannelNotFound"}},
                }
            ],
        }
        stdout = io.StringIO()
        stderr = io.StringIO()
        code = cp.main(
            argv=[],
            env={
                cp.ENV_GRAPHQL_URL: TEST_URL,
                cp.ENV_CHANNEL_SLUG: "bad-channel",
            },
            transport=StubTransport(lambda *_: _json_response(payload)),
            stdout=stdout,
            stderr=stderr,
        )
        self.assertEqual(code, cp.EXIT_CONTRACT_ERROR)
        self.assertEqual(stdout.getvalue(), "")
        err_payload = json.loads(stderr.getvalue())
        self.assertEqual(err_payload["error"]["code"], cp.ErrorCode.CHANNEL_UNAVAILABLE.value)

    def test_cli_success_returns_exit_code_0_and_sanitizes_endpoint(self) -> None:
        payload = _make_page_payload(
            total_count=1,
            has_next_page=False,
            end_cursor=None,
            products=[
                _make_product(
                    "p1",
                    "Sensitive Product Title",
                    variants=[_make_variant("v1", amount=1, currency="USD")],
                )
            ],
        )
        stdout = io.StringIO()
        stderr = io.StringIO()
        code = cp.main(
            argv=["--format", "json"],
            env={
                cp.ENV_GRAPHQL_URL: f"{TEST_URL}?debug_secret=should-not-leak#frag",
                cp.ENV_CHANNEL_SLUG: "default-channel",
            },
            transport=StubTransport(lambda *_: _json_response(payload)),
            stdout=stdout,
            stderr=stderr,
        )
        self.assertEqual(code, cp.EXIT_OK)
        self.assertEqual(stderr.getvalue(), "")
        out = json.loads(stdout.getvalue())
        self.assertEqual(out["status"], "ok")
        self.assertEqual(out["endpoint"], TEST_URL)
        self.assertNotIn("should-not-leak", stdout.getvalue())
        self.assertNotIn("Sensitive Product Title", stdout.getvalue())

        stdout_text = io.StringIO()
        stderr_text = io.StringIO()
        code_text = cp.main(
            argv=["--format", "text"],
            env={
                cp.ENV_GRAPHQL_URL: TEST_URL,
                cp.ENV_CHANNEL_SLUG: "default-channel",
            },
            transport=StubTransport(lambda *_: _json_response(payload)),
            stdout=stdout_text,
            stderr=stderr_text,
        )
        self.assertEqual(code_text, cp.EXIT_OK)
        self.assertIn("STATUS: OK", stdout_text.getvalue())

    def test_ambient_auth_env_vars_are_never_forwarded_or_logged(self) -> None:
        payload = _make_page_payload(
            total_count=1,
            has_next_page=False,
            end_cursor=None,
            products=[
                _make_product(
                    "p1",
                    "Milk",
                    variants=[_make_variant("v1", amount=1, currency="USD")],
                )
            ],
        )
        transport = StubTransport(lambda *_: _json_response(payload))
        stdout = io.StringIO()
        stderr = io.StringIO()
        code = cp.main(
            argv=[],
            env={
                cp.ENV_GRAPHQL_URL: TEST_URL,
                cp.ENV_CHANNEL_SLUG: "default-channel",
                "SALEOR_AUTH_TOKEN": "super-secret-token-value",
                "AUTHORIZATION": "Bearer super-secret-token-value",
            },
            transport=transport,
            stdout=stdout,
            stderr=stderr,
        )
        self.assertEqual(code, cp.EXIT_OK)
        self.assertEqual(len(transport.requests), 1)
        header_names = {k.lower() for k, _ in transport.requests[0].header_items()}
        self.assertNotIn("authorization", header_names)
        self.assertNotIn("super-secret-token-value", stdout.getvalue())
        self.assertNotIn("super-secret-token-value", stderr.getvalue())

    def test_cli_allow_empty_flag_vs_default_empty_channel_exit_codes(self) -> None:
        empty_payload = _make_page_payload(
            total_count=0,
            has_next_page=False,
            end_cursor=None,
            products=[],
        )
        stdout_strict = io.StringIO()
        stderr_strict = io.StringIO()
        strict_code = cp.main(
            argv=[],
            env={
                cp.ENV_GRAPHQL_URL: TEST_URL,
                cp.ENV_CHANNEL_SLUG: "nonexistent-channel-probe",
            },
            transport=StubTransport(lambda *_: _json_response(empty_payload)),
            stdout=stdout_strict,
            stderr=stderr_strict,
        )
        self.assertEqual(strict_code, cp.EXIT_CONTRACT_ERROR)
        err_payload = json.loads(stderr_strict.getvalue())
        self.assertEqual(
            err_payload["error"]["code"],
            cp.ErrorCode.CHANNEL_EMPTY_OR_UNAVAILABLE.value,
        )

        stdout_allow = io.StringIO()
        stderr_allow = io.StringIO()
        allow_code = cp.main(
            argv=["--allow-empty"],
            env={
                cp.ENV_GRAPHQL_URL: TEST_URL,
                cp.ENV_CHANNEL_SLUG: "empty-channel",
            },
            transport=StubTransport(lambda *_: _json_response(empty_payload)),
            stdout=stdout_allow,
            stderr=stderr_allow,
        )
        self.assertEqual(allow_code, cp.EXIT_OK)
        out_payload = json.loads(stdout_allow.getvalue())
        self.assertTrue(out_payload["primary"]["is_empty"])


if __name__ == "__main__":
    unittest.main()

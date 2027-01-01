# Контракт тестового checkout и корзины Saleor (C1)

Статус: схема операций checkout и живой жизненный цикл черновика подтверждены на стенде Saleor Cloud (`https://store-bmtvxslx.eu.saleor.cloud/graphql/`, основной канал `default-channel`, валюта `USD`, контрольный вариант `UHJvZHVjdFZhcmlhbnQ6Mzg0` — Apple Juice, `1.99 USD`, остаток ограничен порогом `50`). Повторяемый CLI-пробник и 28 автономных офлайн-тестов проходят локально; изолированные живые прогоны (`read_only` и однократный `--allow-writes` без `checkoutComplete`) выполнены координатором с `.env.buyer` и завершились с exit `0`. Документ задаёт контракт корзины, расчёта доставки, самовывоза, оплаты и восстановления для реализации Android-модуля корзины и оформления (**C2**).

> **Статус V3 (критичное ограничение):** рабочий черновик checkout в C1 **не закрывает проверку V3** (сквозной заказ под двумя ролями). V3 остаётся открытой до завершения реального тестового заказа и доказательства видимости одного и того же серверного `Order.id` под покупателем и сотрудником в **C4** (после подтверждения **V2**).

Инструмент проверки:
- CLI-пробник (Python 3, только стандартная библиотека): [`tools/saleor/checkout/checkout_probe.py`](../../tools/saleor/checkout/checkout_probe.py)
- Автономные офлайн-тесты (`unittest`, без сети): [`tools/saleor/checkout/test_checkout_probe.py`](../../tools/saleor/checkout/test_checkout_probe.py)

## Границы безопасности и режимы работы C1

- **Read-only по умолчанию.** Без явного флага `--allow-writes` (или `SALEOR_ALLOW_CHECKOUT_WRITES=1`) пробник выполняет **0** мутаций записи checkout: только вход покупателя (`tokenCreate`), чтение `me` и `shop`, интроспекцию схемы (`__type`) и выход (`tokensDeactivateAll`).
- **Постоянный запрет опасных мутаций.** В C1 на уровне формирования запроса и на уровне транспорта (`PolicyEnforcingTransport` и `UrllibGraphQLTransport`) навсегда заблокированы `checkoutComplete`, `checkoutPaymentCreate`, `paymentGatewayInitialize`, `transactionInitialize`, `transactionProcess`, `orderFulfill`, `channelUpdate`, `shopSettingsUpdate` и любые изменения настроек магазина — даже при `--allow-writes`.
- **Изоляция секретов и ссылок.** Учётные данные покупателя читаются только из переменных окружения (`SALEOR_BUYER_EMAIL` / `SALEOR_BUYER_PASSWORD`). Пароли, email, JWT, `refreshToken`, `checkout.token`, `checkout.id`, `user.id`, токенизированные ссылки, cookies, коды получения и сырые тексты ошибок GraphQL **никогда** не выводятся в stdout/stderr.
- **Приватный `--state-file`.** При необходимости сохранить непрозрачный `checkout_id` для продолжения он пишется только в опциональный файл `--state-file <path>` строго **вне git-репозитория** (путь внутри репозитория или символическая ссылка отклоняются с exit `2` до сетевых вызовов) с правами `0600` (`O_NOFOLLOW` + `fchmod(0600)`), без `checkout.token`, URL, email и JWT.
- **Обязательное завершение сессии.** `tokensDeactivateAll` выполняется в блоке `finally` после каждого успешного `tokenCreate` (включая ветки с ошибками). При сбое в write-режиме до `tokensDeactivateAll` выполняется best-effort очистка тестового черновика.

## Подтверждённые операции checkout (Saleor 3.20+)

| Операция | Тип | Сигнатура / ключевые поля | Назначение и инварианты для C2 | Статус на стенде |
| --- | --- | --- | --- | --- |
| `tokenCreate` | Mutation | `tokenCreate(email, password) -> { token, user { id }, errors }` | Вход покупателя; заголовок `Authorization: Bearer <token>` (схема `JWT` удалена в Saleor 3.20+) | Подтверждено |
| `tokensDeactivateAll` | Mutation | `tokensDeactivateAll -> { errors }` | Выход и отзыв активных токенов сессии; обязателен в `finally` пробника и при выходе в приложении | Подтверждено |
| `me` | Query | `me { id checkouts(first) { totalCount edges { node { id } } } orders(first) { totalCount edges { node { id number status checkoutId } } } }` | Контекст текущего покупателя, активные черновики и список собственных заказов с `Order.checkoutId` для сверки после потери ответа | Подтверждено |
| `shop` | Query | `shop { name availablePaymentGateways { id name } }` | Проверка доступных платёжных шлюзов витрины (на стенде возвращает `[]`) | Подтверждено |
| `checkoutCreate` | Mutation | `checkoutCreate(input: { channel, lines: [{ variantId, quantity }], ... }) -> { checkout, errors }` | Создаёт серверный черновик в указанном `channel`; при авторизованном запросе привязывает `checkout.user` к текущему покупателю | Подтверждено |
| `checkout` | Query | `checkout(id: ID, token: UUID) -> Checkout` | Перечитывание актуального состава, цен (`Decimal`), способов доставки, точек самовывоза и статусов оплаты с сервера | Подтверждено |
| `checkoutLinesAdd` | Mutation | `checkoutLinesAdd(id, lines: [{ variantId, quantity }]) -> { checkout, errors }` | **Аддитивное** добавление: увеличивает количество существующей строки или добавляет новую по `variantId` | Подтверждено |
| `checkoutLinesUpdate` | Mutation | `checkoutLinesUpdate(id, lines: [{ lineId, quantity }]) -> { checkout, errors }` | **Абсолютное** задание количества (`1 → 2` устанавливает ровно `2`). В `CheckoutLineUpdateInput` передавать **либо `lineId`, либо `variantId`, но не оба одновременно**; `quantity = 0` удаляет строку | Подтверждено |
| `checkoutLinesDelete` | Mutation | `checkoutLinesDelete(id, linesIds: [ID!]!) -> { checkout, errors }` | Явное удаление одной или нескольких строк по массиву `lineId`; используется при кнопке удаления, очистке корзины и как fallback при отказе `quantity = 0` | Подтверждено |
| `checkoutShippingAddressUpdate` | Mutation | `checkoutShippingAddressUpdate(id, shippingAddress) -> { checkout, errors }` | Привязывает адрес доставки к черновику для расчёта доступных тарифов `shippingMethods` (только для ветки доставки) | Подтверждено |
| `checkoutBillingAddressUpdate` | Mutation | `checkoutBillingAddressUpdate(id, billingAddress) -> { checkout, errors }` | Обновляет платёжный адрес черновика при необходимости схемы стенда | Подтверждено |
| `checkoutDeliveryMethodUpdate` | Mutation | `checkoutDeliveryMethodUpdate(id, deliveryMethodId) -> { checkout, errors }` | Выбирает тариф доставки (`ShippingMethod.id`) или точку самовывоза (`Warehouse.id` из `availableCollectionPoints`) и пересчитывает `shippingPrice`/`totalPrice` на сервере | Подтверждено |
| `checkoutComplete` | Mutation | `checkoutComplete(id) -> { order, confirmationNeeded, confirmationData, errors }` | Финализация черновика в `Order`. **В C1 строго запрещена к вызову**; проверяется только схема payload, реальное оформление относится к **C4** | Схема подтверждена (в C1 заблокирована) |
| `checkoutDelete` | Mutation | `checkoutDelete(id) -> { errors }` | Удаление черновика. В Saleor 3.20+ может требовать право `MANAGE_CHECKOUTS` (только staff/app) и возвращать `PermissionDenied` для покупателя — см. правило очистки ниже | Подтверждено (права зависят от роли) |

## Контракт строк корзины, сумм (`Decimal`) и очистки для C2

### Связь `lineId` ↔ `variantId` и изменение количества
- **Разделение идентификаторов:** `line.id` (`CheckoutLine`) стабилен при обновлении количества и строго отличен от `variant.id` (`ProductVariant`) и `checkout.id` (`Checkout`). Каталог адресует позицию по `(channelSlug, variantId)`, а изменение/удаление существующей строки корзины адресуется по `lineId`.
- **Абсолютное vs аддитивное количество:**
  - Для степпера `− N +` и прямого ввода количества использовать `checkoutLinesUpdate(id, lines: [{ lineId, quantity: N }])` (идемпотентное абсолютное значение — повторный запрос с `quantity = 2` оставит `2`, а не `4`).
  - `checkoutLinesAdd(id, lines: [{ variantId, quantity: 1 }])` использовать только при добавлении варианта, которого ещё нет в текущем черновике.
  - **Запрещено** передавать одновременно `lineId` и `variantId` в одном элементе `CheckoutLineUpdateInput` (Saleor 3.20+ отклоняет такую комбинацию ошибкой валидации).
- **Удаление строки и очистка корзины:**
  - При снижении количества до `0` предпочтителен вызов `checkoutLinesUpdate(id, lines: [{ lineId, quantity: 0 }])` с проверкой `checkout.lines` и автоматическим fallback на `checkoutLinesDelete(id, linesIds: [lineId])`.
  - Для кнопки «Очистить корзину» на клиенте покупателя надёжно передавать все `lineId` в `checkoutLinesDelete(id, linesIds: [...])`, а не рассчитывать на `checkoutDelete`: если `checkoutDelete` возвращает `PermissionDenied` (право `MANAGE_CHECKOUTS` доступно только staff/app), пустой черновик (`lines == []`, `subtotalPrice == 0`) считается корректно очищенным.

### Поля `Checkout` и арифметика `Decimal`
- Все денежные суммы в клиенте и пробнике обязаны парситься строго как `Decimal` / `BigDecimal` (`json.loads(..., parse_float=Decimal)`, без промежуточных `float`/`Double`).
- Единая валюта канала: `lines[].unitPrice.gross.currency`, `lines[].totalPrice.gross.currency`, `subtotalPrice.gross.currency`, `shippingPrice.gross.currency`, `totalPrice.gross.currency`, `discount.currency`, `totalBalance.currency` и `shippingMethods[].price.currency` (а также `channel.currencyCode`, если он присутствует в ответе) обязаны совпадать. Смешивание валют — нарушение контракта (`MIXED_CHECKOUT_CURRENCY`).
- **Права на `Channel.currencyCode` (подтверждено на стенде):** в Saleor 3.20+ поле `Checkout.channel.currencyCode` возвращает `PermissionDenied` для пользовательских (не-staff) токенов покупателя. Покупательский клиент обязан запрашивать только `channel { slug }` и брать валюту из денежных полей (`totalPrice.gross.currency`, `subtotalPrice.gross.currency`, цен строк).
- Инварианты пересчёта:
  - `line.totalPrice.gross.amount == line.unitPrice.gross.amount * Decimal(line.quantity)` (например, `1.99 * 2 == 3.98 USD`).
  - При `discount.amount == 0`: `subtotalPrice.gross.amount == sum(line.totalPrice.gross.amount)` и `totalPrice.gross.amount == subtotalPrice.gross.amount + shippingPrice.gross.amount`.
  - **Отрицательный `totalBalance`:** в Saleor 3.20+ `totalBalance = (authorized + charged) - totalPrice`, поэтому до оплаты `totalBalance.amount` **отрицателен** (например, `-3.98 USD`). Парсер обязан разрешать отрицательные значения только для `totalBalance` и запрещать их для цен и итогов.
- **Права на `Checkout.transactions`:** поле `transactions` присутствует в схеме типа `Checkout`, но в Saleor 3.20+ его чтение требует `HANDLE_PAYMENTS` или `MANAGE_ORDERS`. Покупательский клиент **не должен** включать `transactions` в запросы `checkout` — состояние оплаты читается через `authorizeStatus`, `chargeStatus`, `totalBalance` и `shop.availablePaymentGateways`.

## Доставка до вызова внешней службы и статус самовывоза (Click and Collect)

### Поле `delivery` (вместо `deliveryMethod`)
- На данном стенде Saleor 3.20+ активное поле выбранного способа получения в типе `Checkout` называется **`delivery`**, а не устаревшее `deliveryMethod`.
- В пробнике безопасно запрашивается `delivery { __typename }`, а точный состав полей типа `Delivery` (или `DeliveryMethod`) считывается read-only интроспекцией (`CheckoutContractIntrospection`) без риска ошибок валидации GraphQL.

### Сценарий доставки без вызова внешнего курьера
1. Признак необходимости доставки/получения: `Checkout.isShippingRequired`.
2. После выбора ветки «Доставка» и ввода адреса покупатель обновляет адрес через `checkoutShippingAddressUpdate(id, shippingAddress)`. Без заданного `shippingAddress` список `shippingMethods` в Saleor может быть пуст (`[]`).
3. Сервер возвращает доступные тарифы `shippingMethods { id name price { amount currency } }`.
4. Выбор тарифа через `checkoutDeliveryMethodUpdate(id, deliveryMethodId)` пересчитывает `shippingPrice` и `totalPrice` **исключительно на сервере Saleor**, не создавая заявку у внешнего B2B-партнёра.
5. **Граница B2B-доставки (по [`workflows.md`](../product/workflows.md) и [`api.md`](../api.md)):** внешняя курьерская интеграция никогда не вызывается на этапе корзины/черновика и вообще не вызывается для самовывоза; передача во внешнюю службу доставки допускается только после завершения сборки заказа.

### Статус Click and Collect (самовывоз)
- Доступные точки самовывоза возвращаются в `Checkout.availableCollectionPoints { id name isPrivate clickAndCollectOption address { city streetAddress1 } }`.
- Возможные значения `clickAndCollectOption` на складах Saleor: `LOCAL` (выдача локального остатка точки) и `ALL` (выдача с возможностью перемещения).
- **Факт живого прогона (`default-channel`):** стенд вернул `click_and_collect_available = true`, **4** точки самовывоза (`collection_point_options = ["ALL", "LOCAL"]`, из них `collection_points_private_count = 2`).
- Пробник честно выставляет `click_and_collect_available = len(availableCollectionPoints) > 0` и **не фальсифицирует** наличие самовывоза при пустом списке `[]`.
- **Обработка в C2 при `availableCollectionPoints == []`:** если для конкретного канала или набора товаров стенд возвращает пустой список точек самовывоза, клиент обязан явно отображать недоступность самовывоза (не подставлять фиктивный `shippingMethod` вместо самовывоза и не вызывать ветку доставки). Для полного сквозного самовывоза в C4 требуется выбор реальной точки через `checkoutDeliveryMethodUpdate` и завершение заказа под обеими ролями.

## Схема оплаты и ограничения стенда

- **Legacy-мутация отсутствует:** `checkoutPaymentCreate` удалена в этой версии Saleor 3.20+. В схеме присутствуют современные мутации Transaction API: `paymentGatewayInitialize`, `transactionInitialize`, `transactionProcess`.
- **Состояние стенда:** запрос `shop { name availablePaymentGateways { id name } }` на `store-bmtvxslx.eu.saleor.cloud` возвращает **`availablePaymentGateways: []`**.
- **Честный флаг готовности оплаты:** пробник вычисляет `test_payment_available = len(shop.availablePaymentGateways) > 0` (плюс фиксирует `authorizeStatus`, `chargeStatus`, `totalBalance`). При пустом списке шлюзов `test_payment_available` строго равен `false`.
- **Требование для C2 и C4:** C2 не должна имитировать успешное списание при отсутствии шлюза; для реального вызова `checkoutComplete` в C4 потребуется либо подключённый тестовый Transaction API / Dummy-шлюз на стенде, либо подтверждённый сценарий оформления без оплаты (сверка поведения `checkoutComplete` при `chargeStatus = NONE` отложена строго в C4).

## Восстановление результата после потери ответа (`UC-02`)

- **Подтверждённый механизм в схеме:** тип `Order` содержит поле **`Order.checkoutId`**, и оно доступно покупателю в запросе `me { orders(first) { edges { node { id number status checkoutId } } } }`.
- **Алгоритм «Проверить результат» для C2/C4 при таймауте или обрыве сети на `checkoutComplete(id)`:**
  1. Клиент сохраняет локальный непрозрачный `checkoutId` перед отправкой `checkoutComplete` и **не сбрасывает** контекст корзины при сетевой ошибке/таймауте.
  2. При нажатии «Проверить результат» клиент сперва перечитывает `me.orders(first: N)` и ищет заказ с совпавшим `checkoutId`.
  3. Если заказ найден — оформление уже завершилось на сервере: клиент открывает карточку найденного заказа без повторного вызова `checkoutComplete` (дубль исключён).
  4. Если заказ не найден — клиент перечитывает `checkout(id)`:
     - если черновик всё ещё существует и не завершён, можно показать актуальные цены/остатки и предложить повторное подтверждение;
     - если черновик уже исчез (удалён при завершении), выполнить повторное чтение `me.orders` перед любыми новыми действиями.
- Точное соответствие формата `Order.checkoutId` и `Checkout.id` (Relay Global ID vs UUID) дополнительно верифицируется при первом фактическом `checkoutComplete` в **C4**.

## Изоляция и приватность идентификатора черновика

- **Привязка к владельцу:** в write-сценарии пробник жёстко требует `checkout.user.id == me.id` (`CHECKOUT_OWNER_MISMATCH` при расхождении).
- **Анонимное чтение `checkout(id)`:** пробник выполняет отдельный запрос `CheckoutAnonymousIsolationCheck` строго без заголовков `Authorization` и `Cookie` и фиксирует фактический ответ стенда (`"denied"`, `"not_found"` или `"readable_by_id"` + `anonymous_lines_visible`).
- **Требование безопасности для Android (C2):** в Saleor идентификатор `Checkout.id` кодирует UUID черновика (`Checkout:<uuid>`), поэтому при статусе `"readable_by_id"` сам `checkout.id` ведёт себя как capability-токен. Клиент **обязан** хранить `checkoutId` только в приватном локальном хранилище приложения, очищать его при выходе из аккаунта и никогда не записывать `checkout.id` / `checkout.token` в логи, аналитику, Crashlytics или открытые URL.

## Коды возврата и диагностика CLI

| Exit | Коды ошибок (`error.code`) | Причина |
| --- | --- | --- |
| `0` | — | Контракт подтверждён (`read_only` или `write_draft`), `checkoutComplete` не вызывался, `tokensDeactivateAll` выполнен |
| `2` | `CONFIG_MISSING`, `CONFIG_INVALID` | Отсутствуют `SALEOR_GRAPHQL_URL`, `SALEOR_CHANNEL_SLUG`, `SALEOR_BUYER_EMAIL` или `SALEOR_BUYER_PASSWORD`; невалидный URL/учётные данные в URL; невалидный флаг; `--keep-draft` или `--state-file` без `--allow-writes`; `--state-file` внутри git-репозитория или symlink |
| `1` | `FORBIDDEN_MUTATION`, `WRITES_NOT_ALLOWED`, `FORBIDDEN_AUTH_HEADER`, `AUTH_FAILED`, `LOGOUT_FAILED`, `SCHEMA_CONTRACT_MISMATCH`, `CHECKOUT_MUTATION_ERROR`, `CHECKOUT_NOT_FOUND`, `CHECKOUT_OWNER_MISMATCH`, `CHECKOUT_CHANNEL_MISMATCH`, `LINE_CONTRACT_MISMATCH`, `TOTALS_MISMATCH`, `INVALID_PRICE`, `INVALID_CURRENCY`, `MIXED_CHECKOUT_CURRENCY`, `LINE_REMOVAL_FAILED`, `CLEANUP_FAILED`, `HTTP_ERROR`, `NETWORK_ERROR`, `TIMEOUT_ERROR`, `INVALID_JSON`, `GRAPHQL_*` | Нарушение политики безопасности, ошибка авторизации, несоответствие схемы/пересчёта `Decimal`, ошибка сети/HTTP/GraphQL |

## Живой прогон (результаты и команды воспроизведения)

Фактические обезличенные результаты прогона (`2027-01-01`, `https://store-bmtvxslx.eu.saleor.cloud/graphql/`, `default-channel`):
- **Автономные офлайн-тесты:** `28/28 OK` (без сети и секретов); `env -i` завершается с exit `2` (`CONFIG_MISSING`).
- **Живой read-only прогон (`--format json`, без `--allow-writes`):** exit `0`, `write_mutations_executed = 0`, `logout_succeeded = true`, `checkout_complete_called = false`, `v3_closed = false`; подтверждены `checkoutPaymentCreate = false`, Transaction API (`paymentGatewayInitialize`, `transactionInitialize`, `transactionProcess`), `Order.checkoutId = true`, `Checkout.delivery` (`OBJECT`, поля `["id", "shippingMethod"]`), `availablePaymentGateways = []` (`test_payment_available = false`).
- **Живой `--allow-writes` прогон (Apple Juice `UHJvZHVjdFZhcmlhbnQ6Mzg0`, без `checkoutComplete`):** exit `0`, `write_mutations_executed = 4`, `logout_succeeded = true`, `checkout_complete_called = false`, `v3_closed = false`:
  - `1 → 2` (`1.99 → 3.98 USD`, `discount = 0.0`, `shipping_price = 0.0`, `total_balance_qty_2 = -3.98 USD`), `line_id_stable_across_update = true`, `decimal_recalculation_verified = true`;
  - **Самовывоз:** `click_and_collect_available = true`, `collection_points_count = 4`, `collection_point_options = ["ALL", "LOCAL"]`, `collection_points_private_count = 2`;
  - **Доставка без адреса:** `is_shipping_required = true`, `shipping_methods_count = 0`, `delivery_selected_type = null`;
  - **Оплата:** `test_payment_available = false`, `available_payment_gateways_count = 0`, `authorize_status = "NONE"`, `charge_status = "NONE"`;
  - **Изоляция:** `owner_matches_buyer = true`, `anonymous_request_auth_absent_verified = true`, `anonymous_read_by_id = "readable_by_id"`, `anonymous_lines_visible = true`;
  - **Очистка:** `line_removal_method = "checkoutLinesUpdate_quantity_0"`, `lines_removed_verified = true`, `checkout_delete_permission_denied = true` (`draft_cleanup_status = "lines_cleared_delete_permission_denied"`).

> Секреты из локального `.env.buyer` должны загружаться координатором в процесс как пары `KEY=VALUE` (значение после первого `=`, **без** исполнения `.env` как shell-кода через `source` / `.`) и никогда не передаваться в аргументы CLI, логи, коммиты или PR.

```bash
# 1. Автономные офлайн-тесты (без сети и без секретов)
python3 -m unittest discover -s tools/saleor/checkout -v

# 2. Негативная проверка отсутствия обязательных env (ожидается exit 2, CONFIG_MISSING)
env -i PATH="$PATH" python3 tools/saleor/checkout/checkout_probe.py

# 3. Read-only живой прогон (0 write-мутаций checkout; выполняется координатором
# в изолированном процессе с переданными env-переменными SALEOR_BUYER_EMAIL и SALEOR_BUYER_PASSWORD)
SALEOR_GRAPHQL_URL="https://store-bmtvxslx.eu.saleor.cloud/graphql/" \
SALEOR_CHANNEL_SLUG="default-channel" \
python3 tools/saleor/checkout/checkout_probe.py --format json

# 4. Однократный изолированный write-прогон (создание qty=1 -> update qty=2 -> изоляция -> удаление строки и очистка; БЕЗ checkoutComplete)
SALEOR_GRAPHQL_URL="https://store-bmtvxslx.eu.saleor.cloud/graphql/" \
SALEOR_CHANNEL_SLUG="default-channel" \
SALEOR_TEST_VARIANT_ID="UHJvZHVjdFZhcmlhbnQ6Mzg0" \
python3 tools/saleor/checkout/checkout_probe.py \
  --allow-writes \
  --state-file /path/outside-repo/oneklass-c1-checkout-state.json \
  --format json
```

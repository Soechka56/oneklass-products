# Контракт публичного каталога Saleor (A1)

Статус: контракт публичного чтения каталога и границ каналов подтверждён повторяемым CLI-пробником на живом публичном стенде Saleor Cloud (`2027-01-01`). Документ определяет нормализованную схему полей и правила обработки ошибок для реализации Android-клиента (Агент B — `B1`, дальнейшие транспортные задачи — `A2`).

Инструмент проверки:
- CLI-пробник (Python 3, только стандартная библиотека): [`tools/saleor/catalog/catalog_probe.py`](../../tools/saleor/catalog/catalog_probe.py)
- Автономные юнит-тесты без сети: [`tools/saleor/catalog/test_catalog_probe.py`](../../tools/saleor/catalog/test_catalog_probe.py)

## Граница доступа публичного чтения

- Запросы публичного каталога выполняются **без токенов, cookies и заголовка `Authorization`** (`Content-Type: application/json`, `Accept: application/json`).
- Пробник строит исходящие HTTP-запросы через фабрику `build_public_graphql_request` и повторно проверяет запрос на уровне транспорта (`assert_public_request`): наличие `Authorization`, `Proxy-Authorization`, `Cookie`, `X-Api-Key`, `X-Auth-Token`, `Saleor-Api-Token` или учётных данных в URL отклоняется локально до открытия соединения (`FORBIDDEN_AUTH_HEADER`, exit `1`).
- Переменные окружения со сторонними токенами не читаются и не попадают в исходящие запросы и логи.
- Граница приватных запросов на стенде подтверждена: анонимное чтение `channel(slug)` и `channels` отклоняется сервером с `PermissionDenied` (`AUTHENTICATED_APP` / `AUTHENTICATED_STAFF_USER`); запрос `products` без аргумента `channel` отклоняется с `GraphQLError` («More than one channel exists. Specify which channel to use.»).

## Подтверждённый GraphQL-запрос (`CatalogProbe`)

```graphql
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
```

## Подтверждённый контракт полей для Агента B

Ниже перечислены поля, подтверждённые на живом публичном стенде (`default-channel` и `channel-pln`), и их нормализованный вид. Поля, отсутствующие в этой таблице (КБЖУ, отзывы, партии/сроки годности, маркировка, единицы фасовки, штрихкоды), данным запросом **не подтверждены** и не должны считаться доступными без отдельной проверки.

| Путь в GraphQL | Тип в схеме Saleor | Нормализованное поле / тип | Инварианты и требования к клиенту | Статус на стенде |
| --- | --- | --- | --- | --- |
| `shop.name` | `String!` | `shopName: String` | Непустая строка; подтверждает доступность витрины | Подтверждено |
| `products.totalCount` | `Int` | `totalCount: Int` (`>= 0`) | Неизменно между страницами одного снимка; сверяется с числом собранных `edges.node` | Подтверждено |
| `products.pageInfo.hasNextPage` | `Boolean!` | `hasNextPage: Boolean` | Управляет продолжением пагинации | Подтверждено |
| `products.pageInfo.endCursor` | `String` (nullable) | `endCursor: String?` | Непрозрачная строка; передавать в `$after` **байт-в-байт без обрезки и декодирования**. При `hasNextPage=true` обязана быть непустой | Подтверждено |
| `edges[].node.id` | `ID!` | `productId: String` | Непрозрачный Relay Global ID (формат `Product:*` в Base64); уникален в пределах канала и **не совпадает** с `variantId`. Не декодировать и не приводить к `Int` | Подтверждено |
| `edges[].node.name` | `String!` | `productName: String` | Непустое отображаемое название товара | Подтверждено |
| `edges[].node.isAvailable` | `Boolean` (nullable) | `isAvailable: Boolean?` + `availabilityState` (`available` / `unavailable` / `unknown`) | Может зависеть от канала; `null` означает неизвестную доступность | Подтверждено |
| `edges[].node.thumbnail.url` | `String!` внутри nullable `Image` | `thumbnailUrl: String?` | HTTPS URL миниатюры либо `null` при отсутствии обложки; `null` — нормальное состояние, показывать плейсхолдер | Подтверждено |
| `edges[].node.variants[]` | `[ProductVariant!]` (nullable) | `variants: List<NormalizedVariant>` | Возможны мультивариантные товары (`variants.size > 1`); `variants: null` и `[]` не должны приводить к падению | Подтверждено (есть мультивариантные товары) |
| `variants[].id` | `ID!` | `variantId: String` | Непрозрачный Relay Global ID (формат `ProductVariant:*` в Base64); уникален в канале и строго отличается от `productId`. Именно `variantId` адресует покупаемую позицию | Подтверждено |
| `variants[].name` | `String!` | `variantName: String` | Строка (допускается пустая строка у одновариантных товаров) | Подтверждено |
| `variants[].quantityAvailable` | `Int` (nullable) | `quantityAvailable: Int?` + `stockState` (`in_stock` / `out_of_stock` / `unknown`) | `>= 0` при наличии. **Важно:** на стенде Saleor Cloud значение ограничено верхним порогом `50` (`MAX_CHECKOUT_LINE_QUANTITY`), поэтому число не равно полному складскому остатку; `null` ≠ `0` и ≠ `∞` | Подтверждено |
| `variants[].pricing.price.gross.amount` | `Float!` внутри nullable `pricing`/`price` | `price.amount: Decimal` (`BigDecimal`) | Парсить строго как десятичное число (`parse_float=Decimal` / строковый парсер без промежуточного `Double`/`Float`), `>= 0`, конечное. До 2 знаков после запятой на стенде (пример: `1.99`) | Подтверждено |
| `variants[].pricing.price.gross.currency` | `String!` внутри nullable `pricing`/`price` | `price.currency: String` | 3 заглавные ASCII-буквы ISO-4217 (`USD`, `PLN` и т.д.). В пределах одного канала валюта едина; смешивание валют внутри канала — нарушение контракта | Подтверждено |
| Контекст запроса `$channel` | `String!` | `channelSlug: String` | **Обязательная часть ключа хранения и кэша**: `(channelSlug, productId)` и `(channelSlug, variantId)`. Один `productId`/`variantId` имеет разные цены, валюту и наличие в разных каналах | Подтверждено |

## Семантика значений `null`

| Поле / узел | Значение `null` | Нормализованный смысл | Запрещённое поведение клиента |
| --- | --- | --- | --- |
| `variant.pricing` | `null` | Цена не задана для варианта в выбранном канале (`price = null`, `priceStatus = missing_pricing`) | Подставлять `0`, падать с NPE, разрешать добавление в корзину |
| `variant.pricing.price` | `null` | Ценовой объект отсутствует (`price = null`, `priceStatus = missing_price`) | Подставлять `0` |
| `variant.pricing.price.gross` | `null` | Валовая цена отсутствует (`price = null`, `priceStatus = missing_gross`) | Подставлять `0` |
| `gross.amount` | `null` | Сумма цены отсутствует (`price = null`, `priceStatus = missing_amount`) | Подставлять `0` или `NaN` |
| `gross.currency` | `null` | Валюта отсутствует (`price = null`, `priceStatus = missing_currency`) | Подставлять валюту по умолчанию или конструировать неполный `Money` |
| `product.thumbnail` / `thumbnail.url` | `null` или `""` | Изображение товара отсутствует (`thumbnailUrl = null`) | Падать при загрузке изображения; нужно показать заглушку |
| `product.isAvailable` | `null` | Доступность товара не подтверждена (`availabilityState = unknown`) | Приравнивать `null` к `true` (считать доступным) |
| `variant.quantityAvailable` | `null` | Остаток неизвестен / не отслеживается (`stockState = unknown`) | Приравнивать `null` к `0` (ложное «нет в наличии») или к `∞` (пропуск серверной проверки при оформлении) |
| `product.variants` | `null` | Список вариантов не возвращён (`variants = []`, флаг `variantsFieldWasNull = true`) | Падать при итерации |
| `pageInfo.endCursor` | `null` | Допустимо **только** при `hasNextPage = false` (конец выборки / пустая выборка). При `hasNextPage = true` — ошибка контракта (`CURSOR_MISSING`) | Продолжать цикл пагинации с `after = null` (бесконечный цикл на 1-й странице) |
| `data` (при HTTP 200) | `null` | Отказ выполнения GraphQL-запроса (`GRAPHQL_NULL_DATA`, exit `1`) | Интерпретировать как пустой каталог |
| `data.products` (при HTTP 200) | `null` | Канал/ветка `products` недоступны (`CHANNEL_UNAVAILABLE` или `GRAPHQL_PARTIAL_RESPONSE`, exit `1`) | Интерпретировать как пустой каталог |

## Пагинация, защита от циклов и ошибки

### Правила пагинации
1. Первая страница запрашивается с `after = null`, последующие — с точным значением `pageInfo.endCursor` предыдущей страницы без каких-либо преобразований.
2. Запрашивается `first = page_size` (по умолчанию `20`, допустимый диапазон `1..100`), общее число страниц ограничено `max_pages` (по умолчанию `20`), сетевой таймаут — `timeout_seconds` (по умолчанию `15.0`).
3. Повтор ранее встреченного `endCursor` при `hasNextPage = true` немедленно останавливает обход с кодом `CURSOR_LOOP` и признаком `loop_kind = "adjacent"` (повтор предыдущего курсора) или `"non_adjacent"` (цикл через несколько страниц).
4. Отсутствие или пустота `endCursor` при `hasNextPage = true` немедленно останавливает обход с кодом `CURSOR_MISSING`.
5. Исчерпание `max_pages` при `hasNextPage = true` возвращает `MAX_PAGES_EXCEEDED` (не обрезает каталог молча).

### Коды возврата CLI

| Код возврата | Категория | Когда возвращается |
| --- | --- | --- |
| `0` | Контракт подтверждён | Все страницы основного (и при наличии — второго) канала прошли проверки, заголовок `Authorization` не отправлялся, инварианты ID, `totalCount`, `Decimal` и валют выполнены |
| `2` | Ошибка конфигурации | Отсутствуют или некорректны `SALEOR_GRAPHQL_URL`, `SALEOR_CHANNEL_SLUG`, `SALEOR_SECONDARY_CHANNEL_SLUG`, `SALEOR_PAGE_SIZE`, `SALEOR_MAX_PAGES`, `SALEOR_TIMEOUT_SECONDS` или флаги CLI (`CONFIG_MISSING`, `CONFIG_INVALID`) |
| `1` | Ошибка контракта / транспорта / GraphQL / канала | Нарушение любого контракта, ошибка сети/таймаута/HTTP/JSON, ошибки GraphQL, цикл курсоров, недоступный или пустой канал |

### Классификация диагностических кодов (`error.code`)

| Код | Exit | Класс сбоя |
| --- | --- | --- |
| `CONFIG_MISSING`, `CONFIG_INVALID` | `2` | Отсутствуют обязательные параметры, невалидный URL/учётные данные в URL, невалидный slug, совпадение primary и secondary каналов, неверные лимиты/таймаут |
| `FORBIDDEN_AUTH_HEADER` | `1` | Попытка передать `Authorization`, `Cookie` или иной запрещённый заголовок/credentials в публичный запрос |
| `NETWORK_ERROR`, `TIMEOUT_ERROR` | `1` | Сбой соединения/DNS/TLS или истечение `timeout_seconds` |
| `HTTP_ERROR`, `INVALID_JSON` | `1` | Статус HTTP ≠ `200`, невалидный UTF-8 или не-объектный JSON |
| `CHANNEL_UNAVAILABLE` | `1` | GraphQL-ошибка канала (`ChannelNotFound`, «channel ... does not exist», «Specify which channel») или `data.products == null` |
| `CHANNEL_EMPTY_OR_UNAVAILABLE` | `1` | `products` вернул `totalCount = 0, edges = []` при строгом режиме (по умолчанию). На публичном API Saleor несуществующий или неактивный канал возвращает пустую выборку без `errors`; для явной проверки легитимно пустого каталога предусмотрен флаг `--allow-empty` |
| `GRAPHQL_NULL_DATA` | `1` | HTTP 200 с `data: null` (с массивом `errors` или без него) |
| `GRAPHQL_PARTIAL_RESPONSE` | `1` | HTTP 200 с непустым массивом `errors` и частичным объектом `data` (выводятся только безопасные метаданные: число ошибок, `extensions.code`, `path`, присутствующие и `null` корневые поля) |
| `GRAPHQL_ERROR`, `INVALID_RESPONSE_SHAPE` | `1` | Прочие ошибки GraphQL, неверный тип полей, превышение `page_size` в `edges` |
| `CURSOR_MISSING`, `CURSOR_LOOP`, `MAX_PAGES_EXCEEDED` | `1` | Ошибки курсорной пагинации |
| `DUPLICATE_PRODUCT_ID`, `DUPLICATE_VARIANT_ID`, `PRODUCT_VARIANT_ID_COLLISION`, `TOTAL_COUNT_MISMATCH` | `1` | Нарушения уникальности, разделения `productId`/`variantId` или целостности `totalCount` |
| `INVALID_PRICE`, `INVALID_CURRENCY`, `MIXED_CHANNEL_CURRENCY` | `1` | Невалидная сумма (включая `float`, `bool`, отрицательные или нечисловые значения), невалидный ISO-4217 код валюты, смешивание валют в одном канале |

## Результаты живого прогона (обезличенные)

Дата проверки: `2027-01-01`. Публичный стенд: `https://store-bmtvxslx.eu.saleor.cloud/graphql/` (без токенов и без заголовка `Authorization`).

### Команды воспроизведения

```bash
# 1. Автономные тесты без сети
python3 -m unittest discover -s tools/saleor/catalog -v

# 2. Живой прогон по двум каналам (USD + PLN, многостраничная пагинация по 10 товаров)
SALEOR_GRAPHQL_URL="https://store-bmtvxslx.eu.saleor.cloud/graphql/" \
SALEOR_CHANNEL_SLUG="default-channel" \
SALEOR_SECONDARY_CHANNEL_SLUG="channel-pln" \
SALEOR_PAGE_SIZE="10" \
python3 tools/saleor/catalog/catalog_probe.py

# 3. Отрицательная проверка заведомо несуществующего канала (без мутаций, ожидается exit 1)
SALEOR_GRAPHQL_URL="https://store-bmtvxslx.eu.saleor.cloud/graphql/" \
SALEOR_CHANNEL_SLUG="nonexistent-channel-probe" \
python3 tools/saleor/catalog/catalog_probe.py
```

### Сводка по каналам (`SALEOR_PAGE_SIZE=10`, exit `0`)

| Метрика | `default-channel` (primary) | `channel-pln` (secondary) |
| --- | --- | --- |
| Заголовок `Authorization` отсутствует | Подтверждено | Подтверждено |
| Страниц загружено (`pages_fetched`) | `3` | `3` |
| `totalCount` / собрано товаров (`product_count`) | `29` / `29` | `27` / `27` |
| Вариантов (`variant_count`) | `81` | `77` |
| Мультивариантных товаров (`variants.size > 1`) | `14` | `13` |
| Валюты в канале | `USD` (одна, без смешивания) | `PLN` (одна, без смешивания) |
| Диапазон цен (`Decimal`) | `1.99` .. `500.0` | `5.99` .. `2300.0` |
| Вариантов без цены (`missing_price`) | `0` | `0` |
| Миниатюры (`present` / `null`) | `29` / `0` | `27` / `0` |
| `isAvailable` (`available` / `unavailable` / `unknown`) | `29` / `0` / `0` | `27` / `0` / `0` |
| `quantityAvailable` (`in_stock` / `out_of_stock` / `unknown`) | `81` / `0` / `0` (значения ограничены порогом `50`) | `77` / `0` / `0` (значения ограничены порогом `50`) |
| `productId` и `variantId` не пересекаются | Подтверждено | Подтверждено |

### Изоляция и расхождение каналов (`default-channel` vs `channel-pln`)

- Валюты каналов не пересекаются (`USD` vs `PLN`, `currencies_disjoint = true`), смешивание данных между каналами отсутствует.
- Общих товаров по `productId`: `27`; только в `default-channel`: `2`; только в `channel-pln`: `0` (2 товара и 4 варианта доступны в одном канале и отсутствуют во втором).
- Общих вариантов по `variantId`: `77`; у всех `77` общих вариантов различаются валюта (`USD` vs `PLN`) и числовая сумма цены (`shared_variants_different_currency = 77`, `shared_variants_different_amount = 77`).
- Доказано: в Android-клиенте и локальном кэше (Room) ключ сущности каталога обязан включать `channelSlug`; повторное использование цены или доступности по одному `productId`/`variantId` между каналами недопустимо.

### Отрицательная проверка: несуществующий канал (`nonexistent-channel-probe`)

- Запрос `products(channel: "nonexistent-channel-probe", first: 20)` вернул HTTP `200`, `errors: []`, `totalCount: 0`, `edges: []` (Saleor публично не возвращает ошибку `ChannelNotFound` для списка товаров и запрещает анонимный запрос `channel(slug)` с `PermissionDenied`).
- CLI-пробник диагностировал ситуацию строго: вернул код выхода **`1`** и структурированную ошибку `CHANNEL_EMPTY_OR_UNAVAILABLE` (`response_kind: "empty_connection"`), не маскируя несуществующий канал под `STATUS: OK`.
- Отсутствие обязательных переменных окружения (`SALEOR_GRAPHQL_URL` / `SALEOR_CHANNEL_SLUG`) возвращает код выхода **`2`** (`CONFIG_MISSING`).

## Статус проверки V1 (смена цены в каталоге на стенде)

- **Статус:** `BLOCKED`
- **Причина:** отсутствует изолированный изменяемый тестовый вариант товара и согласованное разрешение на запись в каталог стенда (`store-bmtvxslx.eu.saleor.cloud` используется в рамках A1 строго как публичный read-only контур без учётных данных и мутаций).
- **Что нужно для разблокировки:** выделенный тестовый вариант в песочнице и временный доступ сотрудника/приложения с правом изменения цены (в локальном защищённом контуре без публикации токенов в Git, код или отчёты), после чего повторный прогон `catalog_probe.py` сможет зафиксировать изменение `pricing.price.gross.amount` до и после мутации.

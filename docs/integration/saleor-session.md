# Контракт аутентификации, сессии и матрицы прав Saleor (A3)

Статус: схема auth-операций и отказы доступа для анонима и покупателя подтверждены на стенде Saleor Cloud (`https://store-bmtvxslx.eu.saleor.cloud/graphql/`); клиентский контракт `SaleorAuthApi` и автономный CLI-пробник матрицы прав реализованы и проверены модульными тестами. Учётная запись сотрудника `OneKlass Picker` находится в статусе `BLOCKED` (приглашение не активировано локально). Документ определяет контракт сессии для Агента A4 (`:core:network` -> менеджер сессии) и серверные границы доступа для Агента D (`D4`).

Инструменты и исходники:
- Kotlin-контракт и реализация поверх `SaleorGraphQlClient`: [`android/core/network/src/main/kotlin/ru/oneklass/products/core/network/SaleorAuthApi.kt`](../../android/core/network/src/main/kotlin/ru/oneklass/products/core/network/SaleorAuthApi.kt), [`SaleorAuthModels.kt`](../../android/core/network/src/main/kotlin/ru/oneklass/products/core/network/SaleorAuthModels.kt), [`DefaultSaleorAuthApi.kt`](../../android/core/network/src/main/kotlin/ru/oneklass/products/core/network/DefaultSaleorAuthApi.kt)
- Юнит-тесты Kotlin (`MockEngine`, без сети): [`SaleorAuthApiTest.kt`](../../android/core/network/src/test/kotlin/ru/oneklass/products/core/network/SaleorAuthApiTest.kt), [`SaleorAuthModelsTest.kt`](../../android/core/network/src/test/kotlin/ru/oneklass/products/core/network/SaleorAuthModelsTest.kt)
- CLI-пробник матрицы прав (Python 3 stdlib): [`tools/saleor/session/session_probe.py`](../../tools/saleor/session/session_probe.py)
- Офлайн-тесты CLI-пробника: [`tools/saleor/session/test_session_probe.py`](../../tools/saleor/session/test_session_probe.py)

---

## 1. Подтверждённые auth-операции Saleor и обработка ошибок

Все операции выполняются через единый GraphQL-клиент [`SaleorGraphQlClient`](../../android/core/network/src/main/kotlin/ru/oneklass/products/core/network/SaleorGraphQlClient.kt) без автоповторов, без следования редиректам (3xx) и без cookies. В GraphQL-выборке профиля запрашиваются только технические поля (`id`, `isStaff`, `isActive`, `userPermissions`, `accessibleChannels`, `permissionGroups`) без лишних персональных данных (`email`, ФИО, телефон).

| Операция Saleor | Метод `SaleorAuthApi` | Тип / `requiresAuth` | Основные поля ответа | Подтверждённые коды ошибок Saleor | Маппинг в `SaleorNetworkError` |
| --- | --- | --- | --- | --- | --- |
| `tokenCreate(email, password)` | `login(email, password)` | `mutation` / `false` (без `Authorization`) | `token`, `refreshToken`, `csrfToken`, `errors { field code message }`, `user { ... }` | `INVALID_CREDENTIALS`, `INACTIVE`, `ACCOUNT_NOT_CONFIRMED`; локально `REQUIRED` при пустых полях (до сети) | `MutationErrors` (санитизированный `safeMessage` без email/пароля); `InvalidJson` при пустых `token`/`user` без ошибок |
| `me` | `currentUser()` | `query` / `true` (`Bearer <accessToken>`) | `id`, `isStaff`, `isActive`, `userPermissions { code name }`, `accessibleChannels { slug name currencyCode }`, `permissionGroups { name }` | `InvalidTokenError`, `ExpiredSignatureError`, `JSONWebTokenExpired`, `UNAUTHENTICATED`, HTTP `401`, либо `data.me = null` | `Unauthorized(code)` (включая случай `data.me = null` и отсутствие токена в `SaleorTokenProvider` до сети) |
| `tokenVerify(token)` | `verifyToken(token)` | `mutation` / `false` (без `Authorization`) | `isValid`, `user { ... }`, `errors { field code message }` | `JWT_INVALID_TOKEN`, `JWT_SIGNATURE_EXPIRED`, `JWT_DECODE_ERROR`, `JWT_MISSING_TOKEN` | Коды `JWT_*` → `Unauthorized(code)`; `isValid = false` при `errors = []` → `Success(SaleorVerifyResult(false, null))`; пустой `token` до сети → `Unauthorized("JWT_MISSING_TOKEN")` |
| `tokenRefresh(refreshToken)` | `refreshToken(refreshToken)` | `mutation` / `false` (без `Authorization`) | `token`, `user { ... }`, `errors { field code message }` | `JWT_INVALID_TOKEN` (в том числе после `tokensDeactivateAll`), `JWT_SIGNATURE_EXPIRED`, `JWT_DECODE_ERROR`, `INACTIVE` | Коды `JWT_*` → `Unauthorized(code)`; прочие бизнес-ошибки (например `INACTIVE`) → `MutationErrors`; пустой `refreshToken` до сети → `Unauthorized("JWT_MISSING_TOKEN")` |
| `tokensDeactivateAll` | `logoutAllSessions()` | `mutation` / `true` (`Bearer <accessToken>`) | `errors { field code message }` | `InvalidTokenError`, `ExpiredSignatureError`, `PermissionDenied`, HTTP `401` | `Unauthorized(code)` / `Forbidden(code)` / `MutationErrors`. Подтверждено на стенде: отзывает **одновременно** и access `token`, и `refreshToken` |

### Требования безопасности и редактирования

- `SaleorAuthTokens.toString()`, `SaleorLoginResult.toString()` и `SaleorRefreshResult.toString()` скрывают значения `accessToken`, `refreshToken` и `csrfToken` (выводится `[REDACTED]` и булевы флаги наличия).
- В `SaleorLogSanitizer` тела запросов и ответов auth-операций (`tokenCreate`, `tokenRefresh`, `tokenVerify`, `tokensDeactivateAll`) заменяются целиком на `[REDACTED_AUTH_BODY]`, заголовки `Authorization` / `Cookie` / `Set-Cookie` редактируются, а переменные `email`/`password`/`token`/`refreshToken`/`csrfToken` удаляются из `safeMessage` всех `SaleorNetworkError`.
- `CancellationException` никогда не перехватывается и не оборачивается в `SaleorResult.Failure`.

---

## 2. Контракт `SaleorAuthApi` для A4 (менеджер сессии)

- Фабрика: `createSaleorAuthApi(client: SaleorGraphQlClient): SaleorAuthApi`.
- Серверная модель пользователя `SaleorServerUser`:
  - `userId: UserId` — непрозрачный серверный идентификатор (`User.id`).
  - `isStaff: Boolean`, `isActive: Boolean` — серверные флаги роли и активности.
  - `permissions: Set<String>` — коды выданных прав (`MANAGE_ORDERS`, `MANAGE_PRODUCTS`, `MANAGE_SHIPPING` и т.д.).
  - `accessibleChannels: List<SaleorAccessibleChannel>` — доступные каналы (`slug`, `name`, `currencyCode`).
  - `permissionGroups: Set<String>` — названия назначенных групп прав (например, `OneKlass Picker`).
- Правила вычисления прав в `SaleorServerUser`:
  - `resolvedRole(): UserRole` возвращает `UserRole.EMPLOYEE` **только** при `isStaff && isActive`; во всех остальных случаях (включая неактивного сотрудника `isStaff = true, isActive = false`) возвращает `UserRole.CUSTOMER`.
  - `canManageOrders` возвращает `true` только при `isStaff && isActive && hasPermission("MANAGE_ORDERS")`.
  - `canAccessChannel(channelSlug)` возвращает `true` только при `isStaff && isActive` и наличии `channelSlug` в `accessibleChannels`.
  - `canManageOrdersInChannel(channelSlug)` требует одновременно `canManageOrders` и `canAccessChannel(channelSlug)`.
  - Наличие `isStaff = true` без `MANAGE_ORDERS` или с пустым `accessibleChannels` не даёт прав управления заказами канала.

---

## 3. Матрица прав доступа (Аноним / Покупатель / Сотрудник)

| Сценарий / GraphQL-операция | Аноним (без `Authorization`) | Покупатель (`isStaff=false`, `userPermissions=[]`) | Сотрудник `OneKlass Picker` (`isStaff=true`, `MANAGE_ORDERS`) | Статус проверки на стенде |
| --- | --- | --- | --- | --- |
| Профиль и история покупателя (`me`, `me.orders(first: 5)`, `me.checkouts(first: 5)`) | `data.me = null` (данных нет) | Доступно (`isStaff=false`, `permissions=[]`, `orders.totalCount = 0`, `checkouts.totalCount = 0`) | `me` возвращает `isStaff=true`, `userPermissions`, `accessibleChannels`, `permissionGroups` | Аноним и Покупатель — **Подтверждено**; Сотрудник — **BLOCKED** |
| Общая очередь заказов (`orders(first: 1)`) | Отказ: `PermissionDenied` (`MANAGE_ORDERS`), `data.orders = null` | Отказ: `PermissionDenied` (`MANAGE_ORDERS`), `data.orders = null` | Ожидается доступ в пределах `accessibleChannels` при наличии `MANAGE_ORDERS` | Аноним и Покупатель — **Подтверждено**; Сотрудник — **BLOCKED** |
| Список складов (`warehouses(first: 5)`) | Отказ: `PermissionDenied` (`MANAGE_PRODUCTS, MANAGE_ORDERS, MANAGE_SHIPPING`), `data.warehouses = null` | Отказ: `PermissionDenied` (`MANAGE_PRODUCTS, MANAGE_ORDERS, MANAGE_SHIPPING`), `data.warehouses = null` | Ожидается доступ при `MANAGE_ORDERS` (требует проверки видимости нескольких складов одного канала) | Аноним и Покупатель — **Подтверждено**; Сотрудник — **BLOCKED** |
| Список каналов (`channels`) | Отказ: `PermissionDenied` (`AUTHENTICATED_APP, AUTHENTICATED_STAFF_USER`), `data.channels = null` | Отказ: `PermissionDenied` (`AUTHENTICATED_APP, AUTHENTICATED_STAFF_USER`), `data.channels = null` | Доступно авторизованному сотруднику (`AUTHENTICATED_STAFF_USER`) | Аноним и Покупатель — **Подтверждено**; Сотрудник — **BLOCKED** |
| Прямой доступ к чужому заказу (`order(id)`) | Отказ без данных (`data.order = null`) | Ожидается отказ (`PermissionDenied` / `data.order = null`) при передаче чужого ID | Ожидается доступ только в пределах разрешённого канала (`accessibleChannels`) | **BLOCKED** (нет контрольной пары `SALEOR_FOREIGN_ORDER_ID` с двумя заказами разных покупателей) |
| Другой канал / другая точка (`accessibleChannels`, `orders(channel: ...)`) | `orders` запрещён полностью | `orders` запрещён полностью | Ограничение задаётся через `PermissionGroup` на уровне **`Channel`** (`accessibleChannels`), а не физического **`Warehouse`** | **BLOCKED** до активации `OneKlass Picker` и проверки двух каналов / двух складов |
| Действия исполнения (`orderFulfill`, `orderFulfillmentCancel`, и т.д.) | Отказ: `PermissionDenied` (`MANAGE_ORDERS`) | Отказ: `PermissionDenied` (`MANAGE_ORDERS`) | Требуют права `MANAGE_ORDERS` в канале заказа; отдельная серверная привязка сотрудника к конкретному `Warehouse` в схеме Saleor отсутствует | Подтверждено по схеме Saleor; живая проверка мутаций относится к D4 (**BLOCKED** до активации `OneKlass Picker`) |
| Отзыв сессии (`tokensDeactivateAll`) | Неприменимо (`Unauthorized` / без токена) | Отзывает и access `token` (`me` → `InvalidTokenError`), и `refreshToken` (`tokenRefresh` → `JWT_INVALID_TOKEN`); повторный вход сохраняет `user.id` | Аналогичный жизненный цикл (`tokenCreate` → `me` → `tokenVerify` → `tokenRefresh` → `tokensDeactivateAll` → повторный вход) | Покупатель — **Подтверждено**; Сотрудник — **BLOCKED** |

---

## 4. Архитектурный вывод для Агента D (граница заказа и склада)

1. **Серверная сущность границы прав в Saleor — это `Channel`, а не `Warehouse`.**
   - Группы прав (`PermissionGroup`) и профиль сотрудника (`User.accessibleChannels`) ограничивают видимость и управление заказами исключительно по списку разрешённых каналов (`Channel`).
   - Физический склад / точка самовывоза (`Warehouse`) является отдельной сущностью: к одному `Channel` может быть подключено несколько `Warehouse` (`Channel.warehouses`), а в заказе Click & Collect выбранный склад хранится в `Order.deliveryMethod` (`... on Warehouse`).
2. **Право `MANAGE_ORDERS` в канале НЕ гарантирует серверную изоляцию между складами одного канала.**
   - Если в одном канале `default-channel` подключено два склада (`Warehouse A` и `Warehouse B`), сотрудник с `MANAGE_ORDERS` и доступом к `default-channel` на уровне сервера потенциально видит заказы и остатки **обоих** складов. Клиентская фильтрация списка по `warehouseId` не является серверной границей безопасности.
   - `SaleorServerUser.canManageOrdersInChannel(channelSlug)` в `:core:network` намеренно отражает именно канальную границу и не смешивает `Channel` со складом (`Warehouse`).
3. **Обязательный входной критерий для D4 (и критерий разблокировки):**
   - После активации приглашения сотрудника `OneKlass Picker` владельцем стенда необходимо выполнить живой прогон `session_probe.py` с `--require-picker` и проверить видимость складов и заказов в канале с двумя `Warehouse` (при обнаружении `> 1` склада в одном доступном канале пробник выставляет флаг `warehouse_isolation_risk: true` и предупреждение `MULTI_WAREHOUSE_SAME_CHANNEL_RISK`, а с флагом `--fail-on-warehouse-risk` завершается с кодом `1`).
   - По результатам этой проверки для D4 нужно зафиксировать одно из двух архитектурных решений:
     - **Вариант 1 (серверная изоляция силами Saleor):** модель «1 физическая точка = 1 отдельный `Channel`» с ограничением `PermissionGroup.accessibleChannels` на один канал точки.
     - **Вариант 2 (несколько складов в одном канале):** явно зафиксировать в реестре решений и ограничениях D4, что Saleor не обеспечивает серверную изоляцию по `Warehouse` внутри одного канала (либо требуется внешний слой авторизации/приложение Saleor App, что выходит за рамки тонкого клиента без собственного бэкенда).

---

## 5. CLI-проверка матрицы прав (`session_probe.py`)

Скрипт [`tools/saleor/session/session_probe.py`](../../tools/saleor/session/session_probe.py) использует только стандартную библиотеку Python 3, не исполняет `.env`-файлы как shell-код, не принимает секреты в аргументах CLI и блокирует HTTP-редиректы и cookies.

### Переменные окружения

| Переменная | Обязательность | Назначение |
| --- | --- | --- |
| `SALEOR_GRAPHQL_URL` | Обязательна | URL GraphQL-эндпоинта Saleor (без встроенных учётных данных в URL) |
| `SALEOR_BUYER_EMAIL`, `SALEOR_BUYER_PASSWORD` | Обязательны | Пара учётных данных тестового покупателя |
| `SALEOR_PICKER_EMAIL`, `SALEOR_PICKER_PASSWORD` | Опциональны (задаются только парой) | Пара учётных данных сотрудника `OneKlass Picker`; при отсутствии секция сотрудника получает статус `BLOCKED` без подмены аккаунтом владельца |
| `SALEOR_FOREIGN_ORDER_ID` | Опциональна | ID чужого заказа для отрицательной проверки `order(id)` под покупателем; при отсутствии проверка получает статус `BLOCKED` |
| `SALEOR_CHANNEL_SLUG`, `SALEOR_SECONDARY_CHANNEL_SLUG` | Опциональны | Основной и второй каналы для проверки канальной изоляции сотрудника |
| `SALEOR_TIMEOUT_SECONDS` | Опциональна (по умолчанию `15.0`) | Таймаут HTTP-запросов в секундах |

### Коды выхода

- `0` — все доступные проверки матрицы пройдены (`picker=BLOCKED` допустим без `--require-picker`; `foreign_order=BLOCKED` допустим без `SALEOR_FOREIGN_ORDER_ID`).
- `2` — отсутствует `SALEOR_GRAPHQL_URL`, пара покупателя или некорректны параметры конфигурации (`CONFIG_MISSING` / `CONFIG_INVALID`).
- `1` — провал проверки безопасности, изоляции, отзыва токена, контракта, транспорта, либо `picker=BLOCKED` при флаге `--require-picker`, либо `warehouse_isolation_risk=true` при флаге `--fail-on-warehouse-risk`.

### Команды воспроизведения

```bash
# 1. Автономные офлайн-тесты без сети и секретов
python3 -m unittest discover -s tools/saleor/session -v

# 2. Живой прогон матрицы прав (выполняется координатором в изолированном процессе
# с подстановкой локальных env-переменных из .env.buyer и, после активации, .env.picker)
python3 tools/saleor/session/session_probe.py
```

> **Результат живого прогона на стенде (`2027-01-01`):** `tools/saleor/session/session_probe.py` выполнен координатором в изолированном процессе с `.env.buyer` (без исполнения `.env` как shell-кода и без сохранения секретов в Git/логи/документацию): **exit `0`**, `anonymous = PASSED` (`auth_header_absent_verified = true`, `orders`/`warehouses`/`channels` → `PermissionDenied`, `me = null`), `buyer = PASSED` (`is_staff = false`, `is_active = true`, `resolved_role = CUSTOMER`, `permissions = []`, полный цикл `login` → `token_verify` → `token_refresh` → `tokens_deactivate_all` → отзыв access/refresh токенов `InvalidTokenError` / `JWT_INVALID_TOKEN` → повторный вход с тем же `user.id` → финальный выход; `orders`/`warehouses`/`channels` → `PermissionDenied`), `foreign_order = BLOCKED` (нет контрольного ID чужого заказа), `picker = BLOCKED` (`.env.picker` отсутствует до активации приглашения `OneKlass Picker`). После активации учётной записи `OneKlass Picker` и добавления `.env.picker` прогон повторяется с флагом `--require-picker` для закрытия статуса `BLOCKED`.

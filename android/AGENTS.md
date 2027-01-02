# AGENTS.md — Инженерный стандарт Android («1К: Продукты»)

Продуктовый контекст и макеты: [продуктовый бриф](../docs/product.md) · [навигация UI](../docs/ui/navigation.md) · [дизайн-система UI](../docs/ui/design.md) · [HTML-прототип](https://soechka56.github.io/oneklass-products/).

---

## 1. Архитектура и границы модулей

> Состав модулей проверяй в [settings.gradle.kts](settings.gradle.kts) и по исходникам.
> На базе `7cc9d52` зарегистрированы `:app`, `:core:designsystem`, `:core:model`, `:core:common`, `:core:network` и `:core:database`. В дизайн-системе есть тема и `Quantity`. У остальных модулей core на этой базе есть лишь конфигурация Gradle.
> Ниже описаны обязанности модулей. Проверь фактическую реализацию перед добавлением кода.

Проект строится по схеме `:app` / `:core:*` / `:feature:<name>:api` + `:feature:<name>:impl` с использованием внутренних convention-плагинов из `convention-plugins/`:

| Тип модуля | Convention Plugin | Ответственность и правила зависимостей |
| :--- | :--- | :--- |
| Корень `:` | `app.root` | Общий Spotless, Detekt (`maxIssues: 0`), установка Git-хуков (`installGitHooks`). |
| `:app` | `app.android.application`, `app.android.application.compose`, `app.koin` | `OneKlassApplication`, `MainActivity`, сборка DI-графа Koin, каркас `NavDisplay` (Navigation 3). Единственное место, где сходятся `:feature:*:impl` для DI-композиции. |
| `:core:model` | `app.jvm.library` | Чистые общие типы без Android SDK (`ProductId`, `Money`, `Store`, `OrderStatus`, `UserRole`, `FulfillmentType`). |
| `:core:common` | `app.android.library` | Подпапки `mvi/`, `analytics/`, `paging/`, `session/` (`UiState`, `UiIntent`, `UiEffect`, `MviViewModel`, `AnalyticsTracker`, `CursorPages`, `SessionReader`). |
| `:core:network` | `app.android.library`, `app.ktor`, `app.koin` | Ktor с OkHttp и Kotlin Serialization. Подпапки `api/` (`*Api`, `*ApiImpl`), `client/`, `dto/`, `model/`, `exception/`, `di/` (`networkModule`). Подключать только проверенные операции внешнего API. Сетевые имитации допустимы в тестах. |
| `:core:database` | `app.android.library`, `app.android.room`, `app.koin` | Локальная БД Room (`StoreDatabase` в корне, чтобы не менять путь схемы). Подпапки `dao/`, `entity/`, `model/`, `store/` (`*Store`, `*StoreImpl`), `di/` (`databaseModule`). |
| `:core:designsystem` | `app.android.library`, `app.compose.base` | Светлая/тёмная темы `OneKlassTheme` по направлению «Тёплый Гастроном — Masonry» ([ui/design.md](../docs/ui/design.md)), шрифт `PT Sans` с `tabular-nums`, подпапки `theme/`, `components/`, `layout/`, `format/`. |
| `:feature:<name>:api` | `app.android.feature.api` | Подпапки `navigation/` (`<Feature>NavKey`, `<Feature>FeatureEntry`) и `domain/{model,repository,usecase}/` (публичные модели, интерфейсы `*Repository`/`*Reader`/`*Actions` и `*UseCase`). **Запрещена** зависимость от любых `:impl`. |
| `:feature:<name>:impl` | `app.android.feature.impl`, `app.koin` | Подпапки `data/{api,dto,mapper,repository}/` (`*RepositoryImpl`), `domain/usecase/` (`*UseCaseImpl`), `di/` (`*DataModule`, `*DomainModule`), `navigation/` (`*FeatureEntryImpl`), `presentation/` (Compose + MVI) и тесты (`*UseCaseTest`, `*ImplTest`). **Запрещена** зависимость от чужих `:feature:*:impl`. |

---

## 2. Нейминг и глоссарий Kotlin и JSON

Root package: `ru.oneklass.products`. Пакет строго повторяет путь модуля (`ru.oneklass.products.feature.catalog.impl.domain`).

### Доменный словарь (синонимы вроде `Goods`/`Item`, `Shop`/`Point`, `Buyer`/`Client` запрещены)
| Понятие магазина | Тип в Kotlin | Поле в JSON (`snake_case`) |
| :--- | :--- | :--- |
| Магазин / Склад | `Store` | `store`, `store_id` |
| Номенклатура | `Product` | `product`, `product_id` |
| Серия номенклатуры | `Batch` / `BatchStock` | `batch`, `batch_id` |
| Заказ клиента | `Order` / `OrderStatus` | `order`, `order_id` |
| Задание на сборку | `PickingTask` / `PickingLine` | `picking_task`, `line_id` |
| Недобор / расхождение | `Shortage` / `ShortageReason` | `shortage`, `shortage_reason` |
| Покупатель / Сотрудник | `Customer` / `Employee` (`UserRole`) | `customer` / `employee` |
| Самовывоз / Доставка | `Pickup` / `Delivery` (`FulfillmentType`) | `pickup` / `delivery` |
| Деньги / Цена | `Money` (`Long`, в копейках) | `price_kopeks`, `total_kopeks` |

### Суффиксы и соглашения по классам
- **API фичи:** `<Feature>NavKey`, `<Feature>FeatureEntry`, контракты `*Repository` / `*Reader` / `*Actions` и `*UseCase`.
- **Реализации:** единый суффикс `*Impl` (`SaleorAuthApiImpl`, `SaleorGraphQlClientImpl`, `CatalogCacheStoreImpl`, `CatalogRepositoryImpl`, `<UseCase>Impl`, `<Feature>FeatureEntryImpl`).
- **DI:** Koin-модули лежат в подпапке `di/` (`networkModule`, `databaseModule`, `<feature>DataModule`, `<feature>DomainModule`).
- **Presentation (MVI):**
  - `<Screen>Route` — точка входа экрана: получает `ViewModel` через `koinViewModel()`, собирает `state` и обрабатывает `effects`.
  - `<Screen>Screen(state, onIntent, modifier: Modifier = Modifier)` — чистый stateless UI без логики и DI.
  - `<Screen>ViewModel` — наследует `MviViewModel<State, Intent, Effect>(screenName, analyticsTracker)` (событие открытия экрана в Firebase Analytics уходит автоматически из `init`).
  - `<Screen>UiState`, `<Screen>Intent`, `<Screen>Effect`.
  - Для каждого `*Screen` обязательны `@Preview` для светлой и тёмной тем.
- **Domain:** глагол + существительное + `UseCase` (`GetCatalogProductsUseCase`, `ClaimPickingTaskUseCase`) с `operator fun invoke(...)`; интерфейсы `*Repository`.
- **Data:** `*RepositoryImpl`, `*Api`, `*Dto`, `*Entity`, `*Dao`; маппинг через extension-функции `toDomain()`, `toEntity()`, `toDto()`.
- **Ресурсы:** строки `<feature>_<screen>_<element>` (`catalog_list_empty_title`), иконки `ic_<name>`. Цвета и отступы в фичах — только из `OneKlassTheme` (запрет хардкода `Color(0x...)`).
- **Адаптивность:** поддерживать `Compact (< 600dp)` с `NavigationBar` и `Medium/Expanded (>= 600dp)` с `NavigationRail` и двухпанельным `List-Detail` согласно макетам.

---

## 3. Оформление кода и комментарии

- **Форматирование:** официальный стиль Kotlin, отступ 4 пробела, лимит строки **120 символов**, обязательные trailing commas, запрет wildcard-импортов (`*`). Автоформатирование: `./gradlew spotlessApply`.
- **Статанализ:** `./gradlew detekt` с порогом `maxIssues: 0`. Запрещено ослаблять конфиг, создавать baseline или ставить `@Suppress` без явного обоснования в комментарии.
- **Зависимости:** 100% версий и библиотек объявляются только в `gradle/libs.versions.toml`.
- **Комментарии:**
  - **Не писать** очевидные комментарии (`// Загружаем данные`, `// Обновляем стейт`), баннеры-разделители и закомментированный код.
  - Комментарии внутри кода на русском языке только там, где нужно объяснить неочевидное **«почему»** (бизнес-правило расчёта скидки, ограничение внешнего API, причина фоллбэка).
  - Короткий KDoc на русском (1–3 строки) — **только** для публичных контрактов в `:core:*` и `:feature:*:api`. В `:impl` KDoc не дублировать.

---

## 4. Тестирование

- **Обязательное правило ТЗ:** каждый `*UseCase` обязан иметь юнит-тест `<UseCaseName>Test` (JUnit 4 + `kotlinx-coroutines-test` + Fakes/MockK + Turbine).
- Структура теста — `Given / When / Then`, именование тестовых методов в backticks:
  ```kotlin
  @Test
  fun `when batch is expired then scan is rejected`() = runTest { ... }
  ```

---

## 5. Git, коммиты, хуки и PR

- **Ветки:** создаются от основной ветки по шаблону `<type>/<scope>-<short-description>` (`feat/catalog-grid`, `fix/picking-barcode`, `chore/convention-plugins`).
- **Коммиты — строго Conventional Commits:**
  - Формат: `<type>(<scope>): <summary>` (до 100 символов, повелительное наклонение, 1 коммит = 1 логическое изменение).
  - Допустимые `type`: `feat`, `fix`, `refactor`, `test`, `docs`, `chore`, `style`, `perf`, `ci`, `build`.
  - Примеры: `feat(catalog): add adaptive product grid`, `test(orders): cover shortage review acceptance`.
- **Git-хуки (`scripts/git-hooks/`, подключаются один раз на клон командой `./gradlew installGitHooks` из `android/`):**
  - `commit-msg` — проверяет Conventional Commits.
  - `pre-commit` — блокирует секреты (`google-services.json`, `local.properties`, ключи), блокирует хардкод версий в `build.gradle.kts` и запускает `spotlessCheck` + `detekt`.
  - Перед push запусти Android-тесты и `:core:model:test`. Отправляй только свою рабочую ветку и открывай PR в `main`. Слияние выполняет владелец проекта.
  - Запрещено обходить хуки флагом `--no-verify`.
- **Проверки перед открытием PR:**
  ```bash
  ./gradlew spotlessCheck detekt testDebugUnitTest :core:model:test :app:assembleDebug
  ```

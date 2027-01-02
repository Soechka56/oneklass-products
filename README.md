<div align="center">

# 1К: Продукты

**Мобильный Android-клиент продуктового магазина с двумя кабинетами (покупатель и сотрудник), самовывозом по одноразовому коду и B2B-доставкой.**

[![Android CI](https://github.com/Soechka56/oneklass-products/actions/workflows/android-pr.yml/badge.svg)](https://github.com/Soechka56/oneklass-products/actions/workflows/android-pr.yml)
[![Android Screenshots](https://github.com/Soechka56/oneklass-products/actions/workflows/android-screenshots.yml/badge.svg)](https://github.com/Soechka56/oneklass-products/actions/workflows/android-screenshots.yml)
[![HTML Prototype](https://img.shields.io/badge/HTML_прототип-GitHub_Pages-ffda29?style=flat&logo=githubpages&logoColor=161310)](https://soechka56.github.io/oneklass-products/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2.20-7F52FF?style=flat&logo=kotlin&logoColor=white)](android/gradle/libs.versions.toml)
[![Jetpack Compose](https://img.shields.io/badge/UI-Compose_%2B_MVI-4285F4?style=flat&logo=jetpackcompose&logoColor=white)](android/AGENTS.md)
[![Android SDK](https://img.shields.io/badge/Android-API_26–36-3DDC84?style=flat&logo=android&logoColor=161310)](android/gradle/libs.versions.toml)
[![License: MIT](https://img.shields.io/badge/License-MIT-d6151c?style=flat)](LICENSE)

[Открыть HTML-прототип](https://soechka56.github.io/oneklass-products/) · [Wiki](https://github.com/Soechka56/oneklass-products/wiki) · [Продуктовый бриф](docs/product.md) · [Инженерный стандарт](android/AGENTS.md) · [Чеклист сдачи](docs/acceptance.md)

</div>

---

## О проекте

`oneklass-products` — учебный проект мобильного продуктового магазина (аналог «Магнита»). Android-приложение работает как тонкий клиент готового внешнего API (проверяемый контур — **Saleor Cloud**, собственный бэкенд не разрабатывается) с локальным кэшем Room и зашифрованным хранением сессии в Android Keystore.

- **Два кабинета в одном APK:** покупатель (каталог, карточка товара, корзина и оформление, мои заказы) и сотрудник магазина (очередь сборки, проверка партий и сроков годности, фиксация недобора, выдача самовывоза).
- **Два способа получения:** самовывоз в магазине по одноразовому шестизначному коду и доставка через внешнего B2B-партнёра (курьер работает на стороне партнёра).
- **Дизайн-система «Тёплый Гастроном — Masonry»:** светлая и тёмная темы, адаптивная сетка каталога и поддержка складных устройств (`Compact` / `Medium` / `Expanded`).

## Интерфейс и прототип

| Каталог (светлая тема) | Карточка товара | Широкий экран (тёмная тема) |
| :---: | :---: | :---: |
| <img src="docs/ui/catalog-entry/catalog.png" alt="Каталог в светлой теме" width="220" /> | <img src="docs/ui/catalog-entry/details.png" alt="Карточка товара" width="220" /> | <img src="docs/ui/catalog-entry/wide-dark.png" alt="Каталог на широком экране в тёмной теме" width="380" /> |

> **Интерактивный веб-макет:** откройте [HTML-прототип на GitHub Pages](https://soechka56.github.io/oneklass-products/) прямо в браузере (исходники, сценарии проверки самовывоза/доставки и лицензии изображений вынесены в ветку [`gh-pages`](https://github.com/Soechka56/oneklass-products/blob/gh-pages/README.md)).

## Жизненный цикл заказа

```mermaid
flowchart LR
    A["Оформлен (покупатель)"] --> B["Собирается (сотрудник)"]
    B -->|"недобор (P2)"| C["Требует ответа (покупатель)"]
    C -->|"согласие на новый состав"| B
    C -->|"отмена"| X["Отменён"]
    B -->|"сборка завершена"| D["Готов"]
    D -->|"самовывоз: 6-значный код"| E["Выдан"]
    D -->|"B2B-доставка: забор партнёром"| F["Передан в доставку"]
    F -->|"вручение партнёром"| G["Доставлен"]
```

Подробная спецификация состояний, недобора и прав доступа: [workflows.md](docs/product/workflows.md) · [organization.md](docs/organization.md) · [use-cases.md](docs/use-cases.md).

## Архитектура и модули

Приложение построено по многомодульной схеме `:app` / `:core:*` / `:feature:<name>:{api,impl}` с жёсткими границами зависимостей (запрещены `impl → impl`, `core → feature` и `api → impl`) и набором внутренних Gradle convention plugins (`app.*`).

```mermaid
flowchart TB
    APP[":app (DI-граф Koin + NavDisplay Navigation 3)"]

    subgraph Features["Функциональные модули (:feature:*)"]
        direction LR
        CAT["catalog (:api / :impl)"]
        CART["cart (:api / :impl)"]
        ORD["orders (:api / :impl)"]
        PICK["picking (:api / :impl)"]
        STK["stock (:api / :impl)"]
    end

    subgraph Core["Базовые модули (:core:*)"]
        direction LR
        DS[":core:designsystem"]
        MOD[":core:model (JVM)"]
        COM[":core:common (MVI)"]
        NET[":core:network (Ktor)"]
        DB[":core:database (Room)"]
    end

    API[("Saleor Cloud GraphQL API")]
    FB[("Firebase Analytics / Crashlytics / Perf")]

    APP --> Features
    Features --> Core
    NET --> API
    APP --> FB
```

## Технологический стек

| Область | Технологии и версии (`libs.versions.toml`) |
| --- | --- |
| Язык и сборка | Kotlin `2.2.20`, AGP `8.13.2`, KSP, Version Catalog (`TOML`), Gradle Convention Plugins |
| UI и адаптивность | Jetpack Compose (BOM `2025.12.01`), Material 3 Adaptive, светлая и тёмная темы, фолды |
| Архитектура | MVI (`MviViewModel`, `StateFlow`, `Channel` effects) |
| Навигация | Navigation 3 (`1.0.1`) |
| DI | Koin (`4.1.1`) |
| Сеть и сериализация | Ktor Client + OkHttp (`3.3.3`), Kotlinx Serialization (`1.9.0`) |
| Локальное хранение | Room (`2.8.4`), DataStore (`1.1.7`), `AndroidKeyStore` (`AES-256-GCM`) |
| Изображения | Coil 3 (`3.3.0`) |
| Наблюдаемость | Firebase BOM (`34.7.0` — Analytics, Crashlytics, Performance) |
| Качество и тесты | JUnit 4, MockK (`1.14.9`), Turbine (`1.2.1`), Compose Screenshot Testing, Spotless + ktlint, Detekt (`maxIssues: 0`) |

## Структура репозитория

| Раздел | Назначение |
| --- | --- |
| [`android/`](android/) | Мультимодульное Android-приложение `OneKlassProducts` и convention plugins (`android/convention-plugins/`) |
| [`docs/`](docs/) | Продуктовый бриф, реестр решений, требования ТЗ, дизайн-система и контракты интеграции Saleor |
| [`tools/`](tools/) | Автономные CLI-пробники Saleor (`tools/saleor/`) и проверка покрытия юнит-тестов CI (`tools/ci/`) |
| [`.github/`](.github/) | Workflow CI/CD, скриншот-тесты и шаблоны PR / Issues |
| Ветка [`gh-pages`](https://github.com/Soechka56/oneklass-products/tree/gh-pages) | Опубликованный [HTML-прототип](https://soechka56.github.io/oneklass-products/) и [источники изображений](https://github.com/Soechka56/oneklass-products/blob/gh-pages/images/SOURCES.md) |
| [GitHub Wiki](https://github.com/Soechka56/oneklass-products/wiki) | Навигационная карта проекта, архитектуры, интеграции и чеклиста защиты |

## Быстрый старт

Для сборки Android нужны **JDK 17** и **Android SDK Platform 36** (`minSdk 26`, `targetSdk 36`). Откройте папку `android/` в Android Studio и выберите JDK 17 для Gradle.

Полная проверка из корня репозитория:

```bash
./android/gradlew -p android spotlessCheck detekt testDebugUnitTest :core:model:test :app:assembleDebug
```

Debug APK собирается в `android/app/build/outputs/apk/debug/app-debug.apk`. Чтобы подключить локальные Git-хуки (`commit-msg`, `pre-commit`, `pre-push`) для текущего клона, один раз выполните:

```bash
./android/gradlew -p android installGitHooks
```

## Разработка и CI/CD

Используются короткие ветки от `main` и Conventional Commits. Подробные правила кодстайла, нейминга и тестирования — в [android/AGENTS.md](android/AGENTS.md).

[Android CI](.github/workflows/android-pr.yml) запускается на каждом PR в `main` и пуше в `main`: проверяет Spotless, Detekt (`maxIssues: 0`), `validatePlugins`, юнит-тесты и сборку `app-debug.apk`. Отчёт юнит-тестов и APK прикладываются в артефактах прогона. Для публикации PR-сборок в **Firebase App Distribution** (группа `testers`) настроены секреты репозитория:

| Секрет | Назначение |
| --- | --- |
| `GOOGLE_SERVICES_JSON_BASE64` | `google-services.json` в Base64 |
| `FIREBASE_APP_ID` | Идентификатор Android-приложения в Firebase |
| `FIREBASE_SERVICE_ACCOUNT` | JSON учётной записи с доступом к App Distribution |

Для PR из веток этого репозитория отсутствие любого из трёх секретов останавливает публикацию с ошибкой; APK из артефактов сохраняется для диагностики. PR из форков проходят проверки без доступа к секретам и без публикации.

## Сдача семестровой работы

Требования кафедры и итоговый чеклист ведутся в [docs/requirements.md](docs/requirements.md) и [docs/acceptance.md](docs/acceptance.md).

- **Автор и группа:** _заполняется перед сдачей_
- **Юнит-тесты и CI:** [история зелёных прогонов Android CI](https://github.com/Soechka56/oneklass-products/actions/workflows/android-pr.yml)
- **Сборка Firebase App Distribution:** _ссылка на финальный релиз перед сдачей_

<details>
<summary>Скриншоты Firebase Console (Analytics, Crashlytics, Performance — добавляются перед сдачей)</summary>

- **Firebase Analytics (`screen_open`):** _добавить скриншот_
- **Firebase Crashlytics:** _добавить скриншот_
- **Firebase Performance:** _добавить скриншот_

</details>

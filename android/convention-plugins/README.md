# Convention Plugins (`OneKlassProducts`)

| Plugin ID (`libs.plugins.*`) | Назначение |
| :--- | :--- |
| `app.root` | Корневой плагин: настраивает `Spotless`, `Detekt` (`maxIssues: 0`) и задачу `installGitHooks`. |
| `app.android.lint` | Единые правила Android Lint с проверкой межмодульных зависимостей. |
| `app.android.application` | Базовая настройка `:app` (SDK, Java/Kotlin 17, Spotless, unit-тесты, автоподключение Firebase при наличии `google-services.json`). |
| `app.android.application.compose` | Включает Jetpack Compose и BOM для `:app`. |
| `app.android.library` | Базовый Android library модуль (`:core:*`), отключает лишние `androidTest`, подключает Spotless и unit-тесты. |
| `app.android.library.compose` | Android library модуль с базовым Compose (`:core:designsystem`). |
| `app.compose.base` | Compose Compiler + Compose BOM + базовый UI bundle. |
| `app.compose.screen` | `app.compose.base` + Lifecycle Compose + Adaptive Layout (складные экраны) + Coil 3. |
| `app.android.feature.api` | Модуль `:feature:<name>:api`: Android library + Kotlin Serialization + Navigation 3 Runtime + `:core:model` (если подключён). |
| `app.android.feature.impl` | Модуль `:feature:<name>:impl`: Android library + `app.compose.screen` + `app.koin` + Navigation 3 + автосвязка с `:core:model`, `:core:common`, `:core:designsystem`. |
| `app.koin` | Подключает `koin-bom`, `koin-core` и (для Android-модулей) `koin-android` + `koin-androidx-compose`. |
| `app.android.room` | Подключает Room Gradle Plugin + KSP + экспорт схем в `schemas/`. |
| `app.ktor` | Подключает Ktor Client (OkHttp + ContentNegotiation + Kotlinx Serialization) и `ktor-client-mock` для тестов. |
| `app.jvm.library` | Чистый Kotlin/JVM модуль без Android SDK (например, `:core:model`). |

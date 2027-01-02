# 1К: Продукты

`oneklass-products` — учебный проект мобильного продуктового магазина. Покупатель оформляет заказ, сотрудник магазина его собирает. Заказ можно забрать в магазине или получить через B2B-партнёра.

| Папка | Содержимое |
| --- | --- |
| [`android/`](android/) | Каркас Android-приложения `OneKlassProducts` и Gradle convention plugins |
| [`docs/`](docs/) | Продуктовый бриф, требования, сценарии и рабочие контракты |

## Быстрый старт

Для Android нужны JDK 17 и Android SDK Platform 36. Откройте `android/` в Android Studio и выберите JDK 17 для Gradle. Для проверки из корня репозитория запустите:

```bash
./android/gradlew -p android spotlessCheck detekt testDebugUnitTest :core:model:test :app:assembleDebug
```

Debug APK появится в `android/app/build/outputs/apk/debug/app-debug.apk`. Чтобы подключить Git-хуки для текущего клона, один раз выполните `./android/gradlew -p android installGitHooks`.

Для демонстрации откройте [HTML-прототип на GitHub Pages](https://soechka56.github.io/oneklass-products/) в браузере (исходники и сценарии самовывоза и доставки хранятся в ветке [`gh-pages`](https://github.com/Soechka56/oneklass-products/blob/gh-pages/README.md)).

## Работа с изменениями

Используйте короткие ветки от `main` и Conventional Commits. Кодстайл, структура модулей и правила тестирования описаны в [инженерном стандарте Android](android/AGENTS.md). Сценарии продукта и принятые решения ведутся в [брифе](docs/product.md) и [реестре решений](docs/product-decisions.md).

[Android CI](.github/workflows/android-pr.yml) проверяет PR в `main` и коммиты в `main`. Отчёт юнит-тестов и debug APK доступны в артефактах прогона. Для публикации сборок PR из веток этого репозитория в Firebase App Distribution настройте группу `testers` и три секрета репозитория:

| Секрет | Значение |
| --- | --- |
| `GOOGLE_SERVICES_JSON_BASE64` | `google-services.json` в Base64 |
| `FIREBASE_APP_ID` | Идентификатор Android-приложения в Firebase |
| `FIREBASE_SERVICE_ACCOUNT` | JSON учётной записи с доступом к App Distribution |

Для PR из ветки этого репозитория отсутствие любого из трёх секретов останавливает публикацию с ошибкой. APK из артефактов сохраняется для диагностики. Подтверждение поставки — ссылка на релиз в App Distribution. PR из форков проходят проверки без выдачи секретов и без публикации.

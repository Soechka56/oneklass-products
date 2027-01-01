# CI Verification Tools (`tools/ci`)

Автономный инструмент проверки полноты JUnit XML-отчётов юнит-тестов и статического контракта CI-workflow (только стандартная библиотека Python 3, без внешних зависимостей, без вывода переменных окружения и секретов).

## Использование

Проверка JUnit XML-покрытия по всем модулям из `android/settings.gradle.kts`:

```bash
python3 tools/ci/verify_test_coverage.py --repo-root .
```

Дополнительные режимы:

```bash
# Проверка XML-отчётов + статического контракта .github/workflows/android-pr.yml и условного Firebase
python3 tools/ci/verify_test_coverage.py --repo-root . --check-workflow

# Только статическая проверка workflow и сборки без google-services.json
python3 tools/ci/verify_test_coverage.py --repo-root . --workflow-only

# Строгий режим: падать при любом пропущенном тесте (100% skipped всегда ошибка)
python3 tools/ci/verify_test_coverage.py --repo-root . --fail-on-skip

# Проверка распакованного артефакта отчётов на целостность и дубликаты выгрузки
python3 tools/ci/verify_test_coverage.py --repo-root . --artifact-dir path/to/android-unit-test-reports

# Машиночитаемый вывод JSON
python3 tools/ci/verify_test_coverage.py --repo-root . --json
```

## Классификация статусов модулей

- `PASS` — для всех тестовых классов из `src/test` присутствуют валидные JUnit XML ожидаемой задачи (`test` для JVM-модулей, `testDebugUnitTest` для Android-модулей), `tests > 0`, `failures == 0`, `errors == 0`, `skipped == 0`, дубликатов нет.
- `NO-SOURCE` — в `src/test` модуля нет исходников юнит-тестов (например, `:core:database`, `:core:network`). Не является ошибкой, но фиксируется в отчёте явно.
- `MISSING_REPORT` (ошибка, exit `1`) — в `src/test` есть тесты, но JUnit XML ожидаемой задачи отсутствуют (включая наличие только HTML-отчёта или частичный прогон без части сьютов).
- `ZERO_TESTS` (ошибка, exit `1`) — XML есть, но суммарно `tests == 0`.
- `FAILED` (ошибка, exit `1`) — `failures > 0`, `errors > 0` или битый/невалидный XML.
- `SKIPPED_TESTS` — `skipped > 0`: по умолчанию `WARN` (exit `0`), при `--fail-on-skip` или при 100% пропуске (`skipped == tests`) — ошибка (exit `1`).
- `DUPLICATE_SUITE` (ошибка, exit `1`) — обнаружены дублирующиеся имена `<testsuite>` или дубликаты XML-файлов в модуле, между модулями или в каталоге артефактов.

## Запуск автономных тестов

```bash
python3 -m unittest discover -s tools/ci -v
```

> Примечание: подключение скрипта напрямую в `.github/workflows/android-pr.yml` отложено до решения по PR #16 (`ci/verify-distribution`).

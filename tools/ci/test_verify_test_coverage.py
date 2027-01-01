#!/usr/bin/env python3
"""Standalone unit tests for tools/ci/verify_test_coverage.py (stdlib only)."""

from __future__ import annotations

import contextlib
import io
import json
import os
from pathlib import Path
import sys
import tempfile
import unittest

THIS_DIR = Path(__file__).resolve().parent
if str(THIS_DIR) not in sys.path:
    sys.path.insert(0, str(THIS_DIR))

import verify_test_coverage as vtc  # noqa: E402


GOOD_APP_BUILD_GRADLE = """import java.io.File

plugins {
    alias(libs.plugins.app.android.application)
}

dependencies {
    implementation(projects.core.model)

    if (File(projectDir, "google-services.json").exists()) {
        implementation(platform(libs.firebase.bom))
        implementation(libs.bundles.firebase)
    }
}
"""

GOOD_CONVENTION_PLUGIN = """import java.io.File
import org.gradle.api.Plugin
import org.gradle.api.Project

class AndroidAppConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            apply(plugin = libs.findPlugin("android-application").get().get().pluginId)
            if (File(projectDir, "google-services.json").exists()) {
                apply(plugin = libs.findPlugin("google-services").get().get().pluginId)
                apply(plugin = libs.findPlugin("firebase-crashlytics").get().get().pluginId)
                apply(plugin = libs.findPlugin("firebase-perf").get().get().pluginId)
            }
        }
    }
}
"""

COMPLIANT_WORKFLOW = """name: Android CI

on:
  pull_request:
    branches: [main]
  push:
    branches: [main]

permissions:
  contents: read

jobs:
  verify:
    name: Verify Android
    runs-on: ubuntu-latest
    defaults:
      run:
        working-directory: android
    steps:
      - name: Restore Firebase configuration
        if: github.event_name == 'pull_request' && github.event.pull_request.head.repo.full_name == github.repository
        env:
          GOOGLE_SERVICES_JSON_BASE64: ${{ secrets.GOOGLE_SERVICES_JSON_BASE64 }}
        run: |
          if [[ -n "$GOOGLE_SERVICES_JSON_BASE64" ]]; then
            printf '%s' "$GOOGLE_SERVICES_JSON_BASE64" | base64 --decode > app/google-services.json
          fi

      - name: Verify convention plugins
        run: ./gradlew -p convention-plugins validatePlugins

      - name: Run unit tests
        id: unit-tests
        run: ./gradlew testDebugUnitTest :core:model:test --continue

      - name: Upload unit test reports
        if: always()
        uses: actions/upload-artifact@v4
        with:
          name: android-unit-test-reports
          path: |
            android/**/build/test-results/testDebugUnitTest/
            android/**/build/test-results/test/
            android/**/build/reports/tests/

  distribute:
    name: Firebase App Distribution
    needs: verify
    if: github.event_name == 'pull_request' && github.event.pull_request.head.repo.full_name == github.repository
    runs-on: ubuntu-latest
    steps:
      - name: Check Firebase configuration
        id: firebase
        env:
          FIREBASE_APP_ID: ${{ secrets.FIREBASE_APP_ID }}
          FIREBASE_SERVICE_ACCOUNT: ${{ secrets.FIREBASE_SERVICE_ACCOUNT }}
          GOOGLE_SERVICES_JSON_BASE64: ${{ secrets.GOOGLE_SERVICES_JSON_BASE64 }}
        run: echo "configured=true" >> "$GITHUB_OUTPUT"

      - name: Publish to Firebase App Distribution
        if: steps.firebase.outputs.configured == 'true'
        uses: wzieba/Firebase-Distribution-Github-Action@v1
        with:
          appId: ${{ secrets.FIREBASE_APP_ID }}
          serviceCredentialsFileContent: ${{ secrets.FIREBASE_SERVICE_ACCOUNT }}
          groups: testers
          file: app-debug.apk
"""


def _write(path: Path, content: str) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")
    return path


def _junit_xml(
    suite_name: str,
    tests: int = 2,
    failures: int = 0,
    errors: int = 0,
    skipped: int = 0,
    extra_body: str = "",
) -> str:
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        f'<testsuite name="{suite_name}" tests="{tests}" skipped="{skipped}" '
        f'failures="{failures}" errors="{errors}" time="0.01">\n'
        f"{extra_body}"
        "</testsuite>\n"
    )


def _create_fixture_repo(root: Path, workflow_yaml: str = COMPLIANT_WORKFLOW) -> Path:
    """Create a realistic multi-module Android + JVM + NO-SOURCE repo fixture."""
    android = root / "android"
    _write(
        android / "settings.gradle.kts",
        """rootProject.name = "FixtureApp"
// include(":ignored:commented")
/* include(":ignored:block") */
include(":app")
include(":core:model", ":core:common")
include(":core:database")
include(":core:network")
""",
    )
    _write(android / "app" / "build.gradle.kts", GOOD_APP_BUILD_GRADLE)
    _write(
        android
        / "convention-plugins"
        / "convention"
        / "src"
        / "main"
        / "kotlin"
        / "AndroidAppConventionPlugin.kt",
        GOOD_CONVENTION_PLUGIN,
    )
    _write(
        android / "core" / "model" / "build.gradle.kts",
        """plugins {
    alias(libs.plugins.app.jvm.library)
}
""",
    )
    _write(
        android / "core" / "common" / "build.gradle.kts",
        """plugins {
    alias(libs.plugins.app.android.library)
}
""",
    )
    _write(
        android / "core" / "database" / "build.gradle.kts",
        """plugins {
    alias(libs.plugins.app.android.library)
    alias(libs.plugins.app.android.room)
}
""",
    )
    _write(
        android / "core" / "network" / "build.gradle.kts",
        """plugins {
    alias(libs.plugins.app.android.library)
    alias(libs.plugins.app.ktor)
}
""",
    )

    # Unit test sources
    _write(
        android / "app" / "src" / "test" / "kotlin" / "ru" / "oneklass" / "AppNavTest.kt",
        """package ru.oneklass

import org.junit.Test

class AppNavTest {
    @Test fun navigates() {}
}
""",
    )
    _write(
        android / "core" / "model" / "src" / "test" / "kotlin" / "ru" / "oneklass" / "model" / "MoneyTest.kt",
        """package ru.oneklass.model

import org.junit.Test

class MoneyTest {
    @Test fun adds() {}
}
""",
    )
    _write(
        android / "core" / "model" / "src" / "test" / "kotlin" / "ru" / "oneklass" / "model" / "AccessTest.kt",
        """package ru.oneklass.model

import org.junit.Test

class AccessTest {
    @Test fun allows() {}
}
""",
    )
    _write(
        android / "core" / "common" / "src" / "test" / "kotlin" / "ru" / "oneklass" / "common" / "MviTest.kt",
        """package ru.oneklass.common

import org.junit.Test

class MviTest {
    @Test fun reduces() {}
}
""",
    )
    # Non-test helper file inside src/test should NOT require its own XML suite
    _write(
        android / "core" / "common" / "src" / "test" / "kotlin" / "ru" / "oneklass" / "common" / "FakeClock.kt",
        """package ru.oneklass.common

class FakeClock(val now: Long = 0L)
""",
    )

    # Green JUnit XML results for all 3 modules with tests
    _write(
        android / "app" / "build" / "test-results" / "testDebugUnitTest" / "TEST-ru.oneklass.AppNavTest.xml",
        _junit_xml("ru.oneklass.AppNavTest", tests=4),
    )
    # Screenshot test XML in another task directory must NOT be mixed into unit test counts
    _write(
        android / "app" / "build" / "test-results" / "validateDebugScreenshotTest" / "TEST-screenshot.xml",
        _junit_xml("screenshot-engine", tests=2),
    )
    _write(
        android / "core" / "model" / "build" / "test-results" / "test" / "TEST-ru.oneklass.model.MoneyTest.xml",
        _junit_xml("ru.oneklass.model.MoneyTest", tests=6),
    )
    _write(
        android / "core" / "model" / "build" / "test-results" / "test" / "TEST-ru.oneklass.model.AccessTest.xml",
        _junit_xml("ru.oneklass.model.AccessTest", tests=5),
    )
    _write(
        android / "core" / "common" / "build" / "test-results" / "testDebugUnitTest" / "TEST-ru.oneklass.common.MviTest.xml",
        _junit_xml("ru.oneklass.common.MviTest", tests=3),
    )

    _write(root / ".github" / "workflows" / "android-pr.yml", workflow_yaml)
    return root


def _run_cli(args: list[str]) -> tuple[int, str, str]:
    stdout = io.StringIO()
    stderr = io.StringIO()
    with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
        rc = vtc.main(args)
    return (rc, stdout.getvalue(), stderr.getvalue())


class TestCoverageVerifierTests(unittest.TestCase):
    def test_full_green_run_android_jvm_and_no_source(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            rc, out, err = _run_cli(["--repo-root", str(root), "--json"])

            self.assertEqual(rc, 0, msg=f"stderr={err}\nstdout={out}")
            data = json.loads(out)["coverage"]
            self.assertFalse(data["has_errors"])
            self.assertFalse(data["has_warnings"])
            self.assertEqual(data["total_modules"], 5)
            self.assertEqual(data["modules_with_tests"], 3)
            self.assertEqual(data["no_source_modules"], 2)
            self.assertEqual(data["total_xml_files"], 4)
            self.assertEqual(data["total_tests"], 18)  # 4 + 6 + 5 + 3 (screenshot excluded)

            by_mod = {m["module"]: m for m in data["modules"]}
            self.assertEqual(by_mod[":app"]["status"], vtc.STATUS_PASS)
            self.assertEqual(by_mod[":core:model"]["kind"], "jvm")
            self.assertEqual(by_mod[":core:model"]["expected_task"], "test")
            self.assertEqual(by_mod[":core:model"]["status"], vtc.STATUS_PASS)
            self.assertEqual(by_mod[":core:common"]["status"], vtc.STATUS_PASS)
            self.assertEqual(by_mod[":core:database"]["status"], vtc.STATUS_NO_SOURCE)
            self.assertEqual(by_mod[":core:network"]["status"], vtc.STATUS_NO_SOURCE)

    def test_kotlin_jvm_dsl_detected_as_jvm_module(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "core" / "model" / "build.gradle.kts",
                'plugins {\n    kotlin("jvm")\n}\n',
            )
            report = vtc.verify_test_coverage(root)
            by_mod = {m.module: m for m in report.modules}
            self.assertEqual(by_mod[":core:model"].kind, "jvm")
            self.assertEqual(by_mod[":core:model"].expected_task, "test")
            self.assertEqual(by_mod[":core:model"].status, vtc.STATUS_PASS)

    def test_missing_jvm_report_fails_with_missing_report(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            for xml in (root / "android" / "core" / "model" / "build" / "test-results" / "test").glob("*.xml"):
                xml.unlink()

            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            by_mod = {m["module"]: m for m in json.loads(out)["coverage"]["modules"]}
            self.assertEqual(by_mod[":core:model"]["status"], vtc.STATUS_MISSING_REPORT)
            self.assertTrue(by_mod[":core:model"]["is_error"])
            self.assertEqual(by_mod[":app"]["status"], vtc.STATUS_PASS)

    def test_html_only_report_without_xml_fails_as_missing_report(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            (
                root / "android" / "app" / "build" / "test-results" / "testDebugUnitTest" / "TEST-ru.oneklass.AppNavTest.xml"
            ).unlink()
            _write(
                root / "android" / "app" / "build" / "reports" / "tests" / "testDebugUnitTest" / "index.html",
                "<html><body>Test Summary</body></html>",
            )

            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            by_mod = {m["module"]: m for m in json.loads(out)["coverage"]["modules"]}
            self.assertEqual(by_mod[":app"]["status"], vtc.STATUS_MISSING_REPORT)
            self.assertTrue(by_mod[":app"]["html_report_present"])
            self.assertTrue(any("HTML report exists without JUnit XML" in d for d in by_mod[":app"]["details"]))

    def test_partial_single_xml_when_other_suites_or_modules_missing(self) -> None:
        # Case 1: Only one XML inside :core:model while AccessTest.kt has no XML
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            (
                root / "android" / "core" / "model" / "build" / "test-results" / "test" / "TEST-ru.oneklass.model.AccessTest.xml"
            ).unlink()

            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            by_mod = {m["module"]: m for m in json.loads(out)["coverage"]["modules"]}
            self.assertEqual(by_mod[":core:model"]["status"], vtc.STATUS_MISSING_REPORT)
            self.assertTrue(
                any("AccessTest.kt" in src for src in by_mod[":core:model"]["missing_test_sources"])
            )

        # Case 2: Only :app has XML, all other test modules lack XML
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            for rel in (
                "core/model/build/test-results/test/TEST-ru.oneklass.model.MoneyTest.xml",
                "core/model/build/test-results/test/TEST-ru.oneklass.model.AccessTest.xml",
                "core/common/build/test-results/testDebugUnitTest/TEST-ru.oneklass.common.MviTest.xml",
            ):
                (root / "android" / rel).unlink()

            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            by_mod = {m["module"]: m for m in json.loads(out)["coverage"]["modules"]}
            self.assertEqual(by_mod[":app"]["status"], vtc.STATUS_PASS)
            self.assertEqual(by_mod[":core:model"]["status"], vtc.STATUS_MISSING_REPORT)
            self.assertEqual(by_mod[":core:common"]["status"], vtc.STATUS_MISSING_REPORT)

    def test_failure_error_and_corrupt_xml_fail_with_failed_status(self) -> None:
        # failures=1
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "app" / "build" / "test-results" / "testDebugUnitTest" / "TEST-ru.oneklass.AppNavTest.xml",
                _junit_xml("ru.oneklass.AppNavTest", tests=4, failures=1),
            )
            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            by_mod = {m["module"]: m for m in json.loads(out)["coverage"]["modules"]}
            self.assertEqual(by_mod[":app"]["status"], vtc.STATUS_FAILED)
            self.assertEqual(by_mod[":app"]["failures"], 1)

        # errors=1
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "core" / "model" / "build" / "test-results" / "test" / "TEST-ru.oneklass.model.MoneyTest.xml",
                _junit_xml("ru.oneklass.model.MoneyTest", tests=6, errors=1),
            )
            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            by_mod = {m["module"]: m for m in json.loads(out)["coverage"]["modules"]}
            self.assertEqual(by_mod[":core:model"]["status"], vtc.STATUS_FAILED)
            self.assertEqual(by_mod[":core:model"]["errors"], 1)

        # malformed XML
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "core" / "common" / "build" / "test-results" / "testDebugUnitTest" / "TEST-ru.oneklass.common.MviTest.xml",
                "<testsuite name='broken'",
            )
            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            by_mod = {m["module"]: m for m in json.loads(out)["coverage"]["modules"]}
            self.assertEqual(by_mod[":core:common"]["status"], vtc.STATUS_FAILED)

        # child <failure> inside <testcase> even when testsuite failures="0"
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "core" / "common" / "build" / "test-results" / "testDebugUnitTest" / "TEST-ru.oneklass.common.MviTest.xml",
                _junit_xml(
                    "ru.oneklass.common.MviTest",
                    tests=2,
                    failures=0,
                    extra_body='  <testcase name="boom" classname="ru.oneklass.common.MviTest"><failure message="bad"/></testcase>\n',
                ),
            )
            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            by_mod = {m["module"]: m for m in json.loads(out)["coverage"]["modules"]}
            self.assertEqual(by_mod[":core:common"]["status"], vtc.STATUS_FAILED)
            self.assertEqual(by_mod[":core:common"]["failures"], 1)

    def test_testsuites_wrapper_and_inline_duplicate_detected(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "core" / "common" / "build" / "test-results" / "testDebugUnitTest" / "TEST-ru.oneklass.common.MviTest.xml",
                '<?xml version="1.0" encoding="UTF-8"?>\n'
                "<testsuites>\n"
                '  <testsuite name="ru.oneklass.common.MviTest" tests="2" failures="0" errors="0" skipped="0"/>\n'
                '  <testsuite name="ru.oneklass.common.MviTest" tests="2" failures="0" errors="0" skipped="0"/>\n'
                "</testsuites>\n",
            )
            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            by_mod = {m["module"]: m for m in json.loads(out)["coverage"]["modules"]}
            self.assertEqual(by_mod[":core:common"]["status"], vtc.STATUS_DUPLICATE_SUITE)

    def test_zero_tests_fails_with_zero_tests_status(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "core" / "common" / "build" / "test-results" / "testDebugUnitTest" / "TEST-ru.oneklass.common.MviTest.xml",
                _junit_xml("ru.oneklass.common.MviTest", tests=0),
            )
            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            by_mod = {m["module"]: m for m in json.loads(out)["coverage"]["modules"]}
            self.assertEqual(by_mod[":core:common"]["status"], vtc.STATUS_ZERO_TESTS)

    def test_skipped_tests_warn_fail_on_skip_and_all_skipped(self) -> None:
        # Partial skipped: default WARN (exit 0), --fail-on-skip -> ERROR (exit 1)
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "core" / "common" / "build" / "test-results" / "testDebugUnitTest" / "TEST-ru.oneklass.common.MviTest.xml",
                _junit_xml("ru.oneklass.common.MviTest", tests=3, skipped=1),
            )

            rc_default, out_default, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertEqual(rc_default, 0)
            cov_default = json.loads(out_default)["coverage"]
            self.assertTrue(cov_default["has_warnings"])
            self.assertFalse(cov_default["has_errors"])
            by_mod = {m["module"]: m for m in cov_default["modules"]}
            self.assertEqual(by_mod[":core:common"]["status"], vtc.STATUS_SKIPPED_TESTS)
            self.assertFalse(by_mod[":core:common"]["is_error"])

            rc_strict, out_strict, _ = _run_cli(["--repo-root", str(root), "--fail-on-skip", "--json"])
            self.assertNotEqual(rc_strict, 0)
            by_mod_strict = {m["module"]: m for m in json.loads(out_strict)["coverage"]["modules"]}
            self.assertEqual(by_mod_strict[":core:common"]["status"], vtc.STATUS_SKIPPED_TESTS)
            self.assertTrue(by_mod_strict[":core:common"]["is_error"])

        # 100% skipped: ALWAYS error even without --fail-on-skip
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "core" / "common" / "build" / "test-results" / "testDebugUnitTest" / "TEST-ru.oneklass.common.MviTest.xml",
                _junit_xml("ru.oneklass.common.MviTest", tests=3, skipped=3),
            )
            rc_all, out_all, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc_all, 0)
            by_mod_all = {m["module"]: m for m in json.loads(out_all)["coverage"]["modules"]}
            self.assertEqual(by_mod_all[":core:common"]["status"], vtc.STATUS_SKIPPED_TESTS)
            self.assertTrue(by_mod_all[":core:common"]["is_error"])

    def test_duplicate_suite_in_module_cross_module_and_artifact_dir(self) -> None:
        # 1. Duplicate suite in same module
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "core" / "model" / "build" / "test-results" / "test" / "copy" / "TEST-ru.oneklass.model.MoneyTest.xml",
                _junit_xml("ru.oneklass.model.MoneyTest", tests=6),
            )
            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            by_mod = {m["module"]: m for m in json.loads(out)["coverage"]["modules"]}
            self.assertEqual(by_mod[":core:model"]["status"], vtc.STATUS_DUPLICATE_SUITE)
            self.assertIn("ru.oneklass.model.MoneyTest", by_mod[":core:model"]["duplicate_suites"])

        # 2. Cross-module duplicate suite
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "core" / "common" / "build" / "test-results" / "testDebugUnitTest" / "TEST-ru.oneklass.AppNavTest.xml",
                _junit_xml("ru.oneklass.AppNavTest", tests=4),
            )
            rc, out, _ = _run_cli(["--repo-root", str(root), "--json"])
            self.assertNotEqual(rc, 0)
            cov = json.loads(out)["coverage"]
            self.assertIn("ru.oneklass.AppNavTest", cov["cross_module_duplicates"])
            by_mod = {m["module"]: m for m in cov["modules"]}
            self.assertEqual(by_mod[":app"]["status"], vtc.STATUS_DUPLICATE_SUITE)
            self.assertEqual(by_mod[":core:common"]["status"], vtc.STATUS_DUPLICATE_SUITE)

        # 3. Duplicate upload in standalone artifact directory
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            artifact_dir = Path(tmp) / "downloaded-artifact"
            _write(
                artifact_dir / "run1" / "core" / "model" / "build" / "test-results" / "test" / "TEST-ru.oneklass.model.MoneyTest.xml",
                _junit_xml("ru.oneklass.model.MoneyTest", tests=6),
            )
            _write(
                artifact_dir / "run2" / "core" / "model" / "build" / "test-results" / "test" / "TEST-ru.oneklass.model.MoneyTest.xml",
                _junit_xml("ru.oneklass.model.MoneyTest", tests=6),
            )
            rc, out, _ = _run_cli(["--repo-root", str(root), "--artifact-dir", str(artifact_dir), "--json"])
            self.assertNotEqual(rc, 0)
            art = json.loads(out)["coverage"]["artifact_report"]
            self.assertEqual(art["status"], vtc.STATUS_DUPLICATE_SUITE)
            self.assertIn("ru.oneklass.model.MoneyTest", art["duplicate_suites"])


class WorkflowContractTests(unittest.TestCase):
    def test_compliant_workflow_and_firebase_optional_build_pass(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp), workflow_yaml=COMPLIANT_WORKFLOW)
            rc, out, err = _run_cli(["--repo-root", str(root), "--check-workflow", "--json"])
            self.assertEqual(rc, 0, msg=f"stderr={err}\nstdout={out}")
            wf = json.loads(out)["workflow"]
            self.assertFalse(wf["has_errors"])
            self.assertFalse(wf["has_warnings"])
            by_check = {c["name"]: c["status"] for c in wf["checks"]}
            self.assertEqual(by_check["fork_pr_isolation"], vtc.CHECK_PASS)
            self.assertEqual(by_check["firebase_optional_build"], vtc.CHECK_PASS)
            self.assertEqual(by_check["workflow_unit_test_tasks"], vtc.CHECK_PASS)
            self.assertEqual(by_check["workflow_artifact_reports"], vtc.CHECK_PASS)

    def test_missing_jvm_task_and_html_only_upload_detected(self) -> None:
        workflow_without_jvm = COMPLIANT_WORKFLOW.replace(
            "run: ./gradlew testDebugUnitTest :core:model:test --continue",
            "run: ./gradlew testDebugUnitTest",
        ).replace(
            "          path: |\n"
            "            android/**/build/test-results/testDebugUnitTest/\n"
            "            android/**/build/test-results/test/\n"
            "            android/**/build/reports/tests/",
            "          path: android/**/build/reports/tests/testDebugUnitTest/",
        )
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp), workflow_yaml=workflow_without_jvm)
            rc, out, _ = _run_cli(["--repo-root", str(root), "--workflow-only", "--json"])
            self.assertNotEqual(rc, 0)
            by_check = {c["name"]: c for c in json.loads(out)["workflow"]["checks"]}
            self.assertEqual(by_check["fork_pr_isolation"]["status"], vtc.CHECK_PASS)
            self.assertEqual(by_check["firebase_optional_build"]["status"], vtc.CHECK_PASS)
            self.assertEqual(by_check["workflow_unit_test_tasks"]["status"], vtc.CHECK_FAIL)
            self.assertTrue(
                any(":core:model:test" in d for d in by_check["workflow_unit_test_tasks"]["details"])
            )
            self.assertEqual(by_check["workflow_artifact_reports"]["status"], vtc.CHECK_WARN)

    def test_artifact_upload_with_only_android_xml_still_warns_about_jvm(self) -> None:
        workflow_android_xml_only = COMPLIANT_WORKFLOW.replace(
            "          path: |\n"
            "            android/**/build/test-results/testDebugUnitTest/\n"
            "            android/**/build/test-results/test/\n"
            "            android/**/build/reports/tests/",
            "          path: android/**/build/test-results/testDebugUnitTest/",
        )
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp), workflow_yaml=workflow_android_xml_only)
            report = vtc.verify_workflow_contract(root)
            by_check = {c.name: c for c in report.checks}
            self.assertEqual(by_check["workflow_artifact_reports"].status, vtc.CHECK_WARN)
            self.assertTrue(
                any("pure JVM 'test'" in d for d in by_check["workflow_artifact_reports"].details)
            )

    def test_fork_pr_secret_exposure_fails_isolation_check(self) -> None:
        # 1. Restore Firebase step missing fork guard
        leaky_step = COMPLIANT_WORKFLOW.replace(
            "if: github.event_name == 'pull_request' && github.event.pull_request.head.repo.full_name == github.repository",
            "if: github.event_name == 'pull_request'",
            1,
        )
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp), workflow_yaml=leaky_step)
            rc, out, _ = _run_cli(["--repo-root", str(root), "--workflow-only", "--json"])
            self.assertNotEqual(rc, 0)
            by_check = {c["name"]: c for c in json.loads(out)["workflow"]["checks"]}
            self.assertEqual(by_check["fork_pr_isolation"]["status"], vtc.CHECK_FAIL)
            self.assertTrue(
                any("Restore Firebase configuration" in d for d in by_check["fork_pr_isolation"]["details"])
            )

        # 2. Bypass via logical OR (`||`) instead of `&&`
        or_bypass = COMPLIANT_WORKFLOW.replace(
            "github.event_name == 'pull_request' && github.event.pull_request.head.repo.full_name == github.repository",
            "github.event_name == 'pull_request' || github.event.pull_request.head.repo.full_name == github.repository",
        )
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp), workflow_yaml=or_bypass)
            report = vtc.verify_workflow_contract(root)
            by_check = {c.name: c for c in report.checks}
            self.assertEqual(by_check["fork_pr_isolation"].status, vtc.CHECK_FAIL)

        # 3. Unsafe pull_request_target trigger
        unsafe_trigger = COMPLIANT_WORKFLOW.replace("  pull_request:", "  pull_request_target:")
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp), workflow_yaml=unsafe_trigger)
            report = vtc.verify_workflow_contract(root)
            by_check = {c.name: c for c in report.checks}
            self.assertEqual(by_check["fork_pr_isolation"].status, vtc.CHECK_FAIL)

        # 4. Distribute job missing fork guard completely
        unprotected_distribute = COMPLIANT_WORKFLOW.replace(
            "  distribute:\n"
            "    name: Firebase App Distribution\n"
            "    needs: verify\n"
            "    if: github.event_name == 'pull_request' && github.event.pull_request.head.repo.full_name == github.repository\n",
            "  distribute:\n"
            "    name: Firebase App Distribution\n"
            "    needs: verify\n",
        )
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp), workflow_yaml=unprotected_distribute)
            report = vtc.verify_workflow_contract(root)
            by_check = {c.name: c for c in report.checks}
            self.assertEqual(by_check["fork_pr_isolation"].status, vtc.CHECK_FAIL)
            self.assertTrue(
                any("distribute" in d for d in by_check["fork_pr_isolation"].details)
            )

    def test_unconditional_firebase_fails_optional_build_check(self) -> None:
        # 1. Unconditional dependency in app/build.gradle.kts
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root / "android" / "app" / "build.gradle.kts",
                """plugins {
    alias(libs.plugins.app.android.application)
}
dependencies {
    implementation(platform(libs.firebase.bom))
    implementation(libs.bundles.firebase)
}
""",
            )
            rc, out, _ = _run_cli(["--repo-root", str(root), "--workflow-only", "--json"])
            self.assertNotEqual(rc, 0)
            by_check = {c["name"]: c for c in json.loads(out)["workflow"]["checks"]}
            self.assertEqual(by_check["firebase_optional_build"]["status"], vtc.CHECK_FAIL)

        # 2. Unconditional plugin in AndroidAppConventionPlugin.kt
        with tempfile.TemporaryDirectory() as tmp:
            root = _create_fixture_repo(Path(tmp))
            _write(
                root
                / "android"
                / "convention-plugins"
                / "convention"
                / "src"
                / "main"
                / "kotlin"
                / "AndroidAppConventionPlugin.kt",
                """class AndroidAppConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        apply(plugin = libs.findPlugin("google-services").get().get().pluginId)
    }
}
""",
            )
            report = vtc.verify_workflow_contract(root)
            by_check = {c.name: c for c in report.checks}
            self.assertEqual(by_check["firebase_optional_build"].status, vtc.CHECK_FAIL)

    def test_never_leaks_environment_variables(self) -> None:
        canary_key = "ONEKLASS_CI_SECRET_CANARY_KEY"
        canary_val = "super-secret-canary-token-987654321"
        os.environ[canary_key] = canary_val
        try:
            with tempfile.TemporaryDirectory() as tmp:
                root = _create_fixture_repo(Path(tmp))
                for flags in (
                    ["--repo-root", str(root), "--check-workflow"],
                    ["--repo-root", str(root), "--check-workflow", "--json"],
                ):
                    rc, out, err = _run_cli(flags)
                    self.assertEqual(rc, 0)
                    self.assertNotIn(canary_key, out + err)
                    self.assertNotIn(canary_val, out + err)
        finally:
            os.environ.pop(canary_key, None)


if __name__ == "__main__":
    unittest.main()

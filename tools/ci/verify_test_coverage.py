#!/usr/bin/env python3
"""Verify Android/JVM unit test JUnit XML coverage and static CI workflow contracts.

Standard-library only. Never reads or prints environment variables or secret values.
"""

from __future__ import annotations

import argparse
from dataclasses import asdict, dataclass, field
import json
from pathlib import Path
import re
import shlex
import sys
import xml.etree.ElementTree as ET


STATUS_PASS = "PASS"
STATUS_NO_SOURCE = "NO-SOURCE"
STATUS_MISSING_REPORT = "MISSING_REPORT"
STATUS_ZERO_TESTS = "ZERO_TESTS"
STATUS_FAILED = "FAILED"
STATUS_SKIPPED_TESTS = "SKIPPED_TESTS"
STATUS_DUPLICATE_SUITE = "DUPLICATE_SUITE"

CHECK_PASS = "PASS"
CHECK_WARN = "WARN"
CHECK_FAIL = "FAIL"

JVM_PLUGIN_PATTERNS = (
    re.compile(r"\blibs\.plugins\.app\.jvm\.library\b"),
    re.compile(r"""\bid\s*\(\s*["']app\.jvm\.library["']\s*\)"""),
    re.compile(r"""\bkotlin\s*\(\s*["']jvm["']\s*\)"""),
    re.compile(r"""\bid\s*\(\s*["']org\.jetbrains\.kotlin\.jvm["']\s*\)"""),
    re.compile(r"\blibs\.plugins\.kotlin\.jvm\b"),
    re.compile(r"""\bid\s*\(\s*["']java-library["']\s*\)"""),
    re.compile(r"`java-library`"),
)

ANDROID_PLUGIN_PATTERNS = (
    re.compile(r"\blibs\.plugins\.app\.android\.[A-Za-z0-9_.]+\b"),
    re.compile(r"""\bid\s*\(\s*["']app\.android\.[^"']+["']\s*\)"""),
    re.compile(r"\blibs\.plugins\.android\.(?:application|library)\b"),
    re.compile(r"""\bid\s*\(\s*["']com\.android\.(?:application|library)["']\s*\)"""),
)

TEST_ANNOTATION_RE = re.compile(
    r"@(?:[A-Za-z_][A-Za-z0-9_.]*\.)?(?:Test|ParameterizedTest|RepeatedTest|TestFactory)\b"
)
PACKAGE_RE = re.compile(r"^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)", re.MULTILINE)
CLASS_DECL_RE = re.compile(
    r"(?:^|[\s;{}])((?:(?:public|internal|private|protected|open|final|abstract|sealed|data|value|enum|annotation|inner|static)\s+)*)class\s+([A-Za-z_][A-Za-z0-9_]*)"
)

FIREBASE_APP_GRADLE_PATTERNS = (
    re.compile(r"\blibs\.firebase\.[A-Za-z0-9_.]+\b"),
    re.compile(r"\blibs\.bundles\.firebase\b"),
    re.compile(r"\blibs\.plugins\.google\.services\b"),
    re.compile(r"\blibs\.plugins\.firebase\.[A-Za-z0-9_.]+\b"),
    re.compile(r"""["']com\.google\.firebase[^"']*["']"""),
    re.compile(r"""["']com\.google\.gms\.google-services["']"""),
)

FIREBASE_PLUGIN_KT_PATTERNS = (
    re.compile(r"""["']google-services["']"""),
    re.compile(r"""["']firebase-crashlytics["']"""),
    re.compile(r"""["']firebase-perf["']"""),
    re.compile(r"""["']firebase-appdistribution["']"""),
    re.compile(r"""["']com\.google\.gms\.google-services["']"""),
    re.compile(r"""["']com\.google\.firebase\.[^"']+["']"""),
)

SECRET_REF_RE = re.compile(
    r"""\bsecrets(?:\.([A-Za-z_][A-Za-z0-9_]*)|\[\s*['"]([A-Za-z_][A-Za-z0-9_]*)['"]\s*\])"""
)
REPO_EQUALITY_RE = re.compile(
    r"(?:github\.event\.pull_request\.head\.repo\.full_name\s*==\s*github\.repository"
    r"|github\.repository\s*==\s*github\.event\.pull_request\.head\.repo\.full_name)"
)

FORK_PR_CONTEXT: dict[str, object] = {
    "github.event_name": "pull_request",
    "github.repository": "owner/repo",
    "github.event.pull_request.head.repo.full_name": "external-fork/repo",
    "github.event.pull_request.head.repo.fork": True,
    "github.ref": "refs/pull/42/merge",
}

INTERNAL_PR_CONTEXT: dict[str, object] = {
    "github.event_name": "pull_request",
    "github.repository": "owner/repo",
    "github.event.pull_request.head.repo.full_name": "owner/repo",
    "github.event.pull_request.head.repo.fork": False,
    "github.ref": "refs/pull/42/merge",
}

# Tokenizer for stripping comments while preserving Kotlin/Java strings.
_KOTLIN_COMMENT_OR_STR_RE = re.compile(
    r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|//[^\n]*|/\*[\s\S]*?\*/'
)


@dataclass(frozen=True)
class ModuleSpec:
    gradle_path: str
    rel_dir: str
    module_dir: Path
    kind: str
    expected_task: str | None


@dataclass(frozen=True)
class TestSourceFile:
    rel_path: str
    has_test_annotation: bool
    expected_fqns: tuple[str, ...]


@dataclass(frozen=True)
class ParsedSuite:
    name: str
    xml_path: str
    tests: int
    failures: int
    errors: int
    skipped: int


@dataclass
class ModuleReport:
    module: str
    kind: str
    expected_task: str | None
    status: str
    is_error: bool
    source_file_count: int = 0
    xml_file_count: int = 0
    suite_count: int = 0
    tests: int = 0
    failures: int = 0
    errors: int = 0
    skipped: int = 0
    html_report_present: bool = False
    duplicate_suites: list[str] = field(default_factory=list)
    missing_test_sources: list[str] = field(default_factory=list)
    details: list[str] = field(default_factory=list)
    suites: list[ParsedSuite] = field(default_factory=list)


@dataclass
class ArtifactReport:
    artifact_dir: str
    status: str
    is_error: bool
    xml_file_count: int = 0
    suite_count: int = 0
    tests: int = 0
    failures: int = 0
    errors: int = 0
    skipped: int = 0
    duplicate_suites: dict[str, list[str]] = field(default_factory=dict)
    duplicate_filenames: dict[str, list[str]] = field(default_factory=dict)
    parse_errors: list[str] = field(default_factory=list)
    details: list[str] = field(default_factory=list)


@dataclass
class CoverageReport:
    repo_root: str
    android_dir: str
    results_root: str
    modules: list[ModuleReport] = field(default_factory=list)
    cross_module_duplicates: dict[str, list[str]] = field(default_factory=dict)
    artifact_report: ArtifactReport | None = None
    total_modules: int = 0
    modules_with_tests: int = 0
    no_source_modules: int = 0
    total_xml_files: int = 0
    total_tests: int = 0
    total_failures: int = 0
    total_errors: int = 0
    total_skipped: int = 0
    has_errors: bool = False
    has_warnings: bool = False


@dataclass
class WorkflowCheckItem:
    name: str
    status: str
    details: list[str] = field(default_factory=list)


@dataclass
class WorkflowReport:
    workflow_path: str
    checks: list[WorkflowCheckItem] = field(default_factory=list)
    has_errors: bool = False
    has_warnings: bool = False


def strip_kotlin_comments(text: str, strip_strings: bool = False) -> str:
    """Strip // and /* */ comments while preserving line breaks."""

    def _replace(match: re.Match[str]) -> str:
        token = match.group(0)
        if token.startswith("//") or token.startswith("/*"):
            return "\n" * token.count("\n")
        if strip_strings:
            return "\n" * token.count("\n")
        return token

    return _KOTLIN_COMMENT_OR_STR_RE.sub(_replace, text)


def parse_settings_modules(settings_path: Path) -> list[str]:
    """Extract all included Gradle module paths from settings.gradle.kts."""
    if not settings_path.is_file():
        raise FileNotFoundError(f"settings.gradle.kts not found: {settings_path}")

    cleaned = strip_kotlin_comments(settings_path.read_text(encoding="utf-8"))
    modules: list[str] = []
    seen: set[str] = set()

    for match in re.finditer(r"\binclude\s*\(([\s\S]*?)\)", cleaned):
        args_body = match.group(1)
        for str_match in re.finditer(r"""["']([^"']+)["']""", args_body):
            raw = str_match.group(1).strip()
            if not raw:
                continue
            normalized = raw if raw.startswith(":") else f":{raw}"
            if normalized not in seen:
                seen.add(normalized)
                modules.append(normalized)

    return modules


def detect_module_kind(build_gradle_path: Path) -> tuple[str, str | None]:
    """Determine whether a Gradle module is Android or pure JVM."""
    if not build_gradle_path.is_file():
        return ("unknown", None)

    cleaned = strip_kotlin_comments(build_gradle_path.read_text(encoding="utf-8"))
    is_android = any(p.search(cleaned) for p in ANDROID_PLUGIN_PATTERNS)
    is_jvm = any(p.search(cleaned) for p in JVM_PLUGIN_PATTERNS)

    if is_android:
        return ("android", "testDebugUnitTest")
    if is_jvm:
        return ("jvm", "test")
    return ("unknown", None)


def discover_modules(android_dir: Path) -> list[ModuleSpec]:
    """Discover all included modules and their expected unit-test tasks."""
    settings_path = android_dir / "settings.gradle.kts"
    module_paths = parse_settings_modules(settings_path)
    specs: list[ModuleSpec] = []
    for gradle_path in module_paths:
        rel_dir = gradle_path.lstrip(":").replace(":", "/")
        module_dir = android_dir / rel_dir
        kind, task = detect_module_kind(module_dir / "build.gradle.kts")
        specs.append(
            ModuleSpec(
                gradle_path=gradle_path,
                rel_dir=rel_dir,
                module_dir=module_dir,
                kind=kind,
                expected_task=task,
            )
        )
    return specs


def inspect_test_source_file(file_path: Path, module_dir: Path) -> TestSourceFile:
    """Inspect a Kotlin/Java unit test source file for @Test annotations and class FQNs."""
    raw = file_path.read_text(encoding="utf-8")
    no_comments = strip_kotlin_comments(raw, strip_strings=False)
    no_strings = strip_kotlin_comments(raw, strip_strings=True)

    pkg_match = PACKAGE_RE.search(no_comments)
    package_name = pkg_match.group(1) if pkg_match else ""
    has_test_annotation = bool(TEST_ANNOTATION_RE.search(no_strings))

    fqns: list[str] = []
    if has_test_annotation:
        for class_match in CLASS_DECL_RE.finditer(no_strings):
            modifiers = set(class_match.group(1).split())
            class_name = class_match.group(2)
            if modifiers.intersection({"abstract", "enum", "annotation"}):
                continue
            fqn = f"{package_name}.{class_name}" if package_name else class_name
            if fqn not in fqns:
                fqns.append(fqn)

    rel_path = file_path.relative_to(module_dir).as_posix()
    return TestSourceFile(
        rel_path=rel_path,
        has_test_annotation=has_test_annotation,
        expected_fqns=tuple(fqns),
    )


def find_unit_test_sources(module_spec: ModuleSpec) -> list[TestSourceFile]:
    """Find Kotlin/Java unit test sources in src/test (and src/testDebug for Android)."""
    source_roots = [module_spec.module_dir / "src" / "test"]
    if module_spec.kind == "android":
        source_roots.append(module_spec.module_dir / "src" / "testDebug")

    found: list[TestSourceFile] = []
    for root in source_roots:
        if not root.is_dir():
            continue
        for file_path in sorted(root.rglob("*")):
            if file_path.is_file() and file_path.suffix in {".kt", ".java"}:
                found.append(inspect_test_source_file(file_path, module_spec.module_dir))
    return found


def _parse_non_negative_int(
    value: str | None,
    attr_name: str,
    required: bool,
) -> int:
    if value is None:
        if required:
            raise ValueError(f"missing required '{attr_name}' attribute")
        return 0
    try:
        parsed = int(value.strip())
    except ValueError as exc:
        raise ValueError(f"invalid integer for '{attr_name}': {value!r}") from exc
    if parsed < 0:
        raise ValueError(f"negative value for '{attr_name}': {parsed}")
    return parsed


def _parse_testsuite_element(elem: ET.Element, xml_display_path: str, fallback_name: str) -> ParsedSuite:
    name = (elem.attrib.get("name") or "").strip() or fallback_name
    tests = _parse_non_negative_int(elem.attrib.get("tests"), "tests", required=True)
    failures = _parse_non_negative_int(elem.attrib.get("failures"), "failures", required=False)
    errors = _parse_non_negative_int(elem.attrib.get("errors"), "errors", required=False)

    skipped_attr = elem.attrib.get("skipped")
    if skipped_attr is None:
        skipped_attr = elem.attrib.get("disabled")
    if skipped_attr is None:
        skipped_attr = elem.attrib.get("ignored")
    skipped = _parse_non_negative_int(skipped_attr, "skipped", required=False)

    # Guard against summary attributes masking child testcase failures/errors/skips.
    child_failures = 0
    child_errors = 0
    child_skipped = 0
    for testcase in elem.findall("testcase"):
        if testcase.find("failure") is not None:
            child_failures += 1
        if testcase.find("error") is not None:
            child_errors += 1
        if testcase.find("skipped") is not None:
            child_skipped += 1

    return ParsedSuite(
        name=name,
        xml_path=xml_display_path,
        tests=tests,
        failures=max(failures, child_failures),
        errors=max(errors, child_errors),
        skipped=max(skipped, child_skipped),
    )


def parse_junit_xml_file(xml_path: Path, display_root: Path) -> list[ParsedSuite]:
    """Parse a JUnit XML file (<testsuite> or <testsuites>)."""
    try:
        display_path = xml_path.relative_to(display_root).as_posix()
    except ValueError:
        display_path = xml_path.as_posix()

    try:
        tree = ET.parse(xml_path)
    except (ET.ParseError, OSError) as exc:
        raise ValueError(f"{display_path}: invalid XML ({exc})") from exc

    root = tree.getroot()
    tag = root.tag.split("}")[-1]
    fallback_name = xml_path.stem.removeprefix("TEST-")

    if tag == "testsuite":
        return [_parse_testsuite_element(root, display_path, fallback_name)]

    if tag == "testsuites":
        suite_elems = [child for child in root if child.tag.split("}")[-1] == "testsuite"]
        if suite_elems:
            return [
                _parse_testsuite_element(elem, display_path, f"{fallback_name}#{idx + 1}")
                for idx, elem in enumerate(suite_elems)
            ]
        if "tests" in root.attrib:
            return [_parse_testsuite_element(root, display_path, fallback_name)]
        raise ValueError(f"{display_path}: <testsuites> contains no <testsuite> elements")

    raise ValueError(f"{display_path}: unexpected XML root tag <{tag}>")


def _resolve_module_results_base(results_root: Path, rel_dir: str) -> Path:
    direct = results_root / rel_dir
    if direct.exists():
        return direct
    nested_android = results_root / "android" / rel_dir
    if nested_android.exists():
        return nested_android
    return direct


def _collect_xml_files(results_dir: Path) -> list[Path]:
    if not results_dir.is_dir():
        return []
    files: list[Path] = []
    for path in sorted(results_dir.rglob("*.xml")):
        if not path.is_file():
            continue
        rel_parts = path.relative_to(results_dir).parts
        if "binary" in rel_parts:
            continue
        files.append(path)
    return files


def _has_html_report(module_results_base: Path, expected_task: str) -> bool:
    html_dir = module_results_base / "build" / "reports" / "tests" / expected_task
    return (html_dir / "index.html").is_file() or (
        html_dir.is_dir() and any(html_dir.rglob("*.html"))
    )


def _suite_matches_fqn(suite_name: str, fqn: str) -> bool:
    return (
        suite_name == fqn
        or suite_name.startswith(f"{fqn}$")
        or suite_name.startswith(f"{fqn}.")
    )


def verify_module(
    spec: ModuleSpec,
    results_root: Path,
    fail_on_skip: bool = False,
) -> ModuleReport:
    """Verify unit test JUnit XML results for a single module."""
    report = ModuleReport(
        module=spec.gradle_path,
        kind=spec.kind,
        expected_task=spec.expected_task,
        status=STATUS_PASS,
        is_error=False,
    )

    if not spec.module_dir.is_dir():
        report.status = STATUS_FAILED
        report.is_error = True
        report.details.append(f"module directory not found: {spec.rel_dir}")
        return report

    if spec.expected_task is None:
        report.status = STATUS_FAILED
        report.is_error = True
        report.details.append("unable to classify module as Android or JVM from build.gradle.kts")
        return report

    test_sources = find_unit_test_sources(spec)
    report.source_file_count = len(test_sources)

    module_results_base = _resolve_module_results_base(results_root, spec.rel_dir)
    xml_dir = module_results_base / "build" / "test-results" / spec.expected_task
    xml_files = _collect_xml_files(xml_dir)
    report.xml_file_count = len(xml_files)
    report.html_report_present = _has_html_report(module_results_base, spec.expected_task)

    if report.source_file_count == 0 and report.xml_file_count == 0:
        report.status = STATUS_NO_SOURCE
        report.is_error = False
        report.details.append("no unit test source files in src/test")
        return report

    if report.source_file_count > 0 and report.xml_file_count == 0:
        report.status = STATUS_MISSING_REPORT
        report.is_error = True
        expected_rel = f"{spec.rel_dir}/build/test-results/{spec.expected_task}/TEST-*.xml"
        if report.html_report_present:
            report.details.append(
                f"HTML report exists without JUnit XML ({expected_rel}); "
                f"expected task {spec.gradle_path}:{spec.expected_task}"
            )
        else:
            report.details.append(
                f"missing JUnit XML reports ({expected_rel}); "
                f"expected task {spec.gradle_path}:{spec.expected_task}"
            )
        return report

    parse_errors: list[str] = []
    suite_occurrences: dict[str, list[str]] = {}
    filename_occurrences: dict[str, list[str]] = {}
    for xml_file in xml_files:
        try:
            rel_xml = xml_file.relative_to(results_root).as_posix()
        except ValueError:
            rel_xml = xml_file.as_posix()
        filename_occurrences.setdefault(xml_file.name, []).append(rel_xml)
        try:
            parsed_suites = parse_junit_xml_file(xml_file, results_root)
        except ValueError as exc:
            parse_errors.append(str(exc))
            continue

        for suite in parsed_suites:
            report.suites.append(suite)
            report.tests += suite.tests
            report.failures += suite.failures
            report.errors += suite.errors
            report.skipped += suite.skipped
            suite_occurrences.setdefault(suite.name, []).append(suite.xml_path)

    report.suite_count = len(report.suites)
    duplicate_names = sorted(name for name, paths in suite_occurrences.items() if len(paths) > 1)
    duplicate_files = sorted(name for name, paths in filename_occurrences.items() if len(paths) > 1)
    report.duplicate_suites = duplicate_names

    reported_suite_names = set(suite_occurrences.keys())
    missing_sources: list[str] = []
    for src in test_sources:
        if not src.has_test_annotation or not src.expected_fqns:
            continue
        matched = any(
            _suite_matches_fqn(suite_name, fqn)
            for fqn in src.expected_fqns
            for suite_name in reported_suite_names
        )
        if not matched:
            missing_sources.append(src.rel_path)
    report.missing_test_sources = missing_sources

    if parse_errors:
        report.status = STATUS_FAILED
        report.is_error = True
        report.details.extend(parse_errors)
        return report

    if report.failures > 0 or report.errors > 0:
        report.status = STATUS_FAILED
        report.is_error = True
        report.details.append(
            f"failures={report.failures}, errors={report.errors} (tests={report.tests})"
        )
        if duplicate_names:
            report.details.append(f"duplicate suites: {', '.join(duplicate_names)}")
        if duplicate_files:
            report.details.append(f"duplicate XML filenames: {', '.join(duplicate_files)}")
        if missing_sources:
            report.details.append(f"missing XML for test sources: {', '.join(missing_sources)}")
        return report

    if duplicate_names or duplicate_files:
        report.status = STATUS_DUPLICATE_SUITE
        report.is_error = True
        for name in duplicate_names:
            paths = ", ".join(suite_occurrences[name])
            report.details.append(f"duplicate suite '{name}' in: {paths}")
        for fname in duplicate_files:
            paths = ", ".join(filename_occurrences[fname])
            report.details.append(f"duplicate XML file '{fname}' in: {paths}")
        return report

    if report.tests == 0:
        report.status = STATUS_ZERO_TESTS
        report.is_error = True
        report.details.append(f"XML present ({report.xml_file_count} file(s)), but total tests == 0")
        return report

    if missing_sources:
        report.status = STATUS_MISSING_REPORT
        report.is_error = True
        report.details.append(
            f"partial XML report: missing suites for {', '.join(missing_sources)}"
        )
        return report

    if report.skipped > 0:
        report.status = STATUS_SKIPPED_TESTS
        all_skipped = report.skipped >= report.tests
        report.is_error = all_skipped or fail_on_skip
        if all_skipped:
            report.details.append(
                f"all tests skipped ({report.skipped}/{report.tests})"
            )
        else:
            mode = "error (--fail-on-skip)" if fail_on_skip else "warning"
            report.details.append(
                f"skipped={report.skipped}/{report.tests} ({mode})"
            )
        return report

    report.status = STATUS_PASS
    report.is_error = False
    if report.source_file_count == 0 and report.xml_file_count > 0:
        report.details.append("XML report found without unit test source files in src/test")
    return report


def check_artifact_directory(artifact_dir: Path, fail_on_skip: bool = False) -> ArtifactReport:
    """Scan a collected CI artifact directory for JUnit XML integrity and duplicate uploads."""
    report = ArtifactReport(
        artifact_dir=artifact_dir.as_posix(),
        status=STATUS_PASS,
        is_error=False,
    )
    if not artifact_dir.is_dir():
        report.status = STATUS_MISSING_REPORT
        report.is_error = True
        report.details.append(f"artifact directory not found: {artifact_dir}")
        return report

    xml_files = sorted(
        path
        for path in artifact_dir.rglob("*.xml")
        if path.is_file()
        and "binary" not in path.relative_to(artifact_dir).parts
        and (path.name.startswith("TEST-") or "test-results" in path.relative_to(artifact_dir).parts)
    )
    report.xml_file_count = len(xml_files)
    if not xml_files:
        report.status = STATUS_MISSING_REPORT
        report.is_error = True
        html_present = any(artifact_dir.rglob("index.html"))
        if html_present:
            report.details.append("artifact contains HTML report files only; no JUnit XML found")
        else:
            report.details.append("no JUnit XML files found in artifact directory")
        return report

    suite_occurrences: dict[str, list[str]] = {}
    filename_occurrences: dict[str, list[str]] = {}
    for xml_file in xml_files:
        rel = xml_file.relative_to(artifact_dir).as_posix()
        filename_occurrences.setdefault(xml_file.name, []).append(rel)
        try:
            parsed_suites = parse_junit_xml_file(xml_file, artifact_dir)
        except ValueError as exc:
            report.parse_errors.append(str(exc))
            continue

        for suite in parsed_suites:
            report.suite_count += 1
            report.tests += suite.tests
            report.failures += suite.failures
            report.errors += suite.errors
            report.skipped += suite.skipped
            suite_occurrences.setdefault(suite.name, []).append(suite.xml_path)

    report.duplicate_suites = {
        name: paths for name, paths in sorted(suite_occurrences.items()) if len(paths) > 1
    }
    report.duplicate_filenames = {
        name: paths for name, paths in sorted(filename_occurrences.items()) if len(paths) > 1
    }

    if report.parse_errors:
        report.status = STATUS_FAILED
        report.is_error = True
        report.details.extend(report.parse_errors)
        return report

    if report.failures > 0 or report.errors > 0:
        report.status = STATUS_FAILED
        report.is_error = True
        report.details.append(f"failures={report.failures}, errors={report.errors}")
        return report

    if report.duplicate_suites or report.duplicate_filenames:
        report.status = STATUS_DUPLICATE_SUITE
        report.is_error = True
        for name, paths in report.duplicate_suites.items():
            report.details.append(f"duplicate suite '{name}' in artifact: {', '.join(paths)}")
        for fname, paths in report.duplicate_filenames.items():
            report.details.append(f"duplicate XML file '{fname}' in artifact: {', '.join(paths)}")
        return report

    if report.tests == 0:
        report.status = STATUS_ZERO_TESTS
        report.is_error = True
        report.details.append("artifact XML files contain 0 tests")
        return report

    if report.skipped > 0:
        report.status = STATUS_SKIPPED_TESTS
        all_skipped = report.skipped >= report.tests
        report.is_error = all_skipped or fail_on_skip
        report.details.append(f"skipped={report.skipped}/{report.tests}")
        return report

    report.status = STATUS_PASS
    report.is_error = False
    return report


def verify_test_coverage(
    repo_root: Path,
    android_dir: Path | None = None,
    results_root: Path | None = None,
    artifact_dir: Path | None = None,
    fail_on_skip: bool = False,
) -> CoverageReport:
    """Verify unit test coverage across all Gradle modules in android/settings.gradle.kts."""
    resolved_android = android_dir or (repo_root / "android")
    resolved_results = results_root or resolved_android
    specs = discover_modules(resolved_android)

    coverage = CoverageReport(
        repo_root=repo_root.as_posix(),
        android_dir=resolved_android.as_posix(),
        results_root=resolved_results.as_posix(),
    )

    global_suite_locations: dict[str, list[tuple[str, str]]] = {}
    for spec in specs:
        mod_report = verify_module(spec, resolved_results, fail_on_skip=fail_on_skip)
        coverage.modules.append(mod_report)
        coverage.total_modules += 1
        if mod_report.status == STATUS_NO_SOURCE:
            coverage.no_source_modules += 1
        else:
            coverage.modules_with_tests += 1
        coverage.total_xml_files += mod_report.xml_file_count
        coverage.total_tests += mod_report.tests
        coverage.total_failures += mod_report.failures
        coverage.total_errors += mod_report.errors
        coverage.total_skipped += mod_report.skipped

        for suite in mod_report.suites:
            global_suite_locations.setdefault(suite.name, []).append(
                (mod_report.module, suite.xml_path)
            )

    # Detect duplicate suite names spanning multiple modules.
    cross_dups: dict[str, list[str]] = {}
    modules_in_cross_dup: set[str] = set()
    for suite_name, locations in sorted(global_suite_locations.items()):
        distinct_modules = {mod for mod, _ in locations}
        if len(distinct_modules) > 1:
            cross_dups[suite_name] = [f"{mod}:{path}" for mod, path in locations]
            modules_in_cross_dup.update(distinct_modules)

    coverage.cross_module_duplicates = cross_dups
    if cross_dups:
        for mod_report in coverage.modules:
            if mod_report.module in modules_in_cross_dup:
                if mod_report.status in {STATUS_PASS, STATUS_SKIPPED_TESTS}:
                    mod_report.status = STATUS_DUPLICATE_SUITE
                mod_report.is_error = True
                for suite_name, loc_list in cross_dups.items():
                    if any(item.startswith(f"{mod_report.module}:") for item in loc_list):
                        if suite_name not in mod_report.duplicate_suites:
                            mod_report.duplicate_suites.append(suite_name)
                        mod_report.details.append(
                            f"cross-module duplicate suite '{suite_name}': {', '.join(loc_list)}"
                        )

    if artifact_dir is not None:
        coverage.artifact_report = check_artifact_directory(
            artifact_dir,
            fail_on_skip=fail_on_skip,
        )

    coverage.has_errors = (
        any(m.is_error for m in coverage.modules)
        or bool(coverage.cross_module_duplicates)
        or (coverage.artifact_report is not None and coverage.artifact_report.is_error)
    )
    coverage.has_warnings = any(
        m.status == STATUS_SKIPPED_TESTS and not m.is_error for m in coverage.modules
    ) or (
        coverage.artifact_report is not None
        and coverage.artifact_report.status == STATUS_SKIPPED_TESTS
        and not coverage.artifact_report.is_error
    )
    return coverage


# ---------------------------------------------------------------------------
# Static CI workflow & Firebase-optional build contract verification
# ---------------------------------------------------------------------------


def _find_matching_delimiter(text: str, open_idx: int, open_ch: str, close_ch: str) -> int:
    """Find matching closing delimiter ignoring string literals."""
    depth = 0
    i = open_idx
    length = len(text)
    while i < length:
        if text.startswith('"""', i):
            end = text.find('"""', i + 3)
            i = (end + 3) if end != -1 else length
            continue
        ch = text[i]
        if ch in {'"', "'"}:
            quote = ch
            i += 1
            while i < length:
                if text[i] == "\\":
                    i += 2
                    continue
                if text[i] == quote:
                    i += 1
                    break
                i += 1
            continue
        if ch == open_ch:
            depth += 1
        elif ch == close_ch:
            depth -= 1
            if depth == 0:
                return i
        i += 1
    return -1


def _find_google_services_guard_spans(cleaned_kotlin: str) -> list[tuple[int, int]]:
    """Return character spans of `{ ... }` blocks guarded by google-services.json.exists()."""
    # Track local variables pointing to google-services.json (e.g. val gsFile = File(..., "google-services.json"))
    alias_vars: set[str] = set()
    for var_match in re.finditer(
        r"""\b(?:val|var)\s+([A-Za-z_][A-Za-z0-9_]*)\s*=[^\n]*google-services\.json""",
        cleaned_kotlin,
    ):
        alias_vars.add(var_match.group(1))

    spans: list[tuple[int, int]] = []
    for if_match in re.finditer(r"\bif\s*\(", cleaned_kotlin):
        open_paren = cleaned_kotlin.find("(", if_match.start())
        close_paren = _find_matching_delimiter(cleaned_kotlin, open_paren, "(", ")")
        if close_paren == -1:
            continue
        condition = cleaned_kotlin[open_paren + 1 : close_paren].strip()

        references_gs = "google-services.json" in condition or any(
            re.search(rf"\b{re.escape(var)}\b", condition) for var in alias_vars
        )
        checks_exists = ".exists()" in condition
        is_negated = bool(re.match(r"^!\s*", condition)) or bool(
            re.search(r"!\s*(?:File|file|[A-Za-z_][A-Za-z0-9_]*)\b[^&|]*\.exists\(\)", condition)
        )
        if not (references_gs and checks_exists) or is_negated:
            continue

        after = close_paren + 1
        while after < len(cleaned_kotlin) and cleaned_kotlin[after].isspace():
            after += 1
        if after < len(cleaned_kotlin) and cleaned_kotlin[after] == "{":
            close_brace = _find_matching_delimiter(cleaned_kotlin, after, "{", "}")
            if close_brace != -1:
                spans.append((after, close_brace + 1))

    return spans


def _check_guarded_firebase_file(
    file_path: Path,
    patterns: tuple[re.Pattern[str], ...],
    label: str,
) -> tuple[bool, list[str]]:
    if not file_path.is_file():
        return (False, [f"{label}: file not found ({file_path.name})"])

    cleaned = strip_kotlin_comments(file_path.read_text(encoding="utf-8"))
    guard_spans = _find_google_services_guard_spans(cleaned)

    unguarded_lines: list[int] = []
    guarded_hits = 0
    for pattern in patterns:
        for match in pattern.finditer(cleaned):
            pos = match.start()
            in_guard = any(start <= pos < end for start, end in guard_spans)
            if in_guard:
                guarded_hits += 1
            else:
                line_no = cleaned.count("\n", 0, pos) + 1
                if line_no not in unguarded_lines:
                    unguarded_lines.append(line_no)

    if unguarded_lines:
        lines_str = ", ".join(str(n) for n in sorted(unguarded_lines))
        return (
            False,
            [f"{label}: unconditional Firebase reference outside google-services.json guard (line(s) {lines_str})"],
        )

    if not guard_spans or guarded_hits == 0:
        return (
            False,
            [f"{label}: missing conditional File(..., \"google-services.json\").exists() Firebase guard"],
        )

    return (
        True,
        [f"{label}: Firebase is gated behind google-services.json existence ({guarded_hits} guarded ref(s))"],
    )


def check_firebase_optional_build(android_dir: Path) -> WorkflowCheckItem:
    """Verify app/build.gradle.kts and AndroidAppConventionPlugin.kt guard Firebase on google-services.json."""
    app_gradle = android_dir / "app" / "build.gradle.kts"
    convention_plugin = (
        android_dir
        / "convention-plugins"
        / "convention"
        / "src"
        / "main"
        / "kotlin"
        / "AndroidAppConventionPlugin.kt"
    )

    ok_app, details_app = _check_guarded_firebase_file(
        app_gradle,
        FIREBASE_APP_GRADLE_PATTERNS,
        "app/build.gradle.kts",
    )
    ok_plugin, details_plugin = _check_guarded_firebase_file(
        convention_plugin,
        FIREBASE_PLUGIN_KT_PATTERNS,
        "AndroidAppConventionPlugin.kt",
    )

    details = details_app + details_plugin
    return WorkflowCheckItem(
        name="firebase_optional_build",
        status=CHECK_PASS if (ok_app and ok_plugin) else CHECK_FAIL,
        details=details,
    )


# --- Lightweight GitHub Actions YAML subset parser (stdlib only) ---


def _strip_yaml_comment(line: str) -> str:
    in_single = False
    in_double = False
    for idx, ch in enumerate(line):
        if ch == "'" and not in_double:
            in_single = not in_single
        elif ch == '"' and not in_single:
            in_double = not in_double
        elif ch == "#" and not in_single and not in_double:
            if idx == 0 or line[idx - 1].isspace():
                return line[:idx].rstrip()
    return line.rstrip()


def _unquote_yaml_scalar(value: str) -> str:
    val = value.strip()
    if len(val) >= 2 and ((val[0] == '"' and val[-1] == '"') or (val[0] == "'" and val[-1] == "'")):
        return val[1:-1]
    return val


def _consume_block_scalar(lines: list[str], start_idx: int, parent_indent: int) -> tuple[str, int]:
    collected: list[str] = []
    block_indent: int | None = None
    idx = start_idx
    while idx < len(lines):
        raw = lines[idx]
        if raw.strip() == "":
            collected.append("")
            idx += 1
            continue
        indent = len(raw) - len(raw.lstrip(" "))
        if indent <= parent_indent:
            break
        if block_indent is None:
            block_indent = indent
        collected.append(raw[min(indent, block_indent) :])
        idx += 1
    return ("\n".join(collected).rstrip("\n"), idx)


def _parse_kv_mapping(lines: list[str], start_idx: int, min_indent: int) -> tuple[dict[str, str], int]:
    mapping: dict[str, str] = {}
    idx = start_idx
    while idx < len(lines):
        raw = lines[idx]
        stripped = _strip_yaml_comment(raw)
        if not stripped.strip():
            idx += 1
            continue
        indent = len(raw) - len(raw.lstrip(" "))
        if indent < min_indent:
            break
        content = stripped.strip()
        if ":" not in content or content.startswith("- "):
            break
        key, rest = content.split(":", 1)
        key = key.strip()
        val = rest.strip()
        if val in {"|", "|-", "|+", ">", ">-", ">+"}:
            block_text, idx = _consume_block_scalar(lines, idx + 1, indent)
            mapping[key] = block_text
        else:
            mapping[key] = _unquote_yaml_scalar(val)
            idx += 1
    return (mapping, idx)


@dataclass
class WorkflowStep:
    name: str = ""
    step_id: str = ""
    if_expr: str | None = None
    uses: str = ""
    run: str = ""
    env: dict[str, str] = field(default_factory=dict)
    with_args: dict[str, str] = field(default_factory=dict)


@dataclass
class WorkflowJob:
    job_id: str
    name: str = ""
    if_expr: str | None = None
    env: dict[str, str] = field(default_factory=dict)
    steps: list[WorkflowStep] = field(default_factory=list)


@dataclass
class ParsedWorkflow:
    triggers: list[str] = field(default_factory=list)
    top_env: dict[str, str] = field(default_factory=dict)
    jobs: list[WorkflowJob] = field(default_factory=list)


def parse_workflow_yaml(text: str) -> ParsedWorkflow:
    """Parse triggers, env, jobs, and steps from a GitHub Actions workflow YAML file."""
    lines = text.splitlines()
    workflow = ParsedWorkflow()
    idx = 0

    while idx < len(lines):
        raw = lines[idx]
        stripped = _strip_yaml_comment(raw)
        if not stripped.strip():
            idx += 1
            continue
        indent = len(raw) - len(raw.lstrip(" "))
        content = stripped.strip()

        if indent == 0 and (content.startswith("on:") or content.startswith("'on':") or content.startswith('"on":')):
            _, rest = content.split(":", 1)
            val = rest.strip()
            if val:
                if val.startswith("[") and val.endswith("]"):
                    for item in val[1:-1].split(","):
                        trig = _unquote_yaml_scalar(item.strip())
                        if trig:
                            workflow.triggers.append(trig)
                else:
                    workflow.triggers.append(_unquote_yaml_scalar(val))
                idx += 1
            else:
                idx += 1
                trigger_indent: int | None = None
                while idx < len(lines):
                    t_raw = lines[idx]
                    t_stripped = _strip_yaml_comment(t_raw)
                    if not t_stripped.strip():
                        idx += 1
                        continue
                    t_indent = len(t_raw) - len(t_raw.lstrip(" "))
                    if t_indent == 0:
                        break
                    if trigger_indent is None:
                        trigger_indent = t_indent
                    if t_indent == trigger_indent:
                        t_content = t_stripped.strip()
                        if t_content.startswith("- "):
                            workflow.triggers.append(_unquote_yaml_scalar(t_content[2:]))
                        elif ":" in t_content:
                            workflow.triggers.append(_unquote_yaml_scalar(t_content.split(":", 1)[0]))
                    idx += 1
            continue

        if indent == 0 and content == "env:":
            workflow.top_env, idx = _parse_kv_mapping(lines, idx + 1, min_indent=1)
            continue

        if indent == 0 and content == "jobs:":
            idx += 1
            job_indent: int | None = None
            while idx < len(lines):
                j_raw = lines[idx]
                j_stripped = _strip_yaml_comment(j_raw)
                if not j_stripped.strip():
                    idx += 1
                    continue
                j_indent = len(j_raw) - len(j_raw.lstrip(" "))
                if j_indent == 0:
                    break
                if job_indent is None:
                    job_indent = j_indent
                if j_indent == job_indent and j_stripped.strip().endswith(":"):
                    job_id = j_stripped.strip()[:-1].strip()
                    job = WorkflowJob(job_id=job_id)
                    idx += 1
                    while idx < len(lines):
                        jf_raw = lines[idx]
                        jf_stripped = _strip_yaml_comment(jf_raw)
                        if not jf_stripped.strip():
                            idx += 1
                            continue
                        jf_indent = len(jf_raw) - len(jf_raw.lstrip(" "))
                        if jf_indent <= job_indent:
                            break
                        jf_content = jf_stripped.strip()
                        if ":" not in jf_content:
                            idx += 1
                            continue
                        jf_key, jf_rest = jf_content.split(":", 1)
                        jf_key = jf_key.strip()
                        jf_val = jf_rest.strip()
                        if jf_key == "name":
                            job.name = _unquote_yaml_scalar(jf_val)
                            idx += 1
                        elif jf_key == "if":
                            if jf_val in {"|", "|-", "|+", ">", ">-", ">+"}:
                                block_if, idx = _consume_block_scalar(lines, idx + 1, jf_indent)
                                job.if_expr = " ".join(block_if.splitlines()).strip()
                            else:
                                job.if_expr = _unquote_yaml_scalar(jf_val)
                                idx += 1
                        elif jf_key == "env":
                            job.env, idx = _parse_kv_mapping(lines, idx + 1, jf_indent + 1)
                        elif jf_key == "steps":
                            idx += 1
                            step_dash_indent: int | None = None
                            while idx < len(lines):
                                s_raw = lines[idx]
                                s_stripped = _strip_yaml_comment(s_raw)
                                if not s_stripped.strip():
                                    idx += 1
                                    continue
                                s_indent = len(s_raw) - len(s_raw.lstrip(" "))
                                if s_indent <= jf_indent:
                                    break
                                s_content = s_stripped.strip()
                                if s_content.startswith("- "):
                                    if step_dash_indent is None:
                                        step_dash_indent = s_indent
                                    if s_indent == step_dash_indent:
                                        step = WorkflowStep()
                                        first_part = s_content[2:].strip()
                                        step_field_indent = s_indent + 2
                                        idx += 1
                                        if ":" in first_part:
                                            k0, r0 = first_part.split(":", 1)
                                            k0 = k0.strip()
                                            v0 = r0.strip()
                                            if k0 == "env":
                                                step.env, idx = _parse_kv_mapping(
                                                    lines, idx, step_field_indent
                                                )
                                            elif k0 == "with":
                                                step.with_args, idx = _parse_kv_mapping(
                                                    lines, idx, step_field_indent
                                                )
                                            elif v0 in {"|", "|-", "|+", ">", ">-", ">+"}:
                                                v0, idx = _consume_block_scalar(lines, idx, s_indent)
                                                _assign_step_field(step, k0, v0)
                                            else:
                                                _assign_step_field(step, k0, _unquote_yaml_scalar(v0))
                                        while idx < len(lines):
                                            sf_raw = lines[idx]
                                            sf_stripped = _strip_yaml_comment(sf_raw)
                                            if not sf_stripped.strip():
                                                idx += 1
                                                continue
                                            sf_indent = len(sf_raw) - len(sf_raw.lstrip(" "))
                                            if sf_indent <= step_dash_indent:
                                                break
                                            sf_content = sf_stripped.strip()
                                            if ":" not in sf_content:
                                                idx += 1
                                                continue
                                            sk, sr = sf_content.split(":", 1)
                                            sk = sk.strip()
                                            sv = sr.strip()
                                            if sk == "env":
                                                step.env, idx = _parse_kv_mapping(
                                                    lines, idx + 1, sf_indent + 1
                                                )
                                            elif sk == "with":
                                                step.with_args, idx = _parse_kv_mapping(
                                                    lines, idx + 1, sf_indent + 1
                                                )
                                            elif sv in {"|", "|-", "|+", ">", ">-", ">+"}:
                                                block_val, idx = _consume_block_scalar(
                                                    lines, idx + 1, sf_indent
                                                )
                                                _assign_step_field(step, sk, block_val)
                                            else:
                                                _assign_step_field(step, sk, _unquote_yaml_scalar(sv))
                                                idx += 1
                                        job.steps.append(step)
                                        continue
                                idx += 1
                        else:
                            if jf_val in {"|", "|-", "|+", ">", ">-", ">+"}:
                                _, idx = _consume_block_scalar(lines, idx + 1, jf_indent)
                            else:
                                idx += 1
                    workflow.jobs.append(job)
                    continue
                idx += 1
            continue

        idx += 1

    return workflow


def _assign_step_field(step: WorkflowStep, key: str, value: str) -> None:
    if key == "name":
        step.name = value
    elif key == "id":
        step.step_id = value
    elif key == "if":
        step.if_expr = " ".join(value.splitlines()).strip()
    elif key == "uses":
        step.uses = value
    elif key == "run":
        step.run = value


# --- 3-valued GitHub Actions `if:` expression evaluator ---


_EXPR_TOKEN_RE = re.compile(
    r"""\s*(?:(\|\||&&|==|!=|\(|\)|!|,)|'([^']*)'|"([^"]*)"|([A-Za-z_][A-Za-z0-9_.\-]*))"""
)


def _three_valued_and(a: bool | None, b: bool | None) -> bool | None:
    if a is False or b is False:
        return False
    if a is True and b is True:
        return True
    return None


def _three_valued_or(a: bool | None, b: bool | None) -> bool | None:
    if a is True or b is True:
        return True
    if a is False and b is False:
        return False
    return None


def _three_valued_not(a: bool | None) -> bool | None:
    if a is None:
        return None
    return not a


class _GhaExprParser:
    def __init__(self, tokens: list[tuple[str, str]], context: dict[str, object]) -> None:
        self.tokens = tokens
        self.pos = 0
        self.context = context

    def _peek(self) -> tuple[str, str] | None:
        if self.pos < len(self.tokens):
            return self.tokens[self.pos]
        return None

    def _consume(self) -> tuple[str, str]:
        tok = self.tokens[self.pos]
        self.pos += 1
        return tok

    def parse(self) -> bool | None:
        val = self._parse_or()
        if isinstance(val, bool) or val is None:
            return val
        return bool(val)

    def _parse_or(self) -> object:
        left = self._parse_and()
        while (tok := self._peek()) is not None and tok == ("OP", "||"):
            self._consume()
            right = self._parse_and()
            left = _three_valued_or(self._to_bool(left), self._to_bool(right))
        return left

    def _parse_and(self) -> object:
        left = self._parse_equality()
        while (tok := self._peek()) is not None and tok == ("OP", "&&"):
            self._consume()
            right = self._parse_equality()
            left = _three_valued_and(self._to_bool(left), self._to_bool(right))
        return left

    def _parse_equality(self) -> object:
        left = self._parse_unary()
        while (tok := self._peek()) is not None and tok[0] == "OP" and tok[1] in {"==", "!="}:
            op = self._consume()[1]
            right = self._parse_unary()
            if left is None or right is None:
                left = None
            elif op == "==":
                left = left == right
            else:
                left = left != right
        return left

    def _parse_unary(self) -> object:
        tok = self._peek()
        if tok == ("OP", "!"):
            self._consume()
            return _three_valued_not(self._to_bool(self._parse_unary()))
        return self._parse_primary()

    def _parse_primary(self) -> object:
        tok = self._peek()
        if tok is None:
            return None
        if tok == ("OP", "("):
            self._consume()
            val = self._parse_or()
            if self._peek() == ("OP", ")"):
                self._consume()
            return val
        kind, text = self._consume()
        if kind == "STR":
            return text
        if kind == "IDENT":
            # Function call like always(), success(), contains(a, b)
            if self._peek() == ("OP", "("):
                self._consume()
                args: list[object] = []
                while self._peek() is not None and self._peek() != ("OP", ")"):
                    args.append(self._parse_or())
                    if self._peek() == ("OP", ","):
                        self._consume()
                if self._peek() == ("OP", ")"):
                    self._consume()
                fn = text.lower()
                if fn in {"always", "success"}:
                    return True
                if fn in {"failure", "cancelled"}:
                    return None
                if fn == "startswith" and len(args) == 2 and all(isinstance(a, str) for a in args):
                    return str(args[0]).startswith(str(args[1]))
                if fn == "contains" and len(args) == 2 and all(isinstance(a, str) for a in args):
                    return str(args[1]) in str(args[0])
                return None

            low = text.lower()
            if low == "true":
                return True
            if low == "false":
                return False
            if text in self.context:
                return self.context[text]
            return None
        return None

    @staticmethod
    def _to_bool(val: object) -> bool | None:
        if val is None:
            return None
        if isinstance(val, bool):
            return val
        return bool(val)


def evaluate_gha_condition(expr: str | None, context: dict[str, object]) -> bool | None:
    """Evaluate a GitHub Actions `if:` expression with 3-valued logic (True/False/None)."""
    if expr is None or not expr.strip():
        return True
    cleaned = expr.strip()
    if cleaned.startswith("${{") and cleaned.endswith("}}"):
        cleaned = cleaned[3:-2].strip()

    tokens: list[tuple[str, str]] = []
    pos = 0
    while pos < len(cleaned):
        match = _EXPR_TOKEN_RE.match(cleaned, pos)
        if not match:
            return None
        pos = match.end()
        if match.group(1) is not None:
            tokens.append(("OP", match.group(1)))
        elif match.group(2) is not None:
            tokens.append(("STR", match.group(2)))
        elif match.group(3) is not None:
            tokens.append(("STR", match.group(3)))
        elif match.group(4) is not None:
            tokens.append(("IDENT", match.group(4)))

    if not tokens:
        return True
    return _GhaExprParser(tokens, context).parse()


def _extract_non_token_secrets(texts: list[str]) -> list[str]:
    found: list[str] = []
    for text in texts:
        for match in SECRET_REF_RE.finditer(text):
            secret_name = match.group(1) or match.group(2)
            if secret_name and secret_name != "GITHUB_TOKEN" and secret_name not in found:
                found.append(secret_name)
    return found


def _is_distribution_step(step: WorkflowStep) -> bool:
    uses_low = step.uses.lower()
    run_low = step.run.lower()
    return (
        "firebase-distribution" in uses_low
        or "appdistribution" in uses_low
        or "appdistributionupload" in run_low
        or "appdistribution:distribute" in run_low
    )


def check_fork_pr_isolation(workflow: ParsedWorkflow) -> WorkflowCheckItem:
    """Verify secrets and Firebase App Distribution are isolated from fork PRs."""
    errors: list[str] = []
    notes: list[str] = []

    if "pull_request_target" in workflow.triggers:
        errors.append("workflow uses unsafe 'pull_request_target' trigger")

    top_secrets = _extract_non_token_secrets(list(workflow.top_env.values()))
    if top_secrets and "pull_request" in workflow.triggers:
        errors.append(
            f"workflow-level env exposes secret(s) ({', '.join(top_secrets)}) to pull_request jobs"
        )

    guarded_targets = 0
    for job in workflow.jobs:
        job_fork = evaluate_gha_condition(job.if_expr, FORK_PR_CONTEXT)
        job_internal = evaluate_gha_condition(job.if_expr, INTERNAL_PR_CONTEXT)
        job_has_repo_guard = bool(job.if_expr and REPO_EQUALITY_RE.search(job.if_expr))

        job_env_secrets = _extract_non_token_secrets(list(job.env.values()))
        if job_env_secrets:
            guarded_targets += 1
            if job_fork is not False:
                errors.append(
                    f"job '{job.job_id}' exposes secret(s) ({', '.join(job_env_secrets)}) to fork PRs"
                )
            elif job_internal is not False and not job_has_repo_guard:
                errors.append(
                    f"job '{job.job_id}' uses secrets on PR without explicit "
                    "github.event.pull_request.head.repo.full_name == github.repository guard"
                )

        for step_idx, step in enumerate(job.steps, start=1):
            step_label = step.name or step.step_id or f"step #{step_idx}"
            step_texts = (
                list(step.env.values())
                + list(step.with_args.values())
                + [step.run, step.uses]
            )
            step_secrets = _extract_non_token_secrets(step_texts)
            is_dist = _is_distribution_step(step)
            if not step_secrets and not is_dist:
                continue

            guarded_targets += 1
            step_fork = evaluate_gha_condition(step.if_expr, FORK_PR_CONTEXT)
            step_internal = evaluate_gha_condition(step.if_expr, INTERNAL_PR_CONTEXT)
            effective_fork = _three_valued_and(job_fork, step_fork)
            effective_internal = _three_valued_and(job_internal, step_internal)
            has_repo_guard = job_has_repo_guard or bool(
                step.if_expr and REPO_EQUALITY_RE.search(step.if_expr)
            )

            kind_desc = []
            if step_secrets:
                kind_desc.append(f"secret(s): {', '.join(step_secrets)}")
            if is_dist:
                kind_desc.append("Firebase App Distribution publish")
            desc = "; ".join(kind_desc)

            if effective_fork is not False:
                errors.append(
                    f"job '{job.job_id}' / '{step_label}' ({desc}) is NOT blocked for fork PRs"
                )
            elif effective_internal is not False and not has_repo_guard:
                errors.append(
                    f"job '{job.job_id}' / '{step_label}' ({desc}) lacks explicit "
                    "github.event.pull_request.head.repo.full_name == github.repository guard"
                )
            elif effective_internal is False:
                notes.append(
                    f"job '{job.job_id}' / '{step_label}' ({desc}): fork PR blocked (not triggered on pull_request)"
                )
            else:
                notes.append(
                    f"job '{job.job_id}' / '{step_label}' ({desc}): fork PR blocked, internal PR allowed"
                )

    if errors:
        return WorkflowCheckItem(name="fork_pr_isolation", status=CHECK_FAIL, details=errors + notes)

    if guarded_targets == 0:
        notes.append("no custom secrets or distribution steps found in workflow")

    return WorkflowCheckItem(name="fork_pr_isolation", status=CHECK_PASS, details=notes)


def _extract_gradlew_tasks(run_script: str) -> tuple[set[str], set[str]]:
    """Extract Gradle tasks and excluded tasks from a shell run script (ignoring subbuilds via -p)."""
    # Join backslash-escaped line continuations.
    joined = re.sub(r"\\\n", " ", run_script)
    tasks: set[str] = set()
    excluded: set[str] = set()

    for raw_line in joined.splitlines():
        line = raw_line.split("#", 1)[0].strip()
        if not line:
            continue
        for segment in re.split(r"\s*(?:&&|\|\||;)\s*", line):
            segment = segment.strip()
            if not segment:
                continue
            try:
                tokens = shlex.split(segment)
            except ValueError:
                tokens = segment.split()
            if not tokens:
                continue
            gradlew_idx = next(
                (i for i, t in enumerate(tokens) if t.endswith("gradlew") or t == "gradle"),
                None,
            )
            if gradlew_idx is None:
                continue

            subbuild = False
            cmd_tasks: list[str] = []
            cmd_excluded: list[str] = []
            i = gradlew_idx + 1
            while i < len(tokens):
                tok = tokens[i]
                if tok in {"-p", "--project-dir"}:
                    target_dir = tokens[i + 1] if i + 1 < len(tokens) else ""
                    if target_dir not in {".", "android"}:
                        subbuild = True
                    i += 2
                    continue
                if tok.startswith("--project-dir="):
                    target_dir = tok.split("=", 1)[1]
                    if target_dir not in {".", "android"}:
                        subbuild = True
                    i += 1
                    continue
                if tok in {"-x", "--exclude-task"}:
                    if i + 1 < len(tokens):
                        cmd_excluded.append(tokens[i + 1])
                    i += 2
                    continue
                if tok.startswith("--exclude-task="):
                    cmd_excluded.append(tok.split("=", 1)[1])
                    i += 1
                    continue
                if tok in {"-b", "--build-file", "-c", "--settings-file", "-I", "--init-script", "--tests"}:
                    i += 2
                    continue
                if tok.startswith("-"):
                    i += 1
                    continue
                cmd_tasks.append(tok)
                i += 1

            if not subbuild:
                tasks.update(cmd_tasks)
                excluded.update(cmd_excluded)

    return (tasks, excluded)


def check_workflow_unit_test_coverage(
    workflow: ParsedWorkflow,
    modules: list[ModuleSpec],
) -> tuple[WorkflowCheckItem, WorkflowCheckItem]:
    """Check whether workflow runs unit tests for all Android & JVM modules and uploads XML."""
    all_tasks: set[str] = set()
    all_excluded: set[str] = set()
    upload_paths: list[str] = []

    for job in workflow.jobs:
        job_fork = evaluate_gha_condition(job.if_expr, FORK_PR_CONTEXT)
        job_internal = evaluate_gha_condition(job.if_expr, INTERNAL_PR_CONTEXT)
        for step in job.steps:
            step_fork = evaluate_gha_condition(step.if_expr, FORK_PR_CONTEXT)
            step_internal = evaluate_gha_condition(step.if_expr, INTERNAL_PR_CONTEXT)
            runs_on_pr = (
                _three_valued_and(job_fork, step_fork) is not False
                and _three_valued_and(job_internal, step_internal) is not False
            )
            if step.run and runs_on_pr:
                t, ex = _extract_gradlew_tasks(step.run)
                all_tasks.update(t)
                all_excluded.update(ex)
            if "upload-artifact" in step.uses.lower():
                artifact_name = step.with_args.get("name", "")
                path_val = step.with_args.get("path", "")
                if "test" in artifact_name.lower() or "test" in path_val.lower():
                    for line in path_val.splitlines():
                        cleaned = line.strip()
                        if cleaned:
                            upload_paths.append(cleaned)

    effective_tasks = all_tasks - all_excluded
    android_modules = [m for m in modules if m.kind == "android"]
    jvm_modules = [m for m in modules if m.kind == "jvm"]

    task_errors: list[str] = []
    task_notes: list[str] = []

    if android_modules:
        android_covered = (
            "testDebugUnitTest" in effective_tasks
            or "check" in effective_tasks
            or all(f"{m.gradle_path}:testDebugUnitTest" in effective_tasks for m in android_modules)
        )
        if android_covered:
            task_notes.append(f"Android unit tests covered (testDebugUnitTest; {len(android_modules)} module(s))")
        else:
            task_errors.append("workflow does not invoke 'testDebugUnitTest' for Android modules")

    missing_jvm_tasks: list[str] = []
    for mod in jvm_modules:
        mod_task = f"{mod.gradle_path}:test"
        covered = (
            mod_task in effective_tasks
            or "test" in effective_tasks
            or "check" in effective_tasks
            or f"{mod.gradle_path}:check" in effective_tasks
        )
        if not covered:
            missing_jvm_tasks.append(mod_task)

    if missing_jvm_tasks:
        task_errors.append(
            f"workflow omits pure JVM unit test task(s): {', '.join(missing_jvm_tasks)}"
        )
    elif jvm_modules:
        jvm_list = ", ".join(f"{m.gradle_path}:test" for m in jvm_modules)
        task_notes.append(f"pure JVM unit tests covered ({jvm_list})")

    tasks_check = WorkflowCheckItem(
        name="workflow_unit_test_tasks",
        status=CHECK_FAIL if task_errors else CHECK_PASS,
        details=task_errors + task_notes,
    )

    # Check whether unit test artifact upload includes JUnit XML (test-results) and JVM reports.
    artifact_warnings: list[str] = []
    artifact_notes: list[str] = []
    if not upload_paths:
        artifact_warnings.append("no unit test report artifact upload step found")
    else:
        has_xml_upload = any("test-results" in p for p in upload_paths)
        has_jvm_upload = any(
            bool(re.search(r"(?:test-results|reports/tests)/test(?:/|\*|$)", p))
            or bool(re.search(r"(?:test-results|reports/tests)(?:/?\*+|/?)$", p))
            for p in upload_paths
        )
        if not has_xml_upload:
            artifact_warnings.append(
                f"unit test artifact uploads only HTML reports ({', '.join(upload_paths)}); "
                "JUnit XML (build/test-results/) is not uploaded"
            )
        if jvm_modules and not has_jvm_upload:
            artifact_warnings.append(
                "unit test artifact paths cover only testDebugUnitTest, omitting pure JVM 'test' reports"
            )
        if not artifact_warnings:
            artifact_notes.append(f"unit test artifact includes JUnit XML paths: {', '.join(upload_paths)}")

    artifact_check = WorkflowCheckItem(
        name="workflow_artifact_reports",
        status=CHECK_WARN if artifact_warnings else CHECK_PASS,
        details=artifact_warnings + artifact_notes,
    )
    return (tasks_check, artifact_check)


def verify_workflow_contract(
    repo_root: Path,
    android_dir: Path | None = None,
    workflow_path: Path | None = None,
) -> WorkflowReport:
    """Run static CI workflow isolation, Firebase-optional build, and test task coverage checks."""
    resolved_android = android_dir or (repo_root / "android")
    resolved_workflow = workflow_path or (repo_root / ".github" / "workflows" / "android-pr.yml")

    report = WorkflowReport(workflow_path=resolved_workflow.as_posix())

    if not resolved_workflow.is_file():
        report.checks.append(
            WorkflowCheckItem(
                name="workflow_file",
                status=CHECK_FAIL,
                details=[f"workflow file not found: {resolved_workflow}"],
            )
        )
        report.has_errors = True
        return report

    parsed = parse_workflow_yaml(resolved_workflow.read_text(encoding="utf-8"))
    modules = discover_modules(resolved_android)

    report.checks.append(check_fork_pr_isolation(parsed))
    report.checks.append(check_firebase_optional_build(resolved_android))
    tasks_check, artifact_check = check_workflow_unit_test_coverage(parsed, modules)
    report.checks.append(tasks_check)
    report.checks.append(artifact_check)

    report.has_errors = any(c.status == CHECK_FAIL for c in report.checks)
    report.has_warnings = any(c.status == CHECK_WARN for c in report.checks)
    return report


# ---------------------------------------------------------------------------
# Human-readable & JSON reporting + CLI entrypoint
# ---------------------------------------------------------------------------


def format_coverage_report(report: CoverageReport) -> str:
    lines: list[str] = []
    lines.append(f"Unit Test XML Coverage Report (results: {report.results_root})")
    lines.append("-" * 92)
    lines.append(
        f"{'MODULE':<24} {'KIND':<7} {'TASK':<18} {'SRC':>3} {'XML':>3} "
        f"{'TESTS':>5} {'FAIL':>4} {'ERR':>3} {'SKIP':>4}  STATUS"
    )
    lines.append("-" * 92)
    for mod in report.modules:
        task_display = mod.expected_task or "-"
        lines.append(
            f"{mod.module:<24} {mod.kind:<7} {task_display:<18} {mod.source_file_count:>3} "
            f"{mod.xml_file_count:>3} {mod.tests:>5} {mod.failures:>4} {mod.errors:>3} "
            f"{mod.skipped:>4}  {mod.status}"
        )
        for detail in mod.details:
            lines.append(f"    -> {detail}")

    lines.append("-" * 92)
    lines.append(
        f"Summary: modules={report.total_modules} (with_tests={report.modules_with_tests}, "
        f"no_source={report.no_source_modules}), xml={report.total_xml_files}, "
        f"tests={report.total_tests}, failures={report.total_failures}, "
        f"errors={report.total_errors}, skipped={report.total_skipped}"
    )

    if report.cross_module_duplicates:
        lines.append("Cross-module duplicate suites:")
        for suite_name, locs in report.cross_module_duplicates.items():
            lines.append(f"  - {suite_name}: {', '.join(locs)}")

    if report.artifact_report is not None:
        art = report.artifact_report
        lines.append(
            f"Artifact check ({art.artifact_dir}): status={art.status}, "
            f"xml={art.xml_file_count}, tests={art.tests}, "
            f"failures={art.failures}, errors={art.errors}, skipped={art.skipped}"
        )
        for detail in art.details:
            lines.append(f"    -> {detail}")

    overall = "FAIL" if report.has_errors else ("WARN" if report.has_warnings else "PASS")
    lines.append(f"Coverage Verdict: {overall}")
    return "\n".join(lines)


def format_workflow_report(report: WorkflowReport) -> str:
    lines: list[str] = []
    lines.append(f"CI Workflow & Build Contract Report ({report.workflow_path})")
    lines.append("-" * 92)
    for item in report.checks:
        lines.append(f"[{item.status:<4}] {item.name}")
        for detail in item.details:
            lines.append(f"    -> {detail}")
    lines.append("-" * 92)
    overall = "FAIL" if report.has_errors else ("WARN" if report.has_warnings else "PASS")
    lines.append(f"Workflow Verdict: {overall}")
    return "\n".join(lines)


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=(
            "Verify per-module JUnit XML test coverage for Android and pure JVM Gradle modules, "
            "and optionally audit static CI workflow & Firebase-optional build contracts."
        )
    )
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=Path("."),
        help="Repository root containing android/ and .github/workflows/ (default: current directory).",
    )
    parser.add_argument(
        "--android-dir",
        type=Path,
        default=None,
        help="Override path to the android/ Gradle root directory.",
    )
    parser.add_argument(
        "--results-root",
        type=Path,
        default=None,
        help="Override directory containing module build/test-results/ outputs.",
    )
    parser.add_argument(
        "--artifact-dir",
        type=Path,
        default=None,
        help="Optional extracted CI artifact directory to verify for JUnit XML integrity & duplicates.",
    )
    parser.add_argument(
        "--workflow",
        type=Path,
        default=None,
        help="Override path to .github/workflows/android-pr.yml.",
    )
    parser.add_argument(
        "--check-workflow",
        action="store_true",
        help="Also run static CI workflow isolation, JVM test task coverage, and Firebase-optional checks.",
    )
    parser.add_argument(
        "--workflow-only",
        action="store_true",
        help="Run only the static CI workflow and Firebase-optional build checks (skip XML coverage).",
    )
    parser.add_argument(
        "--fail-on-skip",
        action="store_true",
        help="Fail when any test is skipped (note: 100%% skipped modules always fail).",
    )
    parser.add_argument(
        "--json",
        dest="json_output",
        action="store_true",
        help="Emit machine-readable JSON output.",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_arg_parser()
    args = parser.parse_args(argv)

    repo_root = args.repo_root.resolve()
    android_dir = args.android_dir.resolve() if args.android_dir else None
    results_root = args.results_root.resolve() if args.results_root else None
    artifact_dir = args.artifact_dir.resolve() if args.artifact_dir else None
    workflow_path = args.workflow.resolve() if args.workflow else None

    coverage_report: CoverageReport | None = None
    workflow_report: WorkflowReport | None = None

    try:
        if not args.workflow_only:
            coverage_report = verify_test_coverage(
                repo_root=repo_root,
                android_dir=android_dir,
                results_root=results_root,
                artifact_dir=artifact_dir,
                fail_on_skip=args.fail_on_skip,
            )
        if args.check_workflow or args.workflow_only:
            workflow_report = verify_workflow_contract(
                repo_root=repo_root,
                android_dir=android_dir,
                workflow_path=workflow_path,
            )
    except FileNotFoundError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2

    if args.json_output:
        payload: dict[str, object] = {}
        if coverage_report is not None:
            payload["coverage"] = asdict(coverage_report)
        if workflow_report is not None:
            payload["workflow"] = asdict(workflow_report)
        print(json.dumps(payload, indent=2, ensure_ascii=False))
    else:
        sections: list[str] = []
        if coverage_report is not None:
            sections.append(format_coverage_report(coverage_report))
        if workflow_report is not None:
            sections.append(format_workflow_report(workflow_report))
        print("\n\n".join(sections))

    has_errors = (coverage_report is not None and coverage_report.has_errors) or (
        workflow_report is not None and workflow_report.has_errors
    )
    return 1 if has_errors else 0


if __name__ == "__main__":
    raise SystemExit(main())

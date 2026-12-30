#!/usr/bin/env python3
"""Unit tests verifying release tag pinning and aapt2 APK version checks in release.yml."""

from __future__ import annotations

import os
import re
import stat
import subprocess
import tempfile
import textwrap
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RELEASE_WORKFLOW_PATH = ROOT / ".github" / "workflows" / "release.yml"


def _extract_build_job_steps(workflow_text: str) -> list[dict[str, str]]:
    """Extract ordered steps from the `build:` job of release.yml."""
    lines = workflow_text.splitlines()
    in_build = False
    in_steps = False
    steps: list[dict[str, str]] = []
    current_step_lines: list[str] | None = None

    for line in lines:
        if not in_build:
            if line == "  build:":
                in_build = True
            continue
        if re.match(r"^  [A-Za-z0-9_-]+:\s*$", line):
            break
        if not in_steps:
            if line == "    steps:":
                in_steps = True
            continue
        if line.startswith("      - "):
            if current_step_lines is not None:
                steps.append(_parse_step(current_step_lines))
            current_step_lines = [line]
        elif current_step_lines is not None:
            current_step_lines.append(line)

    if current_step_lines is not None:
        steps.append(_parse_step(current_step_lines))

    return steps


def _parse_step(step_lines: list[str]) -> dict[str, str]:
    name = ""
    run_lines: list[str] = []
    in_run_block = False
    run_indent: int | None = None

    for line in step_lines:
        name_match = re.match(r"^\s*(?:-\s*)?name:\s*(.+?)\s*$", line)
        if name_match and not name:
            name = name_match.group(1).strip().strip("\"'")

        if in_run_block:
            if not line.strip():
                run_lines.append("")
                continue
            indent = len(line) - len(line.lstrip(" "))
            if run_indent is None:
                run_indent = indent
            if indent < run_indent:
                in_run_block = False
            else:
                run_lines.append(line[run_indent:])
                continue

        run_inline = re.match(r"^\s*run:\s*(.+?)\s*$", line)
        if run_inline:
            value = run_inline.group(1)
            if value in {"|", "|-", "|+"}:
                in_run_block = True
                run_indent = None
            else:
                run_lines.append(value)

    return {
        "name": name,
        "raw": "\n".join(step_lines),
        "run": "\n".join(run_lines).strip(),
    }


class ReleaseApkVersionVerificationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.workflow_text = RELEASE_WORKFLOW_PATH.read_text(encoding="utf-8")
        cls.build_steps = _extract_build_job_steps(cls.workflow_text)
        cls.steps_by_name = {step["name"]: step for step in cls.build_steps}

    def _run_verify_step(
        self,
        *,
        tag_name: str,
        badging_output: str | None = None,
        create_aapt2: bool = True,
        create_apk: bool = True,
    ) -> subprocess.CompletedProcess[str]:
        verify_step = self.steps_by_name["Verify release APK version"]
        with tempfile.TemporaryDirectory() as tmp_dir:
            tmp_path = Path(tmp_dir)
            sdk_root = tmp_path / "android-sdk"
            if create_aapt2:
                aapt2_path = sdk_root / "build-tools" / "35.0.0" / "aapt2"
                aapt2_path.parent.mkdir(parents=True, exist_ok=True)
                script_body = textwrap.dedent(
                    f"""\
                    #!/usr/bin/env bash
                    if [ "$1" = "dump" ] && [ "$2" = "badging" ]; then
                      cat <<'EOF'
                    {badging_output or ""}
                    EOF
                      exit 0
                    fi
                    exit 1
                    """
                )
                aapt2_path.write_text(script_body, encoding="utf-8")
                aapt2_path.chmod(aapt2_path.stat().st_mode | stat.S_IXUSR)

            if create_apk:
                apk_path = (
                    tmp_path / "app" / "build" / "outputs" / "apk" / "release" / "app-release.apk"
                )
                apk_path.parent.mkdir(parents=True, exist_ok=True)
                apk_path.write_bytes(b"fake-apk")

            env = {
                "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
                "TAG_NAME": tag_name,
                "ANDROID_HOME": str(sdk_root) if create_aapt2 else str(tmp_path / "missing-sdk"),
            }
            return subprocess.run(
                ["bash", "-c", verify_step["run"]],
                cwd=tmp_path,
                env=env,
                capture_output=True,
                text=True,
                check=False,
            )

    def test_build_release_apk_passes_validated_tag_to_gradle(self) -> None:
        self.assertIn("Build release APK", self.steps_by_name)
        build_step = self.steps_by_name["Build release APK"]
        self.assertIn("TAG_NAME: ${{ needs.resolve-adapters.outputs.tag }}", build_step["raw"])
        self.assertIn(
            './gradlew :app:assembleRelease -PappVersionTag="${TAG_NAME}" --stacktrace',
            build_step["run"],
        )

    def test_verify_step_runs_before_upload_release_payload(self) -> None:
        step_names = [step["name"] for step in self.build_steps]
        self.assertIn("Verify release APK version", step_names)
        self.assertIn("Upload release payload", step_names)
        self.assertLess(
            step_names.index("Verify release APK version"),
            step_names.index("Upload release payload"),
        )

        verify_step = self.steps_by_name["Verify release APK version"]
        self.assertIn("TAG_NAME: ${{ needs.resolve-adapters.outputs.tag }}", verify_step["raw"])
        self.assertIn("aapt2", verify_step["run"])
        self.assertIn("dump badging", verify_step["run"])
        self.assertIn("app/build/outputs/apk/release/app-release.apk", verify_step["run"])
        self.assertIn("ANDROID_HOME", verify_step["run"])
        self.assertIn("ANDROID_SDK_ROOT", verify_step["run"])

    def test_verify_step_accepts_matching_stable_and_prerelease_versions(self) -> None:
        for tag, version_name, version_code in (
            ("v1.2.3", "1.2.3", "102039000"),
            ("v0.0.1-beta.14", "0.0.1-beta.14", "12140"),
        ):
            with self.subTest(tag=tag):
                result = self._run_verify_step(
                    tag_name=tag,
                    badging_output=(
                        f"package: name='app.goke' versionCode='{version_code}' "
                        f"versionName='{version_name}' compileSdkVersion='37'"
                    ),
                )
                self.assertEqual(result.returncode, 0, msg=result.stdout + result.stderr)
                self.assertIn(f"versionName={version_name}", result.stdout)
                self.assertIn(f"versionCode={version_code}", result.stdout)

    def test_verify_step_rejects_mismatched_dirty_or_describe_version_name(self) -> None:
        cases = [
            ("v0.0.1-beta.14", "0.0.1-beta.1", "12010"),
            ("v0.0.1-beta.14", "0.0.1-beta.14-dirty", "12140"),
            ("v0.0.1-beta.14", "0.0.1-beta.14-1-gabcdef0", "12141"),
            ("v0.0.1-dirty", "0.0.1-dirty", "14000"),
        ]
        for tag, version_name, version_code in cases:
            with self.subTest(tag=tag, version_name=version_name):
                result = self._run_verify_step(
                    tag_name=tag,
                    badging_output=(
                        f"package: name='app.goke' versionCode='{version_code}' "
                        f"versionName='{version_name}'"
                    ),
                )
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("::error::", result.stdout)

    def test_verify_step_rejects_non_positive_version_code(self) -> None:
        for bad_code in ("0", "-1", "", "abc"):
            with self.subTest(version_code=bad_code):
                result = self._run_verify_step(
                    tag_name="v1.0.0",
                    badging_output=(
                        f"package: name='app.goke' versionCode='{bad_code}' versionName='1.0.0'"
                    ),
                )
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("versionCode", result.stdout)

    def test_verify_step_fails_clearly_when_aapt2_missing(self) -> None:
        result = self._run_verify_step(
            tag_name="v1.0.0",
            create_aapt2=False,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("::error::", result.stdout)
        self.assertIn("build-tools", result.stdout)


if __name__ == "__main__":
    unittest.main()

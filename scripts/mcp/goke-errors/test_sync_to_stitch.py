import sys
import unittest
from pathlib import Path
from typing import Any

SCRIPT_DIR = Path(__file__).resolve().parent
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))

import sync_to_stitch as mod  # noqa: E402


class FakeBackend:
    def __init__(self, summary: dict[str, Any], errors: list[dict[str, Any]]) -> None:
        self._summary = summary
        self._errors = {e["code"]: e for e in errors}

    def get_error_summary(self, *, days: int = 14) -> dict[str, Any]:
        return self._summary

    def list_errors(self, *, status: str = "open", limit: int = 50, **_: Any) -> dict[str, Any]:
        return {"errors": list(self._errors.values())[:limit]}

    def get_error(self, code: str) -> dict[str, Any]:
        return self._errors[code]


class SyncToStitchTests(unittest.TestCase):
    def test_classifies_campus_dns_failure_as_external_noise(self) -> None:
        report = {
            "source": "Jxfw.refreshGrades",
            "summary": 'ql1: 无法连接教务系统：UnknownHostException: Unable to resolve host "authserver.gdut.edu.cn": No address associated with hostname',
            "detail": "",
        }
        category, reason, host = mod.classify_report(report)
        self.assertEqual(category, "external_network")
        self.assertEqual(reason, "dns_resolution_failed")
        self.assertEqual(host, "authserver.gdut.edu.cn")

    def test_keeps_local_exception_as_actionable(self) -> None:
        report = {
            "source": "Jxfw.refreshGrades",
            "summary": "NullPointerException: Attempt to invoke virtual method on null object while parsing jxfw.gdut.edu.cn response",
            "detail": "",
        }
        category, reason, _ = mod.classify_report(report)
        self.assertEqual(category, "actionable")
        self.assertEqual(reason, "local_exception")

    def test_redacts_sensitive_tokens_and_student_ids(self) -> None:
        raw = "Authorization: Bearer abc.def.ghi student=3123001234 mail=test@example.com phone=13812345678"
        redacted = mod.redact_text(raw)
        self.assertNotIn("abc.def.ghi", redacted)
        self.assertNotIn("3123001234", redacted)
        self.assertNotIn("test@example.com", redacted)
        self.assertNotIn("13812345678", redacted)
        self.assertIn("[REDACTED]", redacted)
        self.assertIn("[STUDENT_ID]", redacted)
        self.assertIn("[EMAIL]", redacted)
        self.assertIn("[PHONE]", redacted)

    def test_build_snapshot_separates_noise_and_groups_actionable(self) -> None:
        backend = FakeBackend(
            summary={
                "total": 4,
                "counts_by_status": {"open": 4, "fixed": 0},
                "counts_by_platform": {"android": 4},
                "recent_daily": [],
            },
            errors=[
                {
                    "code": "GK-1111-1111",
                    "source": "Jxfw.refreshGrades",
                    "version": "0.0.1-beta.52",
                    "platform": "android",
                    "summary": 'ql1: 无法连接教务系统：UnknownHostException: Unable to resolve host "authserver.gdut.edu.cn"',
                    "detail": "stack",
                    "fatal": False,
                },
                {
                    "code": "GK-2222-2222",
                    "source": "Jxfw.refreshGrades",
                    "version": "0.0.1-beta.52",
                    "platform": "android",
                    "summary": 'ql2: 无法连接教务系统：UnknownHostException: Unable to resolve host "jxfw.gdut.edu.cn"',
                    "detail": "stack",
                    "fatal": False,
                },
                {
                    "code": "GK-3333-3333",
                    "source": "Jxfw.jwcwx",
                    "version": "0.0.1-beta.52",
                    "platform": "android",
                    "summary": "IllegalStateException: unexpected table header",
                    "detail": "stack line 1\nuser=3123009999",
                    "fatal": True,
                    "note": "contact me at foo@bar.com",
                },
                {
                    "code": "GK-4444-4444",
                    "source": "Jxfw.jwcwx",
                    "version": "0.0.1-beta.51",
                    "platform": "android",
                    "summary": "IllegalStateException: unexpected table header",
                    "detail": "stack line 2",
                    "fatal": False,
                },
            ],
        )

        payload, annotations = mod.build_snapshot(backend, days=30)
        self.assertEqual(payload["actionableCount"], 2)
        self.assertEqual(payload["actionableGroupCount"], 1)
        self.assertEqual(payload["externalNetworkNoise"]["total"], 2)
        self.assertEqual(payload["externalNetworkNoise"]["byHost"]["authserver.gdut.edu.cn"], 1)
        self.assertEqual(payload["externalNetworkNoise"]["byHost"]["jxfw.gdut.edu.cn"], 1)
        group = payload["actionableGroups"][0]
        self.assertEqual(group["count"], 2)
        self.assertEqual(group["fatalCount"], 1)
        self.assertNotIn("3123009999", group["sampleDetail"])
        self.assertNotIn("foo@bar.com", group["sampleNotes"][0])
        self.assertEqual(annotations["actionableCount"], "2")
        self.assertEqual(annotations["externalNetworkNoiseCount"], "2")


if __name__ == "__main__":
    unittest.main()

"""用临时 Surefire 报告验证集成测试不能被旧结果或跳过的用例替代。"""
from pathlib import Path
import tempfile
import unittest
from xml.etree import ElementTree

from check_monolith import verify_report


class IntegrationReportTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.report = Path(folder.name) / "TEST-example.xml"

    def write_suite(self, **changes):
        attributes = dict(tests="1", skipped="0", failures="0", errors="0")
        suite = ElementTree.Element("testsuite", {**attributes, **changes})
        ElementTree.SubElement(suite, "testcase", name="concurrent")
        ElementTree.ElementTree(suite).write(self.report)

    def test_missing_or_stale(self):
        # 模拟聚合构建未命中目标模块，以及缓存停机后没有重新生成报告。
        with self.assertRaisesRegex(RuntimeError, "缺少本轮报告"):
            verify_report(self.report, None, 1)
        self.write_suite()
        with self.assertRaisesRegex(RuntimeError, "缺少本轮报告"):
            verify_report(self.report, self.report.stat().st_mtime_ns, 1)

    def test_incomplete_or_unsuccessful(self):
        # 即使 Maven 退出码为零，也要拒绝漏跑、跳过、失败或报告计数不符。
        for key in ("skipped", "failures", "errors", "tests"):
            with self.subTest(key=key), self.assertRaisesRegex(RuntimeError, "未全部通过"):
                self.write_suite(**{key: "2" if key == "tests" else "1"})
                verify_report(self.report, None, 1)
        self.write_suite()
        with self.assertRaisesRegex(RuntimeError, "至少 2 项"):
            verify_report(self.report, None, 2)

    def test_required_scenarios(self):
        # 总数达标时仍需检查指定场景，避免别的测试替代关键用例。
        self.write_suite()
        verify_report(self.report, None, 1, {"concurrent"})
        with self.assertRaisesRegex(RuntimeError, "recovery"):
            verify_report(self.report, None, 1, {"recovery"})

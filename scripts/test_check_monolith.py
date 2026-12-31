"""用临时 Surefire 报告验证集成测试不能被旧结果或跳过的用例替代。"""
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch
from xml.etree import ElementTree

import check_monolith
from check_monolith import maven_test_command, run_batch, verify_report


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
        self.assertEqual(verify_report(self.report, None, 1, {"concurrent"}), None)
        with self.assertRaisesRegex(RuntimeError, "recovery"):
            verify_report(self.report, None, 1, {"recovery"})

    @patch.object(check_monolith, "maven", return_value="mvn")
    def test_compiled_maven_command_and_batch(self, _):
        # compiled 模式解析 Mockito 代理并用报告后缀隔离文件，不重复编译上游模块。
        cmd = maven_test_command("backend/life-review", ["-Dtest=Foo"], compiled=True, report_suffix="ci-123")
        self.assertEqual(
            cmd,
            ["mvn", "-B", "-ntp", "-pl", "backend/life-review", "dependency:properties", "surefire:test",
             "-Dsurefire.reportNameSuffix=ci-123", "-Dtest=Foo"],
        )
        self.assertEqual(
            check_monolith.report_file("backend/life-review", "review.ShopCityTest", "ci-123").name,
            "TEST-com.ease2k.life.review.ShopCityTest-ci-123.xml",
        )
        default_cmd = maven_test_command("backend/life-review", ["-Dtest=Foo"])
        self.assertEqual(default_cmd, ["mvn", "-B", "-ntp", "-pl", "backend/life-review", "-am", "test", "-Dtest=Foo"])
        with self.assertRaisesRegex(ValueError, "--compiled"):
            run_batch(["default"], compiled=False)
        ok = subprocess.CompletedProcess([], 0, "ok\n", None)
        fail = subprocess.CompletedProcess([], 1, "boom\n", None)
        with patch.object(check_monolith.subprocess, "run", side_effect=[ok, fail]) as runner:
            with self.assertRaises(SystemExit):
                run_batch(["default", "seckill"], compiled=True, workers=2)
            self.assertEqual(runner.call_count, 2)

"""验证 CI 变更路径分流的保守边界，防止后端、部署或工作流改动被误跳过。"""
import unittest
from unittest.mock import patch

from ci_scope import changes, classify


class CiScopeTest(unittest.TestCase):
    def test_docs_only(self):
        # 双语 README、架构图、社区规范与公开同步清单仅走文档轻量校验并跳过 JVM 扫描。
        paths = [
            "README.md",
            "README.zh-CN.md",
            "GUIDE.md",
            "docs/architecture.svg",
            "docs/architecture.zh-CN.svg",
            "docs/life-updates.png",
            ".github/ISSUE_TEMPLATE/bug_report.md",
            ".github/PULL_REQUEST_TEMPLATE.md",
            "deploy/README.md",
            "publication/reviewed.sha256",
            "publication/sync.py",
            "publication/test_sync.py",
            "backend/life-takeout/CHANGELOG.md",
            "backend/life-takeout/scripts/public-sync.json",
        ]
        self.assertEqual(classify(paths), ("docs", "skip"))

    def test_frontend_only_and_root_changelog(self):
        # 根双语更新日志被 review-web 构建与单测读取，应归入前端构建范围，而非纯文档。
        self.assertEqual(classify(["CHANGELOG.md"]), ("frontend", "skip"))
        self.assertEqual(classify(["CHANGELOG.zh-CN.md"]), ("frontend", "skip"))
        self.assertEqual(
            classify([
                "frontend/src/view.tsx",
                "frontend/package.json",
                "frontend/package-lock.json",
                "frontend/.npmrc",
                "backend/life-takeout/public/frontend/tests/a.mjs",
                "backend/life-takeout/scripts/public-sync.json",
                "README.md",
                "CHANGELOG.md",
            ]),
            ("frontend", "skip"),
        )

    def test_mixed_backend_deploy_or_ci_falls_back_to_full(self):
        # 超过 GitHub API 300 文件限制时，最后一个后端/构建/CI 文件也必须触发完整验收。
        critical = [
            "backend/App.java",
            "pom.xml",
            "qodana.yaml",
            "frontend/a.java",
            "backend/life-server/src/main/resources/app.js",
            "database/review/blog-feed.sql",
            "deploy/Dockerfile",
            "deploy/web.conf",
            "deploy/images.py",
            "scripts/life.py",
            "scripts/ci_scope.py",
            "publication/ci.yml",
            ".github/workflows/demo.yml",
            ".github/workflows/qodana_code_quality.yml",
            ".github/qodana_mode.py",
            "docs/script.sh",
        ]
        for path in critical:
            with self.subTest(path=path):
                self.assertEqual(classify(["frontend/a.ts"] * 301 + [path]), ("full", "incremental"))

    def test_empty_defaults_to_full(self):
        self.assertEqual(classify([]), ("full", "full"))

    @patch("subprocess.check_output", return_value=b"frontend/a\nb.ts\0backend/A.java\0")
    def test_changes_keeps_renames_and_supports_two_dot(self, git):
        self.assertEqual(changes("abc", "def"), ["frontend/a\nb.ts", "backend/A.java"])
        self.assertIn("--no-renames", git.call_args.args[0])
        self.assertIn("abc...def", git.call_args.args[0])
        changes("abc", "def", two_dot=True)
        self.assertIn("abc..def", git.call_args.args[0])
        # 全零基准 SHA 表示新分支或无前置提交，返回空列表由调用方保守回退 full。
        self.assertEqual(changes("0" * 40, "def", two_dot=True), [])

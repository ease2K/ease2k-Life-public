"""验证数据库迁移单一清单与 Dockerfile、dockerignore、init.sql 和本地启动检查保持一致。"""
import json
from pathlib import Path
import re
import unittest

import life

ROOT = Path(__file__).resolve().parents[1]


class MigrationsManifestTest(unittest.TestCase):
    def setUp(self):
        self.manifest = json.loads((ROOT / "database/migrations.json").read_text(encoding="utf-8"))
        self.expected_paths = set()
        for folder, groups in self.manifest.items():
            for group in groups.values():
                for name in group:
                    self.expected_paths.add(f"database/{folder}/{name}")

    def test_all_manifest_files_exist(self):
        for rel in sorted(self.expected_paths):
            self.assertTrue((ROOT / rel).is_file(), f"迁移清单中的文件不存在：{rel}")

    def test_dockerfile_seed_matches_manifest(self):
        target = ROOT / "deploy/Dockerfile"
        if not target.is_file():
            self.skipTest("公开版不含部署镜像模板")
        dockerfile = target.read_text(encoding="utf-8")
        found = set(re.findall(r"database/(?:review|takeout|life)/[A-Za-z0-9_.-]+\.sql", dockerfile))
        self.assertEqual(found, self.expected_paths)

    def test_dockerignore_matches_manifest(self):
        target = ROOT / "deploy/Dockerfile.dockerignore"
        if not target.is_file():
            self.skipTest("公开版不含部署镜像忽略清单")
        dockerignore = target.read_text(encoding="utf-8")
        found = set(re.findall(r"^!(database/(?:review|takeout|life)/[A-Za-z0-9_.-]+\.sql)$", dockerignore, re.M))
        self.assertEqual(found, self.expected_paths)

    def test_init_sql_matches_manifest(self):
        target = ROOT / "deploy/init.sql"
        if not target.is_file():
            self.skipTest("公开版不含容器初始化脚本")
        init_sql = target.read_text(encoding="utf-8")
        found = {f"database/{m}" for m in re.findall(r"^SOURCE\s+/seed/((?:review|takeout|life)/[A-Za-z0-9_.-]+\.sql)$", init_sql, re.M)}
        self.assertEqual(found, self.expected_paths)

    def test_life_schema_checks_cover_review_migrations(self):
        # 除初始建表脚本外，所有点评库增量迁移均须在启动检查的列或索引清单中登记。
        checked = set(life.REVIEW_COLUMNS) | set(life.REVIEW_INDEXES)
        review_incremental = {
            name for group in self.manifest["review"].values() for name in group
            if name != "ease2k_review.sql"
        }
        self.assertTrue(review_incremental <= checked,
                        f"scripts/life.py 启动检查缺少点评迁移：{sorted(review_incremental - checked)}")


if __name__ == "__main__":
    unittest.main()

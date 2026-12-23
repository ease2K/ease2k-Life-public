"""检查实际参与单体构建的源码，公开快照独立导出后沿用相同检查。"""
import re
import unittest
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
MODULES = ("life-common", "life-user", "life-merchant", "life-marketing", "life-review",
           "life-takeout/ease2k-common", "life-takeout/ease2k-pojo", "life-takeout/ease2k-server", "life-server")


class ModuleBoundaries(unittest.TestCase):
    def test_mapper_dynamic_sql_in_xml(self):
        # 保留简单注解，防止动态脚本重新写入 Mapper 接口。
        for module in MODULES:
            root = ROOT / "backend" / module / "src/main/java"
            for path in root.rglob("*Mapper.java"):
                self.assertNotRegex(path.read_text(encoding="utf-8"), r"(?i)<script\b", path)

    def test_mapper_ownership(self):
        # 多个模块沿用相同包名，按源码所在模块判定归属。
        owners = {}
        sources = {}
        for module in MODULES:
            root = ROOT / "backend" / module / "src/main/java"
            self.assertTrue(root.is_dir(), module)
            for path in root.rglob("*.java"):
                source = path.read_text(encoding="utf-8")
                package = re.search(r"(?m)^package\s+([\w.]+);", source)[1]
                name = f"{package}.{path.stem}"
                self.assertNotIn(name, owners, f"{path} 与 {owners.get(name)} 重复定义")
                owners[name] = module
                sources[name] = source

        mappers = {name: owner for name, owner in owners.items() if name.endswith("Mapper")}
        self.assertTrue(mappers)
        for name, source in sources.items():
            # 完整类名也覆盖静态导入，同包调用无需 import。
            for mapper, owner in mappers.items():
                if owners[name] == owner:
                    continue
                package, simple = mapper.rsplit(".", 1)
                self.assertNotRegex(source, rf"\b{re.escape(mapper)}\b", name)
                self.assertNotIn(f"import {package}.*;", source, name)
                if name.rsplit(".", 1)[0] == package:
                    self.assertNotRegex(source, rf"\b{simple}\b", name)

        # 允许纯注解 Mapper，XML 必须与对应接口一同打包。
        namespaces = set()
        for module in MODULES:
            for path in (ROOT / "backend" / module / "src/main/resources").rglob("*.xml"):
                root = ElementTree.parse(path).getroot()
                if root.tag == "mapper":
                    namespace = root.attrib["namespace"]
                    self.assertEqual(mappers.get(namespace), module, path)
                    self.assertNotIn(namespace, namespaces, path)
                    namespaces.add(namespace)
        self.assertTrue(namespaces)

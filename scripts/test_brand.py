"""校验各端独立构建所需的标志与 Review 原件一致。"""
import base64
from pathlib import Path
import unittest
from xml.etree import ElementTree


class BrandTest(unittest.TestCase):
    def test_life_brand(self):
        # 只核对页面展示的品牌，保留模块路径、接口和浏览器存储键。
        apps = Path(__file__).resolve().parents[1] / "frontend/apps"
        for app, title in (("review-web", "城市生活"), ("review-admin", "平台管理后台")):
            with self.subTest(app=app):
                html = (apps / app / "index.html").read_text()
                self.assertIn(f"<title>ease2k Life · {title}</title>", html)
        for app in ("merchant-web", "takeout-app"):
            with self.subTest(app=app):
                self.assertNotIn("Review", (apps / app / "src/changes.ts").read_text())

    def test_review_logo(self):
        # Review 更换标志后，任一版本漏同步都应在项目检查中报错。
        root = Path(__file__).resolve().parents[1]
        svg = (root / "frontend/apps/review-web/public/favicon.svg").read_bytes()
        image = ElementTree.fromstring(svg).find("{http://www.w3.org/2000/svg}image")
        self.assertIsNotNone(image, "Review 标志格式变化，请同步检查点餐页使用的 PNG")
        prefix, payload = image.attrib["href"].split(",", 1)
        self.assertEqual(prefix, "data:image/png;base64")
        png = base64.b64decode(payload, validate=True)
        self.assertTrue((root / "frontend/apps/review-admin/public/favicon.svg").read_bytes() == svg)
        for version in ("frontend",):
            with self.subTest(version=version):
                admin = root / version / "apps/merchant-web/public/favicon.svg"
                customer_src = root / version / "apps/takeout-app/src"
                customer_favicon = customer_src / "assets/favicon.svg"
                customer = customer_src / "assets/e-code.png"
                self.assertTrue(admin.read_bytes() == svg, f"{admin} 与 Review 标志不一致")
                self.assertTrue(customer_favicon.read_bytes() == svg, f"{customer_favicon} 与 Review 标志不一致")
                self.assertIn('href="./assets/favicon.svg"', (customer_src / "index.html").read_text(),
                              "顾客端网页应引用统一的正方形图标")
                self.assertTrue(customer.read_bytes() == png, f"{customer} 与 Review 内嵌图片不一致")

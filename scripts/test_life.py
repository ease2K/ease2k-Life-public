"""不访问真实数据库、订单或端口，模拟单体后端与四个前端的启动与故障。"""
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import MagicMock, patch, call
import life


class LauncherTest(unittest.TestCase):
    def test_backend_versions(self):
        # 两个应用单独构建成功也可能依赖不一致，联合启动前应明确报告。
        with tempfile.TemporaryDirectory() as folder:
            api = {}
            for name, version in (("takeout", "4.2.0"), ("review", "3.5.16")):
                api[name] = Path(folder) / name
                with life.ZipFile(Path(folder) / name, "w") as jar:
                    for lib in ("spring-boot", "spring-webmvc", "spring-data-redis",
                                "mysql-connector-j", "mybatis", "swagger-annotations", "jackson-databind"):
                        jar.writestr(f"BOOT-INF/lib/{lib}-{version}.jar", b"")
            with patch.object(life, "MODULES", api), self.assertRaisesRegex(ValueError, "spring-boot 版本不一致"):
                life.check_backends()

    @patch.object(life, "HTTPConnection")
    def test_h5_ready(self, connect):
        # 模拟顾客端首页，探测必须明确请求 HTML 才能命中开发服务器路由。
        client = connect.return_value
        response = client.getresponse.return_value
        response.status = 200
        response.getheader.return_value = "text/html; charset=utf-8"
        self.assertTrue(life.ready("customer", 5174, "/"))
        client.request.assert_called_once_with("GET", "/", headers={"Accept": "text/html"})
        response.status = 404
        self.assertFalse(life.ready("customer", 5174, "/"))

    def test_config(self):
        # 即使旧项目仍在本机，也只读取 Life 的启动项，并保留含等号的值。
        with tempfile.TemporaryDirectory() as folder, patch.dict(os.environ, {}, clear=True):
            root = Path(folder) / "life"
            root.mkdir()
            xml = root.parent / "ease2k-review/.run/Ease2kReviewApplication (backend).run.xml"
            xml.parent.mkdir(parents=True)
            xml.write_text('<config><env name="MYSQL_PASSWORD" value="local"/><env name="PATH" value="other"/></config>')
            with patch.object(life, "ROOT", root):
                with self.assertRaisesRegex(ValueError, "MYSQL_PASSWORD"):
                    life.config()
                local = root / ".run/Life-start.run.xml"
                local.parent.mkdir()
                local.write_text('<component><configuration><envs>'
                                 '<env name="MYSQL_PASSWORD" value="local"/>'
                                 '<env name="EASE2K_USER_SECRET_KEY" value="sample&amp;test=="/>'
                                 '<env name="PATH" value="other"/>'
                                 '</envs></configuration></component>')
                self.assertEqual(life.config()["EASE2K_USER_SECRET_KEY"], "sample&test==")
                self.assertEqual(life.config()["EASE2K_DB_PASSWORD"], "local")
                (root / ".env").write_text("MYSQL_PASSWORD=test==\n")
                self.assertEqual(life.config()["MYSQL_PASSWORD"], "test==")
                os.environ["MYSQL_PASSWORD"] = "override"
                self.assertEqual(life.config()["MYSQL_PASSWORD"], "override")
                self.assertNotIn("PATH", life.config())

    @patch.object(life, "maven", return_value="mvn")
    @patch.object(life, "listening", side_effect=lambda port: port in (3306, 6379, 5173))
    def test_collision(self, *_):
        with self.assertRaisesRegex(ValueError, "5173"):
            life.preflight()

    @patch.object(life.time, "sleep")
    @patch.object(life, "ready", return_value=True)
    @patch.object(life.sp, "Popen")
    @patch.object(life, "stop")
    def test_launch(self, stop, popen, ready, sleep):
        # 单个后端先启动，六个端口不冲突，前端不继承后端密钥。
        popen.return_value.poll.return_value = None
        sleep.side_effect = [None, None, KeyboardInterrupt]
        with tempfile.TemporaryDirectory() as folder, patch.object(life, "STATE", Path(folder)):
            with self.assertRaises(KeyboardInterrupt):
                life.start({"MAIL_PASSWORD": "example", "EASE2K_USER_SECRET_KEY": "example",
                            "MQ_RABBIT_ENABLED": "true", "MQ_RABBIT_PASSWORD": "example"})
        self.assertEqual([a.args[1] for a in ready.call_args_list], [8080, 8081, 5173, 5174, 5175, 5176])
        self.assertEqual(len(stop.call_args.args[0]), 5)
        envs = [a.kwargs["env"] for a in popen.call_args_list]
        self.assertEqual([a.args[0][0] for a in popen.call_args_list].count("java"), 1)
        self.assertIn(life.SERVER, popen.call_args_list[0].args[0])
        self.assertIn("MAIL_PASSWORD", envs[0])
        self.assertIn("EASE2K_USER_SECRET_KEY", envs[0])
        self.assertIn("--spring.profiles.active=dev,mq", popen.call_args_list[0].args[0])
        self.assertIn("MQ_RABBIT_PASSWORD", envs[0])
        for env in envs[1:]:
            self.assertFalse(env.keys() & (life.REVIEW_KEYS | life.TAKEOUT_KEYS))
        self.assertIn("5175", popen.call_args_list[3].args[0])
        self.assertIn("5176", popen.call_args_list[4].args[0])
        self.assertEqual(popen.call_args_list[4].kwargs["cwd"], life.FRONTEND / "apps/review-admin")
        self.assertEqual(popen.call_args_list[2].args[0], life.taro("h5", watch=True))

    @patch.object(life, "maven", return_value="mvn")
    def test_independent_ports(self, maven):
        # 后端已经运行时前端无需检查数据库，反向启动也不应冲突。
        with patch.object(life, "listening", side_effect=lambda p: p in (8080, 8081)):
            life.preflight("frontend")
            maven.assert_not_called()
        with patch.object(life, "listening", side_effect=lambda p: p in (3306, 6379, 5173, 5174, 5175, 5176)):
            life.preflight("backend")

    def test_independent_launch(self):
        # 分别启动再模拟点击停止，核实各自管理的子进程。
        for mode, names in [("backend", ["life"]), ("frontend", list(life.WEB))]:
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as folder, patch.object(
                    life, "STATE", Path(folder)), patch.object(life, "ready", return_value=True), patch.object(
                    life.sp, "Popen") as spawn, patch.object(life, "stop") as stop, patch.object(
                    life.time, "sleep", side_effect=KeyboardInterrupt):
                spawn.return_value.poll.return_value = None
                with self.assertRaises(KeyboardInterrupt):
                    life.start({}, mode)
                self.assertEqual(list(stop.call_args.args[0]), names)
                if mode == "backend":
                    self.assertIn("--spring.profiles.active=dev", spawn.call_args.args[0])

    def test_workspace_install(self):
        # 模拟四个应用共用一次安装，变更共享包声明或缺失链接都要重新准备依赖。
        with tempfile.TemporaryDirectory() as folder, patch.object(life, "run") as run:
            root = Path(folder)
            web = {}
            for name, (_, port, task) in life.WEB.items():
                app = root / "apps" / name
                web[name] = (app, port, task)
                binary = app / "node_modules/.bin/tsc"
                binary.parent.mkdir(parents=True)
                binary.touch()
                (app / "package.json").write_text("{}")
            for name in (".npmrc", "package-lock.json", "package.json"):
                (root / name).touch()
            package = root / "packages/shared-types"
            package.mkdir(parents=True)
            manifest = package / "package.json"
            manifest.write_text("{}")
            link = root / "node_modules/@life/shared-types"
            link.parent.mkdir(parents=True)
            link.symlink_to(package, target_is_directory=True)
            with patch.multiple(life, FRONTEND=root, WEB=web, STATE=root):
                life.build(action="frontend")
                life.build(action="frontend")
                run.assert_called_once_with(root, "npm", "ci", "--no-audit", "--no-fund")
                manifest.write_text('{"version":"1.0.0"}')
                life.build(action="frontend")
                self.assertEqual(run.call_count, 2)
                link.unlink()
                life.build(action="frontend")
                self.assertEqual(run.call_count, 3)

    def test_local_schema(self):
        # 无效配置仍必须失败，避免离线模式意外取消配置校验。
        life.run(life.ROOT, "node", "-e",
                 "require('./scripts/taro-local.cjs')({}).then(r => { if (r.isValid) process.exit(1) })")


    @patch.object(life, "ready", return_value=True)
    @patch.object(life.sp, "Popen")
    @patch.object(life, "stop")
    def test_partial_failure(self, stop, popen, ready):
        with tempfile.TemporaryDirectory() as folder, patch.object(life, "STATE", Path(folder)):
            popen.side_effect = [MagicMock(**{"poll.return_value": None}), OSError("startup failed")]
            with self.assertRaises(OSError):
                life.start({})
            self.assertEqual(list(stop.call_args.args[0]), ["life"])

    @patch.object(life.os, "killpg")
    def test_cleanup(self, kill):
        # 只向本次启动的进程组发信号，正常退出不强制终止。
        kill.side_effect = [None, ProcessLookupError()]
        life.stop({"review": MagicMock(pid=123)})
        self.assertEqual(kill.call_args_list, [call(123, life.signal.SIGTERM), call(123, 0)])

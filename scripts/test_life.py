"""不访问真实数据库、订单或端口，模拟单体后端与五个前端的启动与故障。"""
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

    @patch.object(life.sys, "stderr")
    @patch.object(life.sp, "run")
    def test_review_schema(self, run, stderr):
        # 模拟已迁移、缺索引和部分升级三种情况，防止表存在但列缺失时误报正常。
        rows = {f"{kind}\t{table}\t{name}"
                for kind, migrations in (("column", life.REVIEW_COLUMNS), ("index", life.REVIEW_INDEXES),
                                         ("takeout-index", life.TAKEOUT_INDEXES))
                for tables in migrations.values() for table, names in tables.items() for name in names.split()}
        rows.update(f"trigger\ttb_shop\tlife_shop_name_{action}" for action in ("insert", "update", "delete"))
        values = {"MYSQL_PASSWORD": "sample-password", "MAIL_PASSWORD": "private"}
        run.return_value.stdout = "\n".join(rows)
        life.check_review_schema(values)
        stderr.write.assert_not_called()
        cmd = run.call_args.args[0]
        self.assertIn("ease2k_life_review", cmd)
        self.assertIn("-h127.0.0.1", cmd)
        self.assertNotIn("sample-password", str(cmd))
        self.assertNotIn("MAIL_PASSWORD", run.call_args.kwargs["env"])
        self.assertNotRegex(run.call_args.kwargs["input"].upper(), r"ALTER|UPDATE|INSERT|DELETE|CREATE|DROP")
        # 迁移中断时不能仅凭名称表存在判定为可用。
        run.return_value.stdout = "\n".join(rows - {"trigger\ttb_shop\tlife_shop_name_update"})
        with self.assertRaisesRegex(ValueError, "life_shop_name_update"):
            life.check_review_schema(values)
        # 模拟仅有收藏和足迹的旧库，启动前应同时指出两个缺失的分类表。
        missing_tables = {"tb_shop_favorite_group", "tb_shop_favorite_member"}
        run.return_value.stdout = "\n".join(row for row in rows if row.split("\t")[1] not in missing_tables)
        with self.assertRaises(ValueError) as error:
            life.check_review_schema(values)
        self.assertIn("database/review/shop-library.sql", str(error.exception))
        for table in missing_tables:
            self.assertIn(table, str(error.exception))
        # 缺少关注动态任务表时，应在启动前给出独立迁移脚本。
        run.return_value.stdout = "\n".join(row for row in rows if "blog_feed_outbox" not in row)
        with self.assertRaisesRegex(ValueError, "blog-feed.sql"):
            life.check_review_schema(values)
        # 旧库可能同时缺少关注去重和统计索引，分别指明对应迁移。
        rows.remove("takeout-index\tlife_order_refund\tidx_refund_appealed_state_created")
        rows.remove("index\treview_report\tidx_report_decided")
        rows.remove("index\ttb_follow\tuk_user_follow")
        rows.remove("index\ttb_blog_like\tidx_like_created")
        run.return_value.stdout = "\n".join(rows)
        life.check_review_schema(values)
        self.assertIn("database/life/refund-appeal-index.sql", str(stderr.write.call_args_list))
        self.assertIn("database/review/query-indexes.sql", str(stderr.write.call_args_list))
        self.assertIn("follow-indexes.sql", str(stderr.write.call_args_list))
        self.assertIn("analytics-indexes.sql", str(stderr.write.call_args_list))
        rows.remove("column\ttb_voucher\tvalid_days")
        rows.remove("column\ttb_voucher_order\tvoucher_title")
        run.return_value.stdout = "\n".join(row for row in rows if "blog_like_outbox" not in row)
        with self.assertRaises(ValueError) as error:
            life.check_review_schema(values)
        for name in ("voucher-trade.sql", "valid_days", "voucher_title", "blog-likes.sql", "blog_like_outbox"):
            self.assertIn(name, str(error.exception))

    @patch.object(life.sys, "stderr")
    @patch.object(life.sp, "run", side_effect=FileNotFoundError)
    def test_missing_mysql_client(self, run, stderr):
        # 本机仅安装服务器时应提示未验证，仍可继续用 JDBC 启动。
        life.check_review_schema({"MYSQL_PASSWORD": "sample-password"})
        self.assertIn("未能检查", str(stderr.write.call_args_list))

    def test_schema_only_on_backend_start(self):
        # 前端和离线检查不依赖业务数据库，后端启动时在构建前拦截缺失迁移。
        for action in ("frontend", "check", "check-frontend", "backend", "start"):
            with self.subTest(action=action), patch.object(life.sys, "argv", ["life.py", action]), patch.multiple(
                    life, STATE=MagicMock(), config=MagicMock(), preflight=MagicMock(), local_keys=MagicMock(),
                    build=MagicMock(), start=MagicMock(), check_review_schema=MagicMock()), patch.object(
                    life.os, "umask"):
                if action in ("backend", "start"):
                    life.check_review_schema.side_effect = ValueError("缺失迁移")
                    with self.assertRaisesRegex(ValueError, "缺失迁移"):
                        life.main()
                    life.build.assert_not_called()
                    life.start.assert_not_called()
                else:
                    life.main()
                    life.check_review_schema.assert_not_called()
                    if action == "check-frontend":
                        life.build.assert_called_once_with(check=True, action="check-frontend")

    @patch.object(life.time, "sleep")
    @patch.object(life, "ready", return_value=True)
    @patch.object(life.sp, "Popen")
    @patch.object(life, "stop")
    def test_launch(self, stop, popen, ready, sleep):
        # 单个后端先启动，七个端口不冲突，前端不继承后端密钥。
        popen.return_value.poll.return_value = None
        sleep.side_effect = [None, None, KeyboardInterrupt]
        with tempfile.TemporaryDirectory() as folder, patch.object(life, "STATE", Path(folder)):
            with self.assertRaises(KeyboardInterrupt):
                life.start({"MAIL_PASSWORD": "example", "EASE2K_USER_SECRET_KEY": "example",
                            "MQ_RABBIT_ENABLED": "true", "MQ_RABBIT_PASSWORD": "example"})
        self.assertEqual([a.args[1] for a in ready.call_args_list], [8080, 8081, 5173, 5174, 5175, 5176, 5177])
        self.assertEqual(len(stop.call_args.args[0]), 6)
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
        self.assertEqual(popen.call_args_list[2].args[0], ["npm", "run", "dev:h5"])

    @patch.object(life, "maven", return_value="mvn")
    def test_independent_ports(self, maven):
        # 后端已经运行时前端无需检查数据库，反向启动也不应冲突。
        with patch.object(life, "listening", side_effect=lambda p: p in (8080, 8081)):
            life.preflight("frontend")
            maven.assert_not_called()
        with patch.object(life, "listening", side_effect=lambda p: p in (3306, 6379, 5173, 5174, 5175, 5176, 5177)):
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
        # 模拟五个应用共用一次安装，变更共享包声明或缺失链接都要重新准备依赖。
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

    def test_rider_proxy(self):
        # 核实独立骑手站点与员工授权接口的代理契约。
        life.run(life.WEB["rider"][0], "node", "--input-type=module", "-e", """
            import assert from 'node:assert/strict'
            import { resolveConfig } from 'vite'
            const dev = await resolveConfig({}, 'serve')
            assert.equal(dev.server.port, 5177)
            assert.equal(dev.server.strictPort, true)
            assert.equal(dev.server.proxy['/api/'].rewrite('/api/dispatch/mine'), '/admin/dispatch/mine')
        """)

    def test_local_schema(self):
        # 通过真正的 Vite 配置解析检查 H5 部署目录和本地代理，配置无效时必须报错。
        life.run(life.WEB["customer"][0], "node", "--input-type=module", "-e", """
            import assert from 'node:assert/strict'
            import { resolve } from 'node:path'
            import { resolveConfig } from 'vite'
            const build = await resolveConfig({}, 'build')
            assert.equal(build.base, '/h5/')
            assert.equal(resolve(build.root, build.build.outDir), resolve('dist/build/h5'))
            const dev = await resolveConfig({}, 'serve')
            assert.equal(dev.base, '/')
            assert.equal(dev.server.port, 5174)
            assert.equal(dev.server.strictPort, true)
            assert.equal(dev.server.host, '127.0.0.1')
            assert.equal(dev.server.proxy['/user/'].target, 'http://127.0.0.1:8080')
            await assert.rejects(resolveConfig({ configFile: false, mode: 'local' }, 'build'), /local/)
        """)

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

    @patch.object(life, "check_backends")
    @patch.object(life, "check_frontends")
    @patch.object(life, "install_frontend")
    @patch.object(life, "maven", return_value="mvn")
    @patch.object(life, "run")
    def test_check_maven_retry_and_failure_attribution(self, run, *_):
        # 正常完整检查应给 Maven 传入非交互与 HTTP 传输重试参数。
        life.build(check=True, action="check")
        self.assertEqual(run.call_args_list[0], call(life.ROOT, "mvn", "-q", *life.MAVEN_RETRY_ARGS, "verify"))
        # 并行检查中后端或前端任一失败时，错误信息必须明确标注归属。
        run.reset_mock()
        run.side_effect = life.sp.CalledProcessError(1, ("mvn", "-q", "verify"))
        with self.assertRaisesRegex(RuntimeError, r"^\[backend\]"):
            life.build(check=True, action="check")
        run.side_effect = None
        with patch.object(life, "check_frontends", side_effect=RuntimeError("vite failed")):
            with self.assertRaisesRegex(RuntimeError, r"^\[frontend\]"):
                life.build(check=True, action="check")

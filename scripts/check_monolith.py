"""仅为单体集成测试创建临时 MySQL 和 Redis，不读取本地业务库配置。"""
import argparse
from contextlib import ExitStack
from pathlib import Path
import socket
import subprocess
import tempfile
import time
from xml.etree import ElementTree

from life import ROOT, environment, maven


def port():
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        return probe.getsockname()[1]


def shutdown(process):
    if process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=20)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--mq", action="store_true", help="用临时 Docker 容器联调 RabbitMQ 与 Kafka")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as folder, ExitStack() as stack:
        temp = Path(folder)
        mysql_port = port()
        # 用临时套接字初始化空库，不允许本机配置将 SQL 指向其他实例。
        mysql = ["mysqld", "--no-defaults", f"--datadir={temp}/data", f"--log-error={temp}/mysql.log"]
        subprocess.run(mysql + ["--initialize-insecure"], check=True)
        database = subprocess.Popen(mysql + ["--bind-address=127.0.0.1", "--mysqlx=0",
                                    f"--port={mysql_port}", f"--socket={temp}/db.sock", f"--pid-file={temp}/db.pid"])
        stack.callback(shutdown, database)
        client = ["mysql", "--no-defaults", "--protocol=SOCKET", f"--socket={temp}/db.sock", "-uroot"]
        deadline = time.monotonic() + 30
        # 套接字可能先于数据库就绪，等到能执行查询再建库。
        while subprocess.run(client + ["-e", "SELECT 1"], stdout=subprocess.DEVNULL,
                             stderr=subprocess.DEVNULL, timeout=5).returncode != 0:
            if database.poll() is not None or time.monotonic() >= deadline:
                raise RuntimeError("临时 MySQL 未能启动")
            time.sleep(0.1)
        subprocess.run(client + ["-e", "CREATE DATABASE review_sale_test CHARACTER SET utf8mb4; "
                                      "CREATE DATABASE p3_test CHARACTER SET utf8mb4"], check=True)
        # 先建外卖基础表，再安装依赖这些表的 Life 视图与触发器。
        for name, sql in [("review_sale_test", "database/review/ease2k_review.sql"),
                          ("p3_test", "database/takeout/schema.sql"), ("p3_test", "database/takeout/seed.sql"),
                          ("p3_test", "database/life/merchants.sql"),
                          ("p3_test", "database/life/demo.sql"),
                          ("p3_test", "database/life/coupons.sql"),
                          ("p3_test", "database/life/account-security.sql")]:
            with (ROOT / sql).open("rb") as source:
                subprocess.run(client + [name], stdin=source, check=True)

        # 在临时库验证开通脚本，保持业务测试固定的两家门店。
        from unittest.mock import patch
        import add_merchant

        def isolated_sql(values, sql, review=False):
            name = "review_sale_test" if review else "p3_test"
            return subprocess.check_output(client + ["-NB", name], input=sql, text=True).strip()

        with patch.object(add_merchant, "mysql", isolated_sql):
            platform = add_merchant.bootstrap_platform({}, temp)
            if platform.stat().st_mode & 0o077 or isolated_sql({}, "SELECT permission_mask FROM life_employee WHERE username='life_platform'") != "32":
                raise RuntimeError("平台角色或文件权限错误")
            output = add_merchant.register(3, "test_shop3", {}, temp)
            if output.stat().st_mode & 0o077 or isolated_sql({}, "SELECT merchant_id FROM life_employee WHERE permission_mask=95 AND username='test_shop3'") != "3":
                raise RuntimeError("新商户的账号归属或文件权限错误")
            isolated_sql({}, "DELETE FROM life_employee WHERE username='test_shop3'; DELETE FROM life_merchant WHERE shop_id=3")

        redis_port = port()
        log = temp / "redis.log"
        redis = subprocess.Popen(["redis-server", "--bind", "127.0.0.1", "--port", str(redis_port),
                                  "--save", "", "--appendonly", "no", "--dir", folder, "--logfile", str(log)])
        stack.callback(shutdown, redis)
        deadline = time.monotonic() + 10
        while not log.exists() or "Ready to accept connections" not in log.read_text():
            if redis.poll() is not None or time.monotonic() >= deadline:
                raise RuntimeError("临时 Redis 未能启动")
            time.sleep(0.1)
        if database.poll() is not None or redis.poll() is not None:
            raise RuntimeError("临时服务已退出，取消测试")
        report = ROOT / "backend/life-server/target/surefire-reports/TEST-com.ease2k.life.LifeIntegrationTest.xml"
        previous = report.stat().st_mtime_ns if report.exists() else None
        env = environment()
        if args.mq:
            from isolated_mq import brokers
            env.update(brokers(stack, port))
        subprocess.run([maven(), "-B", "-ntp", "-pl", "backend/life-server", "-am", "test",
                        "-Dtest=LifeIntegrationTest", "-Dsurefire.failIfNoSpecifiedTests=false",
                        "-Dlife.test.profiles=dev,mq" if args.mq else "-Dlife.test.profiles=dev",
                        f"-Dlife.test.mysql={mysql_port}", f"-Dlife.test.redis={redis_port}"],
                       cwd=ROOT, env=env, check=True)
        # 上游模块允许没有匹配测试，单体自身必须产生本轮报告且全部场景实际执行。
        if not report.exists() or report.stat().st_mtime_ns == previous:
            raise RuntimeError("本轮没有生成单体集成测试报告")
        suite = ElementTree.parse(report).getroot()
        if int(suite.get("tests", 0)) < 15 or any(int(suite.get(key, 0)) for key in ("skipped", "errors", "failures")):
            raise RuntimeError("单体集成测试未全部执行通过")


if __name__ == "__main__":
    main()

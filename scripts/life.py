"""本地统一入口。一个 Life 后端和五个独立前端。"""
import argparse
import base64
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import os
import re
from pathlib import Path
import secrets
import shutil
import signal
import socket
import subprocess as sp
import sys
import time
from http.client import HTTPConnection, HTTPException
from xml.etree import ElementTree
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
STATE = ROOT / ".life"
# 从 Life 根目录定位后端，避免启动时依赖调用者的工作目录。
REVIEW = ROOT / "backend/life-review"
TAKEOUT = ROOT / "backend/life-takeout"
FRONTEND = ROOT / "frontend"
WEB = {
    "review-web": (FRONTEND / "apps/review-web", 5173, "dev"),
    "customer": (FRONTEND / "apps/takeout-app", 5174, "dev:h5"),
    "admin": (FRONTEND / "apps/merchant-web", 5175, "dev"),
    "review-admin": (FRONTEND / "apps/review-admin", 5176, "dev"),
    # 骑手使用独立移动端，端口和商家经营页分开。
    "rider": (FRONTEND / "apps/rider-app", 5177, "dev:h5"),
}
MODULES = {
    "takeout": TAKEOUT / "takeout-service/target/takeout-service-1.0-SNAPSHOT.jar",
    "review": REVIEW / "target/life-review-1.0-SNAPSHOT.jar",
}
SERVER = "backend/life-server/target/life-server-1.0-SNAPSHOT.jar"
# 主端口和兼容端口在同一个 Tomcat 中，分别验证菜单、点评数据是否能读到。
API = {
    "takeout": (8080, "/user/category/list"),
    "review": (8081, "/shop-type/list"),
}
COMMON = {"MYSQL_USER", "MYSQL_PASSWORD", "REDIS_PASSWORD"}
REVIEW_KEYS = COMMON | {"EMAIL_HMAC_SECRET", "MAIL_USERNAME", "MAIL_PASSWORD", "MAIL_FROM",
                        "MAIL_HOST", "MAIL_PORT", "MAIL_REPLY_TO"}
# 只向后端传递消息配置，未明确启用时不加载 mq profile。
MQ_KEYS = {"MQ_RABBIT_ENABLED", "MQ_RABBIT_HOST", "MQ_RABBIT_PORT", "MQ_RABBIT_USER",
           "MQ_RABBIT_PASSWORD", "MQ_KAFKA_ENABLED", "MQ_KAFKA_SERVERS"}
TAKEOUT_KEYS = MQ_KEYS | {"EASE2K_ADMIN_SECRET_KEY", "EASE2K_USER_SECRET_KEY",
                "EASE2K_DB_PASSWORD", "EASE2K_DATASOURCE_USERNAME", "REDIS_PASSWORD"}


def config():
    # 后端单独启动和命令行工具共用 Life 全部启动的变量，只读取允许的业务字段。
    xml = ROOT / ".run/Life-start.run.xml"
    values = {}
    if xml.is_file():
        try:
            fields = ElementTree.parse(xml).findall("./configuration/envs/env")
        except ElementTree.ParseError as exc:
            raise ValueError("Life 全部启动配置格式错误，请在 IDEA 中检查环境变量") from exc
        values.update({e.get("name"): e.get("value", "") for e in fields
                       if e.get("name") in REVIEW_KEYS | TAKEOUT_KEYS})
    local = ROOT / ".env"
    if local.exists():
        for n, line in enumerate(local.read_text().splitlines(), 1):
            if not line.strip() or line.lstrip().startswith("#"):
                continue
            key, sep, val = line.partition("=")
            if not sep or key not in REVIEW_KEYS | TAKEOUT_KEYS:
                raise ValueError(f".env 第 {n} 行格式或字段不正确")
            values[key] = val
    values.update({k: os.environ[k] for k in REVIEW_KEYS | TAKEOUT_KEYS if k in os.environ})
    if "MYSQL_PASSWORD" not in values:
        raise ValueError("缺少 MYSQL_PASSWORD，请在 IDEA 的 Life 全部启动环境变量或本机 .env 中配置")
    values.setdefault("EASE2K_DB_PASSWORD", values["MYSQL_PASSWORD"])
    values.setdefault("EASE2K_DATASOURCE_USERNAME", values.get("MYSQL_USER", "root"))
    return values


def local_keys(values):
    # 本地签名密钥只生成一次，重启不使原会话无故失效。
    for key in ("EMAIL_HMAC_SECRET", "EASE2K_ADMIN_SECRET_KEY", "EASE2K_USER_SECRET_KEY"):
        if not values.get(key):
            path = STATE / key
            if not path.exists():
                with path.open("x") as out:
                    out.write(base64.b64encode(secrets.token_bytes(32)).decode())
            values[key] = path.read_text()


def environment(keys=(), values=None):
    # 仅 Life 进程接收业务配置，前端和构建工具不继承密钥。
    env = {k: os.environ[k] for k in ("HOME", "USER", "PATH", "JAVA_HOME", "LANG", "TMPDIR",
                                     "SHELL", "TERM", "LC_ALL") if k in os.environ}
    env.update({k: values[k] for k in keys if k in values})
    return env


MAVEN_RETRY_ARGS = (
    "-B",
    "-ntp",
    "-Daether.connector.http.retryHandler.count=3",
    "-Daether.connector.http.retryHandler.interval=2000",
)


def maven():
    path = shutil.which("mvn")
    if path:
        return path
    candidates = sorted(Path.home().glob(".m2/wrapper/dists/apache-maven-3.9.*/*/bin/mvn"))
    if not candidates:
        raise ValueError("需要 Maven 3.9，请先安装或配置 PATH")
    return str(candidates[-1])


def run(folder, *cmd):
    print(f"[{folder.name}]", *cmd, flush=True)
    # 长时间无响应的构建不能留下 npm 或 Vite 子进程。
    child = sp.Popen(cmd, cwd=folder, env=environment(), start_new_session=True)
    try:
        status = child.wait(timeout=600)
    except BaseException:
        stop({"build": child})
        raise
    if status:
        raise sp.CalledProcessError(status, cmd)


def check_backends():
    # 从两个可执行包核对实际运行版本，避免只对比 POM 时遗漏传递依赖覆盖。
    libraries = ("spring-boot", "spring-webmvc", "spring-data-redis", "mysql-connector-j",
                 "mybatis", "swagger-annotations", "jackson-databind")
    versions = {}
    for name, jar in {**MODULES, "life": ROOT / SERVER}.items():
        with ZipFile(jar) as package:
            names = package.namelist()
        for lib in libraries:
            pattern = re.compile(rf"BOOT-INF/lib/{lib}-(\d+\..+)\.jar")
            # Jackson 2 和 3 的包名空间不同，保留两组实际版本一起比较。
            found = sorted(m[1] for path in names if (m := pattern.fullmatch(path)))
            if not found:
                raise ValueError(f"{name} 缺少运行依赖 {lib}")
            if versions.setdefault(lib, found) != found:
                raise ValueError(f"{lib} 版本不一致，Takeout {versions[lib]}，{name} {found}")
    with ZipFile(ROOT / SERVER) as package:
        libs = [Path(path).name for path in package.namelist() if path.startswith("BOOT-INF/lib/")]
        for module in ("takeout-service", "life-review"):
            if not any(lib.startswith(module + "-") and lib.endswith("-module.jar") for lib in libs):
                raise ValueError(f"Life 缺少业务模块 {module}")
        if sum(lib.startswith("jsqlparser-") for lib in libs) != 1:
            raise ValueError("Life 应仅包含一份 PageHelper SQL 解析器")
    print("后端依赖检查通过，Spring Boot", versions["spring-boot"][0])


def install_frontend():
    # 工作区只安装一次。任一应用依赖或共享包链接缺失时重新安装。
    inputs = [FRONTEND / ".npmrc", FRONTEND / "package-lock.json", FRONTEND / "package.json"]
    for group in ("apps", "packages"):
        inputs.extend(sorted((FRONTEND / group).glob("*/package.json")))
    lock = hashlib.sha256(b"\0".join(path.read_bytes() for path in inputs)).hexdigest()
    stamp = STATE / "frontend.lock"
    binaries = [folder / "node_modules/.bin/tsc" for folder, _, _ in WEB.values()]
    links = [FRONTEND / "node_modules/@life" / pkg.name for pkg in (FRONTEND / "packages").iterdir()
             if pkg.is_dir()]
    if not all(path.exists() for path in binaries + links) or not stamp.exists() or stamp.read_text() != lock:
        run(FRONTEND, "npm", "ci", "--no-audit", "--no-fund")
        stamp.write_text(lock)


def check_frontends():
    # 共享单测先跑，五个独立前端再并行构建，缩短多核机器上的检查时间。
    run(FRONTEND, "npm", "test")

    def build_app(item):
        folder, _, task = item
        if task == "dev:h5":
            run(folder, "npm", "run", "type-check")
            run(folder, "npm", "run", "build:h5")
        else:
            run(folder, "npm", "run", "build")

    with ThreadPoolExecutor(max_workers=3) as pool:
        for future in [pool.submit(build_app, item) for item in WEB.values()]:
            future.result()


def build(check=False, action="start"):
    # 分开启动时只准备本侧依赖，前端不触发 Maven，后端不改 node_modules。
    if action != "backend":
        install_frontend()
    if action == "frontend":
        return
    if check and action == "check-frontend":
        check_frontends()
    elif check:
        # 完整检查并行执行后端 Maven 常规测试与五端前端检查，互不共享写入目录。
        with ThreadPoolExecutor(max_workers=2) as pool:
            frontend_task = pool.submit(check_frontends)
            try:
                run(ROOT, maven(), "-q", *MAVEN_RETRY_ARGS, "verify")
                check_backends()
            except Exception as exc:
                # 后端提前失败时等待前端收尾，并明确标注失败归属，避免被前端构建日志误导。
                raise RuntimeError(f"[backend] 后端构建或校验失败：{exc}") from exc
            try:
                frontend_task.result()
            except Exception as exc:
                raise RuntimeError(f"[frontend] 前端测试或五端构建失败：{exc}") from exc
    else:
        # 开发启动只打包，不跑单测。
        run(ROOT, maven(), "-q", *MAVEN_RETRY_ARGS, "-DskipTests", "package")
        check_backends()
    if check:
        run(ROOT, sys.executable, "-m", "unittest", "discover", "-s", "scripts")
        run(TAKEOUT, sys.executable, "scripts/generate_changelog.py", "--check")


def listening(port):
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=1):
            return True
    except ConnectionRefusedError:
        return False
    except OSError as exc:
        raise RuntimeError(f"无法检查本地端口 {port}，{exc}") from exc


def preflight(action="start"):
    # IDEA 两个配置可以同时运行，不把另一侧已经监听的端口当成冲突。
    backend = action != "frontend"
    frontend = action != "backend"
    apps = (["java"] if backend else []) + (["node", "npm"] if frontend else [])
    for app in apps:
        if not shutil.which(app):
            raise ValueError(f"找不到 {app}")
    if backend:
        print("Maven", maven())
    errors = []
    for port in ((3306, 6379) if backend else ()):
        if not listening(port):
            errors.append(f"请先启动本地 {('MySQL' if port == 3306 else 'Redis')} ({port})")
    ports = {name: port for name, (port, _) in API.items() if backend}
    ports.update({name: port for name, (_, port, _) in WEB.items() if frontend})
    for name, port in ports.items():
        if listening(port):
            errors.append(f"{name} 端口 {port} 已被占用，未停止已有进程")
    if errors:
        raise ValueError("\n".join(errors))


# 只检查本地业务依赖的迁移，不在启动时改表或回填历史订单。
REVIEW_COLUMNS = {
    "shop-owners.sql": {"tb_shop_owner": "shop_id user_id created_at"},
    "merchant-registration.sql": {"tb_merchant_account": "id username password_hash phone",
                                  "tb_shop_submission": "merchant_id"},
    "shop-names.sql": {"tb_shop_name": "name claims"},
    "shop-submissions.sql": {"tb_shop_submission": "id user_id state shop_id reason created_at"},
    # 全部收藏也会关联分类归属表，旧库只有收藏和足迹表时无法加载列表。
    "shop-library.sql": {
        "tb_shop_favorite": "user_id shop_id recorded_at",
        "tb_shop_history": "user_id shop_id recorded_at",
        "tb_shop_favorite_group": "id user_id name",
        "tb_shop_favorite_member": "user_id shop_id group_id",
    },
    "content-moderation.sql": {
        "tb_blog": "hidden",
        "review_moderation_log": "id kind target_id reviewer_id old_status new_status reason created_at",
    },
    "user-governance.sql": {
        "tb_user": "review_banned review_revision",
        "review_user_log": "id user_id revision banned actor_id reason created_at",
        "review_report": "id kind target_id blog_id author_id reporter_id snapshot reason state created_at",
    },
    "cache-invalidation.sql": {"review_cache_invalidation": "id cache_key token_key"},
    "voucher-trade.sql": {
        "tb_voucher": "valid_days",
        "tb_voucher_order": ("shop_id voucher_title pay_amount actual_amount valid_days pay_deadline "
                             "expire_time verify_employee_id cancel_reason refund_reason"),
        "tb_voucher_order_log": ("id order_id action before_status after_status operator_type operator_id "
                                 "amount request_id remark create_time"),
        "tb_voucher_order_outbox": ("id order_id event_type event_key payload status retry_count "
                                    "next_retry_time last_error create_time update_time"),
    },
    "blog-feed.sql": {"blog_feed_outbox": "blog_id fan_id score retry_count next_retry_time"},
    "blog-likes.sql": {
        "tb_blog_like": "id blog_id user_id create_time",
        "blog_like_outbox": "blog_id version pending retry_count next_retry_time",
    },
}
REVIEW_INDEXES = {
    "query-indexes.sql": {
        "tb_voucher": "idx_voucher_shop_status", "tb_voucher_order": "idx_voucher_order_voucher_status",
        "tb_blog_comments": "idx_comments_user_status", "review_moderation_log": "idx_moderation_created_kind",
        "review_report": "idx_report_created idx_report_decided", "tb_blog": "idx_blog_shop_created",
    },
    "blog-feed.sql": {"blog_feed_outbox": "idx_feed_poll"},
    "blog-list-indexes.sql": {"tb_blog": "idx_blog_hot idx_blog_user"},
    "follow-indexes.sql": {"tb_follow": "uk_user_follow idx_follow_user"},
    "voucher-order-migration.sql": {"tb_voucher_order": "uk_user_voucher idx_user_order"},
    "voucher-trade.sql": {
        "tb_voucher_order": "idx_status_pay_deadline idx_status_expire_time idx_shop_status_id",
        "tb_voucher_order_log": "request_id idx_trade_history",
        "tb_voucher_order_outbox": "event_key idx_trade_retry",
    },
    "blog-likes.sql": {"tb_blog_like": "uk_blog_user idx_blog_time", "blog_like_outbox": "idx_outbox_poll"},
    "analytics-indexes.sql": {
        "tb_user": "idx_user_created", "tb_blog": "idx_blog_created_user",
        "tb_blog_comments": "idx_comments_created_user idx_comments_thread",
        "tb_blog_like": "idx_like_created", "tb_follow": "idx_follow_created",
        "tb_voucher_order": "idx_voucher_created_pay", "tb_voucher_order_log": "idx_trade_action_time",
    },
}


TAKEOUT_INDEXES = {
    "refund-appeal-index.sql": {"life_order_refund": "idx_refund_appealed_state_created"},
}


def check_review_schema(values):
    # 双击 start.command 时 PATH 可能没有包含 MySQL 官方安装目录。
    client = shutil.which("mysql") or "/usr/local/mysql/bin/mysql"
    query = """
        SELECT 'column', TABLE_NAME, COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
        UNION
        SELECT 'index', TABLE_NAME, INDEX_NAME FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE()
        UNION
        SELECT 'takeout-index', TABLE_NAME, INDEX_NAME FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA='ease2k_life_takeout'
        UNION
        SELECT 'trigger', EVENT_OBJECT_TABLE, TRIGGER_NAME FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()
    """
    try:
        result = sp.run([client, "--no-defaults", "--protocol=TCP", "-h127.0.0.1", "-P3306",
                         "--ssl-mode=REQUIRED", "--user=" + values.get("MYSQL_USER", "root"),
                         "-NB", "ease2k_life_review"], input=query, text=True, capture_output=True,
                        env=dict(environment(), MYSQL_PWD=values["MYSQL_PASSWORD"]), timeout=8, check=True)
    except (OSError, sp.SubprocessError):
        # MySQL 客户端不是原启动依赖，无法检测时不能误报迁移缺失。
        print("未能检查本地点评库结构，请检查 mysql 客户端、TLS 和登录配置", file=sys.stderr)
        return
    present = set(result.stdout.splitlines())
    errors = []
    # 名称表建好但触发器未全部安装时，平台改名可能绕开查重。
    for action in ("insert", "update", "delete"):
        trigger = "life_shop_name_" + action
        if f"trigger\ttb_shop\t{trigger}" not in present:
            errors.append(f"请核对触发器及查看权限 database/review/shop-names.sql — {trigger}")
    for kind, migrations in (("column", REVIEW_COLUMNS), ("index", REVIEW_INDEXES),
                             ("takeout-index", TAKEOUT_INDEXES)):
        folder = "life" if kind == "takeout-index" else "review"
        for script, tables in migrations.items():
            missing = []
            for table, names in tables.items():
                absent = [name for name in names.split() if f"{kind}\t{table}\t{name}" not in present]
                if absent:
                    missing.append(f"{table} ({', '.join(absent)})")
            if missing:
                detail = f"database/{folder}/{script} — {'、'.join(missing)}"
                if kind == "column":
                    errors.append("缺少表或字段，请核对 " + detail)
                else:
                    # 同等索引可能使用其他名称，提示人工核对，避免重复建索引。
                    print("未找到预期索引名，请核对 " + detail, file=sys.stderr)
    if errors:
        raise ValueError("本地点评库结构不完整，请先备份并核对迁移，勿直接重放脚本。\n" + "\n".join(errors))


def ready(name, port, path):
    conn = HTTPConnection("127.0.0.1", port, timeout=2)
    try:
        # Vite 开发服务器仅对接受 HTML 的请求回退到首页，否则会返回 404。
        accept = "application/json" if name in API else "text/html"
        conn.request("GET", path, headers={"Accept": accept})
        response = conn.getresponse()
        if response.status != 200:
            return False
        if name in API:
            body = json.load(response)
            return isinstance(body, dict) and (body.get("success") is True if name == "review"
                                               else body.get("code") == 1)
        return "text/html" in response.getheader("Content-Type", "")
    except (OSError, HTTPException, ValueError):
        return False
    finally:
        conn.close()


def monitor(children):
    for name, child in children.items():
        if child.poll() is not None:
            raise RuntimeError(f"{name} 已退出，请查看 .life/{name}.log")


def stop(children):
    # 每个服务拥有独立进程组，只处理本次创建的组，包括 npm 启动的子进程。
    groups = {p.pid for p in children.values()}
    for sig in (signal.SIGTERM, signal.SIGKILL):
        for group in list(groups):
            try:
                os.killpg(group, sig)
            except ProcessLookupError:
                groups.discard(group)
        end = time.monotonic() + 8
        for child in children.values():
            try:
                child.wait(timeout=max(0, end - time.monotonic()))
            except sp.TimeoutExpired:
                pass
        # npm 可能先于开发服务器退出，检查整个进程组是否已结束。
        while groups:
            for group in list(groups):
                try:
                    os.killpg(group, 0)
                except ProcessLookupError:
                    groups.discard(group)
            if not groups or time.monotonic() >= end:
                break
            time.sleep(0.1)
        if not groups:
            break


def start(values, action="start"):
    children = {}
    try:
        # 分开运行时停止按钮只清理当前配置创建的进程组。
        phases = {"backend": (API,), "frontend": (WEB,)}.get(action, (API, WEB))
        for phase in phases:
            pending = {}
            if phase is API:
                env = environment(REVIEW_KEYS | TAKEOUT_KEYS, values)
                profiles = "dev,mq" if any(values.get(key, "").lower() == "true"
                                           for key in ("MQ_RABBIT_ENABLED", "MQ_KAFKA_ENABLED")) else "dev"
                cmd = ["java", "-jar", SERVER, "--server.address=127.0.0.1", "--server.port=8080",
                       "--life.legacy-port=8081", f"--spring.profiles.active={profiles}"]
                with (STATE / "life.log").open("w") as log:
                    children["life"] = sp.Popen(cmd, cwd=ROOT, stdout=log, stderr=sp.STDOUT,
                                                env=env, start_new_session=True)
                pending = API.copy()
            else:
                for name, (folder, port, task) in WEB.items():
                    cmd = ["npm", "run", task]
                    if task == "dev":
                        cmd += ["--", "--host", "127.0.0.1", "--port", str(port), "--strictPort"]
                    with (STATE / f"{name}.log").open("w") as log:
                        children[name] = sp.Popen(cmd, cwd=folder, stdout=log, stderr=sp.STDOUT,
                                                  env=environment(), start_new_session=True)
                    pending[name] = (port, "/")
            deadline = time.monotonic() + 120
            while pending:
                monitor(children)
                for name, (port, path) in list(pending.items()):
                    if ready(name, port, path):
                        print(f"已就绪 {name}  http://127.0.0.1:{port}{path}", flush=True)
                        del pending[name]
                if pending and time.monotonic() > deadline:
                    raise RuntimeError(f"{', '.join(pending)} 启动超时，请查看 .life/ 下的 life.log 或前端日志")
                time.sleep(0.5)
        if action != "backend":
            print("测试商铺 http://127.0.0.1:5173/shops/25", flush=True)
        print("按 Ctrl+C 或 IDEA 停止按钮结束本次启动的服务", flush=True)
        while True:
            monitor(children)
            time.sleep(1)
    finally:
        stop(children)


def interrupt(*_):
    raise KeyboardInterrupt


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", nargs="?", default="start",
                        choices=["start", "backend", "frontend", "doctor", "check", "check-frontend"])
    args = parser.parse_args()
    os.umask(0o077)
    STATE.mkdir(exist_ok=True)
    if args.action in ("check", "check-frontend"):
        build(check=True, action=args.action)
        return
    preflight(args.action)
    # 独立运行网页无需数据库和登录密钥。
    values = {} if args.action == "frontend" else config()
    if args.action == "doctor":
        print("本地端口和配置项检查通过，尚未验证数据库登录")
        return
    if args.action != "frontend":
        check_review_schema(values)
        local_keys(values)
    build(action=args.action)
    start(values, args.action)


if __name__ == "__main__":
    for sig in (signal.SIGTERM, signal.SIGHUP):
        signal.signal(sig, interrupt)
    try:
        main()
    except KeyboardInterrupt:
        print("已取消启动或停止本次服务")
    except (ValueError, RuntimeError, OSError, sp.SubprocessError, ElementTree.ParseError) as exc:
        sys.exit(str(exc))

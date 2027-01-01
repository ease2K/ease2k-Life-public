"""仅为单体集成测试创建临时 MySQL 和 Redis，不读取本地业务库配置。"""
import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
from contextlib import ExitStack
import os
from pathlib import Path
import socket
import subprocess
import sys
import tempfile
import time
from xml.etree import ElementTree

from life import ROOT, environment, maven

BATCH_FLAGS = {
    "default": [],
    "seckill": ["--seckill"],
    "voucher-trade": ["--voucher-trade"],
    "blog-likes": ["--blog-likes"],
    "shop-search": ["--shop-search"],
}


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


def start_redis(folder, stack):
    """每轮使用独立空目录和动态端口，退出时只停止本轮进程。"""
    redis_port = port()
    log = Path(folder) / "redis.log"
    redis = subprocess.Popen(["redis-server", "--bind", "127.0.0.1", "--port", str(redis_port),
                              "--save", "", "--appendonly", "no", "--dir", folder, "--logfile", str(log)])
    stack.callback(shutdown, redis)
    deadline = time.monotonic() + 10
    while not log.exists() or "Ready to accept connections" not in log.read_text():
        if redis.poll() is not None or time.monotonic() >= deadline:
            raise RuntimeError("临时 Redis 未能启动")
        time.sleep(0.1)
    if redis.poll() is not None:
        raise RuntimeError("临时 Redis 已退出")
    return redis_port, redis


def check_reconciliation(query):
    """仅在一次性测试库中调用，应用退出后模拟投递超时、丢失回执与业务差异。"""
    from concurrent.futures import ThreadPoolExecutor
    from reconcile import AUDIT, retry_sql

    # 把真实消息的发送时间前移，保留仍在支付等待期内的延时任务。
    query({}, """UPDATE message_outbox SET sent_at=UTC_TIMESTAMP(3)-INTERVAL 10 MINUTE;
                 UPDATE message_outbox SET sent_at=UTC_TIMESTAMP(3)-INTERVAL 25 MINUTE
                 WHERE aggregate_id=(SELECT id FROM life_orders WHERE number='p12-delay');""")
    # lastServing 只写入明细，必须精准识别孤立预占。补齐测试订单后再验证零差异。
    detail = query({}, "SELECT detail_id FROM life_reservation WHERE merchant_id=25 AND order_id=999")
    if not detail.isdigit() or query({}, AUDIT) != f"RESERVATION\t25\t{detail}\tNULL":
        raise RuntimeError("未准确识别并发库存测试的孤立预占：" + query({}, AUDIT)[:500])
    query({}, """SET @life_shop=25;
        INSERT INTO orders(id,number,status,user_id,address_book_id,order_time,amount)
        VALUES(999,'p26-stock',1,1,1,NOW(),15)""")
    baseline = query({}, AUDIT)
    if baseline:
        raise RuntimeError("对账基线存在异常：" + baseline[:500])

    row, message = query({}, """SELECT id,message_id FROM message_outbox
        WHERE message_type='ORDER_COMPLETED' AND payload->>'$.payload.merchantId'='4' LIMIT 1""").split()
    row = int(row)
    retry = retry_sql(4, row, message)
    if query({}, retry) != "0":
        raise RuntimeError("不能重排成功消息")
    query({}, f"""UPDATE message_outbox SET status=4 WHERE id={row};
        UPDATE message_outbox SET status=1,lease_until=UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE
            WHERE message_type='notice.new' LIMIT 1;
        UPDATE message_outbox SET status=3,next_retry_time=UTC_TIMESTAMP(3)-INTERVAL 6 MINUTE
            WHERE message_type='ORDER_PAID' LIMIT 1;
        UPDATE message_outbox SET payload=JSON_SET(payload,'$.payload.merchantId','999')
            WHERE message_type='ORDER_CONFIRMED' LIMIT 1;
        DELETE FROM message_consume_record WHERE consumer_group='life.ease.order.payment.check';
        UPDATE message_consume_record SET message_type='ORDER_PAID'
            WHERE consumer_group='life.order-event-history' AND message_type='ORDER_CANCELLED' LIMIT 1;
        UPDATE order_event_history SET to_status=99 WHERE event_type='ORDER_CREATED' LIMIT 1;
        UPDATE life_coupon SET claimed=claimed+1 WHERE quantity IS NULL LIMIT 1;
        UPDATE life_coupon_claim SET state='AVAILABLE' WHERE order_number IS NOT NULL LIMIT 1;
        UPDATE life_order_refund SET amount=99999999 LIMIT 1;
        INSERT INTO life_reservation VALUES(999999,999999,2,'dish',1,1);
        UPDATE life_orders SET pay_status=0 WHERE number='p12-delivery';""")
    expected = {"SEND_FAILED", "LEASE_EXPIRED", "SEND_OVERDUE", "INVALID_ROUTE", "MISSING_RECEIPT",
                "RECEIPT_MISMATCH", "HISTORY_MISMATCH", "COUPON_COUNT", "COUPON_STATE", "REFUND", "RESERVATION", "ORDER_PAYMENT"}
    actual = {line.split("\t")[0] for line in query({}, AUDIT).splitlines()}
    if actual != expected:
        raise RuntimeError(f"对账异常类别与预期不符：{actual ^ expected}")
    # 错店拒绝，原店仅能重排一次，重排后不能改变消息编号。
    if query({}, retry_sql(2, row, message)) != "0":
        raise RuntimeError("重排门店保护失效")
    query({}, f"UPDATE message_outbox SET last_error='INVALID_MESSAGE' WHERE id={row}")
    if query({}, retry) != "0":
        raise RuntimeError("不可重排非法消息")
    query({}, f"UPDATE message_outbox SET last_error='TimeoutException' WHERE id={row}")
    with ThreadPoolExecutor(max_workers=2) as pool:
        attempts = [pool.submit(query, {}, retry) for _ in range(2)]
        if sorted(task.result(timeout=10) for task in attempts) != ["0", "1"]:
            raise RuntimeError("并发重排未满足单次更新约束")
    if query({}, f"SELECT message_id FROM message_outbox WHERE id={row} AND status=0") != message:
        raise RuntimeError("重排未保留原消息编号")
    print("消息与业务对账、单条重排验证通过")


def verify_report(report, previous, minimum, required=()):
    """聚合构建允许上游没有匹配测试，目标模块必须产生本轮完整的 Surefire 报告。"""
    if not report.is_file() or report.stat().st_mtime_ns == previous:
        raise RuntimeError(f"缺少本轮报告：{report.name}")
    suite = ElementTree.parse(report).getroot()
    cases = suite.findall("testcase")
    count = int(suite.get("tests", 0))
    missing = set(required) - {case.get("name") for case in cases}
    if (count < minimum or len(cases) != count or missing or
            any(int(suite.get(key, -1)) != 0 for key in ("skipped", "errors", "failures"))):
        raise RuntimeError(f"{report.name} 未全部通过：{suite.attrib}，至少 {minimum} 项，缺少 {sorted(missing)}")
    print(f"{report.name} 本轮通过 {count} 项", flush=True)


def maven_test_command(module, extra_args, *, compiled=False, report_suffix=None):
    """构造测试命令；已预先安装本地模块时跳过上游重编译并用后缀隔离 Surefire 报告。"""
    if compiled:
        # dependency:properties 用于解析 pom.xml 中的 Mockito javaagent 路径，只读无写盘竞争。
        cmd = [maven(), "-B", "-ntp", "-pl", module, "dependency:properties", "surefire:test"]
        if report_suffix:
            cmd.append(f"-Dsurefire.reportNameSuffix={report_suffix}")
        return cmd + list(extra_args)
    return [maven(), "-B", "-ntp", "-pl", module, "-am", "test", *extra_args]


def report_file(module, class_name, report_suffix=None):
    suffix = f"-{report_suffix}" if report_suffix else ""
    return ROOT / module / f"target/surefire-reports/TEST-com.ease2k.life.{class_name}{suffix}.xml"


def check_review(mysql_port, redis_port, selection, expected, *, compiled=False, report_suffix=None):
    """向点评模块传入临时端口，分别核对每个测试类，避免只运行了其中一部分。"""
    files = {report_file("backend/life-review", name, report_suffix): spec for name, spec in expected.items()}
    previous = {file: file.stat().st_mtime_ns if file.exists() else None for file in files}
    extra = [f"-Dtest={selection}", "-Dsurefire.failIfNoSpecifiedTests=false",
             f"-Dsale.test.port={mysql_port}", f"-Dcache.test.port={redis_port}"]
    subprocess.run(maven_test_command("backend/life-review", extra, compiled=compiled, report_suffix=report_suffix),
                   cwd=ROOT, env=environment(), check=True)
    for file, (minimum, required) in files.items():
        verify_report(file, previous[file], minimum, required)


def check_seckill(mysql_port, redis_port, *, compiled=False, report_suffix=None):
    # 逐项核对关键场景，新增测试不能掩盖原有并发、重放或补偿用例缺失。
    required = {"newOrderWakesBlockedConsumer", "concurrent", "boundaries", "replay",
                "replayAfterLastSale", "duplicateInsertRollsBack", "compensation", "regularPurchase",
                "contentionLeavesOrderPending", "recovery", "endpoints"}
    check_review(mysql_port, redis_port, "SeckillIntegrationTest",
                 {"marketing.service.impl.SeckillIntegrationTest": (len(required), required)},
                 compiled=compiled, report_suffix=report_suffix)


def check_blog_likes(mysql_port, redis_port, redis, query, *, compiled=False, report_suffix=None):
    """只使用本轮临时实例，验证旧榜导入、正常读写及缓存离线降级。"""
    query({}, "UPDATE tb_blog SET liked=99 WHERE id=23", True)
    subprocess.run(["redis-cli", "-e", "-p", str(redis_port), "ZADD", "blog:liked:23",
                    "1700000000000001", "6", "1700000000000002", "1"], check=True)
    script = subprocess.check_output([sys.executable, str(ROOT / "scripts/export_blog_likes.py"),
                                      "--port", str(redis_port), "--db", "0"], text=True)
    for _ in range(2):
        query({}, script, True)
    if (query({}, "SELECT liked FROM tb_blog WHERE id=23", True) != "99" or
            query({}, "SELECT GROUP_CONCAT(user_id ORDER BY create_time,id) FROM tb_blog_like WHERE blog_id=23",
                  True) != "6,1" or
            query({}, "SELECT COUNT(*) FROM blog_like_outbox WHERE blog_id=23 AND pending=1", True) != "1"):
        raise RuntimeError("旧点赞迁移破坏了计数、榜单顺序或预热任务")

    # 混合请求和计数回滚是点赞死锁修复的回归场景，不能只核对总数。
    required = ("rejectedSubmission", "cachedBodyVisibility", "concurrentLikes", "concurrentToggles", "mixedLikeRequests",
                "failedAdjustmentRollsBackRemoval", "databaseFallback",
                "followAndDeliver", "followWithoutUserLock", "followReplayPreservesRecord", "feedBatches",
                "rollbackKeepsInbox", "replayKeepsFeedOrder", "feedOutboxRecovery",
                "mixedFollowRequests", "followLockUntilCompletion", "scrollTies", "hotBlogTiesAcrossPages")
    check_review(mysql_port, redis_port, "BlogControllerTest,BlogIntegrationTest",
                 {"review.BlogControllerTest": (2, ()),
                  "review.BlogIntegrationTest": (28, required)},
                 compiled=compiled, report_suffix=f"{report_suffix}-main" if report_suffix else None)
    # 关闭真实 Redis，确保重启前的审核事务仍提交并留下可恢复的粉丝快照。
    shutdown(redis)
    query({}, "INSERT INTO tb_follow(user_id,follow_user_id) VALUES(987660,1)", True)
    fallback = {"review.BlogIntegrationTest": (1, ("databaseFallback",))}
    check_review(mysql_port, redis_port, "BlogIntegrationTest#databaseFallback", fallback,
                 compiled=compiled, report_suffix=f"{report_suffix}-fallback" if report_suffix else None)
    row = query({}, "SELECT f.blog_id,f.score,f.retry_count,b.hidden FROM blog_feed_outbox f "
                    "JOIN tb_blog b ON b.id=f.blog_id WHERE f.fan_id=987660", True).split()
    if len(row) != 4 or row[2:] != ["1", "0"]:
        raise RuntimeError("Redis 停机后审核未提交或缺少唯一的待重试动态")
    # 修改关注关系后换用全新 Redis 和 JVM，必须仍能投递原任务并保留审核时间。
    query({}, "DELETE FROM tb_follow WHERE user_id=987660 AND follow_user_id=1", True)
    with tempfile.TemporaryDirectory() as folder, ExitStack() as stack:
        recovered_port, _ = start_redis(folder, stack)
        check_review(mysql_port, recovered_port, "BlogFeedSchedulingTest",
                     {"review.BlogFeedSchedulingTest": (1, ("scheduledDelivery",))},
                     compiled=compiled, report_suffix=f"{report_suffix}-recovery" if report_suffix else None)
        score = subprocess.check_output(["redis-cli", "-e", "-p", str(recovered_port), "ZSCORE",
                                         "feed:987660", row[0]], text=True).strip()
        if score != row[1] or query({}, "SELECT COUNT(*) FROM blog_feed_outbox WHERE fan_id=987660", True) != "0":
            raise RuntimeError("重启后未能按审核快照恢复动态并确认任务")
        print("Redis 停机、应用重启与关注动态补投验证通过")


def run_batch(suites, *, compiled=False, workers=2):
    """并行执行多组独立临时实例测试，每组各自隔离目录、端口和 Surefire 报告。"""
    if not compiled:
        raise ValueError("--batch 需要配合 --compiled，避免并发 Maven 编译互相覆盖 target 目录")
    script = str(Path(__file__).resolve())

    def execute(name):
        started = time.monotonic()
        cmd = [sys.executable, script, "--compiled", *BATCH_FLAGS[name]]
        result = subprocess.run(cmd, cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        return name, result.returncode, time.monotonic() - started, result.stdout

    failures = []
    with ThreadPoolExecutor(max_workers=max(1, workers)) as pool:
        futures = [pool.submit(execute, name) for name in suites]
        for future in as_completed(futures):
            name, code, elapsed, output = future.result()
            status = "通过" if code == 0 else f"失败 (exit {code})"
            print(f"\n=== check_monolith [{name}] {status} ({elapsed:.1f}s) ===", flush=True)
            if output:
                print(output.rstrip(), flush=True)
            if code != 0:
                failures.append(name)
    if failures:
        raise SystemExit("以下隔离集成测试失败：" + ", ".join(sorted(failures)))


def main():
    parser = argparse.ArgumentParser()
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--load", nargs="?", const="local", choices=("local", "redis"),
                       help="独立运行 HTTP 压测，默认开启本地菜单缓存，redis 组关闭本地缓存")
    modes.add_argument("--analytics-load", nargs="?", const="indexed", choices=("baseline", "indexed", "reports", "cache"), help="在一次性双库验证统计和评论查询性能")
    modes.add_argument("--blog-likes", action="store_true", help="在临时库验证点赞迁移、并发与 Redis 停机降级")
    modes.add_argument("--query-load", action="store_true", help="在临时库对照列表与缓存失效查询")
    modes.add_argument("--shop-search", action="store_true", help="在临时库验证商铺搜索、推荐排序与城市筛选")
    modes.add_argument("--voucher-trade", action="store_true", help="验证到店券交易与库存补偿")
    modes.add_argument("--seckill", action="store_true", help="在临时库验证秒杀并发、重放、补偿和恢复")
    modes.add_argument("--mq", action="store_true", help="用临时 Docker 容器联调 RabbitMQ 与 Kafka")
    modes.add_argument("--batch", nargs="+", choices=tuple(BATCH_FLAGS),
                       help="配合 --compiled 并行运行多组独立隔离测试")
    parser.add_argument("--compiled", action="store_true",
                        help="复用已编译安装的模块产物并隔离 Surefire 报告目录")
    parser.add_argument("--workers", type=int, default=2, help="--batch 并行度，默认 2")
    parser.add_argument("--diagnose", action="store_true", help="配合 --load 采样慢请求、连接池及行锁")
    parser.add_argument("--pool-size", type=int, choices=(10, 32), help="仅在诊断时对照外卖连接池大小")
    warmup = parser.add_mutually_exclusive_group()
    warmup.add_argument("--prime-driver", action="store_true", help="仅在临时库通过 JDBC 触发一次业务 SQLSTATE")
    warmup.add_argument("--prime-translator", action="store_true", help="仅预先加载 MyBatis 异常翻译器")
    warmup.add_argument("--prime-shortage", action="store_true", help="诊断时先执行一次真实缺货回滚")
    parser.add_argument("--cart-size", type=int, choices=(1, 20, 100), help="每人购买的不同菜品数，需诊断模式")
    args = parser.parse_args()
    if args.cart_size and not args.diagnose:
        parser.error("--cart-size 需要 --load --diagnose")
    if (args.pool_size or args.prime_shortage or args.prime_translator or args.prime_driver) and not args.diagnose:
        parser.error("连接池和预热对照需要 --diagnose")
    if args.diagnose and not args.load:
        parser.error("--diagnose 只适用于 --load")
    if args.batch:
        run_batch(args.batch, compiled=args.compiled, workers=args.workers)
        return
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
                          ("review_sale_test", "database/review/shop-owners.sql"),
                          ("review_sale_test", "database/review/shop-submissions.sql"),
                          ("review_sale_test", "database/review/merchant-registration.sql"),
                          ("review_sale_test", "database/review/shop-names.sql"),
                          ("review_sale_test", "database/review/shop-library.sql"),
                          ("review_sale_test", "database/review/content-moderation.sql"),
                          ("review_sale_test", "database/review/user-governance.sql"),
                          ("review_sale_test", "database/review/blog-likes.sql"),
                          ("review_sale_test", "database/review/blog-feed.sql"),
                          ("review_sale_test", "database/review/cache-invalidation.sql"),
                          ("review_sale_test", "database/review/blog-list-indexes.sql"),
                          ("review_sale_test", "database/review/voucher-trade.sql"),
                          ("p3_test", "database/takeout/schema.sql"), ("p3_test", "database/takeout/seed.sql"),
                          ("p3_test", "database/life/merchants.sql"),
                          ("p3_test", "database/life/demo.sql"),
                          ("p3_test", "database/life/coupons.sql"),
                          ("p3_test", "database/life/account-security.sql"),
                          ("p3_test", "database/life/order-reviews.sql"),
                          ("p3_test", "database/life/campaigns.sql"),
                          ("p3_test", "database/life/order-refunds.sql"),
                          ("p3_test", "database/life/merchant-applications.sql"),
                          ("p3_test", "database/life/rider-dispatch.sql")]:
            # 查询压测先测旧结构的点赞写入，再在同一实例执行索引迁移。
            if args.query_load and sql.endswith("/blog-list-indexes.sql"):
                continue
            # 迁移前插入关联正常和已孤立的两张旧单，验证升级不会启动历史库存回补。
            if args.voucher_trade and sql.endswith("/voucher-trade.sql"):
                subprocess.run(client + [name, "-e", "INSERT INTO tb_voucher_order(id,user_id,voucher_id) "
                                "VALUES(371,371,1),(372,372,999999)"], check=True)
            with (ROOT / sql).open("rb") as source:
                subprocess.run(client + [name], stdin=source, check=True)

        # 普通集成测试使用最新结构。压测先导入相同数据，再模拟已有库升级。
        def apply_indexes():
            for name, folder, extra in (("review_sale_test", "review", "query-indexes.sql"),
                                        ("p3_test", "life", "refund-appeal-index.sql")):
                for script in ("analytics-indexes.sql", extra):
                    with (ROOT / "database" / folder / script).open("rb") as source:
                        subprocess.run(client + [name], stdin=source, check=True)

        if not args.analytics_load:
            apply_indexes()

        # 在临时库验证开通脚本，保持业务测试固定的两家门店。
        from unittest.mock import patch
        import add_merchant

        def isolated_sql(values, sql, review=False):
            name = "review_sale_test" if review else "p3_test"
            return subprocess.check_output(client + ["-NB", name], input=sql, text=True).strip()

        if args.query_load:
            from query_benchmark import benchmark
            benchmark(isolated_sql, (ROOT / "database/review/blog-list-indexes.sql").read_text())
            return

        with patch.object(add_merchant, "mysql", isolated_sql):
            platform = add_merchant.bootstrap_platform({}, temp)
            if platform.stat().st_mode & 0o077 or isolated_sql({}, "SELECT permission_mask FROM life_employee WHERE username='life_platform'") != "32":
                raise RuntimeError("平台角色或文件权限错误")
            output = add_merchant.register(3, "test_shop3", {}, temp)
            if output.stat().st_mode & 0o077 or isolated_sql({}, "SELECT merchant_id FROM life_employee WHERE permission_mask=95 AND username='test_shop3'") != "3":
                raise RuntimeError("新商户的账号归属或文件权限错误")
            isolated_sql({}, "DELETE FROM life_employee WHERE username='test_shop3'; DELETE FROM life_merchant WHERE shop_id=3")

        if args.cart_size and args.cart_size > 1:
            # 在临时库为 2 号店准备不同商品，每种限量十份，保留豆浆作为未售罄对照。
            rows = ",".join(f"({1000+i},@category,'压测菜{i}',1,1)" for i in range(1, args.cart_size))
            isolated_sql({}, "SET @life_shop=2; SET @category=(SELECT category_id FROM dish WHERE id=3); "
                         "INSERT INTO dish(id,category_id,name,price,status) VALUES " + rows +
                         "; UPDATE life_stock SET available=10 WHERE merchant_id=2 AND kind='dish' AND product_id>1000")
        redis_port, redis = start_redis(folder, stack)
        if database.poll() is not None or redis.poll() is not None:
            raise RuntimeError("临时服务已退出，取消测试")
        report_suffix = f"ci-{os.getpid()}" if args.compiled else None
        if args.shop_search:
            # 同时验证关键词查询的依赖边界和真实商铺分页，避免只跑到模拟查询。
            check_review(mysql_port, redis_port, "ShopCityTest,TakeoutIntegrationTest,ShopGeoIntegrationTest",
                         {"review.ShopCityTest": (3, ("searchByCityAndName", "filterByCityAndType", "ignoreBlankCity")),
                          "review.ShopGeoIntegrationTest": (7, ("nearbyPages", "fallback", "syncAfterCommit",
                                                                "invalidMemberRecovery", "missingIndexRecovery",
                                                                "staleCoordinates", "replayOnAnotherInstance")),
                          "review.TakeoutIntegrationTest": (3, ("featuredRestaurant", "singleShop", "cachedTypes"))},
                         compiled=args.compiled, report_suffix=report_suffix)
            return
        if args.voucher_trade:
            old = isolated_sql({}, "SELECT id,status+0,IFNULL(shop_id,0),pay_deadline IS NULL "
                                  "FROM tb_voucher_order WHERE id IN (371,372) ORDER BY id", True)
            if old != "371\t1\t1\t1\n372\t1\t0\t1":
                raise RuntimeError("旧到店券迁移未保留状态或误设置期限")
            required = {"paymentAndTimeout", "refundRecovery", "replayRelease", "verifyOnce",
                        "concurrentTrade", "competingActions", "retryAfterRedisError",
                        "concurrentPurchase", "concurrentWorkers"}
            check_review(mysql_port, redis_port, "VoucherTradeIntegrationTest",
                         {"marketing.service.impl.VoucherTradeIntegrationTest": (len(required), required)},
                         compiled=args.compiled, report_suffix=f"{report_suffix}-main" if report_suffix else None)
            # 第二轮关闭本次临时 Redis，只检查调度与持久化，不依赖登录缓存。
            event = ("SELECT b.status,b.retry_count FROM tb_voucher_order_outbox b JOIN tb_voucher_order o "
                     "ON o.id=b.order_id WHERE o.user_id=540 ORDER BY b.id DESC LIMIT 1")
            if isolated_sql({}, event, True) != "DONE\t0":
                raise RuntimeError("在线库存回补未正常完成")
            shutdown(redis)
            check_review(mysql_port, redis_port, "VoucherTradeIntegrationTest#concurrentWorkers",
                         {"marketing.service.impl.VoucherTradeIntegrationTest": (1, ("concurrentWorkers",))},
                         compiled=args.compiled, report_suffix=f"{report_suffix}-offline" if report_suffix else None)
            if isolated_sql({}, event, True) != "PENDING\t1":
                raise RuntimeError("停缓存后未留下唯一的待重试事件")
            return
        if args.seckill:
            check_seckill(mysql_port, redis_port, compiled=args.compiled, report_suffix=report_suffix)
            return
        if args.blog_likes:
            check_blog_likes(mysql_port, redis_port, redis, isolated_sql,
                             compiled=args.compiled, report_suffix=report_suffix)
            return
        # 压测使用全新数据，避免其他场景的订单、库存或缓存干扰计数。
        test = "LifeLoadTest" if args.load else "LifeIntegrationTest"
        report = report_file("backend/life-server", f"server.{test}", report_suffix)
        previous = report.stat().st_mtime_ns if report.exists() else None
        env = environment()
        if args.mq:
            from isolated_mq import brokers
            env.update(brokers(stack, port))
        diagnostic = []
        if args.analytics_load:
            isolated_sql({}, (ROOT / "scripts/analytics_load.sql").read_text(), True)
            if args.analytics_load in ("indexed", "reports", "cache"):
                apply_indexes()
                # 只读本次临时实例的统计页，估算二级索引空间成本。
                print(isolated_sql({}, """
                    SELECT database_name, table_name, index_name,
                           ROUND(stat_value * @@innodb_page_size / 1048576, 2) AS size_mib
                    FROM mysql.innodb_index_stats
                    WHERE database_name IN ('review_sale_test','p3_test') AND stat_name='size'
                      AND table_name IN ('tb_user','tb_blog','tb_blog_comments','tb_blog_like','tb_follow',
                                         'tb_voucher_order','tb_voucher_order_log','life_merchant_application')
                      AND index_name <> 'PRIMARY' ORDER BY table_name,index_name
                """), flush=True)
            if args.analytics_load in ("reports", "cache"):
                isolated_sql({}, (ROOT / "scripts/analytics_buyers.sql").read_text(), True)
                diagnostic.append(f"-Dlife.test.analytics-{args.analytics_load}=true")
            else:
                diagnostic.append("-Dlife.test.analytics-load=true")
            test += "#analyticsPlans"
        if args.diagnose:
            diagnostic.append("-Dlife.test.diagnose=true")
            if args.cart_size:
                diagnostic.append(f"-Dlife.test.cart-size={args.cart_size}")
            if args.pool_size:
                diagnostic.append(f"-Dspring.datasource.hikari.maximum-pool-size={args.pool_size}")
            if args.prime_driver:
                diagnostic.append("-Dlife.test.prime-driver=true")
            if args.prime_translator:
                diagnostic.append("-Dlife.test.prime-translator=true")
            if args.prime_shortage:
                diagnostic.append("-Dlife.test.prime-shortage=true")
        extra = [
            *([f"-Dlife.test.load={args.load}", f"-Dtakeout.cache.local.enabled={str(args.load == 'local').lower()}"]
              if args.load else []),
            *diagnostic,
            f"-Dtest={test}", "-Dsurefire.failIfNoSpecifiedTests=false",
            "-Dlife.test.profiles=dev,mq" if args.mq else "-Dlife.test.profiles=dev",
            f"-Dlife.test.mysql={mysql_port}", f"-Dlife.test.redis={redis_port}",
        ]
        subprocess.run(maven_test_command("backend/life-server", extra,
                                          compiled=args.compiled, report_suffix=report_suffix),
                       cwd=ROOT, env=env, check=True)
        if args.analytics_load:
            verify_report(report, previous, 1, ("analyticsPlans(SqlSessionFactory, SqlSessionFactory)",))
            return
        verify_report(report, previous, 1 if args.load else 36, () if args.load else (
            "independentMerchantRegistration", "shopNameReservation", "voucherTrade(DataSource)", "analytics", "analyticsLease", "analyticsRecovery", "analyticsPlans(SqlSessionFactory, SqlSessionFactory)"))
        if args.mq:
            check_reconciliation(isolated_sql)


if __name__ == "__main__":
    main()

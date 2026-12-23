"""在一次性回环 Redis 上运行点评缓存回归与商铺并发压测。"""
from pathlib import Path
import subprocess
import tempfile
import time
from xml.etree import ElementTree

from check_monolith import port, shutdown
from life import ROOT, environment, maven


def main():
    with tempfile.TemporaryDirectory() as folder:
        number = port()
        log = Path(folder) / "redis.log"
        redis = subprocess.Popen(["redis-server", "--bind", "127.0.0.1", "--port", str(number),
                                  "--save", "", "--appendonly", "no", "--dir", folder, "--logfile", str(log)])
        try:
            deadline = time.monotonic() + 10
            while not log.exists() or "Ready to accept connections" not in log.read_text():
                if redis.poll() is not None or time.monotonic() >= deadline:
                    raise RuntimeError("临时 Redis 未能启动")
                time.sleep(0.1)
            # 聚合构建允许上游没有匹配测试，逐项检查本轮报告，避免误用上次结果。
            tests = ["CacheClientTest", "CacheRedisTest"]
            reports = ROOT / "backend/life-review/target/surefire-reports"
            files = [reports / f"TEST-com.ease2k.life.review.cache.{name}.xml" for name in tests]
            previous = [file.stat().st_mtime_ns if file.exists() else None for file in files]
            subprocess.run([maven(), "-B", "-ntp", "-pl", "backend/life-review", "-am", "test",
                            "-Dtest=" + ",".join(tests), "-Dsurefire.failIfNoSpecifiedTests=false",
                            f"-Dcache.test.port={number}"],
                           cwd=ROOT, env=environment(), check=True)
            for file, stamp in zip(files, previous):
                if not file.exists() or file.stat().st_mtime_ns == stamp:
                    raise RuntimeError(f"缺少本轮报告 {file.name}")
                suite = ElementTree.parse(file).getroot()
                if not int(suite.get("tests", 0)) or any(int(suite.get(k, 0)) for k in ("skipped", "errors", "failures")):
                    raise RuntimeError(f"缓存测试未全部通过 {file.name}")
            if ElementTree.parse(files[-1]).find("testcase[@name='shopBurst']") is None:
                raise RuntimeError("未执行商铺并发压测")
        finally:
            shutdown(redis)


if __name__ == "__main__":
    main()

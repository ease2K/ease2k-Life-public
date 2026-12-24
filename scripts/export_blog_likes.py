"""离线读取旧版点赞 ZSet，输出供空明细表导入的 SQL，不改 Redis 或历史总数。"""
import argparse
from datetime import datetime, timedelta
from decimal import Decimal
import re
import subprocess


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, required=True)
    parser.add_argument("--db", type=int, required=True)
    args = parser.parse_args()

    def redis(*command):
        return subprocess.check_output(
            ["redis-cli", "-e", "--raw", "-h", "127.0.0.1", "-p", str(args.port),
             "-n", str(args.db), *command], text=True).splitlines()

    print("START TRANSACTION;")
    for key in redis("--scan", "--pattern", "blog:liked:*"):
        match = re.fullmatch(r"blog:liked:([1-9][0-9]*)", key)
        if not match:
            raise ValueError("遇到非旧版点赞键，请检查源库")
        blog = int(match[1])
        # 按旧榜顺序插入，同分时由自增 ID 保留原顺序。
        for start in range(0, int(redis("ZCARD", key)[0]), 500):
            data = redis("ZRANGE", key, str(start), str(start + 499), "WITHSCORES")
            for member, score in zip(data[::2], data[1::2], strict=True):
                user = int(member)
                micros = int(Decimal(score))
                if user <= 0 or micros <= 0:
                    raise ValueError("无效的用户或点赞时间")
                # 兼容早期毫秒与当前微秒分值，统一以 UTC 保存。
                if micros < 10**14:
                    micros *= 1000
                instant = datetime(1970, 1, 1) + timedelta(microseconds=micros)
                print("INSERT INTO tb_blog_like(blog_id,user_id,create_time) "
                      f"SELECT id,{user},'{instant}' FROM tb_blog WHERE id={blog} "
                      "ON DUPLICATE KEY UPDATE user_id=tb_blog_like.user_id;")
    # 导入的笔记也走首次异步预热，重复导入不重置已有任务。
    print("INSERT INTO blog_like_outbox(blog_id,version,next_retry_time) "
          "SELECT b.blog_id,UUID(),UTC_TIMESTAMP(6) FROM (SELECT DISTINCT blog_id FROM tb_blog_like) b "
          "WHERE NOT EXISTS (SELECT 1 FROM blog_like_outbox o WHERE o.blog_id=b.blog_id);")
    print("COMMIT;")


if __name__ == "__main__":
    main()

"""只为单体联调启动一次性消息服务，不复用业务队列或宿主机数据卷。"""
import os
import secrets
import subprocess
import time


def brokers(stack, port):
    """使用项目已有镜像和随机回环端口，退出时只停止本轮创建的容器。"""
    def start(image, external, internal, values):
        cmd = ["docker", "run", "--rm", "--pull=never", "-d", "--hostname", f"life-{internal}", "-p", f"127.0.0.1:{external}:{internal}"]
        for name in values:
            cmd.extend(["-e", name])
        # 临时口令通过环境传递，不进入命令行或异常输出。
        container = subprocess.check_output(cmd + [image], text=True, env={**os.environ, **values}).strip()
        # 容器提前失败时 --rm 会自动清理，不能用清理异常掩盖启动错误。
        stack.callback(subprocess.run, ["docker", "stop", "-t", "5", container],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return container

    rabbit_port = port()
    password = secrets.token_urlsafe(24)
    rabbit = start("rabbitmq:4.2.4-management", rabbit_port, 5672, {
        "RABBITMQ_DEFAULT_USER": "life_test", "RABBITMQ_DEFAULT_PASS": password,
    })
    kafka_port = port()
    kafka = start("apache/kafka:4.1.1", kafka_port, 9092, {
        "KAFKA_NODE_ID": "1", "KAFKA_PROCESS_ROLES": "broker,controller",
        "KAFKA_LISTENERS": "HOST://:9092,INTERNAL://:29092,CONTROLLER://:9093",
        "KAFKA_ADVERTISED_LISTENERS": f"HOST://127.0.0.1:{kafka_port},INTERNAL://localhost:29092",
        "KAFKA_LISTENER_SECURITY_PROTOCOL_MAP": "HOST:PLAINTEXT,INTERNAL:PLAINTEXT,CONTROLLER:PLAINTEXT",
        "KAFKA_INTER_BROKER_LISTENER_NAME": "INTERNAL", "KAFKA_CONTROLLER_LISTENER_NAMES": "CONTROLLER",
        "KAFKA_CONTROLLER_QUORUM_VOTERS": "1@localhost:9093", "KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR": "1",
        "KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR": "1", "KAFKA_TRANSACTION_STATE_LOG_MIN_ISR": "1",
    })
    # 避免在 RabbitMQ 首次创建 Erlang Cookie 时并发执行诊断命令。
    for service, ready in [(rabbit, "Server startup complete"), (kafka, "Kafka Server started")]:
        deadline = time.monotonic() + 90
        while ready not in subprocess.check_output(["docker", "logs", "--tail", "150", service],
                                                   stderr=subprocess.STDOUT, text=True, timeout=10):
            if time.monotonic() >= deadline:
                raise RuntimeError("临时消息服务未就绪")
            time.sleep(1)
    return {"MQ_RABBIT_ENABLED": "true", "MQ_RABBIT_PORT": str(rabbit_port), "MQ_RABBIT_USER": "life_test",
            "MQ_RABBIT_PASSWORD": password, "MQ_KAFKA_ENABLED": "true",
            "MQ_KAFKA_SERVERS": f"127.0.0.1:{kafka_port}"}

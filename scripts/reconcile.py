"""本机 Life 外卖库对账。默认只读，仅显式指定门店、发件箱行和消息编号时重排失败消息。"""
import argparse
import re

from add_merchant import mysql
from life import config

# 复用同一份路由约束，禁止错店、旧版独立库和正文编号不符的消息重新入队。
VALID = """
    o.id IS NOT NULL AND m.aggregate_id=CAST(o.id AS CHAR)
    AND m.payload->>'$.aggregateType'='ORDER'
    AND m.payload->>'$.aggregateId'=m.aggregate_id
    AND m.payload->>'$.messageId'=m.message_id AND m.payload->>'$.eventId'=m.event_id
    AND m.payload->>'$.messageType'=m.message_type
    AND m.payload->>'$.payload.merchantId'=CAST(o.merchant_id AS CHAR)
    AND JSON_TYPE(m.payload->'$.payload.merchantId')='STRING'
    AND ((m.destination_type='KAFKA' AND m.destination='life.order-events'
          AND m.routing_key=m.aggregate_id AND m.message_type IN
          ('ORDER_CREATED','ORDER_PAID','ORDER_CONFIRMED','ORDER_DELIVERING',
           'ORDER_COMPLETED','ORDER_CANCELLED','ORDER_REJECTED'))
      OR (m.destination_type='RABBITMQ' AND m.destination='life.ease.order'
          AND m.routing_key=m.message_type AND m.message_type IN ('notice.new','notice.reminder','payment.delay')))
"""

# 同一快照内核对发件箱和业务表。支付检查预留完整延迟窗口，统计组只写 Redis。
AUDIT = f"""
START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY;
WITH delivery AS (
    SELECT m.id, o.merchant_id, m.message_id,
        CASE
            WHEN NOT COALESCE(({VALID}), FALSE) THEN 'INVALID_ROUTE'
            WHEN m.status=4 THEN 'SEND_FAILED'
            WHEN m.status=1 AND (m.lease_until IS NULL OR m.lease_until<=UTC_TIMESTAMP(3)) THEN 'LEASE_EXPIRED'
            WHEN m.status IN (0,3) AND m.next_retry_time<UTC_TIMESTAMP(3)-INTERVAL 5 MINUTE THEN 'SEND_OVERDUE'
            WHEN m.status=2 AND (m.sent_at IS NULL OR m.sent_at<TIMESTAMPADD(MINUTE,
                    IF(m.message_type='payment.delay',-20,-5),UTC_TIMESTAMP(3))) THEN
                CASE WHEN r.id IS NULL THEN 'MISSING_RECEIPT'
                     WHEN r.message_type<>m.message_type THEN 'RECEIPT_MISMATCH'
                     WHEN m.destination_type='KAFKA' AND (h.id IS NULL OR h.order_id<>o.id
                       OR h.event_type<>m.message_type OR NOT (h.payload <=> m.payload->'$.payload')
                       OR NOT (h.to_status <=> m.payload->>'$.payload.toStatus')) THEN 'HISTORY_MISMATCH'
                END
        END AS issue
    FROM message_outbox m LEFT JOIN life_orders o ON o.id=CAST(m.aggregate_id AS UNSIGNED)
    LEFT JOIN message_consume_record r ON r.message_id=m.message_id AND r.consumer_group=
        IF(m.destination_type='KAFKA','life.order-event-history',
            CONCAT('life.ease.order.',IF(m.message_type='payment.delay','payment.check',m.message_type)))
    LEFT JOIN order_event_history h ON h.event_id=m.event_id
)
SELECT issue,merchant_id,id AS record_id,message_id FROM delivery WHERE issue IS NOT NULL
UNION ALL
SELECT 'ORDER_PAYMENT',merchant_id,id,NULL FROM life_orders
WHERE amount<0 OR status NOT BETWEEN 1 AND 6 OR (status=1 AND pay_status<>0)
   OR (status BETWEEN 2 AND 5 AND pay_status<>1) OR (status=6 AND pay_status NOT IN (0,2))
UNION ALL
SELECT 'REFUND',f.merchant_id,f.order_id,NULL FROM life_order_refund f
LEFT JOIN life_orders o ON o.id=f.order_id
WHERE o.id IS NULL OR o.merchant_id<>f.merchant_id OR o.status<>5 OR o.pay_status<>1 OR f.amount>o.amount
UNION ALL
SELECT 'RESERVATION',s.merchant_id,s.detail_id,NULL FROM life_reservation s
LEFT JOIN life_orders o ON o.id=s.order_id
LEFT JOIN life_order_detail d ON d.id=s.detail_id AND d.order_id=s.order_id
WHERE o.id IS NULL OR o.status IN (5,6) OR o.merchant_id<>s.merchant_id OR d.id IS NULL
   OR d.merchant_id<>s.merchant_id OR d.number<>s.quantity OR s.kind<>IF(d.dish_id IS NULL,'setmeal','dish')
   OR NOT (s.product_id <=> COALESCE(d.dish_id,d.setmeal_id))
UNION ALL
SELECT 'COUPON_COUNT',c.merchant_id,c.id,NULL FROM life_coupon c
WHERE c.claimed<>(SELECT COUNT(*) FROM life_coupon_claim a WHERE a.coupon_id=c.id)
UNION ALL
SELECT 'COUPON_STATE',c.merchant_id,c.id,NULL FROM life_coupon_claim a
JOIN life_coupon c ON c.id=a.coupon_id
LEFT JOIN life_orders o ON o.number=a.order_number
LEFT JOIN user u ON u.id=o.user_id
WHERE (a.state='AVAILABLE' AND a.order_number IS NOT NULL)
   OR (a.state<>'AVAILABLE' AND (o.id IS NULL OR o.merchant_id<>c.merchant_id
       OR NOT (u.openid <=> CONCAT('life:',a.review_user))
       OR a.state<>CASE WHEN o.status=6 THEN 'RETURNED' WHEN o.pay_status=1 THEN 'USED' ELSE 'LOCKED' END))
ORDER BY issue,merchant_id,record_id;
COMMIT;
"""


def retry_sql(shop, row, message):
    """单条条件更新保留原幂等键。并发重投只有首次匹配失败状态的请求能成功。"""
    if not all(type(n) is int and 0 < n < 2**63 for n in (shop, row)) or not re.fullmatch(
            r"[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}", message):
        raise ValueError("请核对门店、发件箱行号与消息 UUID")
    return f"""
    UPDATE message_outbox m JOIN life_orders o ON o.id=CAST(m.aggregate_id AS UNSIGNED)
    SET m.status=0,m.retry_count=0,m.last_error=NULL,m.next_retry_time=UTC_TIMESTAMP(3),m.updated_at=UTC_TIMESTAMP(3)
    WHERE m.id={row} AND m.message_id='{message}' AND o.merchant_id={shop}
      AND m.status=4 AND m.claim_token IS NULL AND m.lease_until IS NULL
      AND NOT (m.last_error <=> 'INVALID_MESSAGE') AND ({VALID});
    SELECT ROW_COUNT();
    """


def execute(sql):
    """使用本机专用库配置，错误信息不包含连接参数或业务正文。"""
    try:
        return mysql(config(), sql)
    except (SystemExit, OSError, ValueError) as error:
        raise SystemExit("对账操作失败，请检查本机 Life 配置、MySQL 客户端、表结构和权限。") from error


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--retry", nargs=3, metavar=("SHOP", "ROW", "MESSAGE"))
    args = parser.parse_args()
    if args.retry:
        shop_id, row_id, message_id = args.retry
        try:
            sql = retry_sql(int(shop_id), int(row_id), message_id)
        except ValueError:
            parser.error("请提供正整数门店编号、发件箱行号和小写消息 UUID")
        if execute(sql) != "1":
            raise SystemExit("未重排，请复核门店、消息、路由与失败状态。")
        print("已重新排队，投递与消费结果请稍后对账。")
    else:
        report = execute(AUDIT)
        print("异常类型\t门店\t记录编号\t消息编号\n" + report if report else "未发现对账差异")
        raise SystemExit(2 if report else 0)

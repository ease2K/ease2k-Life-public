package com.ease2k.life.marketing.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 订单只允许单向流转，创建前没有来源状态。动作名同时用作流水幂等键的一部分。
 */
@Getter
@RequiredArgsConstructor
public enum VoucherTransition {
    CREATE(null, 1), PAY(1, 2), CANCEL(1, 4), VERIFY(2, 3), REFUND(2, 5), RETURNED(5, 6);

    private final Integer source;
    private final int target;
}

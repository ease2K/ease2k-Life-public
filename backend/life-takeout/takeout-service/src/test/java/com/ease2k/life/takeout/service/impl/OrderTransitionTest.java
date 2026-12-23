package com.ease2k.life.takeout.service.impl;

import com.ease2k.life.takeout.entity.Orders;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 穷举履约和支付组合，防止新增动作放开终态或越级操作。
 */
class OrderTransitionTest {
    /**
     * 每个动作只接受对应的前置组合，已退款订单不能继续履约。
     */
    @Test
    void transitions() {
        String[] allowed = {"1:0", "2:1", "3:1", "4:1", "1:0", "2:1", "3:1", "4:1"};
        int[] targets = {2, 3, 4, 5, 6, 6, 6, 6};
        for (OrderTransition step : OrderTransition.values()) {
            assertThat(step.to).isEqualTo(targets[step.ordinal()]);
            for (int state = 1; state <= 6; state++) {
                for (int payment = 0; payment <= 2; payment++) {
                    var order = Orders.builder().status(state).payStatus(payment).build();
                    assertThat(step.accepts(order)).as("%s %s %s", step, state, payment)
                            .isEqualTo(allowed[step.ordinal()].equals(state + ":" + payment));
                }
            }
        }
    }
}

package com.ease2k.life.marketing;

import com.ease2k.life.marketing.exception.CampaignException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 无数据库校验金额、库存与活动区间的输入边界。
 */
class CampaignInputTest {
    private static final LocalDateTime NOW = LocalDateTime.parse("2026-12-23T10:00");

    /**
     * 构建满十元减一元的测试活动。
     * @param discount 优惠分数
     * @param quantity 发放上限
     * @param budget 预算分数
     * @param end 截止时间
     * @return 测试草稿
     */
    private CampaignInput draft(String discount, String quantity, String budget, String end) {
        return new CampaignInput("午餐", BigDecimal.valueOf(1000), new BigDecimal(discount),
                new BigDecimal(quantity), new BigDecimal(budget), "2026-12-23T09:00", end);
    }

    /**
     * 最低预算正好覆盖一张券，拒绝分以下金额、小数张数和超额折扣。
     */
    @Test
    void amounts() {
        String end = "2026-12-23T10:01";
        draft("100", "5", "100", end).validate(NOW);
        for (var input : java.util.List.of(draft("100", "1.5", "200", end), draft("100.5", "1", "200", end),
                draft("1001", "1", "2000", end), draft("100", "1", "99", end), draft("0", "1", "100", end))) {
            assertThatThrownBy(() -> input.validate(NOW)).isInstanceOf(CampaignException.class);
        }
    }

    /**
     * 截止时刻不含在有效期内，非法日期和含时区的输入不能静默换算。
     */
    @Test
    void interval() {
        for (String end : java.util.List.of("2026-12-23T10:00", "2027-02-29T11:00", "2026-12-23T12:00Z")) {
            assertThatThrownBy(() -> draft("100", "1", "100", end).validate(NOW))
                    .isInstanceOf(CampaignException.class);
        }
    }
}

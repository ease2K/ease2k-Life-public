package com.ease2k.life.marketing;

import com.ease2k.life.marketing.constant.CampaignMessageConstant;
import com.ease2k.life.marketing.exception.CampaignException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;

/**
 * 活动草稿按北京时间精确到分钟，金额只接受整分，避免前端小数被截断。
 * @param title 活动名称
 * @param minimum 商品门槛，分
 * @param discount 每张券优惠，分
 * @param quantity 最多发放张数
 * @param budget 总预算，分
 * @param starts 开始时间
 * @param expires 结束时间
 */
public record CampaignInput(String title, BigDecimal minimum, BigDecimal discount, BigDecimal quantity,
                            BigDecimal budget, String starts, String expires) {
    /**
     * 校验店长可设置的范围，允许开始时间早于当前时间以便立即发布。
     * @param now 当前北京时间
     * @throws CampaignException 名称、金额、发放上限或有效期无效
     */
    public void validate(LocalDateTime now) {
        if (title == null || title.codePoints().noneMatch(c -> !Character.isSpaceChar(c)
                && !Character.isWhitespace(c) && Character.getType(c) != Character.FORMAT) || title.strip().codePointCount(0, title.strip().length()) > 40
                || title.codePoints().anyMatch(Character::isISOControl)) {
            throw new CampaignException(CampaignMessageConstant.NAME);
        }
        if (!positive(minimum, 99999999) || !positive(discount, 99999999) || minimum.compareTo(discount) < 0) {
            throw new CampaignException(CampaignMessageConstant.AMOUNT);
        }
        if (!positive(quantity, 1000000) || !positive(budget, 9999999999L) || budget.compareTo(discount) < 0) {
            throw new CampaignException(CampaignMessageConstant.LIMIT);
        }
        LocalDateTime end = time(expires);
        if (!end.isAfter(time(starts)) || !end.isAfter(now)) throw new CampaignException(CampaignMessageConstant.TIME);
    }

    /**
     * 先检查数值范围，再由写入端精确转换为整数。
     * @param value 请求中的数值
     * @param max 字段上限
     * @return 是否为范围内正整数
     */
    private static boolean positive(BigDecimal value, long max) {
        return value != null && value.signum() > 0 && value.compareTo(BigDecimal.valueOf(max)) <= 0
                && value.stripTrailingZeros().scale() <= 0;
    }

    /**
     * 与后台 datetime-local 输入保持一致，拒绝不存在的日期和带时区的值。
     * @param value 本地日期和时分
     * @return 北京时间
     * @throws CampaignException 格式或日期不合法
     */
    private static LocalDateTime time(String value) {
        if (value == null || !value.matches("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}")) {
            throw new CampaignException(CampaignMessageConstant.TIME);
        }
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException invalid) {
            throw new CampaignException(CampaignMessageConstant.TIME);
        }
    }
}

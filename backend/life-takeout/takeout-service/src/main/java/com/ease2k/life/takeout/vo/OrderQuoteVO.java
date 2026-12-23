package com.ease2k.life.takeout.vo;

/**
 * 服务端试算金额及当前结算条件的确认标识。
 * @param fees 费用明细，金额单位为分
 * @param quoteKey 提交时复核用的结算标识
 */
public record OrderQuoteVO(OrderFees fees, String quoteKey) {
}

package com.ease2k.life.takeout.vo;

import com.ease2k.life.takeout.entity.OrderDetail;
import com.ease2k.life.takeout.entity.Orders;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import java.io.Serializable;
import java.util.List;

/**
 * 订单响应，保留原订单字段和明细。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
public class OrderVO extends Orders implements Serializable {

    // 按下单时的规则还原费用，缺少商品明细时留空。
    private OrderFees fees;

    //订单菜品信息
    private String orderDishes;

    //订单详情
    private List<OrderDetail> orderDetailList;

}

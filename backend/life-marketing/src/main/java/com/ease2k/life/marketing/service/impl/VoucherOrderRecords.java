package com.ease2k.life.marketing.service.impl;

import com.ease2k.life.common.page.PageRequest;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.life.marketing.entity.VoucherOrder;
import com.ease2k.life.marketing.exception.VoucherException;
import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Map;

import static com.ease2k.life.marketing.constant.VoucherMessageConstant.*;

/**
 * 管理秒杀受理、本人订单和异步结果，保留原状态与失败提示。
 */
@RequiredArgsConstructor
public abstract class VoucherOrderRecords extends ServiceImpl<VoucherOrderMapper, VoucherOrder> {
    // 提交秒杀请求并读取异步处理结果。
    private final SeckillQueue queue;

    /**
     * 抢购秒杀优惠券
     * @param voucherId 优惠券 ID
     * @return 已受理的订单号，最终下单结果需另行查询
     * @throws VoucherException 活动不可用、库存不足、重复抢购或无法受理请求
     */
    protected String reserveOrder(Long voucherId) {
        return queue.reserve(UserHolder.getUser().getId(), voucherId);
    }

    /**
     * 查询当前用户的秒杀结果
     * @param id 订单 ID
     * @return 处理中、下单成功或下单失败的状态，失败时包含原因
     * @throws VoucherException 找不到本人的受理结果和订单记录
     */
    protected Map<String, String> orderState(Long id) {
        Long user = UserHolder.getUser().getId();
        String state = queue.state(user, id);
        // 缓存结果过期后，按用户和订单号共同核对已入库的订单。
        if (state == null) {
            if (!lambdaQuery().eq(VoucherOrder::getId, id).eq(VoucherOrder::getUserId, user).exists()) {
                throw new VoucherException(NOT_FOUND);
            }
            state = "SUCCESS";
        }
        return switch (state) {
            case "SUCCESS", "PENDING" -> Map.of("state", state);
            case "DUPLICATE" -> failed(DUPLICATE);
            case "SOLD_OUT" -> failed(SOLD_OUT);
            default -> failed(INVALID);
        };
    }

    /**
     * 封装查询成功但下单失败的结果
     * @param message 下单失败原因
     * @return 包含失败状态和提示的查询结果
     */
    private Map<String, String> failed(String message) {
        return Map.of("state", "FAILED", "message", message);
    }

    /**
     * 按订单号倒序查询当前用户的优惠券订单
     * @param state 状态筛选
     * @param current 页码，小于 1 时按第 1 页查询
     * @return 已入库的订单列表，每页最多 10 条
     */
    protected List<Map<String, Object>> myOrders(int current, int state) {
        return baseMapper.mine(UserHolder.getUser().getId(), state, new PageRequest(current, 10).offset());
    }
}

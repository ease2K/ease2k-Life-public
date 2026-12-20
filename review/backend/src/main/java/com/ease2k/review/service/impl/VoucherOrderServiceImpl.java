package com.ease2k.review.service.impl;

import com.ease2k.life.common.page.PageRequest;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.review.dto.Result;
import com.ease2k.review.entity.VoucherOrder;
import com.ease2k.review.exception.VoucherException;
import com.ease2k.review.mapper.VoucherOrderMapper;
import com.ease2k.review.service.IVoucherOrderService;
import com.ease2k.review.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.Map;

import static com.ease2k.review.constant.VoucherMessageConstant.*;

/**
 * 优惠券订单服务实现
 */
@Service
@Qualifier("reviewTransactionManager")
@RequiredArgsConstructor
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder> implements IVoucherOrderService {
    // 提交秒杀请求并读取异步处理结果。
    private final SeckillQueue queue;

    /**
     * 抢购秒杀优惠券
     * @param voucherId 优惠券 ID
     * @return 已受理的订单号，最终下单结果需另行查询
     * @throws VoucherException 活动不可用、库存不足、重复抢购或无法受理请求
     */
    @Override
    public Result seckill(Long voucherId) {
        return Result.ok(queue.reserve(UserHolder.getUser().getId(), voucherId));
    }

    /**
     * 查询当前用户的秒杀结果
     * @param id 订单 ID
     * @return 处理中、下单成功或下单失败的状态，失败时包含原因
     * @throws VoucherException 找不到本人的受理结果和订单记录
     */
    @Override
    public Result result(Long id) {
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
            case "SUCCESS", "PENDING" -> Result.ok(Map.of("state", state));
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
    private Result failed(String message) {
        return Result.ok(Map.of("state", "FAILED", "message", message));
    }

    /**
     * 按订单号倒序查询当前用户的优惠券订单
     * @param current 页码，小于 1 时按第 1 页查询
     * @return 已入库的订单列表，每页最多 10 条
     */
    @Override
    public Result mine(int current) {
        return Result.ok(baseMapper.mine(UserHolder.getUser().getId(), new PageRequest(current, 10).offset()));
    }
}

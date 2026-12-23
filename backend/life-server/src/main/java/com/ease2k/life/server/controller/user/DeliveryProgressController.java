package com.ease2k.life.server.controller.user;

import com.ease2k.life.server.RiderDispatch;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 仅对订单所属顾客开放配送进度。
 */
@RestController
@RequestMapping("/user/order")
@RequiredArgsConstructor
public class DeliveryProgressController {
    private final RiderDispatch dispatch;

    /**
     * 查询当前配送方式和骑手。
     * @param id 订单主键
     * @return 顾客可见进度
     */
    @GetMapping("/{id}/delivery")
    public Result<Map<String, Object>> progress(@PathVariable long id) {
        return Result.success(dispatch.progress(id));
    }
}

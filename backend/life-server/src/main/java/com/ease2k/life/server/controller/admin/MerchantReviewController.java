package com.ease2k.life.server.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.server.OrderReviews;
import com.ease2k.life.common.page.PageRequest;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 订单只读岗位可查本店评价，回复沿用处理订单权限。
 */
@RestController
@RequestMapping("/admin/order-reviews")
@RequiredArgsConstructor
public class MerchantReviewController {
    private final OrderReviews reviews;

    /**
     * 从当前员工的门店范围分页查询。
     * @param page 页码
     * @param pageSize 每页条数
     * @return 商家评价列表
     */
    @GetMapping
    @RequiresAdminPermission(AdminPermission.ORDER_VIEW)
    public Result<Map<String, Object>> list(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(reviews.merchant(new PageRequest(page, pageSize)));
    }

    /**
     * 回复内容不允许指定员工身份。
     * @param content 公开回复正文
     */
    public record Reply(String content) {}

    /**
     * 每条评价只能公开回复一次。
     * @param id 已评价的订单主键
     * @param reply 回复内容
     * @return 处理结果
     */
    @PostMapping("/{id}/reply")
    @RequiresAdminPermission(AdminPermission.ORDER_PROCESS)
    public Result<Void> reply(@PathVariable long id, @RequestBody Reply reply) {
        reviews.reply(id, reply.content());
        return Result.success();
    }
}

package com.ease2k.life;

import com.ease2k.result.Result;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import java.sql.SQLException;

/**
 * 库存不足由数据库中止写入，等下单事务完整回滚后再返回提示。
 */
@RestControllerAdvice(assignableTypes = {
        com.ease2k.controller.admin.MerchantController.class, com.ease2k.controller.user.OrderController.class
})
public class StockExceptionHandler {
    /**
     * 反馈编辑失败。
     * @param error 库存异常
     * @return 业务错误
     */
    @ExceptionHandler
    public Result<Void> edit(StockException error) {
        return Result.error(error.getMessage());
    }

    /**
     * 只匹配库存触发器的专用错误，其他异常保留默认处理。
     * @param error 数据库异常
     * @return 库存不足
     * @throws DataAccessException 非库存错误
     */
    @ExceptionHandler
    public Result<Void> shortage(DataAccessException error) {
        if (error.getMostSpecificCause() instanceof SQLException sql && "45000".equals(sql.getSQLState())
                && "LIFE_STOCK_SHORTAGE".equals(sql.getMessage())) {
            return Result.error(StockMessageConstant.SHORTAGE);
        }
        throw error;
    }
}

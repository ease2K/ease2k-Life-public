package com.ease2k.life.review;

import com.ease2k.life.review.controller.UploadController;
import com.ease2k.life.review.controller.VoucherOrderController;
import com.ease2k.life.review.exception.FileUploadException;
import com.ease2k.life.marketing.constant.IdGenerationMessageConstant;
import com.ease2k.life.marketing.exception.IdGenerationException;
import com.ease2k.life.review.handler.IdGenerationExceptionHandler;
import com.ease2k.life.marketing.exception.VoucherException;
import com.ease2k.life.review.handler.FileUploadExceptionHandler;
import com.ease2k.life.review.handler.GlobalExceptionHandler;
import com.ease2k.life.review.handler.VoucherExceptionHandler;
import com.ease2k.life.review.service.VoucherOrderService;
import com.ease2k.life.marketing.constant.VoucherMessageConstant;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 业务异常处理器与系统兜底响应测试
 */
class ExceptionHandlerTest {

    /**
     * 验证文件上传和优惠券业务异常响应及系统兜底响应
     * @param dir 测试用上传目录
     * @throws Exception 模拟请求执行失败时抛出
     */
    @Test
    void businessErrors(@TempDir Path dir) throws Exception {
        // 同一接口分别验证业务提示与未知异常兜底。
        var orders = mock(VoucherOrderService.class);
        when(orders.seckill(1L)).thenThrow(new VoucherException(VoucherMessageConstant.SOLD_OUT));
        when(orders.seckill(2L)).thenThrow(new IllegalStateException());
        // 模拟业务层直接透传发号异常，验证独立处理器的优先级。
        when(orders.seckill(3L)).thenThrow(new IdGenerationException(IdGenerationMessageConstant.UNAVAILABLE));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new UploadController(dir.toString()), new VoucherOrderController(orders))
                .setControllerAdvice(new GlobalExceptionHandler(), new FileUploadExceptionHandler(),
                        new VoucherExceptionHandler(), new IdGenerationExceptionHandler()).build();
        mvc.perform(post("/voucher-order/seckill/3"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value(IdGenerationMessageConstant.UNAVAILABLE));
        mvc.perform(get("/upload/blog/delete").param("name", "."))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("错误的文件名称"))
                .andExpect(result -> assertThat(result.getResolvedException()).isInstanceOf(FileUploadException.class));
        mvc.perform(post("/voucher-order/seckill/1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value(VoucherMessageConstant.SOLD_OUT))
                .andExpect(result -> assertThat(result.getResolvedException()).isInstanceOf(VoucherException.class));
        mvc.perform(post("/voucher-order/seckill/2"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("服务器异常"));
    }

    /**
     * 超限图片拒绝落盘，笔记删除接口不得指向头像目录
     * @param dir 独立上传目录
     * @throws Exception 模拟请求失败
     */
    @Test
    void imageLimits(@TempDir Path dir) throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new UploadController(dir.toString()))
                .setControllerAdvice(new FileUploadExceptionHandler()).build();
        mvc.perform(multipart("/upload/blog").file("file", new byte[300 * 1024 + 1]))
                .andExpect(jsonPath("$.errorMsg").value("单张笔记图片不能超过 300 KB"));
        mvc.perform(get("/upload/blog/delete").param("name", "/icons/1.jpg"))
                .andExpect(jsonPath("$.errorMsg").value("错误的文件名称"));
        assertThat(dir).isEmptyDirectory();
    }

    /**
     * 模拟文件写入失败，验证响应隐藏底层错误且异常保留原始原因
     * @param dir 测试用上传目录
     * @throws Exception 模拟请求执行失败时抛出
     */
    @Test
    void uploadFailure(@TempDir Path dir) throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new UploadController(dir.toString()))
                .setControllerAdvice(new GlobalExceptionHandler(), new FileUploadExceptionHandler()).build();
        IOException cause = new IOException();
        MockMultipartFile file = new MockMultipartFile("file", "test.jpg", "image/jpeg", new byte[0]) {
            /**
             * 模拟上传文件写入失败
             * @param dest 目标文件
             * @throws IOException 始终抛出预设的写入异常
             */
            @Override
            public void transferTo(File dest) throws IOException {
                throw cause;
            }
        };
        mvc.perform(multipart("/upload/blog").file(file))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("服务器异常"))
                .andExpect(result -> assertThat(result.getResolvedException())
                        .isInstanceOf(FileUploadException.class).hasCause(cause));
    }
}

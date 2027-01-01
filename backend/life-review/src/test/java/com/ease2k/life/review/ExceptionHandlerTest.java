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

import com.ease2k.life.review.controller.VoucherController;
import com.ease2k.life.review.service.VoucherService;
import com.ease2k.life.review.dto.Result;
import org.springframework.test.util.ReflectionTestUtils;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import javax.imageio.ImageIO;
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
        mvc.perform(multipart("/upload/blog").file(new MockMultipartFile("file", "x.jpg", "image/jpeg", "<html>".getBytes())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("图片格式或尺寸不正确，请重新选择"))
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
     * 超限图片拒绝落盘，旧删除路由已下线
     * @param dir 独立上传目录
     * @throws Exception 模拟请求失败
     */
    @Test
    void imageLimits(@TempDir Path dir) throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new UploadController(dir.toString()))
                .setControllerAdvice(new FileUploadExceptionHandler()).build();
        mvc.perform(multipart("/upload/blog").file("file", new byte[300 * 1024 + 1]))
                .andExpect(jsonPath("$.errorMsg").value("单张笔记图片不能超过 300 KB"));
        mvc.perform(get("/upload/blog/delete")).andExpect(status().isNotFound());
        assertThat(dir).isEmptyDirectory();
    }

    /**
     * 仅保留商铺查询，禁止经遗留入口发券。
     * @throws Exception 模拟请求失败
     */
    @Test
    void voucherRoutes() throws Exception {
        var controller = new VoucherController();
        var service = mock(VoucherService.class);
        ReflectionTestUtils.setField(controller, "voucherService", service);
        when(service.queryVoucherOfShop(1L)).thenReturn(Result.ok());
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        mvc.perform(post("/voucher")).andExpect(status().isNotFound());
        mvc.perform(post("/voucher/seckill")).andExpect(status().isNotFound());
        mvc.perform(get("/voucher/list/1")).andExpect(jsonPath("$.success").value(true));
    }

    /**
     * 构造可完整解码的测试图片。
     * @param format 图片格式
     * @param width 宽度
     * @param height 高度
     * @return 图片内容
     * @throws IOException 编码失败
     */
    private byte[] picture(String format, int width, int height) throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY), format, out);
        return out.toByteArray();
    }

    /**
     * 错误文件名不影响格式判断，超宽、超像素和截断文件均拒绝。
     * @param dir 独立上传目录
     * @throws Exception 构造图片或读盘失败
     */
    @Test
    void imageContents(@TempDir Path dir) throws Exception {
        var controller = new UploadController(dir.toString());
        byte[] webp = Base64.getDecoder().decode("UklGRiYAAABXRUJQVlA4IBoAAAAwAQCdASoBAAEAAgA0JaQAA3AA/u0GsUAAAA==");
        for (String ext : new String[]{"jpg", "png", "webp"}) {
            byte[] bytes = ext.equals("webp") ? webp : picture(ext, 2, 2);
            var file = new MockMultipartFile("file", "fake.txt", "text/plain", bytes);
            String path = (String) controller.uploadImage(file).getData();
            assertThat(path).startsWith("/blogs/").endsWith("." + ext);
            assertThat(dir.resolve(path.substring(1))).hasBinaryContent(bytes);
        }
        // 真实 1×1 无损图和带透明通道的扩展图，覆盖小端位域及多块跳转。
        for (String encoded : new String[]{"UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAdQsYZ1rP+BiOh/AAA=",
                "UklGRkIAAABXRUJQVlA4WAoAAAAQAAAAAAAAAAAAQUxQSAIAAAAAZFZQOCAaAAAAMAEAnQEqAQABAAIANCWkAANwAP7tBr54QAA="}) {
            var file = new MockMultipartFile("file", Base64.getDecoder().decode(encoded));
            assertThat((String) controller.uploadImage(file).getData()).endsWith(".webp");
        }
        byte[] oversized = webp.clone();
        oversized[26] = 1;
        oversized[27] = 16;
        for (byte[] bytes : new byte[][]{oversized, picture("png", 4097, 1), picture("png", 4000, 3001),
                java.util.Arrays.copyOf(webp, 30), java.util.Arrays.copyOf(picture("jpg", 2, 2), 100)}) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                    controller.uploadImage(new MockMultipartFile("file", bytes)))
                    .isInstanceOf(FileUploadException.class).hasMessage("图片格式或尺寸不正确，请重新选择");
        }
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
        MockMultipartFile file = new MockMultipartFile("file", "test.jpg", "image/jpeg", picture("png", 1, 1)) {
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

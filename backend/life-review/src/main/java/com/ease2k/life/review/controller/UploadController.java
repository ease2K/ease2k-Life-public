package com.ease2k.life.review.controller;

import cn.hutool.core.util.StrUtil;
import com.ease2k.life.review.constant.FileUploadMessageConstant;
import com.ease2k.life.review.constant.SystemMessageConstant;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.exception.FileUploadException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.UUID;

/**
 * 探店图片管理
 */
@RestController
@RequestMapping("upload")
@Tag(name = "图片上传相关接口", description = "探店图片上传")
@Slf4j
public class UploadController {

    // 探店图片上传根目录。
    private final File imageUploadDir;

    /**
     * 解析图片根目录
     * @param imageUploadDir 图片目录路径
     */
    public UploadController(@Value("${review.image-upload-dir}") String imageUploadDir) {
        this.imageUploadDir = new File(imageUploadDir).getAbsoluteFile();
    }

    /**
     * 上传探店图片
     * @param image 图片文件
     * @return 图片相对路径
     * @throws FileUploadException 文件超限、内容无效或存储失败
     */
    @PostMapping("blog")
    @Operation(summary = "上传探店图片", description = "保存图片并返回生成的相对路径")
    public Result uploadImage(@RequestParam("file") MultipartFile image) {
        try {
            // 客户端压缩仅用于节省流量，服务端在创建目录前独立校验。
            if (image == null || image.isEmpty() || image.getSize() > 300 * 1024) {
                throw new FileUploadException(FileUploadMessageConstant.BLOG_LIMIT);
            }
            String fileName = createNewFileName(BlogImage.suffix(image.getBytes()));
            image.transferTo(new File(imageUploadDir, fileName));
            log.debug("文件上传成功，{}", fileName);
            return Result.ok(fileName);
        } catch (IOException e) {
            // 上传写入失败时记录具体原因，对外仍返回原有的系统提示。
            log.error(FileUploadMessageConstant.FILE_UPLOAD_FAILED, e);
            throw new FileUploadException(SystemMessageConstant.SERVER_ERROR, e);
        }
    }

    /**
     * 为探店图片生成存储路径
     * @param suffix 由内容确定的扩展名
     * @return 生成的相对路径
     * @throws IOException 上传目录创建失败
     */
    private String createNewFileName(String suffix) throws IOException {
        String name = UUID.randomUUID().toString();
        int hash = name.hashCode();
        // 取哈希值的低 8 位，每 4 位对应一级目录。
        int d1 = hash & 0xF;
        int d2 = (hash >> 4) & 0xF;
        File dir = new File(imageUploadDir, StrUtil.format("/blogs/{}/{}", d1, d2));
        // 允许并发创建同一目录，失败时沿用上传异常处理。
        Files.createDirectories(dir.toPath());
        return StrUtil.format("/blogs/{}/{}/{}.{}", d1, d2, name, suffix);
    }
}

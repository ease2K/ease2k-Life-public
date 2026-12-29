package com.ease2k.life.review.controller;

import cn.hutool.core.io.FileUtil;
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
@Tag(name = "图片上传相关接口", description = "探店图片上传与删除")
@Slf4j
public class UploadController {

    // 上传和删除探店图片共用的根目录。
    private final File imageUploadDir;

    /**
     * 解析图片根目录，供上传和删除共用
     * @param imageUploadDir 图片目录路径
     */
    public UploadController(@Value("${review.image-upload-dir}") String imageUploadDir) {
        this.imageUploadDir = new File(imageUploadDir).getAbsoluteFile();
    }

    /**
     * 上传探店图片
     * @param image 图片文件
     * @return 图片相对路径
     */
    @PostMapping("blog")
    @Operation(summary = "上传探店图片", description = "保存图片并返回生成的相对路径")
    public Result uploadImage(@RequestParam("file") MultipartFile image) {
        try {
            // 客户端压缩仅用于节省流量，服务端在创建目录前独立校验。
            if (image.getSize() > 300 * 1024) {
                throw new FileUploadException(FileUploadMessageConstant.BLOG_LIMIT);
            }
            String originalFilename = image.getOriginalFilename();
            if (originalFilename == null || !originalFilename.matches("(?i).+[.](png|jpe?g|webp)")) {
                throw new FileUploadException(FileUploadMessageConstant.INVALID_IMAGE);
            }
            String fileName = createNewFileName(originalFilename);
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
     * 删除探店图片
     * @param filename 图片相对路径
     * @return 操作结果
     */
    @GetMapping("/blog/delete")
    @Operation(summary = "删除探店图片", description = "根据图片相对路径删除指定文件")
    public Result deleteBlogImg(@RequestParam("name") String filename) {
        log.info("删除探店图片");
        File file = new File(imageUploadDir, filename);
        // 删除入口仅接受本站生成的笔记路径，不允许跨目录访问头像。
        if (!filename.matches("(?i)/blogs/[0-9]{1,2}/[0-9]{1,2}/[0-9a-f-]{36}[.](png|jpe?g|webp|gif)")
                || file.isDirectory()) {
            throw new FileUploadException(FileUploadMessageConstant.FILE_NAME_INVALID);
        }
        FileUtil.del(file);
        return Result.ok();
    }

    /**
     * 为探店图片生成存储路径
     * @param originalFilename 原始文件名
     * @return 保留原文件后缀的相对路径
     * @throws IOException 上传目录创建失败
     */
    private String createNewFileName(String originalFilename) throws IOException {
        String suffix = StrUtil.subAfter(originalFilename, ".", true);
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

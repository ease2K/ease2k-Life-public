package com.ease2k.life.review.controller;

import com.ease2k.life.review.constant.FileUploadMessageConstant;
import com.ease2k.life.review.exception.FileUploadException;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 从探店图片内容确定落盘格式，解码前限制内存开销。
 */
final class BlogImage {
    /**
     * 校验图片，拒绝 ImageIO 可能容忍的截断文件。
     * @param bytes 上传内容
     * @return 可信扩展名
     * @throws FileUploadException 内容损坏或尺寸超限
     */
    static String suffix(byte[] bytes) {
        var data = ByteBuffer.wrap(bytes);
        if (bytes.length >= 20 && data.getInt(0) == 0x52494646) {
            return webp(data.order(ByteOrder.LITTLE_ENDIAN));
        }
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            require(readers.hasNext());
            var reader = readers.next();
            try {
                int end = bytes.length;
                boolean jpeg = "JPEG".equalsIgnoreCase(reader.getFormatName());
                if (jpeg) {
                    require(end >= 2 && data.getShort(end - 2) == (short) 0xffd9);
                } else {
                    require("PNG".equalsIgnoreCase(reader.getFormatName()) && end >= 12
                            && data.getInt(end - 12) == 0 && data.getLong(end - 8) == 0x49454e44ae426082L);
                }
                reader.setInput(input, true, true);
                dimensions(reader.getWidth(0), reader.getHeight(0));
                // 即使解码器能恢复部分像素，出现读取警告也拒绝上传。
                reader.addIIOReadWarningListener((source, warning) -> {
                    throw new FileUploadException(FileUploadMessageConstant.INVALID_IMAGE);
                });
                require(reader.read(0) != null);
                return jpeg ? "jpg" : "png";
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException e) {
            throw new FileUploadException(FileUploadMessageConstant.INVALID_IMAGE, e);
        }
    }

    /**
     * 按小端 RIFF 块边界检查 WebP，扩展画布还需包含实际图像。
     * @param data 小端缓冲区
     * @return WebP 扩展名
     */
    private static String webp(ByteBuffer data) {
        int end = data.limit();
        require(data.getInt(4) == end - 8 && data.getInt(8) == 0x50424557);
        int width = 0, height = 0;
        boolean image = false;
        for (int pos = 12; pos < end;) {
            require(end - pos >= 8);
            int type = data.getInt(pos);
            int size = data.getInt(pos + 4);
            int start = pos + 8;
            require(size >= 0 && size + (long) (size & 1) <= end - start);
            if (type == 0x58385056) { // VP8X
                require(pos == 12 && size == 10);
                width = (data.getInt(start + 4) & 0xffffff) + 1;
                height = (data.getInt(start + 6) >>> 8) + 1;
                dimensions(width, height);
            } else if (type == 0x20385056 || type == 0x4c385056) {
                require(!image);
                int w, h;
                if (type == 0x20385056) { // VP8 有损关键帧
                    require(size > 10 && (data.get(start) & 1) == 0
                            && (data.getInt(start + 3) & 0xffffff) == 0x2a019d);
                    w = data.getShort(start + 6) & 0x3fff;
                    h = data.getShort(start + 8) & 0x3fff;
                } else { // VP8L 无损帧
                    require(size > 5 && data.get(start) == 0x2f);
                    int bits = data.getInt(start + 1);
                    require((bits >>> 29) == 0);
                    w = (bits & 0x3fff) + 1;
                    h = ((bits >>> 14) & 0x3fff) + 1;
                }
                dimensions(w, h);
                require(width == 0 || (width == w && height == h));
                image = true;
            } else {
                require(width != 0);
            }
            pos = start + size + (size & 1);
        }
        require(image);
        return "webp";
    }

    /**
     * 限制单边长度及总像素数。
     * @param width 宽度
     * @param height 高度
     */
    private static void dimensions(int width, int height) {
        require(width > 0 && height > 0 && width <= 4096 && height <= 4096
                && (long) width * height <= 12_000_000L);
    }

    /**
     * 对外统一返回图片校验错误。
     * @param valid 是否通过检查
     */
    private static void require(boolean valid) {
        if (!valid) {
            throw new FileUploadException(FileUploadMessageConstant.INVALID_IMAGE);
        }
    }
}

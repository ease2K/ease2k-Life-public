package com.ease2k.life.review.constant;

/**
 * 文件上传异常提示
 */
public final class FileUploadMessageConstant {

    /**
     * 禁止实例化常量类
     */
    private FileUploadMessageConstant() {}

    public static final String BLOG_LIMIT = "单张笔记图片不能超过 300 KB";
    public static final String AVATAR_LIMIT = "头像不能超过 50 KB";
    public static final String INVALID_IMAGE = "图片格式或尺寸不正确，请重新选择";
    public static final String FILE_NAME_INVALID = "错误的文件名称";
    public static final String FILE_UPLOAD_FAILED = "文件上传失败";
}

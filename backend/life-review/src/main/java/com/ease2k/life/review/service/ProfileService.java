package com.ease2k.life.review.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.ease2k.life.review.constant.FileUploadMessageConstant;
import com.ease2k.life.review.constant.ReviewUserMessageConstant;
import com.ease2k.life.review.exception.FileUploadException;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.user.entity.User;
import com.ease2k.life.user.exception.UserException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * 只允许本人修改公开资料，头像路径始终由服务端生成。
 */
@Slf4j
@Service
public class ProfileService {
    private final UserService users;
    private final Path root;

    /**
     * 与探店图片共用静态资源根目录
     * @param users 用户数据服务
     * @param directory 点评图片目录
     */
    public ProfileService(UserService users, @Value("${review.image-upload-dir}") String directory) {
        this.users = users;
        this.root = Path.of(directory).toAbsolutePath();
    }

    /**
     * 会话只提供身份，其他设备也应读取最新资料
     * @param id 当前账号
     * @return 不含邮箱和密码的公开资料
     */
    public UserDTO read(long id) {
        User user = users.getById(id);
        if (user == null) throw new UserException(ReviewUserMessageConstant.STALE);
        UserDTO view = new UserDTO();
        view.setId(id);
        view.setNickName(user.getNickName());
        view.setIcon(user.getIcon());
        return view;
    }

    /**
     * 更新昵称及可选头像，冲突时保留已经生效的头像
     * @param id 登录账号
     * @param nickname 新昵称
     * @param avatar 前端裁切压缩后的 JPEG，未更换时为空
     */
    public void save(long id, String nickname, MultipartFile avatar) {
        String name = nickname.strip();
        if (name.isBlank() || name.codePointCount(0, name.length()) > 20
                || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new UserException(ReviewUserMessageConstant.NICKNAME);
        }
        String old = read(id).getIcon();
        var update = new UpdateWrapper<User>().eq("id", id).set("nick_name", name);
        String prefix = "/icons/" + id + "/";
        String next = prefix + UUID.randomUUID() + ".jpg";
        if (avatar != null) {
            // 仅比较本次要替换的头像，避免并发换图留下无人引用的文件。
            if (old == null) update.isNull("icon");
            else update.eq("icon", old);
            update.set("icon", next);
            store(avatar, next);
        }
        try {
            if (!users.update(update)) throw new UserException(ReviewUserMessageConstant.STALE);
        } catch (RuntimeException failure) {
            if (avatar != null) discard(next);
            throw failure;
        }
        // 旧版默认图和外部链接可能共享，仅回收本账号生成的头像。
        if (avatar != null && old != null && old.matches(prefix + "[0-9a-f-]{36}[.]jpg")) {
            discard(old);
        }
    }

    /**
     * 先核对编码和尺寸再解码，防止体积小但像素过大的图片占用内存
     * @param avatar JPEG 图片
     * @param path 服务端生成的相对地址
     */
    private void store(MultipartFile avatar, String path) {
        if (avatar.getSize() > 50 * 1024) throw new FileUploadException(FileUploadMessageConstant.AVATAR_LIMIT);
        try (var stream = avatar.getInputStream(); var input = new MemoryCacheImageInputStream(stream)) {
            var reader = ImageIO.getImageReadersByFormatName("JPEG").next();
            try {
                reader.setInput(input);
                int width = reader.getWidth(0);
                if (width > 320 || width != reader.getHeight(0)) {
                    throw new FileUploadException(FileUploadMessageConstant.INVALID_IMAGE);
                }
                reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new FileUploadException(FileUploadMessageConstant.INVALID_IMAGE, e);
        }
        Path file = root.resolve(path.substring(1));
        try {
            Files.createDirectories(file.getParent());
            avatar.transferTo(file);
        } catch (IOException e) {
            discard(path);
            throw new FileUploadException(FileUploadMessageConstant.FILE_UPLOAD_FAILED, e);
        }
    }

    /**
     * 回收失败不改变已提交的资料
     * @param path 本服务生成的头像地址
     */
    private void discard(String path) {
        try {
            Files.deleteIfExists(root.resolve(path.substring(1)));
        } catch (IOException e) {
            log.warn("回收头像失败", e);
        }
    }
}

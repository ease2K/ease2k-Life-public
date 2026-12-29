package com.ease2k.life.review;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.ease2k.life.review.exception.FileUploadException;
import com.ease2k.life.review.service.ProfileService;
import com.ease2k.life.review.service.UserService;
import com.ease2k.life.user.entity.User;
import com.ease2k.life.user.exception.UserException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 真实图片文件与模拟用户更新，验证容量、归属和失败补偿。
 */
class ProfileServiceTest {
    private final UserService users = mock(UserService.class);

    /**
     * 非法昵称、超限文件和伪装图片不能落盘
     * @param dir 临时资源根目录
     */
    @Test
    void invalidInput(@TempDir Path dir) {
        var service = new ProfileService(users, dir.toString());
        when(users.getById(7L)).thenReturn(new User());
        for (String name : new String[]{"   ", "x".repeat(21), "a\nb"}) {
            assertThatThrownBy(() -> service.save(7, name, null)).isInstanceOf(UserException.class);
        }
        for (int size : new int[]{1, 51201}) {
            var file = new MockMultipartFile("avatar", new byte[size]);
            assertThatThrownBy(() -> service.save(7, "小王", file)).isInstanceOf(FileUploadException.class);
        }
        assertThat(dir).isEmptyDirectory();
    }

    /**
     * 模拟并发更新失败后重试，验证仅成功更新时替换旧文件
     * @param dir 临时资源根目录
     * @throws IOException 临时图片生成失败
     */
    @Test
    void replace(@TempDir Path dir) throws IOException {
        var service = new ProfileService(users, dir.toString());
        String old = "/icons/7/" + java.util.UUID.randomUUID() + ".jpg";
        Path path = dir.resolve(old.substring(1));
        Files.createDirectories(path.getParent());
        Files.createFile(path);
        when(users.getById(7L)).thenReturn(new User().setIcon(old));
        when(users.update(org.mockito.ArgumentMatchers.<UpdateWrapper<User>>any())).thenReturn(false, true);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB), "jpeg", bytes);
        var file = new MockMultipartFile("avatar", bytes.toByteArray());
        assertThatThrownBy(() -> service.save(7, "小王", file)).isInstanceOf(UserException.class);
        assertThat(path).exists();
        assertThat(path.getParent().toFile().list()).hasSize(1);
        service.save(7, "小王", file);
        assertThat(path).doesNotExist();
        assertThat(path.getParent().toFile().list()).hasSize(1);
    }
}

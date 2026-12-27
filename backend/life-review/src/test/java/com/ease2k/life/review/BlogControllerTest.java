package com.ease2k.life.review;

import com.baomidou.mybatisplus.extension.conditions.query.QueryChainWrapper;
import com.ease2k.life.review.controller.BlogController;
import com.ease2k.life.review.entity.Blog;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.review.service.BlogService;
import com.ease2k.life.user.service.UserDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * 验证热门笔记分页与作者批量加载
 */
@ExtendWith(MockitoExtension.class)
class BlogControllerTest {
    @Mock private BlogService blogs;
    @Mock private UserDirectory users;
    @Mock private QueryChainWrapper<Blog> query;
    @InjectMocks private BlogController controller;

    /**
     * 模拟分页结果，同时检查热门列表省略总数查询
     * @param records 当前页笔记
     * @param offset 预期起始行
     */
    private void mockPage(List<Blog> records, int offset) {
        when(blogs.query()).thenReturn(query);
        // 隐藏笔记在分页前过滤。
        when(query.eq("hidden", 0)).thenReturn(query);
        when(query.orderByDesc("liked", "id")).thenReturn(query);
        when(query.last("LIMIT " + offset + ", 10")).thenReturn(query);
        when(query.list()).thenReturn(records);
    }

    /**
     * 模拟重复作者、乱序返回和作者缺失，验证只查询一次且保留原排名
     */
    @Test
    void loadsAuthorsOnce() {
        Blog first = new Blog().setUserId(2L);
        Blog second = new Blog().setUserId(1L);
        Blog third = new Blog().setUserId(2L);
        Blog missing = new Blog().setUserId(3L);
        List<Blog> records = List.of(first, second, third, missing);
        mockPage(records, 0);
        List<Long> ids = List.of(2L, 1L, 3L);
        UserDTO firstAuthor = new UserDTO();
        firstAuthor.setId(1L);
        firstAuthor.setNickName("甲");
        UserDTO secondAuthor = new UserDTO();
        secondAuthor.setId(2L);
        secondAuthor.setNickName("乙");
        secondAuthor.setIcon("b.png");
        when(users.profiles(ids)).thenReturn(List.of(firstAuthor, secondAuthor));

        assertThat(controller.queryHotBlog(1).getData()).isEqualTo(records);
        assertThat(records).extracting(Blog::getName).containsExactly("乙", "甲", "乙", null);
        assertThat(third.getIcon()).isEqualTo("b.png");
        verify(users).profiles(ids);
        verify(query, never()).count();
        verifyNoMoreInteractions(users);
    }

    /**
     * 模拟空页，验证不会查询用户表
     */
    @Test
    void skipsAuthorsOnEmptyPage() {
        mockPage(List.of(), 10);
        assertThat(controller.queryHotBlog(2).getData()).isEqualTo(List.of());
        verify(query, never()).count();
        verifyNoInteractions(users);
    }
}

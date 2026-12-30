package com.ease2k.life.review.controller;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.review.entity.Blog;
import com.ease2k.life.review.service.BlogService;
import com.ease2k.life.user.service.UserDirectory;
import com.ease2k.life.review.utils.SystemConstants;
import com.ease2k.life.user.utils.UserHolder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 探店笔记管理
 */
@RestController
@RequestMapping("/blog")
@Tag(name = "探店笔记相关接口", description = "发布探店笔记、点赞及分页查询")
@Slf4j
public class BlogController {

    // 探店笔记发布与查询服务。
    @Resource
    private BlogService blogService;
    // 查询笔记发布者的昵称和头像。
    @Resource
    private UserDirectory userService;

    /**
     * 发布探店笔记
     * @param blog 笔记内容
     * @return 笔记 ID
     */
    @PostMapping
    @Operation(summary = "发布探店笔记", description = "以当前登录用户为发布者保存笔记，返回笔记 ID")
    public Result saveBlog(@RequestBody Blog blog) {
        return Result.ok(blogService.publish(blog));
    }

    /**
     * 查看公开笔记，登录后同时返回本人的点赞状态
     * @param id 笔记 ID
     * @return 带作者信息的笔记
     */
    @GetMapping("/{id}")
    @Operation(summary = "查看探店笔记")
    public Result detail(@PathVariable Long id) {
        Blog blog = blogService.detail(id);
        enrich(List.of(blog));
        return Result.ok(blog);
    }

    /**
     * 点赞或取消点赞
     * @param id 笔记 ID
     * @param liked 目标状态，省略时切换
     * @return 最新点赞状态和总数
     */
    @PutMapping("/like/{id}")
    @Operation(summary = "点赞或取消点赞")
    public Result likeBlog(@PathVariable Long id, @RequestParam(required = false) Boolean liked) {
        return Result.ok(blogService.like(id, liked));
    }

    /**
     * 查看笔记点赞榜
     * @param id 笔记 ID
     * @return 最早仍保留点赞的五位用户
     */
    @GetMapping("/likes/{id}")
    @Operation(summary = "查看笔记点赞榜")
    public Result likes(@PathVariable Long id) {
        return Result.ok(blogService.firstLikes(id));
    }

    /**
     * 读取本人收件箱，首次请求可省略游标
     * @param last 上一页最早时间
     * @param offset 同一毫秒已经读取的数量
     * @return 关注动态和下一页游标
     */
    @GetMapping("/of/follow")
    @Operation(summary = "滚动查询关注动态")
    public Result feed(@RequestParam(required = false) Long last, @RequestParam(defaultValue = "0") int offset) {
        var page = blogService.feed(last == null ? System.currentTimeMillis() : last, offset);
        enrich(page.getList());
        return Result.ok(page);
    }

    /**
     * 分页查询当前用户发布的笔记
     * @param current 页码
     * @return 笔记列表
     */
    @GetMapping("/of/me")
    @Operation(summary = "查询我的笔记", description = "分页查询当前登录用户发布的探店笔记")
    public Result queryMyBlog(@RequestParam(value = "current", defaultValue = "1") Integer current) {
        log.debug("查询我的笔记");
        UserDTO user = UserHolder.getUser();
        // 仅作者自己的列表展示待审和驳回结果，平台隐藏仍撤下。
        List<Blog> records = blogService.query().in("hidden", 0, 2, 3)
                .eq("user_id", user.getId()).orderByDesc("id")
                .last(SystemConstants.pageLimit(current, SystemConstants.MAX_PAGE_SIZE)).list();
        blogService.fillLikes(records);
        return Result.ok(records);
    }

    /**
     * 按点赞数降序分页查询热门笔记，同赞时笔记 ID 较大的排在前面
     * @param current 页码
     * @return 包含发布者昵称和头像的笔记列表
     */
    @GetMapping("/hot")
    @Operation(summary = "查询热门笔记", description = "按点赞数降序分页返回笔记及发布者的昵称和头像")
    public Result queryHotBlog(@RequestParam(value = "current", defaultValue = "1") Integer current) {
        log.debug("查询热门笔记");
        List<Blog> records = blogService.query().eq("hidden", 0)
                // 为同赞笔记指定唯一顺序，避免不同分页查询任意排列并列项。
                .orderByDesc("liked", "id")
                // 响应只返回本页记录，无需统计总数。
                .last(SystemConstants.pageLimit(current, SystemConstants.MAX_PAGE_SIZE)).list();
        enrich(records);
        return Result.ok(records);
    }

    /**
     * 共用详情与热门列表的作者和点赞状态查询
     * @param records 待补全的笔记
     */
    private void enrich(List<Blog> records) {
        if (records.isEmpty()) return;
        blogService.fillLikes(records);
        // 同一作者只查询一次，按原笔记顺序补全，保留作者已缺失的笔记。
        List<Long> authorIds = records.stream().map(Blog::getUserId).distinct().toList();
        Map<Long, UserDTO> authors = userService.profiles(authorIds).stream()
                .collect(Collectors.toMap(UserDTO::getId, Function.identity()));
        for (Blog blog : records) {
            UserDTO author = authors.get(blog.getUserId());
            if (author != null) {
                blog.setName(author.getNickName());
                blog.setIcon(author.getIcon());
            }
        }
    }
}

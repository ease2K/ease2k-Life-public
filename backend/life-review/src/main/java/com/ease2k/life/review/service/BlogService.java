package com.ease2k.life.review.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.ease2k.life.review.dto.ScrollResult;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.review.entity.Blog;
import com.ease2k.life.review.exception.BlogException;

import java.util.List;
import java.util.Map;

/**
 * 探店笔记服务接口
 */
public interface BlogService extends IService<Blog> {

    /**
     * 仅保存允许用户填写的笔记字段
     * @param input 提交的笔记
     * @return 新笔记 ID
     * @throws BlogException 内容无效、商户不存在或保存失败
     */
    Long publish(Blog input);

    /**
     * 首次通过审核时记录当前粉丝的投递任务，恢复已隐藏内容时不重复推送。
     * @param id 已通过的笔记编号
     */
    void distribute(long id);

    /**
     * 查询单篇笔记
     * @param id 笔记 ID
     * @return 笔记内容
     * @throws BlogException 笔记不存在
     */
    Blog detail(Long id);

    /**
     * 批量补全当前用户的点赞状态
     * @param records 当前页或单篇笔记
     */
    void fillLikes(List<Blog> records);

    /**
     * 设置点赞状态，兼容未指定目标的切换请求
     * @param id 笔记 ID
     * @param liked 目标状态，为空时切换
     * @return 当前点赞状态与总数
     * @throws BlogException 笔记不存在或更新失败
     */
    Map<String, Object> like(Long id, Boolean liked);

    /**
     * 查询最早仍保留点赞的五位用户
     * @param id 笔记 ID
     * @return 按点赞时间升序排列的公开资料
     * @throws BlogException 笔记不存在
     */
    List<UserDTO> firstLikes(Long id);

    /**
     * 按收件箱时间倒序读取关注动态
     * @param last 上页最早的毫秒时间戳
     * @param offset 此时间戳已读的记录数
     * @return 本页动态和下一页游标
     * @throws BlogException 游标为负数
     */
    ScrollResult<Blog> feed(long last, int offset);
}

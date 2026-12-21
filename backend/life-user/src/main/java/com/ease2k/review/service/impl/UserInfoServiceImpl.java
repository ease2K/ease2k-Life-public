package com.ease2k.review.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.review.entity.UserInfo;
import com.ease2k.review.mapper.UserInfoMapper;
import com.ease2k.review.service.IUserInfoService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * 用户详情服务实现
 */
@Service
@Qualifier("reviewTransactionManager")
public class UserInfoServiceImpl extends ServiceImpl<UserInfoMapper, UserInfo> implements IUserInfoService {

}

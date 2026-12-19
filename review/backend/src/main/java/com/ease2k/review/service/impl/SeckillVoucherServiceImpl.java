package com.ease2k.review.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.review.entity.SeckillVoucher;
import com.ease2k.review.mapper.SeckillVoucherMapper;
import com.ease2k.review.service.ISeckillVoucherService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * 秒杀优惠券服务实现
 */
@Service
@Qualifier("reviewTransactionManager")
public class SeckillVoucherServiceImpl extends ServiceImpl<SeckillVoucherMapper, SeckillVoucher> implements ISeckillVoucherService {

}

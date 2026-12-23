package com.ease2k.life.merchant.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.life.merchant.entity.ShopType;
import com.ease2k.life.merchant.mapper.ShopTypeMapper;
import com.ease2k.life.merchant.service.ShopTypeService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * 商铺类型服务实现
 */
@Service
@Qualifier("reviewTransactionManager")
public class ShopTypeServiceImpl extends ServiceImpl<ShopTypeMapper, ShopType> implements ShopTypeService {

}

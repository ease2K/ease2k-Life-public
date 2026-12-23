package com.ease2k.life.takeout.service;

import com.ease2k.life.takeout.vo.BusinessDataVO;
import com.ease2k.life.takeout.vo.DishOverViewVO;
import com.ease2k.life.takeout.vo.OrderOverViewVO;
import com.ease2k.life.takeout.vo.SetmealOverViewVO;

public interface WorkspaceService {

    /**
     * 查询今日运营数据
     * @return
     */
    BusinessDataVO getBusinessData();

    /**
     * 查询订单总览
     * @return
     */
    OrderOverViewVO getOrdersOverview();

    /**
     * 查询菜品总览
     * @return
     */
    DishOverViewVO getDishesOverview();

    /**
     * 查询套餐总览
     * @return
     */
    SetmealOverViewVO getSetmealsOverview();
}

package com.ease2k.life.takeout.vo;

import com.ease2k.life.takeout.entity.Category;
import com.ease2k.life.takeout.entity.Setmeal;
import java.util.List;

/**
 * 顾客端一次加载的菜单。
 * @param categories 门店分类
 * @param dishes 可售菜品
 * @param setmeals 可售套餐
 */
public record MenuVO(List<Category> categories, List<DishVO> dishes, List<Setmeal> setmeals) {}

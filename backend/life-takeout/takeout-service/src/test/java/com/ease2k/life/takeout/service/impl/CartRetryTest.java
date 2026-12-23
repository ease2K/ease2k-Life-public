package com.ease2k.life.takeout.service.impl;

import com.ease2k.life.takeout.constant.StatusConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.dto.ShoppingCartDTO;
import com.ease2k.life.takeout.entity.Dish;
import com.ease2k.life.takeout.mapper.DishMapper;
import com.ease2k.life.takeout.mapper.SetmealDrinkMapper;
import com.ease2k.life.takeout.mapper.ShoppingCartMapper;
import com.ease2k.life.takeout.service.OrderPricingService;
import com.ease2k.life.takeout.service.ShoppingCartService;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

/**
 * 用真实的 Spring 代理验证锁冲突时的重试和事务顺序。
 */
class CartRetryTest {
    /**
     * 只注册事务与重试切面，避免访问外部存储。
     */
    @EnableTransactionManagement
    @EnableResilientMethods
    static class Config {}

    /**
     * 模拟首插锁冲突，旧事务必须先回滚；普通约束错误不能重试。
     */
    @Test
    void retriesOnlyRolledBackLockConflict() {
        try (var context = new AnnotationConfigApplicationContext()) {
            var transactions = mock(PlatformTransactionManager.class);
            var first = mock(TransactionStatus.class);
            var second = mock(TransactionStatus.class);
            var third = mock(TransactionStatus.class);
            when(transactions.getTransaction(any())).thenReturn(first, second, third);
            var carts = mock(ShoppingCartMapper.class);
            var dishes = mock(DishMapper.class);
            when(dishes.getById(2L)).thenReturn(Dish.builder().status(StatusConstant.ENABLE).build());
            doThrow(new CannotAcquireLockException("模拟锁冲突")).doNothing()
                    .doThrow(new DataIntegrityViolationException("模拟约束冲突")).when(carts).insert(any());
            context.register(Config.class);
            context.registerBean(PlatformTransactionManager.class, () -> transactions);
            context.registerBean(ShoppingCartServiceImpl.class, () -> new ShoppingCartServiceImpl(
                    carts, mock(OrderPricingService.class), dishes, mock(SetmealDrinkMapper.class)));
            context.refresh();
            var service = context.getBean(ShoppingCartService.class);
            var request = new ShoppingCartDTO();
            request.setDishId(2L);
            BaseContext.setCurrentId(1L);
            service.add(request);
            assertThrows(DataIntegrityViolationException.class, () -> service.add(request));
            var sequence = inOrder(transactions, carts);
            sequence.verify(carts).insert(any());
            sequence.verify(transactions).rollback(first);
            sequence.verify(transactions).getTransaction(any());
            sequence.verify(carts).insert(any());
            sequence.verify(transactions).commit(second);
            sequence.verify(transactions).rollback(third);
            verify(carts, times(3)).insert(any());
        } finally {
            BaseContext.removeCurrentId();
        }
    }
}

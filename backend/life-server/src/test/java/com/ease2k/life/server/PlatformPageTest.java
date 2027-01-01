package com.ease2k.life.server;

import com.ease2k.life.merchant.MerchantOperations;
import com.ease2k.life.merchant.PlatformShopService;
import com.ease2k.life.merchant.mapper.MerchantRegistrationMapper;
import com.ease2k.life.server.analytics.PlatformAnalyticsService;
import com.ease2k.life.server.exception.AnalyticsException;
import com.ease2k.life.server.mapper.StoreHoursMapper;
import com.ease2k.life.takeout.service.ShopStatusService;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import javax.sql.DataSource;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证平台分页查询边界与跨数据源调用顺序。
 */
class PlatformPageTest {
    /**
     * 在映射期间不得访问营业状态，页内只对已启用门店发起一次批量请求。
     */
    @Test
    void afterQuery() {
        var operations = mock(MerchantOperations.class);
        var registrations = mock(MerchantRegistrationMapper.class);
        var db = mock(JdbcTemplate.class);
        var service = new PlatformShopService(db, mock(DataSource.class), mock(PlatformTransactionManager.class),
                operations, null, registrations);
        var review = mock(NamedParameterJdbcTemplate.class);
        ReflectionTestUtils.setField(service, "review", review);
        doAnswer(call -> {
            RowCallbackHandler handler = call.getArgument(1);
            var rs = mock(ResultSet.class);
            when(rs.getLong(1)).thenReturn(25L, 2L);
            when(rs.getBoolean(2)).thenReturn(true, false);
            handler.processRow(rs);
            handler.processRow(rs);
            return null;
        }).when(db).query(anyString(), any(RowCallbackHandler.class));
        when(review.queryForObject(anyString(), anyMap(), eq(Long.class))).thenReturn(2L);
        when(review.query(anyString(), anyMap(), any(RowMapper.class))).thenAnswer(call -> {
            RowMapper<PlatformShopService.Row> mapper = call.getArgument(2);
            var rs = mock(ResultSet.class);
            when(rs.getLong("id")).thenReturn(25L, 2L);
            var rows = List.of(mapper.mapRow(rs, 0), mapper.mapRow(rs, 1));
            verifyNoInteractions(operations, registrations);
            return rows;
        });
        when(operations.businesses(List.of(25L))).thenReturn(Map.of(25L, "OPEN"));
        var rows = service.list("", "", "ALL", 1, 10).records();
        assertThat(rows).extracting(PlatformShopService.Row::business).containsExactly("OPEN", null);
        verify(operations).businesses(List.of(25L));
        verifyNoMoreInteractions(operations);
        verify(registrations).owners(List.of(25L, 2L));
    }

    /**
     * 批量读取兼容首店旧键，异常项单独回查，关闭的门店无需查时段。
     */
    @Test
    void batch() {
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock();
        when(redis.opsForValue()).thenReturn(values);
        var status = mock(ShopStatusService.class);
        var hours = mock(StoreHoursMapper.class);
        var operations = new TakeoutMerchantOperations(null, status, redis, hours);
        assertThat(operations.businesses(List.of())).isEmpty();
        when(values.multiGet(List.of("shop:status", "shop:status:2", "shop:status:3")))
                .thenReturn(java.util.Arrays.asList("1", "0", null));
        when(status.getStatus()).thenReturn(1);
        assertThat(operations.businesses(List.of(25L, 2L, 3L)))
                .containsExactlyInAnyOrderEntriesOf(Map.of(25L, "OPEN", 2L, "CLOSED", 3L, "OPEN"));
        verify(status).getStatus();
        verify(hours).latest(List.of(25L));
    }

    /**
     * 排行允许第 500 页，下一页按非法参数处理。
     */
    @Test
    void ranking() {
        var service = new PlatformAnalyticsService(null, null);
        service.validateRanking("netFen", 500, 10);
        assertThatThrownBy(() -> service.validateRanking("netFen", 501, 10)).isInstanceOf(AnalyticsException.class);
    }
}

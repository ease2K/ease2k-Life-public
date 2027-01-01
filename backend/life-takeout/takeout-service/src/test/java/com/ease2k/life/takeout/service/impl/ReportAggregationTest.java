package com.ease2k.life.takeout.service.impl;

import com.ease2k.life.takeout.dto.GoodsSalesDTO;
import com.ease2k.life.takeout.mapper.OrderDetailMapper;
import com.ease2k.life.takeout.mapper.OrderMapper;
import com.ease2k.life.takeout.mapper.UserMapper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import static org.mockito.Mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class ReportAggregationTest {
    private final LocalDate begin = LocalDate.of(2026, 1, 31);
    private final LocalDate end = begin.plusDays(2);

    @Mock private OrderMapper orders;
    @Mock private UserMapper users;
    @Mock private OrderDetailMapper details;
    @Mock private PlatformTransactionManager manager;
    @Spy @InjectMocks private ReportServiceImpl reports;

    /**
     * 分组查询不保证顺序，跨月的空白日期也必须出现在曲线中。
     */
    @Test
    void fillsGapsAndUsesWeightedCompletionRate() {
        when(orders.dailyOrders(begin.atStartOfDay(), end.plusDays(1).atStartOfDay())).thenReturn(List.of(
                new OrderMapper.DailyOrder(end, 3, 1, BigDecimal.TEN),
                new OrderMapper.DailyOrder(begin, 1, 1, BigDecimal.ONE)));

        var result = reports.getOrderReport(begin, end);
        assertThat(result.getDateList()).isEqualTo("2026-01-31,2026-02-01,2026-02-02");
        assertThat(result.getOrderCountList()).isEqualTo("1,0,3");
        assertThat(result.getValidOrderCountList()).isEqualTo("1,0,1");
        assertThat(result.getOrderCompletionRate()).isEqualTo(0.5);
        assertThat(reports.getTurnoverReport(begin, end).getTurnoverList()).isEqualTo("1,0,10");
    }

    /**
     * 验证四次查询共享只读快照，工作簿在事务提交后才创建，累计从区间前的存量开始。
     * @throws IOException 导出或读取工作簿失败
     */
    @Test
    void exportsThreeSheetsWithFourQueries() throws IOException {
        var status = mock(TransactionStatus.class);
        when(manager.getTransaction(any())).thenReturn(status);
        var start = begin.atStartOfDay();
        var stop = end.plusDays(1).atStartOfDay();
        when(orders.dailyOrders(start, stop)).thenReturn(List.of(
                new OrderMapper.DailyOrder(begin, 3, 2, new BigDecimal("17.50"))));
        when(users.countByMap(Map.of("end", start))).thenReturn(5);
        when(users.dailyUsers(start, stop)).thenReturn(List.of(new UserMapper.DailyUser(begin.plusDays(1), 2)));

        // 排名标签可能含逗号，应直接将完整商品名称写入同一个单元格。
        when(details.listSalesTop10(start, stop, 5)).thenReturn(List.of(
                GoodsSalesDTO.builder().name("汉堡,薯条").setmeal(true).number(12L).build()));
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(reports.exportReport(begin, end)))) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(3);
            var ranking = workbook.getSheet("销量前十").getRow(1);
            assertThat(ranking.getCell(1).getStringCellValue()).isEqualTo("【套餐】汉堡,薯条");
            assertThat(ranking.getCell(2).getNumericCellValue()).isEqualTo(12);
            var sheet = workbook.getSheet("每日明细");
            assertThat(sheet.getRow(1).getCell(1).getNumericCellValue()).isEqualTo(17.5);
            assertThat(sheet.getRow(1).getCell(2).getNumericCellValue()).isEqualTo(5);
            assertThat(sheet.getRow(2).getCell(3).getNumericCellValue()).isEqualTo(2);
            assertThat(sheet.getRow(3).getCell(2).getNumericCellValue()).isEqualTo(7);
            assertThat(sheet.getRow(3).getCell(6).getNumericCellValue()).isZero();
        }
        var sequence = inOrder(manager, orders, users, details, reports);
        sequence.verify(manager).getTransaction(argThat(tx -> tx.isReadOnly()
                && tx.getIsolationLevel() == TransactionDefinition.ISOLATION_REPEATABLE_READ));
        sequence.verify(orders).dailyOrders(start, stop);
        sequence.verify(users).countByMap(Map.of("end", start));
        sequence.verify(users).dailyUsers(start, stop);
        sequence.verify(details).listSalesTop10(start, stop, 5);
        sequence.verify(manager).commit(status);
        sequence.verify(reports).createWorkbook();
        verify(orders).dailyOrders(start, stop);
        verify(users).countByMap(Map.of("end", start));
        verify(users).dailyUsers(start, stop);
        verify(details).listSalesTop10(start, stop, 5);
        verifyNoMoreInteractions(orders, users, details);
    }
}

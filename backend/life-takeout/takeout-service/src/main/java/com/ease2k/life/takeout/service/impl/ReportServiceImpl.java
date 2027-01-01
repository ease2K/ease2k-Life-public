package com.ease2k.life.takeout.service.impl;

import com.ease2k.life.takeout.dto.GoodsSalesDTO;
import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.mapper.OrderDetailMapper;
import com.ease2k.life.takeout.mapper.OrderMapper;
import com.ease2k.life.takeout.mapper.OrderMapper.DailyOrder;
import com.ease2k.life.takeout.mapper.UserMapper;
import com.ease2k.life.takeout.mapper.UserMapper.DailyUser;
import com.ease2k.life.takeout.service.ReportCache;
import com.ease2k.life.takeout.service.ReportService;
import com.ease2k.life.takeout.vo.OrderReportVO;
import com.ease2k.life.takeout.vo.SalesTop10ReportVO;
import com.ease2k.life.takeout.vo.TurnoverReportVO;
import com.ease2k.life.takeout.vo.UserReportVO;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReportServiceImpl implements ReportService {

    // 必需依赖由构造器统一注入。
    private final OrderMapper orderMapper;

    private final UserMapper userMapper;

    private final OrderDetailMapper orderDetailMapper;
    private final PlatformTransactionManager transactionManager;

    /**
     * 一致性快照仅包含导出所需数据，不携带数据库资源。
     * @param days 每日订单
     * @param users 每日用户
     * @param sales 销量排行
     */
    private record Snapshot(List<DailyOrder> days, List<UserDay> users, List<GoodsSalesDTO> sales) {}

    /**
     * 事务结束后才分配工作簿，避免生成文件期间占用外卖连接。
     * @return 空白 Excel 工作簿
     */
    Workbook createWorkbook() {
        return new XSSFWorkbook();
    }

    /**
     * 按自然日补齐无订单日期，接口和 Excel 共享同一份数值结果。
     */
    private List<DailyOrder> dailyOrders(LocalDate begin, LocalDate end) {
        Map<LocalDate, DailyOrder> rows = orderMapper.dailyOrders(begin.atStartOfDay(), end.plusDays(1).atStartOfDay())
                .stream().collect(Collectors.toMap(DailyOrder::day, Function.identity()));
        return begin.datesUntil(end.plusDays(1))
                .map(day -> rows.getOrDefault(day, new DailyOrder(day, 0, 0, BigDecimal.ZERO)))
                .toList();
    }

    /**
     * 用户存量从区间前一天开始，未新增的日期沿用上一天的累计值。
     */
    private List<UserDay> dailyUsers(LocalDate begin, LocalDate end) {
        int total = userMapper.countByMap(Map.of("end", begin.atStartOfDay()));
        Map<LocalDate, Integer> additions = userMapper.dailyUsers(begin.atStartOfDay(), end.plusDays(1).atStartOfDay())
                .stream().collect(Collectors.toMap(DailyUser::day, DailyUser::added));
        List<UserDay> days = new ArrayList<>();
        for (LocalDate date = begin; !date.isAfter(end); date = date.plusDays(1)) {
            int added = additions.getOrDefault(date, 0);
            total += added;
            days.add(new UserDay(date, total, added));
        }
        return days;
    }

    /**
     * 只有返回前端时才将每日数值转换为逗号分隔的序列。
     */
    private <T> String series(List<T> rows, Function<T, ?> field) {
        return rows.stream().map(field).map(String::valueOf).collect(Collectors.joining(","));
    }

    /**
     * 统计每日已完成订单的营业额。
     * @param begin 开始日期
     * @param end 结束日期
     * @return 指定日期范围的统计结果
     */
    @Override
    @Cacheable(sync = true, cacheNames = ReportCache.TURNOVER, key = ReportCache.DATE_RANGE_KEY)
    public TurnoverReportVO getTurnoverReport(LocalDate begin, LocalDate end) {
        List<DailyOrder> days = dailyOrders(begin, end);
        return TurnoverReportVO.builder()
                .dateList(series(days, DailyOrder::day))
                .turnoverList(series(days, DailyOrder::turnover))
                .build();
    }

    /**
     * 在同一个快照内读取区间前存量和区间内新增用户。
     * @param begin 开始日期
     * @param end 结束日期
     * @return 指定日期范围的统计结果
     */
    @Override
    @Cacheable(sync = true, cacheNames = ReportCache.USERS, key = ReportCache.DATE_RANGE_KEY)
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public UserReportVO getUserReport(LocalDate begin, LocalDate end) {
        List<UserDay> days = dailyUsers(begin, end);
        return UserReportVO.builder()
                .dateList(series(days, UserDay::date))
                .totalUserList(series(days, UserDay::total))
                .newUserList(series(days, UserDay::added))
                .build();
    }

    /**
     * 区间完成率由总量计算，不能直接对每天的完成率取平均。
     * @param begin 开始日期
     * @param end 结束日期
     * @return 指定日期范围的统计结果
     */
    @Override
    @Cacheable(sync = true, cacheNames = ReportCache.ORDERS, key = ReportCache.DATE_RANGE_KEY)
    public OrderReportVO getOrderReport(LocalDate begin, LocalDate end) {
        List<DailyOrder> days = dailyOrders(begin, end);
        int total = days.stream().mapToInt(DailyOrder::total).sum();
        int completed = days.stream().mapToInt(DailyOrder::completed).sum();
        return OrderReportVO.builder()
                .dateList(series(days, DailyOrder::day))
                .orderCountList(series(days, DailyOrder::total))
                .validOrderCountList(series(days, DailyOrder::completed))
                .totalOrderCount(total)
                .validOrderCount(completed)
                .orderCompletionRate(completionRate(completed, total))
                .build();
    }

    /**
     * 没有订单时完成率记为零。
     */
    private double completionRate(int completed, int total) {
        return total == 0 ? 0.0 : (double) completed / total;
    }

    /**
     * 查询截至结束日期次日零点前的已完成订单销量。
     */
    private List<GoodsSalesDTO> salesTop10(LocalDate begin, LocalDate end) {
        return orderDetailMapper.listSalesTop10(begin.atStartOfDay(), end.plusDays(1).atStartOfDay(), Orders.COMPLETED);
    }

    /**
     * 用类型前缀区分同名单品和套餐。
     */
    private String salesLabel(GoodsSalesDTO item) {
        return (item.isSetmeal() ? "【套餐】" : "【单品】") + item.getName();
    }

    /**
     * 保留前端已有的销量序列和独立商品标签。
     * @param begin 开始日期
     * @param end 结束日期
     * @return 指定日期范围的统计结果
     */
    @Override
    @Cacheable(sync = true, cacheNames = ReportCache.SALES_TOP_10, key = ReportCache.DATE_RANGE_KEY)
    public SalesTop10ReportVO getSalesTop10(LocalDate begin, LocalDate end) {
        List<GoodsSalesDTO> sales = salesTop10(begin, end);
        return SalesTop10ReportVO.builder()
                .nameList(series(sales, GoodsSalesDTO::getName))
                .numberList(series(sales, GoodsSalesDTO::getNumber))
                .itemLabels(sales.stream().map(this::salesLabel).toList())
                .build();
    }

    /**
     * 导出报表为 Excel 文件，分别生成运营汇总、每日明细和销量前十工作表。
     * @param begin 开始日期
     * @param end 结束日期
     * @return 工作簿字节
     * @throws IOException 文件写入失败
     */
    @Override
    public byte[] exportReport(LocalDate begin, LocalDate end) throws IOException {
        // 用户基数与每日增量需要两次查询，与订单、销量共享同一只读快照。
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var snapshot = java.util.Objects.requireNonNull(transaction.execute(status ->
                new Snapshot(dailyOrders(begin, end), dailyUsers(begin, end), salesTop10(begin, end))));
        var days = snapshot.days();
        var users = snapshot.users();
        var sales = snapshot.sales();

        try (Workbook workbook = createWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            CellStyle header = workbook.createCellStyle();
            header.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            Font font = workbook.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            header.setFont(font);

            CellStyle currency = workbook.createCellStyle();
            currency.setDataFormat(workbook.createDataFormat().getFormat("#,##0.00"));
            CellStyle percentage = workbook.createCellStyle();
            percentage.setDataFormat(workbook.createDataFormat().getFormat("0.00%"));

            Sheet summary = createReportSheet(workbook, header, "运营汇总", "指标", "数值");
            BigDecimal revenue = days.stream().map(DailyOrder::turnover).reduce(BigDecimal.ZERO, BigDecimal::add);
            int totalOrders = days.stream().mapToInt(DailyOrder::total).sum();
            int validOrders = days.stream().mapToInt(DailyOrder::completed).sum();
            addSummaryCell(summary, 1, "开始日期").setCellValue(begin.toString());
            addSummaryCell(summary, 2, "结束日期").setCellValue(end.toString());
            setNumber(addSummaryCell(summary, 3, "营业额（元）"), revenue.doubleValue(), currency);
            addSummaryCell(summary, 4, "订单总数").setCellValue(totalOrders);
            addSummaryCell(summary, 5, "有效订单").setCellValue(validOrders);
            setNumber(addSummaryCell(summary, 6, "完成率"), completionRate(validOrders, totalOrders), percentage);
            setNumber(addSummaryCell(summary, 7, "平均客单价（元）"), validOrders == 0 ? 0.0 : revenue.doubleValue() / validOrders, currency);
            addSummaryCell(summary, 8, "新增用户").setCellValue(users.stream().mapToInt(UserDay::added).sum());
            addSummaryCell(summary, 9, "期末累计用户").setCellValue(users.getLast().total());

            Sheet daily = createReportSheet(workbook, header, "每日明细",
                    "日期", "营业额（元）", "累计用户", "新增用户", "全部订单", "有效订单", "完成率");
            for (int i = 0; i < days.size(); i++) {
                DailyOrder day = days.get(i);
                UserDay user = users.get(i);
                Row row = daily.createRow(i + 1);
                row.createCell(0).setCellValue(day.day().toString());
                setNumber(row.createCell(1), day.turnover().doubleValue(), currency);
                row.createCell(2).setCellValue(user.total());
                row.createCell(3).setCellValue(user.added());
                row.createCell(4).setCellValue(day.total());
                row.createCell(5).setCellValue(day.completed());
                setNumber(row.createCell(6), completionRate(day.completed(), day.total()), percentage);
            }

            Sheet ranking = createReportSheet(workbook, header, "销量前十", "排名", "商品", "销量");
            ranking.setColumnWidth(1, 44 * 256);
            for (int i = 0; i < sales.size(); i++) {
                GoodsSalesDTO item = sales.get(i);
                Row row = ranking.createRow(i + 1);
                row.createCell(0).setCellValue(i + 1);
                row.createCell(1).setCellValue(salesLabel(item));
                row.createCell(2).setCellValue(item.getNumber());
            }

            workbook.write(output);
            return output.toByteArray();
        }
    }

    private Sheet createReportSheet(Workbook workbook, CellStyle headerStyle, String name, String... headings) {
        Sheet sheet = workbook.createSheet(name);
        Row header = sheet.createRow(0);
        for (int i = 0; i < headings.length; i++) {
            Cell cell = header.createCell(i);
            cell.setCellValue(headings[i]);
            cell.setCellStyle(headerStyle);
            sheet.setColumnWidth(i, 19 * 256);
        }
        sheet.createFreezePane(0, 1);
        return sheet;
    }

    private Cell addSummaryCell(Sheet sheet, int rowIndex, String label) {
        Row row = sheet.createRow(rowIndex);
        row.createCell(0).setCellValue(label);
        return row.createCell(1);
    }

    private void setNumber(Cell cell, double value, CellStyle style) {
        cell.setCellValue(value);
        cell.setCellStyle(style);
    }

    /**
     * 当天结束时的累计用户数及当天新增数。
     */
    private record UserDay(LocalDate date, int total, int added) {
    }
}

package com.bebopze.tdx.quant.backtest.v2.analysis;

import com.bebopze.tdx.quant.common.domain.dto.analysis.TopCountDTO;
import com.bebopze.tdx.quant.dal.entity.BtDailyReturnDO;
import com.bebopze.tdx.quant.dal.entity.BtPositionRecordDO;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.dal.entity.BtTradeRecordDO;
import com.bebopze.tdx.quant.dal.service.IBtDailyReturnService;
import com.bebopze.tdx.quant.dal.service.IBtPositionRecordService;
import com.bebopze.tdx.quant.dal.service.IBtTaskService;
import com.bebopze.tdx.quant.dal.service.IBtTradeRecordService;
import com.bebopze.tdx.quant.service.DataAnalysisService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;


/**
 * v2 回测分析服务。
 *
 * <p>
 * 与 v1 的 {@code BacktestServiceImpl#analysis} 的区别：
 * <ul>
 *     <li>汇总：只读 {@code bt_task} 的标量字段，**不拉任何明细**；</li>
 *     <li>序列：只读 {@code bt_daily_return}（按区间，一行 14 列），返回**列数组**；</li>
 *     <li>单日：按 {@code task_id + trade_date} 精确命中 1 个分片，只返回该日明细；</li>
 *     <li>成交：分页 + 日期窗口；</li>
 *     <li>融资视图：与 v1 {@code DataAnalysisServiceImpl#calcDailyReturn} 同口径（×1.85 逐日复利）。</li>
 * </ul>
 *
 * <p>
 * 不修改任何 v1 类；查询全部走现有 DAO 方法（索引已覆盖 {@code task_id + trade_date}）。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@Slf4j
@Service
public class BtV2AnalysisService {


    /**
     * 融资账户保证金比例（与 v1 一致：1.85）
     */
    private static final double MARGIN_RATIO = 1.85;

    private static final int MAX_SERIES_DAYS = 30_000;
    private static final int MAX_PAGE_SIZE = 1_000;
    private static final int MAX_RANGE_DAYS_FOR_AGG = 800;


    @Autowired
    private IBtTaskService btTaskService;

    @Autowired
    private IBtDailyReturnService btDailyReturnService;

    @Autowired
    private IBtPositionRecordService btPositionRecordService;

    @Autowired
    private IBtTradeRecordService btTradeRecordService;

    @Autowired
    private DataAnalysisService dataAnalysisService;


    // =================================================================================================================
    // summary

    public BtV2AnalysisDTO.Summary summary(Long taskId) {
        BtTaskDO task = requireTask(taskId);

        BtV2AnalysisDTO.Summary dto = new BtV2AnalysisDTO.Summary();
        dto.setTask(task);
        dto.setDataRange(task.getStartDate() + " ~ " + task.getEndDate());
        dto.setMetrics(metrics(task));

        List<BtDailyReturnDO> list = btDailyReturnService.listByTaskIdAndTradeDateRange(
                taskId, task.getStartDate(), min(task.getEndDate(), LocalDate.now()));
        dto.setDailyReturnCount(list == null ? 0 : list.size());
        return dto;
    }


    private Map<String, Object> metrics(BtTaskDO task) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totalReturnPct", task.getTotalReturnPct());
        m.put("annualReturnPct", task.getAnnualReturnPct());
        m.put("maxDrawdownPct", task.getMaxDrawdownPct());
        m.put("winPct", task.getWinPct());
        m.put("profitFactor", task.getProfitFactor());
        m.put("sharpeRatio", task.getSharpeRatio());
        m.put("totalDays", task.getTotalDays());
        m.put("totalTrades", task.getTotalTrades());
        m.put("finalNav", task.getFinalNav());
        m.put("finalCapital", task.getFinalCapital());
        m.put("failFastFlag", task.getFailFastFlag());
        return m;
    }


    // =================================================================================================================
    // series

    /**
     * 净值 / 收益率序列（列数组）。
     *
     * <p>
     * 口径与 v1 一致：区间首日 nav=1.0000、capital=1,000,000；融资账户按日收益 ×1.85 复利重算。
     */
    public BtV2AnalysisDTO.Series series(Long taskId, LocalDate startDate, LocalDate endDate) {
        BtTaskDO task = requireTask(taskId);

        LocalDate start = startDate == null ? task.getStartDate() : startDate;
        LocalDate end = endDate == null ? min(task.getEndDate(), LocalDate.now()) : endDate;
        Assert.isTrue(!start.isAfter(end), "startDate 不能大于 endDate");

        List<BtDailyReturnDO> list = btDailyReturnService.listByTaskIdAndTradeDateRange(taskId, start, end);
        list = list == null ? new ArrayList<>() : list;

        int n = list.size();
        Assert.isTrue(n <= MAX_SERIES_DAYS, "区间过大：" + n + " 天");

        BtV2AnalysisDTO.Series dto = new BtV2AnalysisDTO.Series();
        dto.setSize(n);
        dto.setStartDate(start.toString());
        dto.setEndDate(end.toString());

        dto.setTradeDate(new String[n]);
        dto.setNav(new double[n]);
        dto.setMarginNav(new double[n]);
        dto.setDailyReturn(new double[n]);
        dto.setMarginDailyReturn(new double[n]);
        dto.setProfitLossAmount(new double[n]);
        dto.setMarginProfitLossAmount(new double[n]);
        dto.setCapital(new double[n]);
        dto.setMarketValue(new double[n]);
        dto.setAvlCapital(new double[n]);
        dto.setBuyCapital(new double[n]);
        dto.setSellCapital(new double[n]);
        dto.setPositionPct(new double[n]);
        dto.setPositionLimitPct(new double[n]);
        dto.setPosCount(new int[n]);

        double nav = 1.0;
        double capital = 100_0000;
        double marginNav = 1.0;
        double marginCapital = 100_0000;

        for (int i = 0; i < n; i++) {
            BtDailyReturnDO e = list.get(i);

            double dr = e.getDailyReturn() == null ? 0 : e.getDailyReturn().doubleValue();
            double mdr = 0.0;

            if (i > 0) {
                mdr = dr * MARGIN_RATIO;
                nav *= (1 + dr);
                capital *= (1 + dr);
                marginNav *= (1 + mdr);
                marginCapital *= (1 + mdr);
            }

            double dbCapital = e.getCapital() == null || e.getCapital().doubleValue() == 0
                    ? 1.0 : e.getCapital().doubleValue();

            dto.getTradeDate()[i] = e.getTradeDate().toString();
            dto.getNav()[i] = round(nav, 4);
            dto.getMarginNav()[i] = round(marginNav, 4);
            dto.getDailyReturn()[i] = round(dr, 4);
            dto.getMarginDailyReturn()[i] = round(mdr, 4);
            dto.getCapital()[i] = round(capital, 2);
            dto.getMarketValue()[i] = round(capital * dv(e.getMarketValue()) / dbCapital, 2);
            dto.getAvlCapital()[i] = round(capital * dv(e.getAvlCapital()) / dbCapital, 2);
            dto.getBuyCapital()[i] = round(capital * dv(e.getBuyCapital()) / dbCapital, 2);
            dto.getSellCapital()[i] = round(capital * dv(e.getSellCapital()) / dbCapital, 2);
            dto.getProfitLossAmount()[i] = round(capital * dv(e.getProfitLossAmount()) / dbCapital, 2);
            dto.getMarginProfitLossAmount()[i] = round(marginCapital * dv(e.getProfitLossAmount()) / dbCapital, 2);
            dto.getPositionPct()[i] = round(dv(e.getPositionPct()), 2);
            dto.getPositionLimitPct()[i] = round(dv(e.getPositionLimitPct()), 2);
            dto.getPosCount()[i] = e.getPosCount();
        }

        return dto;
    }


    // =================================================================================================================
    // day

    public BtV2AnalysisDTO.DayDetail day(Long taskId, LocalDate tradeDate) {
        requireTask(taskId);
        Assert.notNull(tradeDate, "tradeDate 不能为空");

        BtV2AnalysisDTO.DayDetail dto = new BtV2AnalysisDTO.DayDetail();
        dto.setTradeDate(tradeDate.toString());

        List<BtDailyReturnDO> daily = btDailyReturnService.listByTaskIdAndTradeDateRange(taskId, tradeDate, tradeDate);
        dto.setDailyReturn(daily == null || daily.isEmpty() ? null : daily.get(0));

        dto.setPositions(nullSafe(btPositionRecordService.listByTaskIdAndTradeDateAndPosType(taskId, tradeDate, 1)));
        dto.setClearPositions(nullSafe(btPositionRecordService.listByTaskIdAndTradeDateAndPosType(taskId, tradeDate, 2)));
        dto.setTrades(nullSafe(btTradeRecordService.listByTaskIdAndTradeDate(taskId, tradeDate)));

        return dto;
    }


    // =================================================================================================================
    // positions / clears 分页（按日期或日期窗口，独立查询）

    public BtV2AnalysisDTO.Page<BtPositionRecordDO> positions(Long taskId, Integer positionType,
                                                              LocalDate tradeDate,
                                                              LocalDate startDate, LocalDate endDate,
                                                              int page, int size) {
        BtTaskDO task = requireTask(taskId);
        int type = positionType == null ? 1 : positionType;
        page = Math.max(1, page);
        size = Math.min(MAX_PAGE_SIZE, Math.max(1, size));

        List<BtPositionRecordDO> list;
        if (tradeDate != null) {
            list = nullSafe(btPositionRecordService.listByTaskIdAndTradeDateAndPosType(taskId, tradeDate, type));
        } else {
            LocalDate start = startDate == null ? task.getStartDate() : startDate;
            LocalDate end = endDate == null ? min(task.getEndDate(), LocalDate.now()) : endDate;
            Assert.isTrue(!start.isAfter(end), "startDate 不能大于 endDate");
            list = nullSafe(btPositionRecordService.listByTaskIdAndTradeDateRange(taskId, start, end));
            list = list.stream().filter(x -> type == (x.getPositionType() == null ? 1 : x.getPositionType()))
                    .sorted(Comparator.comparing(BtPositionRecordDO::getTradeDate,
                                    Comparator.nullsLast(Comparator.naturalOrder()))
                            .thenComparing(x -> x.getId() == null ? 0L : x.getId()))
                    .collect(Collectors.toList());
        }
        int total = list.size();
        int from = Math.min((page - 1) * size, total);
        int to = Math.min(from + size, total);
        return BtV2AnalysisDTO.Page.of(total, page, size, list.subList(from, to));
    }


    // =================================================================================================================
    // trades 分页

    public BtV2AnalysisDTO.Page<BtTradeRecordDO> trades(Long taskId,
                                                        LocalDate startDate,
                                                        LocalDate endDate,
                                                        String stockCode,
                                                        int page,
                                                        int size) {
        BtTaskDO task = requireTask(taskId);

        LocalDate start = startDate == null ? task.getStartDate() : startDate;
        LocalDate end = endDate == null ? min(task.getEndDate(), LocalDate.now()) : endDate;
        Assert.isTrue(!start.isAfter(end), "startDate 不能大于 endDate");

        page = Math.max(1, page);
        size = Math.min(MAX_PAGE_SIZE, Math.max(1, size));

        List<BtTradeRecordDO> list;
        if (stockCode != null && !stockCode.isBlank()) {
            list = nullSafe(btTradeRecordService.listByTaskIdAndStockCode(taskId, stockCode));
            list = list.stream()
                       .filter(t -> t.getTradeDate() != null
                               && !t.getTradeDate().isBefore(start)
                               && !t.getTradeDate().isAfter(end))
                       .sorted(Comparator.comparing(BtTradeRecordDO::getTradeDate)
                                         .thenComparing(t -> t.getId() == null ? 0L : t.getId()))
                       .collect(Collectors.toList());
        } else {
            list = nullSafe(btTradeRecordService.listByTaskIdAndTradeDateRange(taskId, start, end));
            list = list.stream()
                       .sorted(Comparator.comparing(BtTradeRecordDO::getTradeDate)
                                         .thenComparing(t -> t.getId() == null ? 0L : t.getId()))
                       .collect(Collectors.toList());
        }

        int total = list.size();
        int from = Math.min((page - 1) * size, total);
        int to = Math.min(from + size, total);
        return BtV2AnalysisDTO.Page.of(total, page, size, list.subList(from, to));
    }


    // =================================================================================================================
    // 榜单统计（有界区间）

    public BtV2AnalysisDTO.Page<TopCountDTO> topCount(Long taskId,
                                                      LocalDate startDate,
                                                      LocalDate endDate,
                                                      int page,
                                                      int size) {
        BtTaskDO task = requireTask(taskId);

        LocalDate end = endDate == null ? min(task.getEndDate(), LocalDate.now()) : endDate;
        LocalDate start = startDate == null ? end.minusDays(MAX_RANGE_DAYS_FOR_AGG) : startDate;
        Assert.isTrue(!start.isAfter(end), "startDate 不能大于 endDate");
        Assert.isTrue(java.time.temporal.ChronoUnit.DAYS.between(start, end) <= MAX_RANGE_DAYS_FOR_AGG,
                      "top-count 区间请控制在 " + MAX_RANGE_DAYS_FOR_AGG + " 天内");

        page = Math.max(1, page);
        size = Math.min(MAX_PAGE_SIZE, Math.max(1, size));

        List<BtTradeRecordDO> trades = nullSafe(btTradeRecordService.listByTaskIdAndTradeDateRange(taskId, start, end));
        List<BtPositionRecordDO> positions = nullSafe(btPositionRecordService.listByTaskIdAndTradeDateRange(taskId, start, end));

        List<TopCountDTO> all = nullSafe(dataAnalysisService.countDTOList(trades, positions));

        int total = all.size();
        int from = Math.min((page - 1) * size, total);
        int to = Math.min(from + size, total);
        return BtV2AnalysisDTO.Page.of(total, page, size, all.subList(from, to));
    }


    // =================================================================================================================
    // helpers

    private BtTaskDO requireTask(Long taskId) {
        Assert.notNull(taskId, "taskId 不能为空");
        BtTaskDO task = btTaskService.getById(taskId);
        Assert.notNull(task, "task 不存在：" + taskId);
        return task;
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.isBefore(b) ? a : b;
    }

    private static double dv(BigDecimal v) {
        return v == null ? 0.0 : v.doubleValue();
    }

    private static <T> List<T> nullSafe(List<T> list) {
        return list == null ? new ArrayList<>() : list;
    }

    private static double round(double v, int scale) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return 0.0;
        }
        return BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP).doubleValue();
    }


}
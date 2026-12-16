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
import java.time.YearMonth;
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
        dto.setMarginCapital(new double[n]);
        dto.setMarginMarketValue(new double[n]);
        dto.setMarginAvlCapital(new double[n]);
        dto.setMarginBuyCapital(new double[n]);
        dto.setMarginSellCapital(new double[n]);
        dto.setPositionPct(new double[n]);
        dto.setPositionLimitPct(new double[n]);
        dto.setPosCount(new int[n]);

        double marginNav = 1.0;
        double marginCapital = 100_0000;
        double baseNav = 0;
        double baseCapital = 0;

        for (int i = 0; i < n; i++) {
            BtDailyReturnDO e = list.get(i);

            double dr = e.getDailyReturn() == null ? 0 : e.getDailyReturn().doubleValue();
            double mdr = 0.0;

            // 普通账户使用 bt_daily_return 持久化的 nav/capital 作为真值。
            // 旧实现用 daily_return 重新复利，daily_return 只保留 4 位小数，
            // 会造成最终净值/收益/回撤与 bt_task 汇总不一致（例如 8213：
            // 5.2348 vs 5.2335、423.48% vs 423.35%）。
            double storedNav = e.getNav() == null ? 1.0 : e.getNav().doubleValue();
            double storedCapital = e.getCapital() == null || e.getCapital().doubleValue() == 0
                    ? 1_000_000 : e.getCapital().doubleValue();
            if (i == 0) {
                baseNav = storedNav <= 0 ? 1.0 : storedNav;
                baseCapital = storedCapital <= 0 ? 1_000_000 : storedCapital;
            }

            // 区间查询保持“区间首日 nav=1、capital=100万”的统计口径，
            // 但使用持久化 nav/capital 的比例，而不是用四舍五入后的 daily_return 累乘。
            double normalNav = storedNav / baseNav;
            double normalCapital = 1_000_000 * storedCapital / baseCapital;

            if (i > 0) {
                mdr = dr * MARGIN_RATIO;
                marginNav *= (1 + mdr);
                marginCapital *= (1 + mdr);
            }

            dto.getTradeDate()[i] = e.getTradeDate().toString();
            dto.getNav()[i] = round(normalNav, 4);
            dto.getMarginNav()[i] = round(marginNav, 4);
            dto.getDailyReturn()[i] = round(dr, 4);
            dto.getMarginDailyReturn()[i] = round(mdr, 4);
            dto.getCapital()[i] = round(normalCapital, 2);
            dto.getMarketValue()[i] = round(normalCapital * dv(e.getMarketValue()) / storedCapital, 2);
            dto.getAvlCapital()[i] = round(normalCapital * dv(e.getAvlCapital()) / storedCapital, 2);
            dto.getBuyCapital()[i] = round(normalCapital * dv(e.getBuyCapital()) / storedCapital, 2);
            dto.getSellCapital()[i] = round(normalCapital * dv(e.getSellCapital()) / storedCapital, 2);
            dto.getMarginCapital()[i] = round(marginCapital, 2);
            dto.getMarginMarketValue()[i] = round(marginCapital * dv(e.getMarketValue()) / storedCapital, 2);
            dto.getMarginAvlCapital()[i] = round(marginCapital * dv(e.getAvlCapital()) / storedCapital, 2);
            dto.getMarginBuyCapital()[i] = round(marginCapital * dv(e.getBuyCapital()) / storedCapital, 2);
            dto.getMarginSellCapital()[i] = round(marginCapital * dv(e.getSellCapital()) / storedCapital, 2);
            dto.getProfitLossAmount()[i] = round(normalCapital * dv(e.getProfitLossAmount()) / storedCapital, 2);
            dto.getMarginProfitLossAmount()[i] = round(marginCapital * dv(e.getProfitLossAmount()) / storedCapital, 2);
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
    // 聚合：月度收益 / 卖出原因 / 标的贡献

    public List<BtV2AnalysisDTO.MonthlyReturn> monthlyReturns(Long taskId,
                                                              LocalDate startDate,
                                                              LocalDate endDate,
                                                              String accountType) {
        BtTaskDO task = requireTask(taskId);
        LocalDate start = startDate == null ? task.getStartDate() : startDate;
        LocalDate end = endDate == null ? min(task.getEndDate(), LocalDate.now()) : endDate;
        Assert.isTrue(!start.isAfter(end), "startDate 不能大于 endDate");
        List<BtDailyReturnDO> rows = nullSafe(btDailyReturnService.listByTaskIdAndTradeDateRange(taskId, start, end));
        Map<YearMonth, Double> factors = new TreeMap<>();
        for (BtDailyReturnDO x : rows) {
            if (x.getTradeDate() == null) continue;
            double r = dv(x.getDailyReturn());
            if ("margin".equalsIgnoreCase(accountType)) r *= MARGIN_RATIO;
            factors.merge(YearMonth.from(x.getTradeDate()), 1 + r, (a, b) -> a * b);
        }
        List<BtV2AnalysisDTO.MonthlyReturn> list = new ArrayList<>();
        factors.forEach((ym, f) -> {
            BtV2AnalysisDTO.MonthlyReturn d = new BtV2AnalysisDTO.MonthlyReturn();
            d.setYear(ym.getYear());
            d.setMonth(ym.getMonthValue());
            d.setReturnPct(round((f - 1) * 100, 2));
            list.add(d);
        });
        return list;
    }

    public List<BtV2AnalysisDTO.SellReason> sellReasons(Long taskId,
                                                        LocalDate startDate,
                                                        LocalDate endDate,
                                                        String accountType) {
        BtTaskDO task = requireTask(taskId);
        LocalDate start = startDate == null ? task.getStartDate() : startDate;
        LocalDate end = endDate == null ? min(task.getEndDate(), LocalDate.now()) : endDate;
        Assert.isTrue(!start.isAfter(end), "startDate 不能大于 endDate");
        List<BtTradeRecordDO> rows = nullSafe(btTradeRecordService.listByTaskIdAndTradeDateRange(taskId, start, end));
        Map<String, Long> counts = new HashMap<>();
        for (BtTradeRecordDO x : rows) {
            if (x.getTradeType() == null || x.getTradeType() != 2) continue;
            String reason = x.getTradeSignalDesc() == null || x.getTradeSignalDesc().isBlank()
                    ? "未知" : x.getTradeSignalDesc();
            counts.merge(reason, 1L, Long::sum);
        }
        return counts.entrySet().stream()
                     .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                     .map(e -> {
                         BtV2AnalysisDTO.SellReason d = new BtV2AnalysisDTO.SellReason();
                         d.setReason(e.getKey());
                         d.setCount(e.getValue());
                         return d;
                     }).collect(Collectors.toList());
    }

    public BtV2AnalysisDTO.ContributionReport contribution(Long taskId,
                                                           LocalDate startDate,
                                                           LocalDate endDate,
                                                           String accountType) {
        BtTaskDO task = requireTask(taskId);
        LocalDate start = startDate == null ? task.getStartDate() : startDate;
        LocalDate end = endDate == null ? min(task.getEndDate(), LocalDate.now()) : endDate;
        Assert.isTrue(!start.isAfter(end), "startDate 不能大于 endDate");

        // 以每日账户盈亏为总额，按当日各标的的 capTodayPnl 权重归因到标的
        List<BtDailyReturnDO> dailyRows = nullSafe(btDailyReturnService.listByTaskIdAndTradeDateRange(taskId, start, end));
        Map<LocalDate, Double> dayPnl = new HashMap<>();
        for (BtDailyReturnDO x : dailyRows) {
            if (x.getTradeDate() != null) dayPnl.put(x.getTradeDate(), dv(x.getProfitLossAmount()));
        }
        List<BtPositionRecordDO> positions = nullSafe(btPositionRecordService.listByTaskIdAndTradeDateRange(taskId, start, end));
        Map<LocalDate, List<BtPositionRecordDO>> byDate = new HashMap<>();
        for (BtPositionRecordDO x : positions) {
            if (x.getTradeDate() != null) byDate.computeIfAbsent(x.getTradeDate(), k -> new ArrayList<>()).add(x);
        }

        Map<String, BtV2AnalysisDTO.Contribution> map = new HashMap<>();
        double residual = 0;
        double marginFactor = "margin".equalsIgnoreCase(accountType) ? MARGIN_RATIO : 1.0;
        for (Map.Entry<LocalDate, Double> e : dayPnl.entrySet()) {
            double total = e.getValue() * marginFactor;
            if (Math.abs(total) < 1e-9) continue;
            List<BtPositionRecordDO> rows = byDate.getOrDefault(e.getKey(), Collections.emptyList());
            double weightSum = rows.stream().mapToDouble(x -> Math.abs(dv(x.getCapTodayPnl()))).sum();
            if (weightSum < 1e-9) {
                residual += total;
                continue;
            }
            for (BtPositionRecordDO x : rows) {
                String code = x.getStockCode() == null ? "" : x.getStockCode();
                BtV2AnalysisDTO.Contribution c = map.computeIfAbsent(code, k -> {
                    BtV2AnalysisDTO.Contribution n = new BtV2AnalysisDTO.Contribution();
                    n.setStockCode(x.getStockCode());
                    n.setStockName(x.getStockName());
                    n.setPnl(0);
                    return n;
                });
                double add = total * Math.abs(dv(x.getCapTodayPnl())) / weightSum;
                c.setPnl(round(c.getPnl() + add, 2));
            }
        }
        if (Math.abs(residual) > 0.009) {
            BtV2AnalysisDTO.Contribution other = new BtV2AnalysisDTO.Contribution();
            other.setStockCode("");
            other.setStockName("其他/未归因");
            other.setPnl(round(residual, 2));
            map.put("__residual__", other);
        }

        double initial = dv(task.getInitialCapital());
        double totalProfit = 0, totalLoss = 0;
        List<BtV2AnalysisDTO.Contribution> profits = new ArrayList<>();
        List<BtV2AnalysisDTO.Contribution> losses = new ArrayList<>();
        for (BtV2AnalysisDTO.Contribution x : map.values()) {
            if (x.getPnl() > 0) {
                profits.add(x);
                totalProfit += x.getPnl();
            } else if (x.getPnl() < 0) {
                losses.add(x);
                totalLoss += x.getPnl();
            }
        }
        profits.sort(Comparator.comparingDouble(BtV2AnalysisDTO.Contribution::getPnl).reversed());
        losses.sort(Comparator.comparingDouble(BtV2AnalysisDTO.Contribution::getPnl));
        BtV2AnalysisDTO.ContributionReport report = new BtV2AnalysisDTO.ContributionReport();
        report.setTotalProfit(round(totalProfit, 2));
        report.setTotalLoss(round(totalLoss, 2));
        report.setProfits(capContribution(profits, totalProfit, initial, true));
        report.setLosses(capContribution(losses, totalLoss, initial, false));
        return report;
    }

    private static List<BtV2AnalysisDTO.Contribution> capContribution(
            List<BtV2AnalysisDTO.Contribution> all, double total, double initial, boolean profit) {
        List<BtV2AnalysisDTO.Contribution> result = new ArrayList<>();
        int n = Math.min(10, all.size());
        double otherPnl = 0;
        for (int i = 0; i < n; i++) {
            BtV2AnalysisDTO.Contribution x = all.get(i);
            x.setSharePct(round(total == 0 ? 0 : Math.abs(x.getPnl()) / Math.abs(total) * 100, 2));
            x.setNavContribution(round(initial == 0 ? 0 : x.getPnl() / initial, 4));
            result.add(x);
        }
        for (int i = n; i < all.size(); i++) otherPnl += all.get(i).getPnl();
        if (all.size() > n) {
            BtV2AnalysisDTO.Contribution other = new BtV2AnalysisDTO.Contribution();
            other.setStockCode("");
            other.setStockName("其他");
            other.setPnl(round(otherPnl, 2));
            other.setSharePct(round(total == 0 ? 0 : Math.abs(otherPnl) / Math.abs(total) * 100, 2));
            other.setNavContribution(round(initial == 0 ? 0 : otherPnl / initial, 4));
            result.add(other);
        }
        return result;
    }


    // =================================================================================================================
    // positions / clears 分页（按日期或日期窗口，独立查询）

    public BtV2AnalysisDTO.Page<BtPositionRecordDO> positions(Long taskId, Integer positionType,
                                                              LocalDate tradeDate,
                                                              LocalDate startDate, LocalDate endDate,
                                                              int page, int size,
                                                              String sortBy, String sortDir) {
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
                       .collect(Collectors.toList());
        }
        list = new ArrayList<>(list);
        list.sort(positionComparator(sortBy, sortDir));
        int total = list.size();
        // 持仓是“某一天的快照”；跨多天把 positionPct/市值/数量相加没有组合含义。
        // 单日筛选保留合计，区间查询不返回误导性的合计行。
        BtV2AnalysisDTO.ListSummary summary = tradeDate == null ? null : positionSummary(list);
        int from = Math.min((page - 1) * size, total);
        int to = Math.min(from + size, total);
        return BtV2AnalysisDTO.Page.of(total, page, size, list.subList(from, to), summary);
    }


    // =================================================================================================================
    // trades 分页

    public BtV2AnalysisDTO.Page<BtTradeRecordDO> trades(Long taskId,
                                                        LocalDate startDate,
                                                        LocalDate endDate,
                                                        String stockCode,
                                                        int page,
                                                        int size,
                                                        String sortBy, String sortDir) {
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
                       .collect(Collectors.toList());
        } else {
            list = nullSafe(btTradeRecordService.listByTaskIdAndTradeDateRange(taskId, start, end));
        }

        list = new ArrayList<>(list);
        list.sort(tradeComparator(sortBy, sortDir));
        int total = list.size();
        BtV2AnalysisDTO.ListSummary summary = tradeSummary(list);
        int from = Math.min((page - 1) * size, total);
        int to = Math.min(from + size, total);
        return BtV2AnalysisDTO.Page.of(total, page, size, list.subList(from, to), summary);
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


    private static BtV2AnalysisDTO.ListSummary positionSummary(List<BtPositionRecordDO> list) {
        BtV2AnalysisDTO.ListSummary s = new BtV2AnalysisDTO.ListSummary();
        s.setCount(list.size());
        double cost = 0, mv = 0, pnl = 0, today = 0, pct = 0, todayPct = 0, change = 0;
        int holdDays = 0;
        long qty = 0, avl = 0;
        for (BtPositionRecordDO x : list) {
            long q = x.getQuantity() == null ? 0 : x.getQuantity();
            qty += q;
            avl += x.getAvlQuantity() == null ? 0 : x.getAvlQuantity();
            double c = dv(x.getAvgCostPrice()) * q;
            double m = dv(x.getMarketValue());
            cost += c;
            mv += m;
            pnl += dv(x.getCapTotalPnl());
            today += dv(x.getCapTodayPnl());
            pct += dv(x.getPositionPct());
            todayPct += dv(x.getCapTodayPnlPct());
            change += dv(x.getChangePct());
            holdDays += x.getHoldingDays() == null ? 0 : x.getHoldingDays();
        }
        s.setQuantity(qty);
        s.setAvlQuantity(avl);
        s.setCostAmount(round(cost, 2));
        s.setMarketValue(round(mv, 2));
        s.setPositionPct(round(pct, 2));
        s.setCapTotalPnl(round(pnl, 2));
        s.setCapTotalPnlPct(round(cost > 0 ? pnl / cost * 100 : 0, 2));
        s.setCapTodayPnl(round(today, 2));
        s.setCapTodayPnlPct(round(mv - today > 0 ? today / (mv - today) * 100 : 0, 2));
        s.setChangePct(round(mv > 0 ? change / list.size() : 0, 2));
        s.setAvgHoldingDays(round(list.isEmpty() ? 0 : holdDays * 1.0 / list.size(), 2));
        return s;
    }

    private static BtV2AnalysisDTO.ListSummary tradeSummary(List<BtTradeRecordDO> list) {
        BtV2AnalysisDTO.ListSummary s = new BtV2AnalysisDTO.ListSummary();
        s.setCount(list.size());
        long qty = 0;
        double amount = 0, fee = 0, pct = 0;
        for (BtTradeRecordDO x : list) {
            qty += x.getQuantity() == null ? 0 : x.getQuantity();
            amount += dv(x.getAmount());
            fee += dv(x.getFee());
            pct += dv(x.getPositionPct());
        }
        s.setQuantity(qty);
        s.setAmount(round(amount, 2));
        s.setFee(round(fee, 2));
        // 成交记录中的 positionPct 是每笔成交占当时资金的比例，合计没有组合含义。
        s.setPositionPct(null);
        return s;
    }

    private static Comparator<BtPositionRecordDO> positionComparator(String sortBy, String dir) {
        String key = sortBy == null ? "tradeDate" : sortBy;
        Comparator<BtPositionRecordDO> c = switch (key) {
            case "stockCode" -> Comparator.comparing(BtPositionRecordDO::getStockCode,
                                                     Comparator.nullsLast(String::compareTo));
            case "stockName" -> Comparator.comparing(BtPositionRecordDO::getStockName,
                                                     Comparator.nullsLast(String::compareTo));
            case "topBlockSet" -> Comparator.comparing(BtPositionRecordDO::getTopBlockSet,
                                                       Comparator.nullsLast(String::compareTo));
            case "avgCostPrice" -> Comparator.comparing(BtPositionRecordDO::getAvgCostPrice,
                                                        Comparator.nullsLast(BigDecimal::compareTo));
            case "closePrice" -> Comparator.comparing(BtPositionRecordDO::getClosePrice,
                                                      Comparator.nullsLast(BigDecimal::compareTo));
            case "quantity" -> Comparator.comparing(BtPositionRecordDO::getQuantity,
                                                    Comparator.nullsLast(Integer::compareTo));
            case "avlQuantity" -> Comparator.comparing(BtPositionRecordDO::getAvlQuantity,
                                                       Comparator.nullsLast(Integer::compareTo));
            case "marketValue" -> Comparator.comparing(BtPositionRecordDO::getMarketValue,
                                                       Comparator.nullsLast(BigDecimal::compareTo));
            case "positionPct" -> Comparator.comparing(BtPositionRecordDO::getPositionPct,
                                                       Comparator.nullsLast(BigDecimal::compareTo));
            case "capTotalPnl" -> Comparator.comparing(BtPositionRecordDO::getCapTotalPnl,
                                                       Comparator.nullsLast(BigDecimal::compareTo));
            case "capTotalPnlPct" -> Comparator.comparing(BtPositionRecordDO::getCapTotalPnlPct,
                                                          Comparator.nullsLast(BigDecimal::compareTo));
            case "capTodayPnl" -> Comparator.comparing(BtPositionRecordDO::getCapTodayPnl,
                                                       Comparator.nullsLast(BigDecimal::compareTo));
            case "capTodayPnlPct" -> Comparator.comparing(BtPositionRecordDO::getCapTodayPnlPct,
                                                          Comparator.nullsLast(BigDecimal::compareTo));
            case "changePct" -> Comparator.comparing(BtPositionRecordDO::getChangePct,
                                                     Comparator.nullsLast(BigDecimal::compareTo));
            case "buyDate" -> Comparator.comparing(BtPositionRecordDO::getBuyDate,
                                                   Comparator.nullsLast(LocalDate::compareTo));
            case "holdingDays" -> Comparator.comparing(BtPositionRecordDO::getHoldingDays,
                                                       Comparator.nullsLast(Integer::compareTo));
            default -> Comparator.comparing(BtPositionRecordDO::getTradeDate,
                                            Comparator.nullsLast(LocalDate::compareTo));
        };
        c = c.thenComparing(x -> x.getId() == null ? 0L : x.getId());
        return "desc".equalsIgnoreCase(dir) ? c.reversed() : c;
    }

    private static Comparator<BtTradeRecordDO> tradeComparator(String sortBy, String dir) {
        String key = sortBy == null ? "tradeDate" : sortBy;
        Comparator<BtTradeRecordDO> c = switch (key) {
            case "tradeType" -> Comparator.comparing(BtTradeRecordDO::getTradeType,
                                                     Comparator.nullsLast(Integer::compareTo));
            case "tradeSignalDesc" -> Comparator.comparing(BtTradeRecordDO::getTradeSignalDesc,
                                                           Comparator.nullsLast(String::compareTo));
            case "stockCode" -> Comparator.comparing(BtTradeRecordDO::getStockCode,
                                                     Comparator.nullsLast(String::compareTo));
            case "stockName" -> Comparator.comparing(BtTradeRecordDO::getStockName,
                                                     Comparator.nullsLast(String::compareTo));
            case "price" -> Comparator.comparing(BtTradeRecordDO::getPrice,
                                                 Comparator.nullsLast(BigDecimal::compareTo));
            case "quantity" -> Comparator.comparing(BtTradeRecordDO::getQuantity,
                                                    Comparator.nullsLast(Integer::compareTo));
            case "amount" -> Comparator.comparing(BtTradeRecordDO::getAmount,
                                                  Comparator.nullsLast(BigDecimal::compareTo));
            case "positionPct" -> Comparator.comparing(BtTradeRecordDO::getPositionPct,
                                                       Comparator.nullsLast(BigDecimal::compareTo));
            case "fee" -> Comparator.comparing(BtTradeRecordDO::getFee,
                                               Comparator.nullsLast(BigDecimal::compareTo));
            default -> Comparator.comparing(BtTradeRecordDO::getTradeDate,
                                            Comparator.nullsLast(LocalDate::compareTo));
        };
        c = c.thenComparing(x -> x.getId() == null ? 0L : x.getId());
        return "desc".equalsIgnoreCase(dir) ? c.reversed() : c;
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
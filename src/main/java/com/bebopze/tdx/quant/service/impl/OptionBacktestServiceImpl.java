package com.bebopze.tdx.quant.service.impl;

import com.bebopze.tdx.quant.dal.entity.ObtCloseRecordDO;
import com.bebopze.tdx.quant.dal.entity.ObtDailyEquityDO;
import com.bebopze.tdx.quant.dal.entity.ObtDailyPositionDO;
import com.bebopze.tdx.quant.dal.entity.ObtSignalEventDO;
import com.bebopze.tdx.quant.dal.entity.ObtTaskDO;
import com.bebopze.tdx.quant.dal.entity.ObtTaskLogDO;
import com.bebopze.tdx.quant.dal.entity.ObtTradeDO;
import com.bebopze.tdx.quant.dal.mapper.BaseOptionMapper;
import com.bebopze.tdx.quant.dal.mapper.BaseOptionUnderlyingMapper;
import com.bebopze.tdx.quant.dal.mapper.QaMarketMidCycleMapper;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsCycleSummaryDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsBuyAllocationDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsMonthlyReturnDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPageDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPositionPageDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsRiskMetricsDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsStatsDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsSubmitDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsTaskDetailDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsUnderlyingMetaDTO;
import com.bebopze.tdx.quant.optionbs.*;
import com.bebopze.tdx.quant.service.OptionBacktestService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;


/**
 * 期权 BS 回测 - 应用服务（创建 / 异步执行 / 查询 / 导出）
 *
 * @author bebopze
 * @date 2026/12/7
 */
@Slf4j
@Service
public class OptionBacktestServiceImpl implements OptionBacktestService {


    @Autowired
    @Qualifier("optionBsExecutor")
    private ExecutorService executor;

    private static final ConcurrentHashMap<Long, Boolean> cancelFlags = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, Integer> progressMap = new ConcurrentHashMap<>();
    /**
     * 结果落库是多表 delete+批量 insert；并发提交时 InnoDB gap lock 可能互锁，串行化落库阶段。
     */
    private static final Object RESULT_SAVE_LOCK = new Object();


    @Autowired
    private OptionBtRepository repo;

    @Autowired
    private QaMarketMidCycleMapper signalMapper;

    @Autowired
    private BaseOptionMapper optionMapper;

    @Autowired
    private BaseOptionUnderlyingMapper underlyingMapper;


    @Override
    public OptionBsSubmitDTO submit(OptionBtParams p) {
        validate(p);
        String taskNo = repo.nextTaskNo();
        long id = repo.createTask(p, taskNo);
        cancelFlags.put(id, false);
        progressMap.put(id, 0);
        executor.submit(() -> runTask(id, p, taskNo));
        return new OptionBsSubmitDTO(id, taskNo, 0);
    }


    @Override
    public void cancel(long id) {
        cancelFlags.put(id, true);
        repo.updateTask(id, 4, 100, "用户取消");
        repo.log(id, "WARN", "用户取消任务");
    }


    // ------------------------------------------------------------------ 查询


    @Override
    public OptionBsPageDTO<ObtTaskDO> page(int page,
                                           int size,
                                           String keyword,
                                           Integer status,
                                           String signalMode,
                                           String underlyingCode,
                                           String startDate,
                                           String endDate,
                                           String sortBy,
                                           String sortDir) {

        return repo.page(page, size, keyword, status, signalMode, underlyingCode, startDate, endDate, sortBy, sortDir);
    }


    @Override
    public OptionBsTaskDetailDTO detail(long id) {
        OptionBsTaskDetailDTO task = repo.getTask(id);
        if (task == null) return null;
        Integer liveProgress = progressMap.get(id);
        task.setProgress(liveProgress != null ? liveProgress : task.getProgress());
        task.setEquityCount(repo.equityCount(id));
        task.setPositionDates(repo.positionDates(id));
        return task;
    }


    @Override
    public List<ObtDailyEquityDO> equity(long id, String from, String to) {
        return repo.equity(id, from, to);
    }

    public OptionBsPositionPageDTO positions(long id, String date, int page, int size) {
        return repo.positions(id, date, page, size);
    }


    @Override
    public OptionBsPageDTO<ObtTradeDO> trades(long id,
                                              int page,
                                              int size,
                                              String type,
                                              String reason,
                                              String optionCode,
                                              String from,
                                              String to) {

        return repo.trades(id, page, size, type, reason, optionCode, from, to);
    }


    @Override
    public OptionBsPageDTO<ObtCloseRecordDO> closes(long id,
                                                    int page,
                                                    int size,
                                                    String reason,
                                                    String from,
                                                    String to) {
        return repo.closes(id, page, size, reason, from, to);
    }


    @Override
    public List<ObtSignalEventDO> signals(long id) {
        return repo.signals(id);
    }


    @Override
    public List<ObtTaskLogDO> logs(long id, int limit) {
        return repo.logs(id, limit);
    }


    @Override
    public List<OptionBsUnderlyingMetaDTO> underlyings() {
        return repo.underlyings();
    }


    public OptionBsStatsDTO stats(long id) {
        return stats(id, null, null);
    }


    @Override
    public OptionBsStatsDTO stats(long id, String from, String to) {
        OptionBsTaskDetailDTO task = repo.getTask(id);
        List<ObtDailyEquityDO> equity = repo.equity(id, from, to);
        OptionBsStatsDTO result = new OptionBsStatsDTO();
        result.setTask(task);
        result.setEquity(equity);

        List<OptionBsMonthlyReturnDTO> monthly = new ArrayList<>();
        String curMonth = null;
        double monthStartNav = 1.0, prevNav = 1.0, peak = 0;
        double maxDd = 0, var = 0, mean = 0, down = 0;
        double startNav = 0, minNav = 0, maxNav = Double.NaN; // “起点→最高”的最高点不含起点，必须取首个净值日之后的数据
        int n = 0, downN = 0, winDays = 0;
        LocalDate peakDate = null, maxDdPeakDate = null, maxDdTroughDate = null;
        LocalDate startDate = null, minNavDate = null, maxNavDate = null;
        List<Double> rets = new ArrayList<>();
        for (ObtDailyEquityDO e : equity) {
            String d = String.valueOf(e.getTradeDate());
            String mk = d.length() >= 7 ? d.substring(0, 7) : d;
            double nav = e.getNav() == null ? 0 : e.getNav().doubleValue();
            if (n == 0) {
                startNav = nav;
                minNav = nav;
                startDate = e.getTradeDate();
                minNavDate = startDate;
                // maxNav/maxNavDate 故意不初始化成起点：起点→最高的“最高点”必须是起点之后的净值日。
            } else {
                if (nav < minNav) {
                    minNav = nav;
                    minNavDate = e.getTradeDate();
                }
                if (Double.isNaN(maxNav) || nav > maxNav) {
                    maxNav = nav;
                    maxNavDate = e.getTradeDate();
                }
            }
            if (!mk.equals(curMonth)) {
                curMonth = mk;
                // 过滤区间可能从月中开始：第一行没有“上一行 prevNav”，必须用自身 nav 作基准。
                // 否则会拿默认 1.0 当分母，产生 6,365,251% 这种假收益。
                monthStartNav = n == 0 ? nav : prevNav;
            }
            OptionBsMonthlyReturnDTO month = findMonth(monthly, mk);
            if (month == null) {
                month = new OptionBsMonthlyReturnDTO(mk, 0);
                monthly.add(month);
            }
            month.setReturnPct((nav / Math.max(monthStartNav, 1e-9) - 1) * 100);
            if (n > 0) {
                double r = nav / Math.max(prevNav, 1e-9) - 1;
                rets.add(r);
                mean += r;
                if (r < 0) {
                    down += r * r;
                    downN++;
                } else if (r > 0) winDays++;
            }
            prevNav = nav;
            if (nav > peak) {
                peak = nav;
                peakDate = e.getTradeDate();
            }
            double dd = (nav / Math.max(peak, 1e-9) - 1) * 100;
            if (dd < maxDd) {
                maxDd = dd;
                maxDdPeakDate = peakDate;
                maxDdTroughDate = e.getTradeDate();
            }
            n++;
        }
        mean = rets.isEmpty() ? 0 : mean / rets.size();
        for (double r : rets) var += (r - mean) * (r - mean);
        var = rets.size() > 1 ? var / (rets.size() - 1) : 0;
        double std = Math.sqrt(var);
        rets.sort(Double::compare);
        double var95 = rets.isEmpty() ? 0 : rets.get(Math.max(0, (int) Math.floor(rets.size() * 0.05))) * 100;

        double rf = task != null && task.getParams() != null ? task.getParams().getRf() : 0.02;
        OptionBsRiskMetricsDTO risk = new OptionBsRiskMetricsDTO();
        risk.setVolatilityPct(std * Math.sqrt(252) * 100);
        risk.setSharpe(std == 0 ? 0 : (mean - rf / 252) / std * Math.sqrt(252));
        risk.setSortino(down == 0 ? 0 : (mean - rf / 252) / Math.sqrt(down / Math.max(1, rets.size())) * Math.sqrt(252));
        risk.setMaxDrawdownPct(maxDd);
        risk.setMaxDrawdownPeakDate(maxDdPeakDate);
        risk.setMaxDrawdownTroughDate(maxDdTroughDate);
        if (n > 0) {
            risk.setStartDrawdownPct(startNav > 0 ? (minNav / startNav - 1) * 100 : 0);
            risk.setStartDrawdownStartDate(startDate);
            risk.setStartDrawdownLowDate(minNavDate);
            // 只有一个净值日时，起点之后没有“最高点”，留空而不是伪造 0% / 起点自身为最高点。
            if (n > 1 && startNav > 0 && !Double.isNaN(maxNav)) {
                risk.setStartMaxReturnPct((maxNav / startNav - 1) * 100);
                risk.setStartMaxReturnStartDate(startDate);
                risk.setStartMaxReturnHighDate(maxNavDate);
            }
        }
        risk.setVar95Pct(var95);
        risk.setWinRatePct(rets.isEmpty() ? 0 : winDays * 100.0 / rets.size());
        double avgPos = equity.isEmpty() ? 0 : equity.stream()
                                                     .mapToDouble(x -> x.getPositionPct() == null ? 0 : x.getPositionPct().doubleValue()).average().orElse(0);
        double feeSum = equity.stream()
                              .mapToDouble(x -> x.getFee() == null ? 0 : x.getFee().doubleValue()).sum();
        double gain = 0, loss = 0;
        for (int i = 1; i < equity.size(); i++) {
            double d = bd(equity.get(i).getEquity()) - bd(equity.get(i - 1).getEquity());
            if (d > 0) gain += d;
            else loss += Math.abs(d);
        }
        risk.setAvgPositionPct(avgPos);
        risk.setProfitFactor(loss > 0 ? gain / loss : 0);
        risk.setTotalFee(feeSum);
        risk.setAvgHoldDays(repo.avgHoldDays(id, from, to));
        risk.setMonthlyWinRate(monthly.isEmpty() ? 0
                                       : monthly.stream().filter(x -> x.getReturnPct() > 0).count() * 100.0 / monthly.size());

        List<ObtSignalEventDO> signals = repo.signals(id);
        int sigCount = 0;
        for (ObtSignalEventDO sig : signals) {
            String d = String.valueOf(sig.getSignalDate());
            if ((from == null || d.compareTo(from) >= 0) && (to == null || d.compareTo(to) <= 0)) sigCount++;
        }
        risk.setSignals(sigCount);

        result.setRiskMetrics(risk);
        result.setMonthlyReturns(monthly);
        result.setSellReasons(repo.sellReasons(id, from, to));
        result.setSellReasonContribution(repo.sellReasonContribution(id, from, to));
        result.setContribution(repo.contribution(id, from, to));
        result.setPeriodContribution(repo.periodContribution(id, from, to));

        if (StringUtils.isNotBlank(from) && StringUtils.isNotBlank(to)) {
            String currentDirection = null;

            for (ObtSignalEventDO sig : signals) {
                if (sig.getSignalDate() == null || !String.valueOf(sig.getSignalDate()).equals(from)) continue;
                Integer type = sig.getSignalType();
                if (type != null && type == 1) currentDirection = "CALL";
                else if (type != null && type == 3) currentDirection = "PUT";
                break;
            }

            if (currentDirection != null) {
                Double phaseStartEquity = equity.isEmpty() || equity.getFirst().getEquity() == null
                        ? null : equity.getFirst().getEquity().doubleValue();
                Double phaseEndEquity = equity.isEmpty() || equity.getLast().getEquity() == null
                        ? null : equity.getLast().getEquity().doubleValue();
                result.setPhaseDirectionContribution(repo.phaseDirectionContribution(id, from, to, currentDirection, phaseStartEquity, phaseEndEquity));
            }
        }

        List<OptionBsBuyAllocationDTO> buyAllocation = repo.buyAllocation(id, from, to);
        result.setBuyAllocation(buyAllocation == null ? new ArrayList<>() : buyAllocation);
        result.setSignals(signals);
        result.setTradeCount(repo.tradeCount(id, from, to));
        if ((from == null || from.isBlank()) && (to == null || to.isBlank())) {
            result.setCycleSummaries(buildCycleSummaries(id, task, equity, signals));
        }
        return result;
    }

    /**
     * 全区间统计时一次性生成所有“顶/底信号区间”的收益摘要，供 detail 的时间线与可折叠对照矩阵使用。
     * 边界口径与前端 phaseForDate 完全一致：start=信号日，end=下一信号日在权益中的实际交易日；
     * 相邻区间在信号日重叠。计算口径与同区间 stats(from,to) 一致（nav 风险、equity 区间收益）。
     * 不新增 36 次 stats HTTP 请求。
     */
    private List<OptionBsCycleSummaryDTO> buildCycleSummaries(long taskId, OptionBsTaskDetailDTO task,
                                                              List<ObtDailyEquityDO> allEquity,
                                                              List<ObtSignalEventDO> allSignals) {
        List<OptionBsCycleSummaryDTO> out = new ArrayList<>();
        if (allEquity == null || allEquity.isEmpty() || allSignals == null || allSignals.isEmpty()) return out;
        List<ObtDailyEquityDO> eq = new ArrayList<>(allEquity);
        eq.sort(Comparator.comparing(ObtDailyEquityDO::getTradeDate));
        List<ObtSignalEventDO> sigs = new ArrayList<>();
        for (ObtSignalEventDO x : allSignals) if (x.getSignalDate() != null) sigs.add(x);
        sigs.sort(Comparator.comparing(ObtSignalEventDO::getSignalDate));
        if (sigs.isEmpty()) return out;

        OptionBtParams params = task == null ? null : task.getParams();
        for (int i = 0; i < sigs.size(); i++) {
            ObtSignalEventDO sig = sigs.get(i);
            LocalDate start = sig.getSignalDate();
            int si = lowerBoundEquity(eq, start);
            if (si >= eq.size()) continue;

            LocalDate endCandidate = i + 1 < sigs.size() ? sigs.get(i + 1).getSignalDate() : eq.get(eq.size() - 1).getTradeDate();
            int ei = i + 1 >= sigs.size() ? eq.size() - 1 : lowerBoundEquity(eq, endCandidate);
            if (ei >= eq.size()) ei = eq.size() - 1;
            if (ei < si) ei = si;

            List<ObtDailyEquityDO> slice = eq.subList(si, ei + 1);
            ObtDailyEquityDO first = slice.get(0), last = slice.get(slice.size() - 1);
            LocalDate end = last.getTradeDate();
            OptionBsCycleSummaryDTO c = new OptionBsCycleSummaryDTO();
            c.setSeq(i + 1);
            c.setKey(start + "|" + end);
            c.setCycleId(sig.getCycleId());
            c.setSignalType(sig.getSignalType() == null ? 0 : sig.getSignalType());
            c.setStartDate(start);
            c.setEndDate(end);
            c.setCalendarDays((int) ChronoUnit.DAYS.between(start, end));
            c.setTradingDays(slice.size());

            BigDecimal firstEq = first.getEquity() == null ? BigDecimal.ZERO : first.getEquity();
            BigDecimal lastEq = last.getEquity() == null ? BigDecimal.ZERO : last.getEquity();
            c.setStartEquity(firstEq);
            c.setFinalEquity(lastEq);
            double ret = firstEq.signum() > 0 ? (lastEq.doubleValue() / firstEq.doubleValue() - 1) * 100 : 0;
            c.setPeriodReturnPct(ret);

            boolean annualize365 = params == null || params.isAnnualize365();
            double annual = 0;
            int calDays = Math.max(1, c.getCalendarDays());
            if (slice.size() > 1 && firstEq.signum() > 0 && lastEq.signum() > 0) {
                double exp = annualize365 ? 365.0 / calDays : 252.0 / slice.size();
                annual = (Math.pow(lastEq.doubleValue() / firstEq.doubleValue(), exp) - 1) * 100;
            }
            c.setAnnualReturnPct(annual);

            fillCycleRisk(c, slice, params == null ? 0.02 : params.getRf());
            // 卡玛统一标准口径：年化收益 / |最大回撤（峰→谷）|（与全区间 task.calmarRatio 同口径）
            c.setCalmar(Math.abs(c.getMaxDrawdownPct()) > 0 ? annual / Math.abs(c.getMaxDrawdownPct()) : 0);
            c.setTradeCount(repo.tradeCount(taskId, start.toString(), end.toString()));
            out.add(c);
        }
        return out;
    }

    private static int lowerBoundEquity(List<ObtDailyEquityDO> eq, LocalDate date) {
        int lo = 0, hi = eq.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (eq.get(mid).getTradeDate().isBefore(date)) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /**
     * 仅计算周期摘要需要的风险指标，公式沿用 stats() 的主计算循环。
     * 特别注意 startMaxReturnPct 的“起点→最高”最高点不含起点。
     */
    private static void fillCycleRisk(OptionBsCycleSummaryDTO c, List<ObtDailyEquityDO> slice, double rf) {
        double prevNav = 1.0, peak = 0, maxDd = 0;
        double startNav = 0, minNav = 0, maxNav = Double.NaN;
        double mean = 0, down = 0;
        int n = 0, winDays = 0;
        LocalDate peakDate = null, maxDdPeakDate = null, maxDdTroughDate = null;
        LocalDate startDate = null, minNavDate = null, maxNavDate = null;
        List<Double> rets = new ArrayList<>();
        for (ObtDailyEquityDO e : slice) {
            double nav = e.getNav() == null ? 0 : e.getNav().doubleValue();
            if (n == 0) {
                startNav = nav;
                minNav = nav;
                startDate = e.getTradeDate();
                minNavDate = startDate;
                // maxNav 不初始化成起点：最高点必须位于起点之后
            } else {
                if (nav < minNav) {
                    minNav = nav;
                    minNavDate = e.getTradeDate();
                }
                if (Double.isNaN(maxNav) || nav > maxNav) {
                    maxNav = nav;
                    maxNavDate = e.getTradeDate();
                }
                double r = nav / Math.max(prevNav, 1e-9) - 1;
                rets.add(r);
                mean += r;
                if (r < 0) down += r * r;
                else if (r > 0) winDays++;
            }
            prevNav = nav;
            if (nav > peak) {
                peak = nav;
                peakDate = e.getTradeDate();
            }
            double dd = (nav / Math.max(peak, 1e-9) - 1) * 100;
            if (dd < maxDd) {
                maxDd = dd;
                maxDdPeakDate = peakDate;
                maxDdTroughDate = e.getTradeDate();
            }
            n++;
        }
        mean = rets.isEmpty() ? 0 : mean / rets.size();
        double var = 0;
        for (double r : rets) var += (r - mean) * (r - mean);
        var = rets.size() > 1 ? var / (rets.size() - 1) : 0;
        double std = Math.sqrt(var);
        c.setSharpe(std == 0 ? 0 : (mean - rf / 252) / std * Math.sqrt(252));
        c.setMaxDrawdownPct(maxDd);
        c.setMaxDrawdownPeakDate(maxDdPeakDate);
        c.setMaxDrawdownTroughDate(maxDdTroughDate);
        c.setStartDrawdownPct(startNav > 0 ? (minNav / startNav - 1) * 100 : 0);
        c.setStartDrawdownLowDate(minNavDate);
        if (n > 1 && startNav > 0 && !Double.isNaN(maxNav)) {
            c.setStartMaxReturnPct((maxNav / startNav - 1) * 100);
            c.setStartMaxReturnHighDate(maxNavDate);
        }
        c.setWinRatePct(rets.isEmpty() ? 0 : winDays * 100.0 / rets.size());
    }

    private static OptionBsMonthlyReturnDTO findMonth(List<OptionBsMonthlyReturnDTO> list, String month) {
        for (OptionBsMonthlyReturnDTO item : list) {
            if (month.equals(item.getMonth())) return item;
        }
        return null;
    }


    // ------------------------------------------------------------------ 导出


    @Override
    public String exportCsv(long id, String type) {
        if ("task".equalsIgnoreCase(type)) {
            return exportTask(id);
        }
        return switch (type) {
            case "positions" -> exportPositions(id);
            case "trades" -> exportTrades(id);
            case "closes" -> exportCloses(id);
            default -> exportEquity(id);
        };
    }


    // -----------------------------------------------------------------------------------------------------------------


    private void validate(OptionBtParams p) {
        if (p.getTaskName() == null || p.getTaskName().isBlank())
            throw new IllegalArgumentException("任务名称不能为空");
        if (p.getStartDate() == null || p.getEndDate() == null) throw new IllegalArgumentException("回测区间不能为空");
        if (p.getStartDate().isAfter(p.getEndDate())) throw new IllegalArgumentException("开始日期不能晚于结束日期");
        if (p.getInitialCapital() < 10000) throw new IllegalArgumentException("本金至少 10,000");
        if (p.getUnderlyingCodes() == null || p.getUnderlyingCodes().isEmpty())
            throw new IllegalArgumentException("至少选择 1 个标的");
        if (p.getStrikes() == null || p.getStrikes().isEmpty())
            throw new IllegalArgumentException("至少选择 1 个行权价档位");
        if (p.getSignalDateShiftDays() < -OptionBtSignalShift.MAX_SHIFT_DAYS
                || p.getSignalDateShiftDays() > OptionBtSignalShift.MAX_SHIFT_DAYS) {
            throw new IllegalArgumentException("信号日期偏移天数必须在 -20 ~ +20 个交易日之间");
        }
        p.setSignalDateShiftScope(OptionBtSignalShift.normalizeScope(p.getSignalDateShiftScope()));
        if (!p.isEnableRight() && !p.isEnableLeft2() && !p.isEnableLeft1() && !p.isEnableStrong()
                && !p.isEnableSignalSell() && !p.isEnableAccountTp() && !p.isEnableSingleTp()) {
            throw new IllegalArgumentException("至少启用 1 条卖出规则");
        }
        String rollMode = p.getRollMode() == null ? "" : p.getRollMode().trim();
        if (rollMode.isEmpty() || "1".equals(rollMode) || "EQUAL_AMOUNT".equalsIgnoreCase(rollMode)) {
            p.setRollMode("EQUAL_AMOUNT");
        } else if ("2".equals(rollMode) || "EQUAL_QTY".equalsIgnoreCase(rollMode)) {
            p.setRollMode("EQUAL_QTY");
        } else {
            throw new IllegalArgumentException("移仓换月方式非法，仅支持 EQUAL_AMOUNT(1-等额) / EQUAL_QTY(2-等量)");
        }
        if (p.getDailyBuyPct() <= 0 || p.getDailyBuyPct() > 1) throw new IllegalArgumentException("每日建仓比例非法");
        if (p.getMaxPositionPct() <= 0 || p.getMaxPositionPct() > 1) throw new IllegalArgumentException("仓位上限非法");
        validateCashReserve("通用", p.getCashReservePct());
        validateCashReserve("牛市", p.getBullCashReservePct());
        validateCashReserve("熊市", p.getBearCashReservePct());
        validateCashReserve("做多", p.getLongCashReservePct());
        validateCashReserve("做空", p.getShortCashReservePct());
        validateCashReserve("牛市做多", p.getBullLongCashReservePct());
        validateCashReserve("牛市做空", p.getBullShortCashReservePct());
        validateCashReserve("熊市做多", p.getBearLongCashReservePct());
        validateCashReserve("熊市做空", p.getBearShortCashReservePct());
        // 新任务：monthMode = 按实际挂牌顺序选择的层级组合，例如 "1,2,3"；兼容旧的 NEAREST/QUARTER/NEXT2。
        java.util.List<Integer> monthLevels = OptionBtEngine.parseMonthLevels(p.getMonthMode());
        if (monthLevels != null) {
            StringBuilder sb = new StringBuilder();
            for (Integer x : monthLevels) {
                if (sb.length() > 0) sb.append(',');
                sb.append(x);
            }
            p.setMonthMode(sb.toString());
        } else if (!"NEAREST".equalsIgnoreCase(p.getMonthMode())
                && !"QUARTER".equalsIgnoreCase(p.getMonthMode())
                && !"NEXT2".equalsIgnoreCase(p.getMonthMode())) {
            throw new IllegalArgumentException("合约月份选择非法：至少选择1期，可选 1,2,3,4（当期/次级/次2级/次3级）");
        }
        String capitalBase = p.getCapitalBase();
        if (capitalBase == null || capitalBase.isBlank()) {
            p.setCapitalBase("EQUITY"); // 旧API缺字段：保持历史动态行为
        } else {
            String cb = capitalBase.trim().toUpperCase(java.util.Locale.ROOT);
            if (!"EQUITY".equals(cb) && !"INITIAL".equals(cb) && !"CYCLE_START".equals(cb)) {
                throw new IllegalArgumentException("资金基数非法：仅支持 EQUITY / INITIAL / CYCLE_START");
            }
            p.setCapitalBase(cb);
        }
        String allocationMode = p.getAllocationMode();
        if (allocationMode == null || allocationMode.isBlank()) {
            p.setAllocationMode("DAILY_EQUAL");
        } else {
            String am = allocationMode.trim().toUpperCase(java.util.Locale.ROOT);
            if (!"DAILY_EQUAL".equals(am) && !"CUMULATIVE_EQUAL".equals(am)
                    && !"CUMULATIVE_EQUAL_ADVANCE".equals(am) && !"MAX_UTILIZATION".equals(am)) {
                throw new IllegalArgumentException("资金分配方式非法：仅支持 DAILY_EQUAL / CUMULATIVE_EQUAL / CUMULATIVE_EQUAL_ADVANCE / MAX_UTILIZATION");
            }
            p.setAllocationMode(am);
        }
        p.setUnderlyingCodes(new ArrayList<>(p.getUnderlyingCodes()));
    }

    private static void validateCashReserve(String ruleName, double pct) {
        if (!(pct >= 0D && pct <= 1D)) {
            throw new IllegalArgumentException("备用现金比例非法：" + ruleName + "规则需在 0%-100% 之间");
        }
    }

    private void runTask(long id, OptionBtParams p, String taskNo) {
        try {
            repo.updateTask(id, 1, 1, null);
            repo.log(id, "INFO", "任务启动 " + taskNo + " capital=" + p.getInitialCapital());
            progressMap.put(id, 5);

            OptionBtDataLoader loader = new OptionBtDataLoader(signalMapper, optionMapper, underlyingMapper);
            OptionBtData data = loader.load(p);
            if (p.getSignalDateShiftDays() != 0) {
                OptionBtSignalShift.Resolution shift = OptionBtSignalShift.applyDeterministic(
                        data, p.getSignalDateShiftScope(), p.getSignalDateShiftDays());
                data.signalTimeline = shift.timeline;
                data.initialSignal = shift.initialSignal;
                repo.log(id, "INFO", "信号日期偏移 shift=" + p.getSignalDateShiftDays()
                        + " scope=" + p.getSignalDateShiftScope()
                        + " events=" + shift.timeline.size()
                        + " preStart=" + (shift.initialSignal == null ? 0 : 1)
                        + " conflictReduced=" + shift.conflictReduced
                        + " droppedAfterEnd=" + shift.droppedAfterEnd);
            }
            repo.updateProgress(id, 40);
            progressMap.put(id, 40);
            repo.log(id, "INFO", "数据加载完成 underlyings=" + data.underlyings.size()
                    + " contracts=" + data.contracts.values().stream().mapToInt(List::size).sum()
                    + " calendar=" + data.calendar.size());
            if (Boolean.TRUE.equals(cancelFlags.get(id))) {
                repo.updateTask(id, 4, 100, "用户取消");
                return;
            }

            OptionBtEngine engine = new OptionBtEngine(p, data);
            OptionBtModels.Result r = engine.run();
            r.taskId = id;
            r.taskNo = taskNo;
            progressMap.put(id, 80);
            repo.updateProgress(id, 80);
            synchronized (RESULT_SAVE_LOCK) {
                repo.saveResult(id, r);
            }
            progressMap.put(id, 100);
            repo.log(id, "INFO", "回测完成 final=" + String.format("%.2f", r.finalEquity)
                    + " total=" + String.format("%.2f%%", r.totalReturnPct)
                    + " trades=" + r.totalTrades + " closes=" + r.closeRecords.size());
        } catch (Exception e) {
            log.error("OptionBsBacktestService - task {} failed", id, e);
            try {
                repo.updateTask(id, 3, 100, e.toString());
                repo.log(id, "ERROR", e.toString());
            } catch (Exception ignore) {
            }
        } finally {
            cancelFlags.remove(id);
        }
    }


    // -----------------------------------------------------------------------------------------------------------------


    private String exportTask(long id) {
        OptionBsTaskDetailDTO t = repo.getTask(id);
        StringBuilder b = new StringBuilder("\ufeff");
        b.append("任务号,任务名称,状态,区间,本金,期末权益,总收益%,年化%,最大回撤（峰→谷）%,夏普,卡玛,胜率%,交易笔数,天数,创建时间,资金分配方式\n");
        if (t != null) {
            String allocMode = t.getParams() == null ? null : t.getParams().getAllocationMode();
            b.append(csv(t.getTaskNo())).append(',').append(csv(t.getTaskName())).append(',')
             .append(csv(t.getStatus())).append(',').append(csv(t.getStartDate())).append("~").append(csv(t.getEndDate())).append(',')
             .append(csv(t.getInitialCapital())).append(',').append(csv(t.getFinalEquity())).append(',')
             .append(csv(t.getTotalReturnPct())).append(',').append(csv(t.getAnnualReturnPct())).append(',')
             .append(csv(t.getMaxDrawdownPct())).append(',').append(csv(t.getSharpeRatio())).append(',')
             .append(csv(t.getCalmarRatio())).append(',').append(csv(t.getWinRatePct())).append(',')
             .append(csv(t.getTotalTrades())).append(',').append(csv(t.getTotalDays())).append(',')
             .append(csv(t.getGmtCreate())).append(',').append(csv(allocationModeLabel(allocMode))).append('\n');
        }
        return b.toString();
    }

    private String allocationModeLabel(String mode) {
        String m = mode == null ? "" : mode.trim().toUpperCase(java.util.Locale.ROOT);
        return switch (m) {
            case "CUMULATIVE_EQUAL" -> "累计标的等权（预算结转）";
            case "CUMULATIVE_EQUAL_ADVANCE" -> "累计标的等权（允许预支一手）";
            case "MAX_UTILIZATION" -> "资金利用率优先（不保证等权）";
            default -> "每日标的等权（余额留现金）";
        };
    }

    private String exportPositions(long id) {
        StringBuilder b = new StringBuilder("\ufeff");
        b.append("日期,标的,合约代码,合约名称,类型,行权价,月份,数量,成本价,收盘价,成本金额,市值,浮动盈亏,收益率%,权重%,持仓天数,建仓来源,虚实值\n");
        for (ObtDailyPositionDO r : repo.allPositions(id)) {
            b.append(csv(r.getTradeDate())).append(',').append(csv(r.getUnderlyingCode())).append(',')
             .append(csv(r.getOptionCode())).append(',').append(csv(r.getOptionName())).append(',')
             .append(csv(r.getCallPutType())).append(',').append(csv(r.getStrikePrice())).append(',')
             .append(csv(r.getContractMonth())).append(',').append(csv(r.getQty())).append(',')
             .append(csv(r.getAvgCost())).append(',').append(csv(r.getClosePrice())).append(',')
             .append(csv(r.getCostAmount())).append(',').append(csv(r.getMarketValue())).append(',')
             .append(csv(r.getUnrealizedPnl())).append(',').append(csv(r.getPnlPct())).append(',')
             .append(csv(r.getWeightPct())).append(',').append(csv(r.getHoldDays())).append(',')
             .append(csv(r.getOpenReason())).append(',').append(csv(r.getMoneyness())).append('\n');
        }
        return b.toString();
    }


    private String exportTrades(long id) {
        StringBuilder b = new StringBuilder("\ufeff");
        b.append("日期,时间,序号,方向,标的,合约,类型,行权价,成交价,数量,金额,费用,触发规则,仓位比例,现金余额,成交后持仓\n");
        for (ObtTradeDO r : repo.allTrades(id)) {
            b.append(csv(r.getTradeDate())).append(',').append(csv(r.getTradeTime())).append(',')
             .append(csv(r.getSeq())).append(',').append(Integer.valueOf(1).equals(r.getTradeType()) ? "买入" : "卖出").append(',')
             .append(csv(r.getUnderlyingCode())).append(',').append(csv(r.getOptionName())).append(',')
             .append(csv(r.getCallPutType())).append(',').append(csv(r.getStrikePrice())).append(',')
             .append(csv(r.getPrice())).append(',').append(csv(r.getQty())).append(',')
             .append(csv(r.getAmount())).append(',').append(csv(r.getFee())).append(',')
             .append(csv(r.getReasonDesc())).append(',').append(csv(r.getTriggerValue())).append(',')
             .append(csv(r.getCashAfter())).append(',').append(csv(r.getQtyAfter())).append('\n');
        }
        return b.toString();
    }

    private String exportCloses(long id) {
        StringBuilder b = new StringBuilder("\ufeff");
        b.append("开仓日,平仓日,标的,合约,类型,数量,均价成本,均价卖出,已实现盈亏,收益率%,持有天数,最大浮盈%,平仓原因\n");
        for (ObtCloseRecordDO r : repo.allCloses(id)) {
            b.append(csv(r.getOpenDate())).append(',').append(csv(r.getCloseDate())).append(',')
             .append(csv(r.getUnderlyingCode())).append(',').append(csv(r.getOptionName())).append(',')
             .append(csv(r.getCallPutType())).append(',').append(csv(r.getQty())).append(',')
             .append(csv(r.getAvgCost())).append(',').append(csv(r.getAvgSellPrice())).append(',')
             .append(csv(r.getRealizedPnl())).append(',').append(csv(r.getPnlPct())).append(',')
             .append(csv(r.getHoldDays())).append(',').append(csv(r.getMaxPnlPct())).append(',')
             .append(csv(r.getCloseReasonDesc())).append('\n');
        }
        return b.toString();
    }


    private String exportEquity(long id) {
        StringBuilder b = new StringBuilder("\ufeff");
        b.append("日期,单位净值,总权益,当日收益%,累计收益%,回撤%,现金,持仓市值,仓位%,信号类型,信号状态,持仓数\n");
        for (ObtDailyEquityDO r : repo.equity(id, null, null)) {
            b.append(csv(r.getTradeDate())).append(',').append(csv(r.getNav())).append(',')
             .append(csv(r.getEquity())).append(',').append(csv(r.getDailyReturnPct())).append(',')
             .append(csv(r.getCumReturnPct())).append(',').append(csv(r.getDrawdownPct())).append(',')
             .append(csv(r.getCash())).append(',').append(csv(r.getMarketValue())).append(',')
             .append(csv(r.getPositionPct())).append(',').append(csv(r.getSignalType())).append(',')
             .append(csv(r.getSignalStatus())).append(',').append(csv(r.getPositionCount())).append('\n');
        }
        return b.toString();
    }


    // -----------------------------------------------------------------------------------------------------------------


    private static double bd(BigDecimal v) {
        return v == null ? 0 : v.doubleValue();
    }


    private static String csv(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o);
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }


}
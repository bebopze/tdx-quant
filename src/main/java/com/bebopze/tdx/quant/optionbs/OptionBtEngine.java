package com.bebopze.tdx.quant.optionbs;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static com.bebopze.tdx.quant.optionbs.OptionBtModels.*;

/**
 * 期权 BS 回测引擎（日频、收盘价成交）
 *
 * <p>规则见 docs/期权回测/期权BS回测-企业级方案.md</p>
 *
 * @author bebopze
 * @date 2026/11/26
 */
@Slf4j
public class OptionBtEngine {

    private final OptionBtParams p;
    private final OptionBtData data;
    private final Result r;

    /**
     * sweep 内部模式：只计算指标和净值为摘要，不构造/保留交易、持仓快照、平仓、信号明细。
     * 普通 /run 使用默认 false，结果与原先完全一致。
     */
    private final boolean summaryOnly;

    /**
     * sweep共享缓存；普通 /run 为 null，行为不变。
     */
    private final OptionBtContractSelectionCache contractSelectionCache;

    private final Map<String, Position> positions = new LinkedHashMap<>();
    private double cash;
    private double peakEquity;
    private double prevEquity;
    private double dayFee;
    private int tradeSeq;
    private int prevStatus;
    private int cycleId;
    private double accountTpBase;

    private boolean callSellActive, putSellActive;
    private boolean callBuyActive, putBuyActive;
    private boolean bottomRegimeActive, topRegimeActive;
    private final Map<String, Double> callSellRef = new LinkedHashMap<>();
    private final Map<String, Double> putSellRef = new LinkedHashMap<>();
    private final Map<String, Integer> callStrongStep = new LinkedHashMap<>();
    private final Map<String, Integer> callLeftStep = new LinkedHashMap<>();
    private final Map<String, Integer> putStrongStep = new LinkedHashMap<>();
    private final Map<String, Integer> putLeftStep = new LinkedHashMap<>();
    private final Set<String> callLeft2Done = new LinkedHashSet<>();
    private final Set<String> callRightDone = new LinkedHashSet<>();
    private final Set<String> putLeft2Done = new LinkedHashSet<>();
    private final Set<String> putRightDone = new LinkedHashSet<>();
    private final Map<String, Double> callBuyRef = new LinkedHashMap<>();
    private final Map<String, Double> putBuyRef = new LinkedHashMap<>();
    private final Map<String, Integer> callAddStep = new LinkedHashMap<>();
    private final Map<String, Integer> putAddStep = new LinkedHashMap<>();
    private final Map<String, Double> callBought = new LinkedHashMap<>();
    private final Map<String, Double> putBought = new LinkedHashMap<>();
    private final Map<String, Double> callSpentByUnderlying = new LinkedHashMap<>();
    private final Map<String, Double> putSpentByUnderlying = new LinkedHashMap<>();
    private double callCumGrant, putCumGrant;
    private double callCycleBase = Double.NaN, putCycleBase = Double.NaN;

    private List<Contract> callContracts = new ArrayList<>();
    private List<Contract> putContracts = new ArrayList<>();
    private String signalStatus = "IDLE";
    private Integer todaySignalType = null;

    public OptionBtEngine(OptionBtParams params, OptionBtData data) {
        this(params, data, false, null);
    }

    public OptionBtEngine(OptionBtParams params, OptionBtData data, boolean summaryOnly) {
        this(params, data, summaryOnly, null);
    }

    public OptionBtEngine(OptionBtParams params, OptionBtData data, boolean summaryOnly,
                          OptionBtContractSelectionCache contractSelectionCache) {
        this.p = params;
        this.data = data;
        this.summaryOnly = summaryOnly;
        this.contractSelectionCache = contractSelectionCache != null && contractSelectionCache.compatible(params)
                ? contractSelectionCache : null;
        this.r = new Result();
        this.r.params = params;
        this.cash = params.getInitialCapital();
        this.peakEquity = params.getInitialCapital();
        this.prevEquity = params.getInitialCapital();
        this.accountTpBase = params.getInitialCapital();
        this.r.initialCapital = params.getInitialCapital();
        this.r.taskId = -1;
    }

    private void recordTrade(Trade t) {
        if (!summaryOnly) r.trades.add(t);
        r.totalTrades++;
        if (t.type == 1) r.buyTrades++;
        else if (t.type == 2) r.sellTrades++;
    }

    public Result run() {
        long st = System.currentTimeMillis();
        boolean shiftedTimeline = data.signalTimeline != null;
        Map<LocalDate, Signal> shiftedByDate = null;
        LocalDate firstCalendarDate = data.calendar.isEmpty() ? null : data.calendar.get(0);

        if (shiftedTimeline) {
            // 开始日前最后一个生效事件只用于初始化信号状态，不补记信号、不补交易。
            if (data.initialSignal != null) {
                primeInitialState(data.initialSignal);
            }
            shiftedByDate = new HashMap<>();
            for (Signal s : data.signalTimeline) {
                if (s == null || s.date == null) continue;
                if (firstCalendarDate == null || !s.date.isBefore(firstCalendarDate)) {
                    shiftedByDate.put(s.date, s);
                }
            }
            this.prevStatus = data.initialSignal == null ? 0 : (data.initialSignal.type == 1 ? 2 : 4);
        } else if (data.benchmark != null) {
            this.prevStatus = statusBefore(data.calendar.isEmpty() ? p.getStartDate() : data.calendar.get(0));
        }
        if (shiftedTimeline && firstCalendarDate != null && data.initialSignal != null) {
            // 开始日前事件激活的建仓阶段：开始日才选择合约并开始交易。
            if (callBuyActive) callContracts = selectContracts("C", firstCalendarDate);
            if (putBuyActive) putContracts = selectContracts("P", firstCalendarDate);
        }
        r.actualStartDate = null;
        for (LocalDate date : data.calendar) {
            tradeSeq = 0;
            dayFee = 0;
            todaySignalType = null;

            if (shiftedTimeline) {
                Signal event = shiftedByDate == null ? null : shiftedByDate.get(date);
                if (event != null) {
                    if (event.type == 1) {
                        onBottom(date, event);
                        this.prevStatus = 2;
                    } else if (event.type == 3) {
                        onTop(date, event);
                        this.prevStatus = 4;
                    }
                }
            } else {
                int status = statusAt(date);
                if (status == 1 && prevStatus != 1) {
                    onBottom(date, statusMeta(date));
                } else if (status == 3 && prevStatus != 3) {
                    onTop(date, statusMeta(date));
                }
                prevStatus = status;
            }

            markPrices(date);
            processRolls(date);
            settleExpiry(date);
            processSells(date);
            processBuys(date);
            markAndRecord(date);
        }

        computeMetrics();
        r.durationMs = System.currentTimeMillis() - st;
        return r;
    }


    /**
     * 用开始日前最后一个生效事件初始化信号阶段状态。
     *
     * <p>只初始化顶/底 regime 与买卖阶段，不补记开始日前信号，不创建开始日前持仓，
     * 也不把开始日前事件计入周期号；开始日起仍按原资金和原交易规则运行。</p>
     */
    private void primeInitialState(Signal initial) {
        if (initial == null) return;
        if (initial.type == 1) {
            bottomRegimeActive = true;
            topRegimeActive = false;
            callSellActive = false;
            putSellActive = true;
            putBuyActive = false;
            if (p.allowCalls()) callBuyActive = true;
        } else if (initial.type == 3) {
            topRegimeActive = true;
            bottomRegimeActive = false;
            putSellActive = false;
            callSellActive = true;
            callBuyActive = false;
            if (p.allowPuts()) putBuyActive = true;
        }
    }


    // ---------------------------------------------------------------------------------------------------------------
    //                                              信号 / 周期
    // ---------------------------------------------------------------------------------------------------------------


    private void onBottom(LocalDate date, Signal meta) {
        if (bottomRegimeActive) {
            // 同一底周期内的 1/2/1 抖动：不重置预算、不重置参考价
            return;
        }
        bottomRegimeActive = true;
        topRegimeActive = false;
        callSellActive = false;   // 新底周期开始，停止卖出认购

        // 认沽：进入卖出阶段（底信号）
        activatePutSell(date);
        putBuyActive = false;

        // 认购：开启新建仓周期
        if (p.allowCalls()) {
            boolean canStart = callBought.isEmpty() || reenter("C", date)
                    || positions.values().stream().noneMatch(x -> "C".equals(x.contract.callPut));
            if (canStart) {
                cycleId++;
                callBuyActive = true;
                callBought.clear();
                callSpentByUnderlying.clear();
                callCumGrant = 0;
                callCycleBase = Double.NaN;
                callBuyRef.clear();
                callAddStep.clear();
                callContracts = selectContracts("C", date);
                if (!summaryOnly)
                    log.info("OptionBsEngine - {} 中期底，开启认购周期 #{}，合约 {} 个", date, cycleId, callContracts.size());
            }
        }
        recordSignal(date, meta, 1);
    }

    private void onTop(LocalDate date, Signal meta) {
        if (topRegimeActive) {
            // 同一顶周期内的 3/4/3 抖动：不重置参考价
            return;
        }
        topRegimeActive = true;
        bottomRegimeActive = false;
        putSellActive = false;    // 新顶周期开始，停止卖出认沽

        // 认购：进入卖出阶段（顶信号）
        activateCallSell(date);
        callBuyActive = false;

        // 认沽：开启新建仓周期
        if (p.allowPuts()) {
            boolean canStart = putBought.isEmpty() || reenter("P", date)
                    || positions.values().stream().noneMatch(x -> "P".equals(x.contract.callPut));
            if (canStart) {
                cycleId++;
                putBuyActive = true;
                putBought.clear();
                putSpentByUnderlying.clear();
                putCumGrant = 0;
                putCycleBase = Double.NaN;
                putBuyRef.clear();
                putAddStep.clear();
                putContracts = selectContracts("P", date);
                if (!summaryOnly)
                    log.info("OptionBsEngine - {} 中期顶，开启认沽周期 #{}，合约 {} 个", date, cycleId, putContracts.size());
            }
        }
        recordSignal(date, meta, 3);
    }

    private void activateCallSell(LocalDate date) {
        if (callSellActive) return;
        callSellActive = true;
        callSellRef.clear();
        callStrongStep.clear();
        callLeftStep.clear();
        callLeft2Done.clear();
        callRightDone.clear();
        for (String code : p.getUnderlyingCodes()) {
            Underlying u = data.underlyings.get(code);
            if (u != null && !Double.isNaN(u.close(date))) {
                callSellRef.put(code, u.close(date));
            }
        }
    }

    private void activatePutSell(LocalDate date) {
        if (putSellActive) return;
        putSellActive = true;
        putSellRef.clear();
        putStrongStep.clear();
        putLeftStep.clear();
        putLeft2Done.clear();
        putRightDone.clear();
        for (String code : p.getUnderlyingCodes()) {
            Underlying u = data.underlyings.get(code);
            if (u != null && !Double.isNaN(u.close(date))) {
                putSellRef.put(code, u.close(date));
            }
        }
    }

    private void recordSignal(LocalDate date, Signal meta, int type) {
        if (!summaryOnly) {
            Signal s = new Signal();
            s.date = date;
            s.sourceDate = meta != null && meta.sourceDate != null ? meta.sourceDate : date;
            s.type = type;
            s.prevStatus = meta != null && meta.prevStatus > 0 ? meta.prevStatus : prevStatus;
            s.lowDay = meta == null ? null : meta.lowDay;
            s.highDay = meta == null ? null : meta.highDay;
            s.ma50Pct = meta == null ? null : meta.ma50Pct;
            s.cycleId = cycleId;
            s.requestedOffsetDays = meta == null ? null : meta.requestedOffsetDays;
            s.appliedOffsetDays = meta == null || meta.appliedOffsetDays == null ? 0 : meta.appliedOffsetDays;
            r.signals.add(s);
        }
        r.signalCount++;
        todaySignalType = type;
    }


    // ---------------------------------------------------------------------------------------------------------------
    //                                              卖出
    // ---------------------------------------------------------------------------------------------------------------


    private void processSells(LocalDate date) {
        if (callSellActive) {
            signalStatus = "TOP_SELL";
            sellSide("C", date);
        }
        if (putSellActive) {
            signalStatus = "BOTTOM_SELL";
            sellSide("P", date);
        }
        if (p.isEnableAccountTp()) {
            accountTakeProfit(date);
        }
        if (p.isEnableSingleTp()) {
            singleTakeProfit(date);
        }
        if (callBuyActive && !callSellActive) signalStatus = "BOTTOM_HOLD";
        else if (putBuyActive && !putSellActive) signalStatus = "TOP_HOLD";
    }

    private void sellSide(String side, LocalDate date) {
        RuleView rv = rule(side, date);
        double stepPct = rv.step();   // 与当日该方向生效的建仓规则共用「触发步长」
        for (String code : p.getUnderlyingCodes()) {
            Underlying u = data.underlyings.get(code);
            if (u == null) continue;
            double close = u.close(date);
            if (Double.isNaN(close)) continue;

            List<Position> list = positions.values().stream()
                                           .filter(x -> side.equals(x.contract.callPut) && code.equals(x.contract.underlyingCode))
                                           .collect(Collectors.toList());
            if (list.isEmpty()) continue;

            boolean isCall = "C".equals(side);

            // 1、右侧卖 - 清仓
            if (p.isEnableRight() && !(isCall ? callRightDone : putRightDone).contains(code)
                    && rightCondition(u, date, isCall)) {
                for (Position x : list) sell(x, x.qty, date, "RIGHT_CLEAR", "右侧卖·清仓", null);
                (isCall ? callRightDone : putRightDone).add(code);
                continue;
            }

            // 2、左侧卖2 (MA5/MA10)
            if (p.isEnableLeft2() && !(isCall ? callLeft2Done : putLeft2Done).contains(code)
                    && left2Condition(u, date, isCall)) {
                reduce(list, p.getLeft2SellPct(), date, "LEFT2", "左侧卖2（MA5/MA10）", null);
                (isCall ? callLeft2Done : putLeft2Done).add(code);
            }

            // 3、左侧卖1 - 每 ±5% 一档
            if (p.isEnableLeft1()) {
                Double ref = (isCall ? callSellRef : putSellRef).get(code);
                if (ref != null && ref > 0) {
                    double chg = close / ref - 1;
                    int step = isCall ? (int) Math.floor(-chg / stepPct)
                            : (int) Math.floor(chg / stepPct);
                    Map<String, Integer> map = isCall ? callLeftStep : putLeftStep;
                    int last = map.getOrDefault(code, 0);
                    while (step > last) {
                        reduce(list, p.getLeft1SellPct(), date, "LEFT1", "左侧卖1（±" + pctText(stepPct) + "）",
                               -chg * 100);
                        last++;
                    }
                    map.put(code, Math.max(last, 0));
                }
            }

            // 4、强势卖出 - 每 ±5% 一档
            if (p.isEnableStrong()) {
                Double ref = (isCall ? callSellRef : putSellRef).get(code);
                if (ref != null && ref > 0) {
                    double chg = close / ref - 1;
                    int step = isCall ? (int) Math.floor(chg / stepPct)
                            : (int) Math.floor(-chg / stepPct);
                    Map<String, Integer> map = isCall ? callStrongStep : putStrongStep;
                    int last = map.getOrDefault(code, 0);
                    while (step > last) {
                        reduce(list, p.getStrongSellPct(), date, "STRONG_SELL", "强势卖出（±" + pctText(stepPct) + "）",
                               chg * 100);
                        last++;
                    }
                    map.put(code, Math.max(last, 0));
                }
            }

            // 5、信号卖出 - 逐日 10%
            if (p.isEnableSignalSell()) {
                reduce(list, p.getSignalSellDailyPct(), date, "SIGNAL_SELL", "信号卖出（逐日）", null);
            }
        }
    }

    private boolean rightCondition(Underlying u, LocalDate d, boolean isCall) {
        double c = u.close(d), ma10 = u.ma(10, d), ma10p = u.maPrev(10, d);
        double ma20 = u.ma(20, d), ma20p = u.maPrev(20, d);
        double ssf = u.ssf(d), ssfp = u.ssfPrev(d);
        if (isCall) {
            // MA10空 / SSF空 / 下MA20 / MA20空
            return (c < ma10 && ma10 < ma10p)
                    || (c < ssf && ssf < ssfp)
                    || (c < ma20) || (c < ma20 && ma20 < ma20p);
        }
        // MA10多 / SSF多 / 上MA20 / MA20多
        return (c >= ma10 && ma10 >= ma10p)
                || (c >= ssf && ssf >= ssfp)
                || (c >= ma20) || (c >= ma20 && ma20 >= ma20p);
    }

    private boolean left2Condition(Underlying u, LocalDate d, boolean isCall) {
        double c = u.close(d), ma5 = u.ma(5, d), ma5p = u.maPrev(5, d);
        double ma10 = u.ma(10, d);
        if (isCall) {
            return (c < ma5) || (c < ma5 && ma5 < ma5p) || (c < ma10);
        }
        return (c >= ma5) || (c >= ma5 && ma5 >= ma5p) || (c >= ma10);
    }

    private void reduce(List<Position> list, double ratio, LocalDate date, String code, String desc, Double trigger) {
        for (Position x : list) {
            if (x.qty <= 0) continue;
            long q = Math.max(1L, (long) Math.floor(x.qty * ratio));
            q = Math.min(q, x.qty);
            sell(x, q, date, code, desc, trigger);
        }
    }

    private void accountTakeProfit(LocalDate date) {
        if (positions.isEmpty()) return;
        double equity = equityAt(date);
        double step = p.getAccountTpStepPct();
        int guard = 0;
        // 每次触发后，以触发时的账户权益作为新基准，下一次再上涨 +50% 才触发
        while (equity >= accountTpBase * (1 + step) && guard++ < 20) {
            for (Position x : new ArrayList<>(positions.values())) {
                if (x.qty <= 0) continue;
                long q = Math.max(1L, (long) Math.floor(x.qty * p.getAccountTpReducePct()));
                sell(x, Math.min(q, x.qty), date, "ACCOUNT_TP", "账户止盈（每 +" + pctText(step) + "）", step * 100);
            }
            equity = equityAt(date);
            accountTpBase = equity;
        }
    }

    private void singleTakeProfit(LocalDate date) {
        double step = p.getSingleTpStepPct();
        for (Position x : new ArrayList<>(positions.values())) {
            if (x.qty <= 0) continue;
            double price = x.lastPrice;
            if (Double.isNaN(price) || x.avgCost <= 0) continue;
            int guard = 0;
            double threshold = 1 + step * (x.nextSingleTp - 1);
            while (x.qty > 0 && price / x.avgCost >= threshold && guard++ < 20) {
                long q = Math.max(1L, (long) Math.floor(x.qty * p.getSingleTpReducePct()));
                sell(x, Math.min(q, x.qty), date, "SINGLE_TP",
                     "单票止盈（每 +" + pctText(step) + "）", (threshold - 1) * 100D);
                x.nextSingleTp++;
                threshold = 1 + step * (x.nextSingleTp - 1);
            }
        }
    }


    // ---------------------------------------------------------------------------------------------------------------
    //                                              买入
    // ---------------------------------------------------------------------------------------------------------------


    private void processBuys(LocalDate date) {
        // 合约集合=每日按最新价重选：每个交易日、每次每日建仓/逆势加仓之前，都必须按当日标的收盘价重建可选合约池。
        // 固定合约模式才沿用信号日/换月时维护的 callContracts / putContracts。
        if (!p.isFixedContracts()) {
            // 只有当前确实在该方向建仓时才需要重建当日合约池；无active方向时保持空转，避免无意义全量扫描。
            if (callBuyActive) callContracts = selectContracts("C", date);
            if (putBuyActive) putContracts = selectContracts("P", date);
        }
        if (callBuyActive) {
            double amount = capitalBase("C") * rule("C", date).daily();
            buySide("C", date, amount, "BUY_DAILY", "中期底-逐日建仓", null, null);
            processAddOn("C", date);
        }
        if (putBuyActive) {
            double amount = capitalBase("P") * rule("P", date).daily();
            buySide("P", date, amount, "BUY_DAILY", "中期顶-逐日建仓", null, null);
            processAddOn("P", date);
        }
    }

    private void processAddOn(String side, LocalDate date) {
        boolean isCall = "C".equals(side);
        RuleView rv = rule(side, date);
        Map<String, Double> refs = isCall ? callBuyRef : putBuyRef;
        Map<String, Integer> steps = isCall ? callAddStep : putAddStep;
        Map<String, Double> bought = isCall ? callBought : putBought;

        for (String code : p.getUnderlyingCodes()) {
            Underlying u = data.underlyings.get(code);
            if (u == null) continue;
            Double ref = refs.get(code);
            if (ref == null || ref <= 0) continue;
            double close = u.close(date);
            if (Double.isNaN(close)) continue;

            double chg = close / ref - 1;
            int step = isCall ? (int) Math.floor(-chg / rv.step())
                    : (int) Math.floor(chg / rv.step());
            int last = steps.getOrDefault(code, 0);
            while (step > last) {
                if (bought.getOrDefault(side, 0D) >= maxBudget(date, side)) break;
                double amount = capitalBase(side) * rv.add();
                String only = "TRIGGERED".equalsIgnoreCase(rv.scope()) ? code : null;
                double used = buySide(side, date, amount, "BUY_DIP",
                                      isCall ? "中期底-下跌加仓" : "中期顶-上涨加仓", chg * 100, only);
                if (used <= 0) break;
                last++;
            }
            steps.put(code, Math.max(last, 0));
        }
    }

    /**
     * 买入统一入口：按 allocationMode 选择四种预算分配方式。
     */
    private double buySide(String side, LocalDate date, double amount, String reasonCode, String reasonDesc,
                           Double trigger, String onlyUnderlying) {
        if (amount <= 0) return 0;
        String mode = allocationMode();
        if ("MAX_UTILIZATION".equals(mode)) {
            return buySideMaxUtilization(side, date, amount, reasonCode, reasonDesc, trigger, onlyUnderlying);
        }
        if (onlyUnderlying == null && ("CUMULATIVE_EQUAL".equals(mode) || "CUMULATIVE_EQUAL_ADVANCE".equals(mode))) {
            return buySideCumulative(side, date, amount, reasonCode, reasonDesc, trigger,
                                     "CUMULATIVE_EQUAL_ADVANCE".equals(mode));
        }
        return buySideDailyEqual(side, date, amount, reasonCode, reasonDesc, trigger, onlyUnderlying);
    }

    private String allocationMode() {
        String m = p.getAllocationMode();
        return m == null || m.isBlank() ? "DAILY_EQUAL" : m.trim().toUpperCase(Locale.ROOT);
    }

    private Map<String, List<Contract>> eligibleByUnderlying(String side, LocalDate date, String onlyUnderlying) {
        List<Contract> list = ("C".equals(side) ? callContracts : putContracts);
        return list.stream()
                   .filter(c -> c.alive(date) && !c.startDate.isAfter(date))
                   .filter(c -> c.expiryDate != null && ChronoUnit.DAYS.between(date, c.expiryDate) >= p.getMinBuyDteDays())
                   .filter(c -> c.volOn(date) != 0)
                   .filter(c -> onlyUnderlying == null || onlyUnderlying.equals(c.underlyingCode))
                   .collect(Collectors.groupingBy(c -> c.underlyingCode, LinkedHashMap::new, Collectors.toList()));
    }

    /**
     * 只按等权目标 floor，不做任何补买。
     */
    private List<BuyPlan> baseBuyPlans(List<Contract> cs, LocalDate date, double perC) {
        List<BuyPlan> groupPlans = new ArrayList<>();
        for (Contract c : cs) {
            double closePrice = c.closeOn(date);
            if (Double.isNaN(closePrice) || closePrice <= 0.001D) continue;
            double price = buyExecutionPrice(closePrice);
            double unitCost = price * c.multiplier;
            if (unitCost <= 0) continue;
            long qty = (long) Math.floor(perC / unitCost);
            groupPlans.add(new BuyPlan(c, closePrice, price, unitCost, perC, qty));
        }
        return groupPlans;
    }

    /**
     * 单标的组内：先等权 floor，再把该标的自己的余额按“离目标缺口最大”逐手补买。
     */
    private List<BuyPlan> groupBuyPlans(List<Contract> cs, LocalDate date, double groupBudget) {
        List<BuyPlan> groupPlans = baseBuyPlans(cs, date, groupBudget / cs.size());
        if (groupPlans.isEmpty()) return groupPlans;
        double plannedCost = 0;
        for (BuyPlan pl : groupPlans) plannedCost += pl.qty * pl.unitCost;
        double leftover = groupBudget - plannedCost;
        int guard = 0;
        while (leftover > 1e-9 && guard++ < 100000) {
            BuyPlan best = null;
            double bestGap = -Double.MAX_VALUE;
            for (BuyPlan pl : groupPlans) {
                if (pl.unitCost > leftover + 1e-9) continue;
                double gap = pl.target - pl.qty * pl.unitCost;
                if (best == null || gap > bestGap || (Math.abs(gap - bestGap) < 1e-9 && pl.unitCost < best.unitCost)) {
                    best = pl;
                    bestGap = gap;
                }
            }
            if (best == null) break;
            best.qty++;
            leftover -= best.unitCost;
        }
        return groupPlans;
    }

    /**
     * DAILY_EQUAL：每个交易日每个标的独立预算，余额只在同标的组内补买，不跨日。
     */
    private double buySideDailyEqual(String side, LocalDate date, double amount, String reasonCode, String reasonDesc,
                                     Double trigger, String onlyUnderlying) {
        final double base = capitalBase(side);
        final RuleView rv = rule(side, date);
        final double maxBudget = maxBudget(date, side);
        final double reserve = base * rv.cash();
        double budget = maxBudget - (("C".equals(side) ? callBought : putBought).getOrDefault(side, 0D));
        if (budget <= 0) return 0;
        amount = Math.min(amount, budget);

        Map<String, List<Contract>> byU = eligibleByUnderlying(side, date, onlyUnderlying);
        if (byU.isEmpty()) return 0;

        List<BuyPlan> plans = new ArrayList<>();
        double perU = amount / byU.size();
        for (Map.Entry<String, List<Contract>> e : byU.entrySet()) {
            plans.addAll(groupBuyPlans(e.getValue(), date, perU));
        }
        if (plans.isEmpty()) return 0;
        return executeBuyPlans(side, date, plans, reasonCode, reasonDesc, trigger, reserve);
    }

    /**
     * CUMULATIVE_EQUAL / CUMULATIVE_EQUAL_ADVANCE：
     * 设定累计授予总额 cumGrant；每个标的的累计目标 = min(cumGrant, maxBudget)/N。
     * 当日可买预算 = 标的累计目标 - 该标的累计已花成本；未用额度自然留在差中，跨日继续有效。
     * 余额只在同一标的内分配，绝不跨标的。ADVANCE 在余额不足一手时允许该标的预支一手。
     */
    private double buySideCumulative(String side, LocalDate date, double amount, String reasonCode, String reasonDesc,
                                     Double trigger, boolean advance) {
        final double base = capitalBase(side);
        final RuleView rv = rule(side, date);
        final double maxBudget = maxBudget(date, side);
        final double reserve = base * rv.cash();
        final double totalBought = ("C".equals(side) ? callBought : putBought).getOrDefault(side, 0D);
        double budget = maxBudget - totalBought;
        if (budget <= 0) return 0;

        if ("C".equals(side)) callCumGrant += amount;
        else putCumGrant += amount;
        double cumGrant = "C".equals(side) ? callCumGrant : putCumGrant;
        double totalTarget = Math.min(cumGrant, maxBudget);
        Map<String, Double> spentByU = "C".equals(side) ? callSpentByUnderlying : putSpentByUnderlying;
        Map<String, List<Contract>> byU = eligibleByUnderlying(side, date, null);
        if (byU.isEmpty()) return 0;

        int n = Math.max(1, p.getUnderlyingCodes().size());
        double perUTarget = totalTarget / n;
        Map<String, List<BuyPlan>> groupPlans = new LinkedHashMap<>();
        List<BuyPlan> plans = new ArrayList<>();
        double plannedTotal = 0;
        for (Map.Entry<String, List<Contract>> e : byU.entrySet()) {
            String code = e.getKey();
            double avail = Math.max(0D, perUTarget - spentByU.getOrDefault(code, 0D));
            if (avail <= 1e-9) continue;
            List<BuyPlan> gp = groupBuyPlans(e.getValue(), date, avail);
            if (gp.isEmpty()) continue;
            groupPlans.put(code, gp);
            plans.addAll(gp);
            for (BuyPlan pl : gp) plannedTotal += pl.qty * pl.unitCost;
        }
        if (plans.isEmpty()) return 0;

        if (advance) {
            // 每个标的本次最多预支1手；不跨标的、不以牺牲其他标的已有等价额度为代价。
            for (Map.Entry<String, List<BuyPlan>> e : groupPlans.entrySet()) {
                List<BuyPlan> gp = e.getValue();
                double plannedGroup = 0;
                for (BuyPlan pl : gp) plannedGroup += pl.qty * pl.unitCost;
                double avail = Math.max(0D, perUTarget - spentByU.getOrDefault(e.getKey(), 0D));
                double leftover = avail - plannedGroup;
                if (leftover <= 1e-9) continue;
                BuyPlan cheapest = null;
                for (BuyPlan pl : gp) if (cheapest == null || pl.unitCost < cheapest.unitCost) cheapest = pl;
                if (cheapest != null && plannedTotal + cheapest.unitCost <= budget + 1e-9) {
                    cheapest.qty++;
                    plannedTotal += cheapest.unitCost;
                }
            }
        }

        if (plans.isEmpty()) return 0;
        return executeBuyPlans(side, date, plans, reasonCode, reasonDesc, trigger, reserve);
    }

    /**
     * MAX_UTILIZATION（资金利用率优先，不保证等权）：
     * 当日按标的/月/档等权目标先 floor，全部标的未用余额放进当日公共池，再跨标的按缺口最大逐手补买。
     * 只在当日有效，不跨日结转。
     */
    private double buySideMaxUtilization(String side,
                                         LocalDate date,
                                         double amount,
                                         String reasonCode,
                                         String reasonDesc,
                                         Double trigger,
                                         String onlyUnderlying) {
        final double base = capitalBase(side);
        final RuleView rv = rule(side, date);
        final double maxBudget = maxBudget(date, side);
        final double reserve = base * rv.cash();
        double budget = maxBudget - (("C".equals(side) ? callBought : putBought).getOrDefault(side, 0D));
        if (budget <= 0) return 0;
        amount = Math.min(amount, budget);
        Map<String, List<Contract>> byU = eligibleByUnderlying(side, date, onlyUnderlying);
        if (byU.isEmpty()) return 0;

        List<BuyPlan> plans = new ArrayList<>();
        double perU = amount / byU.size();
        for (Map.Entry<String, List<Contract>> e : byU.entrySet()) {
            List<Contract> cs = e.getValue();
            plans.addAll(baseBuyPlans(cs, date, perU / cs.size()));
        }
        if (plans.isEmpty()) return 0;
        double plannedCost = 0;
        for (BuyPlan pl : plans) plannedCost += pl.qty * pl.unitCost;
        double leftover = amount - plannedCost;
        int guard = 0;
        while (leftover > 1e-9 && guard++ < 100000) {
            BuyPlan best = null;
            double bestGap = -Double.MAX_VALUE;
            for (BuyPlan pl : plans) {
                if (pl.unitCost > leftover + 1e-9) continue;
                double gap = pl.target - pl.qty * pl.unitCost;
                if (best == null || gap > bestGap || (Math.abs(gap - bestGap) < 1e-9 && pl.unitCost < best.unitCost)) {
                    best = pl;
                    bestGap = gap;
                }
            }
            if (best == null) break;
            best.qty++;
            leftover -= best.unitCost;
        }
        return executeBuyPlans(side, date, plans, reasonCode, reasonDesc, trigger, reserve);
    }

    /**
     * 将分配方案落到真实买卖、费用、持仓和交易流水。
     */
    private double executeBuyPlans(String side, LocalDate date, List<BuyPlan> plans, String reasonCode,
                                   String reasonDesc, Double trigger, double reserve) {
        double usedTotal = 0;
        for (BuyPlan pl : plans) {
            if (pl.qty <= 0) continue;
            Contract c = pl.c;
            long qty = pl.qty;
            double cost = qty * pl.unitCost;
            double fee = qty * p.getCommissionPerContract();
            if (cost + fee > cash - reserve) {
                qty = (long) Math.floor((cash - reserve - fee) / pl.unitCost);
                if (qty <= 0) continue;
                cost = qty * pl.unitCost;
                fee = qty * p.getCommissionPerContract();
            }
            cash -= cost + fee;
            dayFee += fee + (pl.price - pl.closePrice) * qty * c.multiplier;
            usedTotal += cost;

            Position pos = positions.get(c.code);
            if (pos == null) {
                pos = new Position();
                pos.contract = c;
                pos.qty = qty;
                pos.avgCost = pl.price;
                pos.openDate = date;
                pos.cycleId = cycleId;
                pos.openReason = reasonDesc;
                pos.initialQty = qty;
                pos.lastPrice = pl.closePrice;
                positions.put(c.code, pos);
            } else {
                double totalCost = pos.avgCost * pos.qty + pl.price * qty;
                pos.qty += qty;
                pos.avgCost = totalCost / pos.qty;
            }

            if ("C".equals(side)) {
                callBought.merge(side, cost, Double::sum);
                callSpentByUnderlying.merge(c.underlyingCode, cost, Double::sum);
                callBuyRef.putIfAbsent(c.underlyingCode, data.underlyings.get(c.underlyingCode) == null
                        ? pl.closePrice : data.underlyings.get(c.underlyingCode).close(date));
            } else {
                putBought.merge(side, cost, Double::sum);
                putSpentByUnderlying.merge(c.underlyingCode, cost, Double::sum);
                putBuyRef.putIfAbsent(c.underlyingCode, data.underlyings.get(c.underlyingCode) == null
                        ? pl.closePrice : data.underlyings.get(c.underlyingCode).close(date));
            }

            Trade t = new Trade();
            t.date = date;
            t.time = LocalTime.of(15, 0);
            t.seq = ++tradeSeq;
            t.type = 1;
            t.contract = c;
            t.price = pl.price;
            t.qty = qty;
            t.amount = cost;
            t.fee = fee;
            t.reasonCode = reasonCode;
            t.reasonDesc = reasonDesc;
            t.triggerValue = trigger;
            t.cashAfter = cash;
            t.qtyAfter = pos.qty;
            t.cycleId = cycleId;
            recordTrade(t);
        }
        if (usedTotal > 0 && r.actualStartDate == null) r.actualStartDate = date;
        return usedTotal;
    }


    @AllArgsConstructor
    private static class BuyPlan {
        final Contract c;
        final double closePrice;
        final double price;
        final double unitCost;
        final double target;
        long qty;
    }

    private double capitalBase(String side) {
        String baseMode = p.getCapitalBase();
        if ("INITIAL".equalsIgnoreCase(baseMode)) return p.getInitialCapital();
        if ("CYCLE_START".equalsIgnoreCase(baseMode)) return cycleBase(side);
        return currentEquity();
    }

    /**
     * 本侧周期首日基数：在第一个有建仓资格的交易日、mark→换月→到期→卖出后，
     * 首次买入前冻结当前权益。同一周期后续任何一天都返回同一个值，实现固定日预算和固定累计成本上限。
     */
    private double cycleBase(String side) {
        if ("C".equals(side)) {
            if (Double.isNaN(callCycleBase)) callCycleBase = currentEquity();
            return callCycleBase;
        }
        if (Double.isNaN(putCycleBase)) putCycleBase = currentEquity();
        return putCycleBase;
    }

    /**
     * 买入成交价：收盘价 + 滑点（bps）。
     */
    private double buyExecutionPrice(double closePrice) {
        return closePrice * (1 + p.getSlippageBps() / 10000.0);
    }

    /**
     * 卖出成交价：收盘价 - 滑点（bps）。
     */
    private double sellExecutionPrice(double closePrice) {
        return closePrice * (1 - p.getSlippageBps() / 10000.0);
    }

    private String pctText(double ratio) {
        double pct = ratio * 100;
        if (Math.abs(pct - Math.rint(pct)) < 1e-9) return String.format("%.0f%%", pct);
        return String.format("%.2f%%", pct);
    }

    /**
     * 当前总资金 = 现金 + 持仓市值（价格已按当日收盘更新）
     */
    private double currentEquity() {
        double mv = 0;
        for (Position x : positions.values()) {
            double px = Double.isNaN(x.lastPrice) ? x.avgCost : x.lastPrice;
            mv += x.qty * px * x.contract.multiplier;
        }
        return cash + mv;
    }

    private record RuleView(double daily, double add, double step, double max,
                            double cash, String scope, boolean reenter) {
    }

    private boolean separateDirection() {
        return "SEPARATE".equalsIgnoreCase(p.getDirectionMode());
    }

    private boolean separateRegime() {
        return "SEPARATE".equalsIgnoreCase(p.getMarketRegimeMode());
    }

    private boolean isBear(LocalDate date) {
        Map.Entry<LocalDate, Integer> e = data.bullBearByDate.floorEntry(date);
        return e != null && e.getValue() != null && e.getValue() == 2;
    }

    private boolean reenter(String side, LocalDate date) {
        return rule(side, date).reenter();
    }

    /**
     * 建仓规则优先级：
     * 牛熊分开 + 多空分开 -> bullLong / bullShort / bearLong / bearShort
     * 仅牛熊分开 -> bull / bear
     * 仅多空分开 -> long / short
     * 都通用 -> common
     */
    private RuleView rule(String side, LocalDate date) {
        boolean call = "C".equals(side);
        boolean regSep = separateRegime();
        boolean dirSep = separateDirection();
        if (regSep && dirSep) {
            if (isBear(date)) {
                return call
                        ? new RuleView(p.getBearLongDailyBuyPct(), p.getBearLongAddBuyPct(), p.getBearLongAddStepPct(),
                                       p.getBearLongMaxPositionPct(), p.getBearLongCashReservePct(), p.getBearLongAddScope(), p.isBearLongReenterOnNewCycle())
                        : new RuleView(p.getBearShortDailyBuyPct(), p.getBearShortAddBuyPct(), p.getBearShortAddStepPct(),
                                       p.getBearShortMaxPositionPct(), p.getBearShortCashReservePct(), p.getBearShortAddScope(), p.isBearShortReenterOnNewCycle());
            }
            return call
                    ? new RuleView(p.getBullLongDailyBuyPct(), p.getBullLongAddBuyPct(), p.getBullLongAddStepPct(),
                                   p.getBullLongMaxPositionPct(), p.getBullLongCashReservePct(), p.getBullLongAddScope(), p.isBullLongReenterOnNewCycle())
                    : new RuleView(p.getBullShortDailyBuyPct(), p.getBullShortAddBuyPct(), p.getBullShortAddStepPct(),
                                   p.getBullShortMaxPositionPct(), p.getBullShortCashReservePct(), p.getBullShortAddScope(), p.isBullShortReenterOnNewCycle());
        }
        if (regSep) {
            return isBear(date)
                    ? new RuleView(p.getBearDailyBuyPct(), p.getBearAddBuyPct(), p.getBearAddStepPct(),
                                   p.getBearMaxPositionPct(), p.getBearCashReservePct(), p.getBearAddScope(), p.isBearReenterOnNewCycle())
                    : new RuleView(p.getBullDailyBuyPct(), p.getBullAddBuyPct(), p.getBullAddStepPct(),
                                   p.getBullMaxPositionPct(), p.getBullCashReservePct(), p.getBullAddScope(), p.isBullReenterOnNewCycle());
        }
        if (dirSep) {
            return call
                    ? new RuleView(p.getLongDailyBuyPct(), p.getLongAddBuyPct(), p.getLongAddStepPct(),
                                   p.getLongMaxPositionPct(), p.getLongCashReservePct(), p.getLongAddScope(), p.isLongReenterOnNewCycle())
                    : new RuleView(p.getShortDailyBuyPct(), p.getShortAddBuyPct(), p.getShortAddStepPct(),
                                   p.getShortMaxPositionPct(), p.getShortCashReservePct(), p.getShortAddScope(), p.isShortReenterOnNewCycle());
        }
        return new RuleView(p.getDailyBuyPct(), p.getAddBuyPct(), p.getAddStepPct(),
                            p.getMaxPositionPct(), p.getCashReservePct(), p.getAddScope(), p.isReenterOnNewCycle());
    }

    private double maxBudget(LocalDate date, String side) {
        RuleView rv = rule(side, date);
        double base = capitalBase(side);
        double reserve = base * rv.cash();
        return Math.min(base * rv.max(), base - reserve);
    }


    // ---------------------------------------------------------------------------------------------------------------
    //                                              卖出执行
    // ---------------------------------------------------------------------------------------------------------------


    private double sell(Position x, long qty, LocalDate date, String code, String desc, Double trigger) {
        if (qty <= 0 || x.qty <= 0) return 0;
        qty = Math.min(qty, x.qty);
        double closePrice = x.lastPrice;
        if (Double.isNaN(closePrice) || closePrice < 0) closePrice = x.avgCost;
        double price = sellExecutionPrice(closePrice);
        double amount = price * qty * x.contract.multiplier;
        double fee = qty * p.getCommissionPerContract();
        cash += amount - fee;
        dayFee += fee + (closePrice - price) * qty * x.contract.multiplier;

        x.qty -= qty;
        x.soldQty += qty;
        x.sellAmount += amount;
        x.realizedPnl += (price - x.avgCost) * qty * x.contract.multiplier - fee;
        x.maxPnlPct = Math.max(x.maxPnlPct, (price / x.avgCost - 1) * 100);
        x.minPnlPct = Math.min(x.minPnlPct, (price / x.avgCost - 1) * 100);

        Trade t = new Trade();
        t.date = date;
        t.time = LocalTime.of(15, 0);
        t.seq = ++tradeSeq;
        t.type = 2;
        t.contract = x.contract;
        t.price = price;
        t.qty = qty;
        t.amount = amount;
        t.fee = fee;
        t.reasonCode = code;
        t.reasonDesc = desc;
        t.triggerValue = trigger;
        t.cashAfter = cash;
        t.qtyAfter = x.qty;
        t.cycleId = x.cycleId;
        recordTrade(t);

        if (x.qty <= 0) {
            if (!summaryOnly) {
                CloseRecord cr = new CloseRecord();
                cr.cycleId = x.cycleId;
                cr.underlyingCode = x.contract.underlyingCode;
                cr.contract = x.contract;
                cr.openDate = x.openDate;
                cr.closeDate = date;
                cr.qty = x.soldQty;
                cr.avgCost = x.avgCost;
                cr.avgSellPrice = x.soldQty > 0 ? x.sellAmount / ((double) x.soldQty * x.contract.multiplier) : x.avgCost;
                cr.realizedPnl = x.realizedPnl;
                cr.pnlPct = (cr.avgSellPrice / x.avgCost - 1) * 100;
                cr.holdDays = (int) ChronoUnit.DAYS.between(x.openDate, date);
                cr.maxPnlPct = x.maxPnlPct;
                cr.minPnlPct = x.minPnlPct;
                cr.closeReason = code;
                cr.closeReasonDesc = desc;
                r.closeRecords.add(cr);
            }
            positions.remove(x.contract.code);
        }
        return amount;
    }


    // ---------------------------------------------------------------------------------------------------------------
    //                                              到期 / 估值 / 记录
    // ---------------------------------------------------------------------------------------------------------------


    /**
     * 每日开盘前/卖出前：把持仓价格更新为当日收盘价（卖出按当日收盘成交）
     */
    private void markPrices(LocalDate date) {
        for (Position x : positions.values()) {
            double price = x.contract.closeOn(date);
            if (Double.isNaN(price)) price = x.contract.lastCloseOnOrBefore(date);
            if (Double.isNaN(price)) price = x.avgCost;
            x.lastPrice = price;
        }
    }

    /**
     * 临近到期自动换月：DTE < rollDteDays 时，卖出旧合约，买入同标的/同类型/同（或最近）行权价的
     * 下一可用月份（次月 / 当季 / 次季，要求 DTE >= minBuyDteDays）。
     */
    private void processRolls(LocalDate date) {
        for (Position old : new ArrayList<>(positions.values())) {
            LocalDate exp = old.contract.expiryDate;
            if (exp == null) continue;
            long dte = ChronoUnit.DAYS.between(date, exp);
            if (dte >= p.getRollDteDays()) continue;

            long qty = old.qty;
            if (qty <= 0) continue;

            Contract target = findRollTarget(old.contract, date);
            // 先卖出旧合约（按当日收盘；即使找不到目标也必须平掉，绝不持有到到期）
            double sellAmount = sell(old, qty, date, "ROLL_SELL", "换月平仓（到期<" + p.getRollDteDays() + "天）", (double) dte);
            if (target == null) {
                if (!summaryOnly)
                    log.info("OptionBsEngine - {} 换月无可用远月，已平仓 {} {}", date, old.contract.code, old.contract.name);
                continue;
            }
            double closePrice = target.closeOn(date);
            if (Double.isNaN(closePrice) || closePrice <= 0.0005) {
                if (!summaryOnly)
                    log.info("OptionBsEngine - {} 换月目标无有效价格，已平仓 {} -> {}", date, old.contract.code, target.code);
                continue;
            }
            double price = buyExecutionPrice(closePrice);
            long buyQty = rollBuyQty(p.getRollMode(), qty, sellAmount, price, target.multiplier);
            if (buyQty <= 0) {
                if (!summaryOnly)
                    log.info("OptionBsEngine - {} 换月目标金额不足 1 张，已平仓 {} -> {}", date, old.contract.code, target.code);
                continue;
            }
            double fee = buyQty * p.getCommissionPerContract();
            double cost = buyQty * price * target.multiplier;
            if (cost + fee > cash) {
                buyQty = (long) Math.floor((cash - fee) / (price * target.multiplier));
                if (buyQty <= 0) continue;
                cost = buyQty * price * target.multiplier;
                fee = buyQty * p.getCommissionPerContract();
            }
            cash -= cost + fee;
            dayFee += fee + (price - closePrice) * buyQty * target.multiplier;

            Position np = positions.get(target.code);
            if (np == null) {
                np = new Position();
                np.contract = target;
                np.qty = buyQty;
                np.avgCost = price;
                np.openDate = date;
                np.cycleId = old.cycleId;
                np.openReason = "换月建仓（次月/当季/次季）";
                np.initialQty = buyQty;
                np.lastPrice = closePrice;
                positions.put(target.code, np);
            } else {
                double total = np.avgCost * np.qty + price * buyQty;
                np.qty += buyQty;
                np.avgCost = total / np.qty;
                np.lastPrice = closePrice;
            }

            Trade t = new Trade();
            t.date = date;
            t.time = LocalTime.of(15, 0);
            t.seq = ++tradeSeq;
            t.type = 1;
            t.contract = target;
            t.price = price;
            t.qty = buyQty;
            t.amount = cost;
            t.fee = fee;
            t.reasonCode = "ROLL_BUY";
            t.reasonDesc = "换月建仓（次月/当季/次季）";
            t.triggerValue = (double) dte;
            t.cashAfter = cash;
            t.qtyAfter = np.qty;
            t.cycleId = old.cycleId;
            recordTrade(t);

            replaceSelectedContract(old.contract, target);
            if (!summaryOnly) log.info("OptionBsEngine - {} 换月 {} -> {} (DTE {} -> {})", date,
                                       old.contract.name, target.name, dte, ChronoUnit.DAYS.between(date, target.expiryDate));
        }
    }

    /**
     * 移仓买入数量：
     * EQUAL_QTY    -> 与卖出数量相同（旧逻辑）；
     * EQUAL_AMOUNT -> 以卖出成交金额为目标，按目标合约名义价值向下取整（默认）。
     */
    static long rollBuyQty(String rollMode, long sellQty, double sellAmount,
                           double targetPrice, double targetMultiplier) {
        if ("EQUAL_QTY".equalsIgnoreCase(rollMode) || "2".equals(rollMode)) return sellQty;
        if (targetPrice <= 0 || targetMultiplier <= 0 || sellAmount <= 0) return 0;
        return (long) Math.floor(sellAmount / (targetPrice * targetMultiplier));
    }

    /**
     * 换月目标：同标的、同类型、月份大于当前；优先同行权价，其次最近行权价；要求 DTE >= minBuyDteDays
     */
    private Contract findRollTarget(Contract old, LocalDate date) {
        if (contractSelectionCache != null) {
            return contractSelectionCache.rollTarget(date + "|" + old.code,
                                                     () -> findRollTargetUncached(old, date));
        }
        return findRollTargetUncached(old, date);
    }

    private Contract findRollTargetUncached(Contract old, LocalDate date) {
        List<Contract> all = data.contracts.getOrDefault(old.underlyingCode, new ArrayList<>());
        List<Contract> valid = all.stream()
                                  .filter(c -> old.callPut.equals(c.callPut))
                                  .filter(c -> c.month > old.month)
                                  .filter(c -> c.expiryDate != null && ChronoUnit.DAYS.between(date, c.expiryDate) >= p.getMinBuyDteDays())
                                  .filter(c -> !c.code.equals(old.code))
                                  .filter(c -> !c.startDate.isAfter(date))
                                  .filter(c -> {
                                      double px = c.closeOn(date);
                                      return !Double.isNaN(px) && px > 0.0005;
                                  })
                                  .sorted(Comparator.comparingInt((Contract c) -> c.month)
                                                    .thenComparingDouble(c -> Math.abs(c.strike - old.strike)))
                                  .collect(Collectors.toList());
        if (valid.isEmpty()) return null;

        // 优先完全同行权价；否则在最早可用月份里取最近行权价
        int targetMonth = valid.get(0).month;
        Contract sameStrike = valid.stream()
                                   .filter(c -> c.month == targetMonth)
                                   .filter(c -> Math.abs(c.strike - old.strike) < 1e-9)
                                   .findFirst().orElse(null);
        if (sameStrike != null) return sameStrike;
        return valid.stream().filter(c -> c.month == targetMonth)
                    .min(Comparator.comparingDouble(c -> Math.abs(c.strike - old.strike))).orElse(null);
    }

    private void replaceSelectedContract(Contract old, Contract target) {
        List<Contract> list = "C".equals(old.callPut) ? callContracts : putContracts;
        boolean hasTarget = list.stream().anyMatch(c -> c.code.equals(target.code));
        list.removeIf(c -> c.code.equals(old.code));
        if (!hasTarget) list.add(target);
    }

    private void settleExpiry(LocalDate date) {
        for (Position x : new ArrayList<>(positions.values())) {
            LocalDate exp = x.contract.expiryDate;
            if (exp == null || date.isBefore(exp)) continue;
            Underlying u = data.underlyings.get(x.contract.underlyingCode);
            double ul = u == null ? x.avgCost : u.close(date);
            if (Double.isNaN(ul)) ul = x.avgCost;
            double intrinsic = "C".equals(x.contract.callPut)
                    ? Math.max(ul - x.contract.strike, 0)
                    : Math.max(x.contract.strike - ul, 0);
            double price = "INTRINSIC".equalsIgnoreCase(p.getExpiryMode()) ? intrinsic : x.lastPrice;
            if (Double.isNaN(price) || price < 0) price = 0;
            if (price == 0) price = 0.0001;
            x.lastPrice = price;
            sell(x, x.qty, date, "EXPIRY", "到期结算", null);
        }
    }

    private void markAndRecord(LocalDate date) {
        double mv = 0;
        boolean stale = false;
        for (Position x : positions.values()) {
            double price = x.contract.closeOn(date);
            if (Double.isNaN(price)) {
                price = x.contract.lastCloseOnOrBefore(date);
                stale = true;
            }
            if (Double.isNaN(price)) price = x.avgCost;
            x.lastPrice = price;
            mv += price * x.qty * x.contract.multiplier;
        }
        double equity = cash + mv;
        double dailyRet = prevEquity == 0 ? 0 : equity / prevEquity - 1;
        double cumRet = equity / p.getInitialCapital() - 1;
        peakEquity = Math.max(peakEquity, equity);
        double dd = peakEquity == 0 ? 0 : equity / peakEquity - 1;

        Equity e = new Equity();
        e.date = date;
        e.cash = cash;
        e.marketValue = mv;
        e.equity = equity;
        e.nav = equity / p.getInitialCapital();
        e.dailyReturnPct = dailyRet * 100;
        e.cumReturnPct = cumRet * 100;
        e.drawdownPct = dd * 100;
        e.positionPct = equity <= 0 ? 0 : mv / equity * 100;
        e.positionCount = positions.size();
        e.fee = dayFee;
        e.stale = stale;
        e.cumulativeTrades = r.totalTrades;
        e.signalType = todaySignalType;
        e.signalStatus = signalStatus;
        if (data.benchmark != null) {
            double bc = data.benchmark.close(date);
            if (!Double.isNaN(bc)) {
                e.benchmarkClose = bc;
                double base = data.benchmark.close(data.calendar.get(0));
                if (!Double.isNaN(base) && base > 0) {
                    e.benchmarkNav = bc / base;
                    e.benchmarkReturnPct = (e.benchmarkNav - 1) * 100;
                }
            }
        }
        r.equities.add(e);
        prevEquity = equity;

        // 每日持仓快照（sweep只算指标，跳过海量快照对象）
        if (!summaryOnly) for (Position x : positions.values()) {
            PositionRow row = new PositionRow();
            row.date = date;
            row.contract = x.contract;
            row.qty = x.qty;
            row.avgCost = x.avgCost;
            row.closePrice = x.lastPrice;
            row.costAmount = x.qty * x.avgCost * x.contract.multiplier;
            row.marketValue = x.qty * x.lastPrice * x.contract.multiplier;
            row.unrealizedPnl = row.marketValue - row.costAmount;
            row.pnlPct = row.costAmount == 0 ? 0 : row.unrealizedPnl / row.costAmount * 100;
            row.weightPct = mv == 0 ? 0 : row.marketValue / mv * 100;
            row.holdDays = (int) ChronoUnit.DAYS.between(x.openDate, date);
            row.openReason = x.openReason;
            row.stale = stale;
            Underlying u = data.underlyings.get(x.contract.underlyingCode);
            double ul = u == null ? Double.NaN : u.close(date);
            if (!Double.isNaN(ul)) {
                row.moneyness = "C".equals(x.contract.callPut)
                        ? (ul > x.contract.strike ? "ITM" : ul < x.contract.strike ? "OTM" : "ATM")
                        : (ul < x.contract.strike ? "ITM" : ul > x.contract.strike ? "OTM" : "ATM");
            }
            r.positionRows.add(row);
        }
    }


    // ---------------------------------------------------------------------------------------------------------------
    //                                              合约选择
    // ---------------------------------------------------------------------------------------------------------------


    /**
     * sweep 缓存预计算入口（只读，不修改任何状态）。
     */
    public List<Contract> selectContractsForSweep(String side, LocalDate date) {
        return new ArrayList<>(selectContracts(side, date));
    }

    private List<Contract> selectContracts(String side, LocalDate date) {
        if (contractSelectionCache != null) {
            List<Contract> cached = contractSelectionCache.get(side, date);
            if (cached != null) return new ArrayList<>(cached);
        }
        List<Contract> out = new ArrayList<>();
        for (String code : p.getUnderlyingCodes()) {
            Underlying u = data.underlyings.get(code);
            List<Contract> all = data.contracts.getOrDefault(code, new ArrayList<>());
            if (u == null) continue;
            double spot = u.close(date);
            if (Double.isNaN(spot)) continue;

            Map<Integer, List<Contract>> byMonth = new TreeMap<>();
            int nowMonth = date.getYear() * 100 + date.getMonthValue();
            for (Contract c : all) {
                if (!side.equals(c.callPut)) continue;
                if (c.month < nowMonth) continue;
                if (!c.alive(date) || c.startDate.isAfter(date)) continue;
                // 月份层级按行情页“实际挂牌月份”排序（先不剔除 DTE 不足的月份），
                // 当期=第1个挂牌月、次级=第2个、次2级=第3个、次3级=第4个。
                byMonth.computeIfAbsent(c.month, k -> new ArrayList<>()).add(c);
            }
            if (byMonth.isEmpty()) continue;

            List<Integer> months = new ArrayList<>(byMonth.keySet());
            List<Integer> chosen = chooseMonths(months, nowMonth);

            for (Integer m : chosen) {
                List<Contract> list = byMonth.get(m);
                if (list == null || list.isEmpty()) continue;
                // 选定月份后仍严格执行最小剩余天数（DTE）禁买约束。
                List<Contract> tradable = list.stream()
                                              .filter(c -> c.expiryDate != null
                                                      && ChronoUnit.DAYS.between(date, c.expiryDate) >= p.getMinBuyDteDays())
                                              .toList();
                if (tradable.isEmpty()) continue;
                List<Double> strikes = new ArrayList<>(new TreeSet<>(
                        tradable.stream().map(c -> c.strike).collect(Collectors.toList())));
                if (strikes.isEmpty()) continue;
                int atm = atmIndex(strikes, spot);
                for (String tag : p.getStrikes()) {
                    int off = strikeOffset(tag);
                    int idx = "C".equals(side) ? atm + off : atm - off;
                    if (idx < 0 || idx >= strikes.size()) continue;
                    double k = strikes.get(idx);
                    Contract match = tradable.stream().filter(c -> Math.abs(c.strike - k) < 1e-9)
                                             .findFirst().orElse(null);
                    if (match != null) out.add(match);
                }
            }
        }
        return out;
    }

    private List<Integer> chooseMonths(List<Integer> months, int nowMonth) {
        // 新口径：按期数绝对层级选（1=当期，2=次级，3=次2级，4=次3级），可任意勾选。
        // 某一级超过当日实际挂牌月份数时直接跳过，不改变其它层级的含义。
        List<Integer> levels = parseMonthLevels(p.getMonthMode());
        if (levels != null) {
            List<Integer> chosen = new ArrayList<>();
            for (Integer level : levels) {
                int idx = level - 1;
                if (idx >= 0 && idx < months.size()) chosen.add(months.get(idx));
            }
            return chosen;
        }
        // 兼容旧保存任务的 NEAREST / QUARTER / NEXT2（新任务由创建页提交 1,2,3,4 组合）。
        List<Integer> chosen = new ArrayList<>();
        if ("QUARTER".equalsIgnoreCase(p.getMonthMode())) {
            if (!months.isEmpty()) chosen.add(months.get(0));
            for (Integer m : months) {
                if (chosen.size() >= 3) break;
                if (m % 100 % 3 == 0 && !chosen.contains(m)) chosen.add(m);
            }
            for (Integer m : months) {
                if (chosen.size() >= 3) break;
                if (!chosen.contains(m)) chosen.add(m);
            }
        } else {
            for (Integer m : months) {
                if (chosen.size() >= 3) break;
                chosen.add(m);
            }
        }
        return chosen;
    }

    /**
     * 解析新的月份层级：逗号分隔的 1..4 组合（去重、升序）。非该格式返回 null，用于兼容旧 monthMode。
     */
    public static List<Integer> parseMonthLevels(String mode) {
        if (mode == null) return null;
        String text = mode.trim();
        if (text.isEmpty()) return null;
        List<Integer> levels = new ArrayList<>();
        for (String part : text.split(",", -1)) {
            String x = part.trim();
            if (!x.matches("[1-4]")) return null;
            int v = Integer.parseInt(x);
            if (!levels.contains(v)) levels.add(v);
        }
        levels.sort(Integer::compareTo);
        return levels.isEmpty() ? null : levels;
    }

    /**
     * 行权价档位相对 ATM 的档位偏移：
     * 实值1~5 -> -1~-5，平值 -> 0，虚值1~5 -> 1~5
     */
    static int strikeOffset(String tag) {
        return switch (tag) {
            case "ITM5" -> -5;
            case "ITM4" -> -4;
            case "ITM3" -> -3;
            case "ITM2" -> -2;
            case "ITM1" -> -1;
            case "ATM" -> 0;
            case "OTM1" -> 1;
            case "OTM2" -> 2;
            case "OTM3" -> 3;
            case "OTM4" -> 4;
            case "OTM5" -> 5;
            default -> 0;
        };
    }

    private int atmIndex(List<Double> strikes, double spot) {
        int best = 0;
        double diff = Double.MAX_VALUE;
        for (int i = 0; i < strikes.size(); i++) {
            double d = Math.abs(strikes.get(i) - spot);
            if (d < diff) {
                diff = d;
                best = i;
            } else if (Math.abs(d - diff) < 1e-9 && "HIGHER".equalsIgnoreCase(p.getAtmMode())) {
                best = i;
            }
        }
        return best;
    }


    // ---------------------------------------------------------------------------------------------------------------
    //                                              指标
    // ---------------------------------------------------------------------------------------------------------------


    private int statusAt(LocalDate date) {
        Map.Entry<LocalDate, Integer> e = data.statusByDate.floorEntry(date);
        return e == null ? 0 : e.getValue();
    }

    private int statusBefore(LocalDate date) {
        Map.Entry<LocalDate, Integer> e = data.statusByDate.lowerEntry(date);
        return e == null ? 0 : e.getValue();
    }

    private Signal statusMeta(LocalDate date) {
        Map.Entry<LocalDate, Signal> e = data.signalMeta.floorEntry(date);
        return e == null ? null : e.getValue();
    }

    private double equityAt(LocalDate date) {
        double mv = 0;
        for (Position x : positions.values()) {
            double price = x.contract.closeOn(date);
            if (Double.isNaN(price)) price = x.lastPrice;
            if (Double.isNaN(price)) price = x.avgCost;
            mv += price * x.qty * x.contract.multiplier;
        }
        return cash + mv;
    }

    private void computeMetrics() {
        if (r.equities.isEmpty()) {
            r.finalEquity = p.getInitialCapital();
            return;
        }
        r.actualEndDate = r.equities.get(r.equities.size() - 1).date;
        if (r.actualStartDate == null) r.actualStartDate = r.equities.get(0).date;

        Equity last = r.equities.get(r.equities.size() - 1);
        r.finalEquity = last.equity;
        r.totalReturnPct = (last.equity / p.getInitialCapital() - 1) * 100;
        long tradingDays = r.equities.stream()
                                     .filter(e -> e.date != null && r.actualStartDate != null && !e.date.isBefore(r.actualStartDate))
                                     .count();
        double years = p.isAnnualize365()
                ? Math.max(0.01, ChronoUnit.DAYS.between(r.actualStartDate, r.actualEndDate) / 365.0)
                : Math.max(0.01, tradingDays / 252.0);
        r.annualReturnPct = (Math.pow(last.equity / p.getInitialCapital(), 1 / years) - 1) * 100;

        double peak = -1e18;
        LocalDate peakDate = null;
        int ddDays = 0, maxDdDays = 0;
        for (Equity e : r.equities) {
            if (e.equity > peak) {
                peak = e.equity;
                peakDate = e.date;
                ddDays = 0;
            } else {
                ddDays++;
            }
            if (e.drawdownPct < r.maxDrawdownPct) {
                r.maxDrawdownPct = e.drawdownPct;
                r.maxDrawdownStart = peakDate;
                r.maxDrawdownEnd = e.date;
                maxDdDays = ddDays;
            }
        }
        r.maxDrawdownDays = maxDdDays;

        // 最大回撤（起点→谷）：与 stats() 的 riskMetrics.startDrawdownPct 同口径。
        // 起点为区间第一个净值日；低谷取整个equity序列的nav最小值（包含首日）。
        double startNavForDd = r.equities.get(0).nav;
        double minNavForDd = startNavForDd;
        for (Equity e : r.equities) if (e.nav < minNavForDd) minNavForDd = e.nav;
        r.startDrawdownPct = startNavForDd > 0 ? (minNavForDd / startNavForDd - 1) * 100 : 0;

        // 逐日“距所属周期起点”回撤：普通回测预计算并随每日净值持久化，查询/画图不重算。
        // summaryOnly 不保留信号且不落库，不为其构造没有业务用途的序列。
        if (!summaryOnly) {
            r.maxCycleStartDrawdownPct = OptionBtCycleStartDrawdown.fill(r.equities, r.signals);
        }

        // 交易日收益必须从第2个净值日开始：首日没有“前收”，不能参与波动/夏普/索提诺/胜率分母。
        // 与 OptionBacktestServiceImpl.stats() 的区间风险指标口径保持一致，避免全区间(task表)与阶段(stats)同区间不同值。
        int retCount = Math.max(0, r.equities.size() - 1);
        double[] rets = new double[retCount];
        for (int i = 1; i < r.equities.size(); i++) {
            double prevNav = r.equities.get(i - 1).nav;
            rets[i - 1] = r.equities.get(i).nav / Math.max(prevNav, 1e-9) - 1;
        }
        double mean = 0;
        for (double x : rets) mean += x;
        if (retCount > 0) mean /= retCount;
        double var = 0, down = 0;
        int winDays = 0;
        for (double x : rets) {
            var += (x - mean) * (x - mean);
            if (x < 0) down += x * x;
            if (x > 0) winDays++;
        }
        var /= Math.max(1, retCount - 1);
        double std = Math.sqrt(var);
        r.volatilityPct = std * Math.sqrt(252) * 100;
        r.sharpe = std == 0 ? 0 : (mean - p.getRf() / 252) / std * Math.sqrt(252);
        r.sortino = down == 0 ? 0 : (mean - p.getRf() / 252) / Math.sqrt(down / Math.max(1, retCount)) * Math.sqrt(252);
        r.calmar = r.maxDrawdownPct == 0 ? 0 : r.annualReturnPct / Math.abs(r.maxDrawdownPct);
        r.winRatePct = retCount == 0 ? 0 : (double) winDays / retCount * 100;
        r.avgPositionPct = r.equities.stream().mapToDouble(x -> x.positionPct).average().orElse(0);
        r.totalFee = r.equities.stream().mapToDouble(x -> x.fee).sum();
        if (!summaryOnly) {
            r.totalTrades = r.trades.size();
            r.buyTrades = (int) r.trades.stream().filter(x -> x.type == 1).count();
            r.sellTrades = r.totalTrades - r.buyTrades;
        }
        r.totalDays = r.equities.size();

        double win = 0, loss = 0;
        for (int i = 1; i < r.equities.size(); i++) {
            double d = r.equities.get(i).equity - r.equities.get(i - 1).equity;
            if (d > 0) win += d;
            else loss += Math.abs(d);
        }
        r.profitFactor = loss == 0 ? (win > 0 ? 99 : 0) : win / loss;

        // 月度收益
        Map<String, Double> monthly = new LinkedHashMap<>();
        LocalDate curMonth = null;
        double monthStartNav = 1;
        double prevNav = 1;
        for (Equity e : r.equities) {
            String mk = e.date.getYear() + "-" + String.format("%02d", e.date.getMonthValue());
            if (!mk.equals(curMonth == null ? null : curMonth.getYear() + "-" + String.format("%02d", curMonth.getMonthValue()))) {
                curMonth = e.date.withDayOfMonth(1);
                monthStartNav = prevNav;
            }
            monthly.put(mk, (e.nav / monthStartNav - 1) * 100);
            prevNav = e.nav;
        }
        r.monthlyReturns.putAll(monthly);

        // 卖出原因
        Map<String, Integer> reasonCount = new LinkedHashMap<>();
        for (Trade t : r.trades) {
            if (t.type == 2) reasonCount.merge(t.reasonDesc == null ? t.reasonCode : t.reasonDesc, 1, Integer::sum);
        }
        reasonCount.forEach((k, v) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("reason", k);
            m.put("count", v);
            r.sellReasonStats.add(m);
        });

        // 标的贡献
        Map<String, Double> contrib = new LinkedHashMap<>();
        for (CloseRecord c : r.closeRecords) {
            contrib.merge(c.underlyingCode, c.realizedPnl, Double::sum);
        }
        double totalPnl = contrib.values().stream().mapToDouble(x -> x).sum();
        contrib.forEach((k, v) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("underlying", k);
            m.put("pnl", v);
            m.put("pct", totalPnl == 0 ? 0 : v / Math.abs(totalPnl) * 100);
            r.underlyingContribution.add(m);
        });

        // 风险指标
        Map<String, Object> rm = new LinkedHashMap<>();
        rm.put("volatilityPct", r.volatilityPct);
        rm.put("sharpe", r.sharpe);
        rm.put("sortino", r.sortino);
        rm.put("calmar", r.calmar);
        rm.put("maxDrawdownPct", r.maxDrawdownPct);
        rm.put("maxDrawdownDays", r.maxDrawdownDays);
        rm.put("winRatePct", r.winRatePct);
        rm.put("profitFactor", r.profitFactor);
        rm.put("avgPositionPct", r.avgPositionPct);
        rm.put("totalFee", r.totalFee);
        rm.put("trades", r.totalTrades);
        rm.put("signals", r.signalCount);
        rm.put("avgHoldDays", r.closeRecords.stream().mapToInt(x -> x.holdDays).average().orElse(0));
        rm.put("monthlyWinRate", monthly.isEmpty() ? 0 : monthly.values().stream().filter(x -> x > 0).count() * 100.0 / monthly.size());
        r.riskMetrics = rm;
    }

}
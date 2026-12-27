package com.bebopze.tdx.quant.optionbs;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;


/**
 * Sweep 摘要中的区间指标（从内存 equities 切片计算，不读数据库）。
 * 公式与 OptionBacktestServiceImpl.stats(from,to) 的风险指标同口径：
 * - 日收益从区间第2个净值日开始（首日无前收，不计入）
 * - maxDD 使用 nav 峰→谷
 * - Sharpe/Sortino/winRate/profitFactor/正面月份比例
 */
public final class OptionBtSweepWindowMetrics {

    public String startDate;
    public String endDate;
    public int tradingDays;
    public double startEquity;
    public double finalEquity;
    public double totalReturnPct;
    public double annualReturnPct;
    public double maxDrawdownPct;
    public String maxDrawdownPeakDate;
    public String maxDrawdownTroughDate;
    public double sharpe;
    public double sortino;
    public double volatilityPct;
    public double winRatePct;
    public double profitFactor;
    public double avgPositionPct;
    public double totalFee;
    public double calmar;
    public double positiveMonthsPct;
    public double worstMonthReturnPct;
    public int tradeCount;

    /**
     * full 区间直接取 engine Result 的指标，避免 any 口径漂移。
     */
    public static OptionBtSweepWindowMetrics fromResult(OptionBtModels.Result r) {
        if (r == null || r.equities == null || r.equities.isEmpty()) return null;
        OptionBtSweepWindowMetrics m = new OptionBtSweepWindowMetrics();
        m.startDate = r.actualStartDate == null ? null : r.actualStartDate.toString();
        m.endDate = r.actualEndDate == null ? null : r.actualEndDate.toString();
        m.tradingDays = r.totalDays;
        m.startEquity = r.initialCapital;
        m.finalEquity = r.finalEquity;
        m.totalReturnPct = r.totalReturnPct;
        m.annualReturnPct = r.annualReturnPct;
        m.maxDrawdownPct = r.maxDrawdownPct;
        m.maxDrawdownPeakDate = r.maxDrawdownStart == null ? null : r.maxDrawdownStart.toString();
        m.maxDrawdownTroughDate = r.maxDrawdownEnd == null ? null : r.maxDrawdownEnd.toString();
        m.sharpe = r.sharpe;
        m.sortino = r.sortino;
        m.volatilityPct = r.volatilityPct;
        m.winRatePct = r.winRatePct;
        m.profitFactor = r.profitFactor;
        m.avgPositionPct = r.avgPositionPct;
        m.totalFee = r.totalFee;
        m.calmar = r.calmar;
        m.tradeCount = r.totalTrades;
        if (r.monthlyReturns != null && !r.monthlyReturns.isEmpty()) {
            long pos = r.monthlyReturns.values().stream().filter(x -> x instanceof Number n && n.doubleValue() > 0).count();
            m.positiveMonthsPct = pos * 100.0 / r.monthlyReturns.size();
            m.worstMonthReturnPct = r.monthlyReturns.values().stream().filter(x -> x instanceof Number)
                                                    .mapToDouble(x -> ((Number) x).doubleValue()).min().orElse(0);
        }
        return m;
    }

    /**
     * 无数据返回 null。
     */
    public static OptionBtSweepWindowMetrics of(List<OptionBtModels.Equity> all,
                                                LocalDate from, LocalDate to,
                                                double rf, boolean annualize365) {
        if (all == null || all.isEmpty() || from == null || to == null || from.isAfter(to)) return null;
        int first = -1, last = -1;
        for (int i = 0; i < all.size(); i++) {
            LocalDate d = all.get(i).date;
            if (d == null) continue;
            if (!d.isBefore(from) && !d.isAfter(to)) {
                if (first < 0) first = i;
                last = i;
            }
        }
        if (first < 0) return null;
        OptionBtSweepWindowMetrics m = new OptionBtSweepWindowMetrics();
        OptionBtModels.Equity firstEq = all.get(first), lastEq = all.get(last);
        m.startDate = firstEq.date.toString();
        m.endDate = lastEq.date.toString();
        m.tradingDays = last - first + 1;
        m.startEquity = firstEq.equity;
        m.finalEquity = lastEq.equity;
        m.totalReturnPct = firstEq.equity > 0 ? (lastEq.equity / firstEq.equity - 1) * 100 : 0;
        int calDays = (int) Math.max(1, ChronoUnit.DAYS.between(firstEq.date, lastEq.date));
        if (m.tradingDays > 1 && firstEq.equity > 0 && lastEq.equity > 0) {
            double exp = annualize365 ? 365.0 / calDays : 252.0 / m.tradingDays;
            m.annualReturnPct = (Math.pow(lastEq.equity / firstEq.equity, exp) - 1) * 100;
        }

        int retCount = Math.max(0, m.tradingDays - 1);
        double[] rets = new double[retCount];
        double peak = -1e18, maxDd = 0;
        LocalDate peakDate = null, ddPeak = null, ddTrough = null;
        double prevNav = 0, mean = 0, down = 0;
        int winDays = 0;
        for (int i = first; i <= last; i++) {
            OptionBtModels.Equity e = all.get(i);
            double nav = e.nav;
            int k = i - first;
            if (k > 0) {
                double r = nav / Math.max(prevNav, 1e-9) - 1;
                rets[k - 1] = r;
                mean += r;
                if (r < 0) down += r * r;
                else if (r > 0) winDays++;
            }
            if (nav > peak) {
                peak = nav;
                peakDate = e.date;
            }
            double dd = (nav / Math.max(peak, 1e-9) - 1) * 100;
            if (dd < maxDd) {
                maxDd = dd;
                ddPeak = peakDate;
                ddTrough = e.date;
            }
            prevNav = nav;
        }

        mean = retCount == 0 ? 0 : mean / retCount;
        double var = 0;
        for (double r : rets) var += (r - mean) * (r - mean);
        var = retCount > 1 ? var / (retCount - 1) : 0;
        double std = Math.sqrt(var);
        m.maxDrawdownPct = maxDd;
        m.maxDrawdownPeakDate = ddPeak == null ? null : ddPeak.toString();
        m.maxDrawdownTroughDate = ddTrough == null ? null : ddTrough.toString();
        m.volatilityPct = std * Math.sqrt(252) * 100;
        m.sharpe = std == 0 ? 0 : (mean - rf / 252) / std * Math.sqrt(252);
        m.sortino = down == 0 ? 0 : (mean - rf / 252) / Math.sqrt(down / Math.max(1, retCount)) * Math.sqrt(252);
        m.calmar = Math.abs(maxDd) > 0 ? m.annualReturnPct / Math.abs(maxDd) : 0;
        m.winRatePct = retCount == 0 ? 0 : (double) winDays / retCount * 100;

        double gain = 0, loss = 0, posSum = 0, feeSum = 0;
        double monthStartNav = 0, lastNav = 0;
        String curMonth = null;
        List<Double> monthReturns = new ArrayList<>();
        for (int i = first; i <= last; i++) {
            OptionBtModels.Equity e = all.get(i);
            posSum += e.positionPct;
            feeSum += e.fee;
            if (i > first) {
                double d = e.equity - all.get(i - 1).equity;
                if (d > 0) gain += d;
                else loss += Math.abs(d);
            }
            String mk = e.date.getYear() + "-" + String.format("%02d", e.date.getMonthValue());
            if (curMonth == null) {
                curMonth = mk;
                monthStartNav = e.nav;
            } else if (!mk.equals(curMonth)) {
                monthReturns.add(lastNav / Math.max(monthStartNav, 1e-9) - 1);
                curMonth = mk;
                monthStartNav = lastNav;
            }
            lastNav = e.nav;
        }

        if (curMonth != null) monthReturns.add(lastNav / Math.max(monthStartNav, 1e-9) - 1);
        m.profitFactor = loss > 0 ? gain / loss : 0; // 与 stats() 一致
        m.avgPositionPct = (double) posSum / m.tradingDays;
        m.totalFee = feeSum;
        m.positiveMonthsPct = monthReturns.isEmpty() ? 0 : monthReturns.stream().filter(x -> x > 0).count() * 100.0 / monthReturns.size();
        m.worstMonthReturnPct = monthReturns.stream().mapToDouble(Double::doubleValue).min().orElse(0) * 100;
        int before = first > 0 ? all.get(first - 1).cumulativeTrades : 0;
        m.tradeCount = Math.max(0, lastEq.cumulativeTrades - before);

        return m;
    }


}
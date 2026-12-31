package com.bebopze.tdx.quant.optionbs;

import com.bebopze.tdx.quant.optionbs.OptionBtModels.Equity;
import com.bebopze.tdx.quant.optionbs.OptionBtModels.Signal;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 计算每个净值日相对所属顶→底 / 底→顶周期起点的回撤。
 *
 * <p>口径：周期起点取信号日 nav；信号日是该周期的结束日时归上一周期，下一周期从次一净值日起
 * 仍以该信号日 nav 为起点。首个信号日前没有周期归属，以回测首个净值日为前缀起点。
 */
final class OptionBtCycleStartDrawdown {

    private OptionBtCycleStartDrawdown() {
    }

    /**
     * 回填每个净值日的 {@code cycleStartDrawdownPct}。
     *
     * @param equities 按交易日升序排列的净值；为空时不做任何处理
     * @param signals  本次回测记录的顶 / 底信号；信号日必须存在对应净值
     * @return 全时间段逐日回撤的最深值（最大回撤，<=0）；无有效净值时为0
     */
    static double fill(List<Equity> equities, List<Signal> signals) {
        if (equities == null || equities.isEmpty()) return 0;

        TreeMap<LocalDate, Double> navByDate = new TreeMap<>();
        for (Equity e : equities) {
            if (e != null && e.date != null) navByDate.put(e.date, e.nav);
        }
        if (navByDate.isEmpty()) return 0;

        TreeMap<LocalDate, Double> signalBaseNav = new TreeMap<>();
        if (signals != null) {
            for (Signal s : signals) {
                if (s == null || s.date == null) continue;
                Double nav = navByDate.get(s.date);
                if (nav == null) {
                    throw new IllegalArgumentException("信号日没有对应净值，无法计算周期起点回撤：" + s.date);
                }
                signalBaseNav.put(s.date, nav);
            }
        }

        LocalDate firstEquityDate = navByDate.firstKey();
        double prefixBaseNav = navByDate.get(firstEquityDate);
        LocalDate firstSignalDate = signalBaseNav.isEmpty() ? null : signalBaseNav.firstKey();
        double maxCycleStartDrawdownPct = 0;

        for (Equity e : equities) {
            if (e == null || e.date == null) continue;
            double baseNav;
            if (firstSignalDate == null || e.date.isBefore(firstSignalDate)) {
                // 首个信号日前：按回测首日净值为前缀起点，保证曲线覆盖完整回测区间。
                baseNav = prefixBaseNav;
            } else {
                // 严格早于当日的最后一个信号：当日为边界信号日时，仍归上一周期。
                Map.Entry<LocalDate, Double> previous = signalBaseNav.lowerEntry(e.date);
                baseNav = previous == null ? signalBaseNav.get(firstSignalDate) : previous.getValue();
            }
            e.cycleStartDrawdownPct = drawdown(e.nav, baseNav);
            maxCycleStartDrawdownPct = Math.min(maxCycleStartDrawdownPct, e.cycleStartDrawdownPct);
        }
        return maxCycleStartDrawdownPct;
    }

    private static double drawdown(double nav, double baseNav) {
        if (!Double.isFinite(nav) || !Double.isFinite(baseNav) || baseNav <= 0) return 0;
        return Math.min(0, (nav / baseNav - 1) * 100);
    }
}

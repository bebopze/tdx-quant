package com.bebopze.tdx.quant.backtest.v2.engine;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DaySnapshot;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks.MaskedCombo;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2Evaluator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.*;


/**
 * v2 扫描引擎：**一次遍历**评估全部组合（867 个），每个组合一个虚拟账户。
 *
 * <p>
 * 与 v1 的差别（本版明确约定，避免误读）：
 * <ul>
 *     <li>买入信号 = v1 的 17 个原子条件（{@code BuyStrategy__ConCombiner} 全部 key），已对齐；</li>
 *     <li>买入时点 = 信号日收盘（与 v1 收盘 B 一致；v1 的"涨停→次日开盘买"未实现）；</li>
 *     <li>卖出规则 = 下MA20 / SSF空 / 高位爆量上影大阴（v1 的 个股S 主分支，主线S/板块S/等比减仓未移植）；</li>
 *     <li>大盘仓位限制 / ETF / failFast 未接入（配置开关已预留）。</li>
 * </ul>
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@Slf4j
@Component
public final class BtV2SweepEngine {


    public record ComboResult(String buyStrategy,
                              int signalCount,
                              int trades,
                              int holdingDays,
                              double finalNav,
                              double totalReturnPct,
                              double annualReturnPct,
                              double maxDrawdownPct,
                              double sharpe,
                              double winPct,
                              double avgPositionPct) {
    }


    public record SweepResult(int comboCount,
                              int dayCount,
                              String startDate,
                              String endDate,
                              long elapsedMs,
                              List<ComboResult> list) {
    }


    // =================================================================================================================

    public SweepResult run(BtV2Dataset ds,
                           List<MaskedCombo> combos,
                           LocalDate startDate,
                           LocalDate endDate,
                           BtV2EngineConfig cfg) throws IOException {

        int s0 = dayIndex(ds, startDate, true);
        int s1 = dayIndex(ds, endDate, false);
        if (s0 < 0 || s1 < 0 || s0 > s1) {
            throw new IllegalArgumentException("日期区间无交易日：" + startDate + " ~ " + endDate);
        }

        int n = ds.stockCount();
        int days = s1 - s0 + 1;

        long poolMask = combos.stream().mapToLong(MaskedCombo::mask).reduce(-1L, (a, b) -> a & b);

        BtV2DaySnapshot prev = ds.newSnapshot();
        BtV2DaySnapshot today = ds.newSnapshot();
        long[] bits = new long[n];
        int[] pool = new int[n];
        int[] cand = new int[n];
        double[] lastClose = new double[n];
        java.util.Arrays.fill(lastClose, Double.NaN);

        if (s0 > 0) {
            ds.readDay(s0 - 1, prev);
            updateLastClose(prev, lastClose);
        } else {
            prev = null;
        }
        ds.readDay(s0, today);

        Book[] books = new Book[combos.size()];
        for (int i = 0; i < books.length; i++) {
            books[i] = new Book(cfg, combos.get(i).buyStrategy());
        }

        long t0 = System.currentTimeMillis();

        for (int d = s0; d <= s1; d++) {
            if (d > s0) {
                if (prev == null) {
                    prev = today;
                    today = ds.newSnapshot();
                } else {
                    BtV2DaySnapshot tmp = prev;
                    prev = today;
                    today = tmp;
                }
                ds.readDay(d, today);
            }
            updateLastClose(today, lastClose);

            int valid = BtV2Evaluator.eval(today, prev, bits);

            // 公共条件（所有组合都要求的位）→ 候选池，把 5859 只缩到几十~几百只
            int poolSize = 0;
            for (int s = 0; s < n; s++) {
                long b = bits[s];
                if (b != 0L && (b & poolMask) == poolMask) {
                    pool[poolSize++] = s;
                }
            }

            for (int c = 0; c < books.length; c++) {
                MaskedCombo combo = combos.get(c);
                Book book = books[c];

                book.onDay(d, today, lastClose);

                int hitCount = 0;
                for (int k = 0; k < poolSize; k++) {
                    int s = pool[k];
                    if ((bits[s] & combo.mask()) == combo.mask()) {
                        cand[hitCount++] = s;
                    }
                }

                book.signalCount += hitCount;

                if (!cfg.signalOnly && hitCount > 0) {
                    book.buyCandidates(d, today, lastClose, cand, hitCount);
                }
                book.endOfDay(d, today, lastClose);
            }

            if ((d - s0) % 240 == 0) {
                log.info("BtV2 sweep     >>>     day {}/{} , date : {} , valid : {} , pool : {} , elapsed : {}s",
                         d - s0 + 1, days, ds.calendar().date(d), valid, poolSize,
                         (System.currentTimeMillis() - t0) / 1000);
            }
        }

        long elapsed = System.currentTimeMillis() - t0;

        List<ComboResult> results = new ArrayList<>(books.length);
        for (Book b : books) {
            results.add(b.result());
        }
        results.sort(Comparator.comparingDouble(ComboResult::totalReturnPct).reversed());

        log.info("BtV2 sweep end     >>>     combos : {} , days : {} , elapsed : {}s , top : {} {}%",
                 combos.size(), days, elapsed / 1000,
                 results.isEmpty() ? "-" : results.get(0).buyStrategy(),
                 results.isEmpty() ? 0 : results.get(0).totalReturnPct());

        return new SweepResult(combos.size(), days,
                               ds.calendar().date(s0).toString(), ds.calendar().date(s1).toString(),
                               elapsed, results);
    }


    private static int dayIndex(BtV2Dataset ds, LocalDate date, boolean start) {
        int ymd = date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
        int idx = ds.calendar().indexOf(ymd);
        if (idx >= 0) {
            return idx;
        }
        return start ? ds.calendar().floorIndex(ymd) + 1 : ds.calendar().floorIndex(ymd);
    }


    private static void updateLastClose(BtV2DaySnapshot snap, double[] lastClose) {
        for (int s = 0; s < snap.size; s++) {
            double c = snap.close[s];
            if (!Double.isNaN(c)) {
                lastClose[s] = c;
            }
        }
    }


    // =================================================================================================================
    // 虚拟账户

    private static final class Book {

        private final BtV2EngineConfig cfg;
        private final String buyStrategy;

        private final int[] ord = new int[256];
        private final int[] qty = new int[256];
        private final double[] costBasis = new double[256];
        private final int[] buyDay = new int[256];
        private int size;

        private double cash;
        private double capital;
        private double prevCapital;
        private double nav = 1.0;
        private double peakNav = 1.0;
        private double maxDrawdown;

        private double sumRet;
        private double sumRet2;
        private int retDays;

        private double sumPosPct;
        private int posDays;

        private int trades;
        private int wins;
        private int closed;
        private int holdingDays;

        int signalCount;

        Book(BtV2EngineConfig cfg, String buyStrategy) {
            this.cfg = cfg;
            this.buyStrategy = buyStrategy;
            this.cash = cfg.initialCapital;
            this.capital = cfg.initialCapital;
            this.prevCapital = cfg.initialCapital;
        }

        void onDay(int d, BtV2DaySnapshot today, double[] lastClose) {
            if (cfg.signalOnly) {
                return;
            }

            // 1、卖出（T+1：当日买入不可卖）
            for (int i = size - 1; i >= 0; i--) {
                int s = ord[i];
                if (buyDay[i] >= d) {
                    continue;
                }

                double px = today.close[s];
                if (Double.isNaN(px) || px <= 0) {
                    // 停牌：不可交易，按最近收盘估值
                    continue;
                }
                if (cfg.skipLimitDownSell && today.hasFlag(s, FLAG_LIMIT_DOWN)) {
                    continue;
                }

                boolean sell = (cfg.sellOnBelowMa20 && px < today.ma20[s])
                        || (cfg.sellOnSsfBear && today.hasFlag(s, FLAG_SSF_BEAR))
                        || (cfg.sellOnHighVolLongUpperBear && today.hasFlag(s, FLAG_HIGH_VOL_LONG_UPPER_BEAR));

                if (!sell) {
                    continue;
                }

                double amount = px * qty[i];
                double fee = cfg.feeSell(amount);
                double proceeds = amount - fee;

                cash += proceeds;
                trades++;
                closed++;
                if (proceeds > costBasis[i]) {
                    wins++;
                }

                removeAt(i);
            }
        }

        void buyCandidates(int d, BtV2DaySnapshot today, double[] lastClose, int[] cand, int candCount) {
            int slots = cfg.maxHoldings - size;
            if (slots <= 0) {
                return;
            }

            // 依据成交额降序（v1 ScoreSort 近似）
            sortByAmo(cand, candCount, today);

            double mkt = marketValue(today, lastClose);
            double capitalNow = cash + mkt;
            if (capitalNow <= 0) {
                return;
            }
            double perMax = capitalNow * cfg.singleStockMaxPosPct / 100.0;
            int lot = cfg.lot();

            for (int k = 0; k < candCount && slots > 0; k++) {
                int s = cand[k];
                if (contains(s)) {
                    continue;
                }
                double px = today.close[s];
                if (Double.isNaN(px) || px <= 0) {
                    continue;
                }
                if (cfg.skipLimitUpBuy && today.hasFlag(s, FLAG_LIMIT_UP)) {
                    continue;
                }

                double budget = Math.min(perMax, cash);
                int q = (int) (budget / px / lot) * lot;
                while (q > 0 && q * px + cfg.feeBuy(q * px) > cash) {
                    q -= lot;
                }
                if (q <= 0) {
                    continue;
                }

                double amount = q * px;
                double fee = cfg.feeBuy(amount);
                cash -= (amount + fee);

                ord[size] = s;
                qty[size] = q;
                costBasis[size] = amount + fee;
                buyDay[size] = d;
                size++;

                trades++;
                slots--;
            }
        }

        void endOfDay(int d, BtV2DaySnapshot today, double[] lastClose) {
            if (cfg.signalOnly) {
                return;
            }

            double mkt = marketValue(today, lastClose);
            capital = cash + mkt;

            double dr = prevCapital <= 0 ? 0 : capital / prevCapital - 1;
            prevCapital = capital;

            nav = capital / cfg.initialCapital;
            if (nav > peakNav) {
                peakNav = nav;
            }
            double dd = 1 - nav / peakNav;
            if (dd > maxDrawdown) {
                maxDrawdown = dd;
            }

            sumRet += dr;
            sumRet2 += dr * dr;
            retDays++;

            double posPct = capital <= 0 ? 0 : mkt / capital * 100;
            sumPosPct += posPct;
            posDays++;
            if (size > 0) {
                holdingDays++;
            }
        }

        ComboResult result() {
            double totalReturn = (nav - 1) * 100;
            int days = Math.max(1, retDays);
            double annual = Math.pow(Math.max(1e-9, nav), 252.0 / days) - 1;

            double mean = sumRet / days;
            double var = Math.max(0, sumRet2 / days - mean * mean);
            double sd = Math.sqrt(var);
            double sharpe = sd == 0 ? 0 : mean / sd * Math.sqrt(252);

            double winPct = closed == 0 ? 0 : wins * 100.0 / closed;

            return new ComboResult(buyStrategy, signalCount, trades, holdingDays,
                                   round(nav, 4), round(totalReturn, 2), round(annual * 100, 2),
                                   round(maxDrawdown * 100, 2), round(sharpe, 4), round(winPct, 2),
                                   round(posDays == 0 ? 0 : sumPosPct / posDays, 2));
        }


        private boolean contains(int s) {
            for (int i = 0; i < size; i++) {
                if (ord[i] == s) {
                    return true;
                }
            }
            return false;
        }

        private void removeAt(int i) {
            int last = size - 1;
            ord[i] = ord[last];
            qty[i] = qty[last];
            costBasis[i] = costBasis[last];
            buyDay[i] = buyDay[last];
            size = last;
        }

        private double marketValue(BtV2DaySnapshot today, double[] lastClose) {
            double mv = 0;
            for (int i = 0; i < size; i++) {
                int s = ord[i];
                double px = today.close[s];
                if (Double.isNaN(px)) {
                    px = lastClose == null ? 0 : lastClose[s];
                }
                if (Double.isNaN(px)) {
                    px = 0;
                }
                mv += qty[i] * px;
            }
            return mv;
        }

        private static void sortByAmo(int[] cand, int count, BtV2DaySnapshot today) {
            // 插入排序（count 通常 < 50）
            for (int i = 1; i < count; i++) {
                int v = cand[i];
                double a = today.amo[v];
                int j = i - 1;
                while (j >= 0 && today.amo[cand[j]] < a) {
                    cand[j + 1] = cand[j];
                    j--;
                }
                cand[j + 1] = v;
            }
        }

        private static double round(double v, int scale) {
            if (Double.isNaN(v) || Double.isInfinite(v)) {
                return 0;
            }
            return java.math.BigDecimal.valueOf(v).setScale(scale, java.math.RoundingMode.HALF_UP).doubleValue();
        }
    }

}

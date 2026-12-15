package com.bebopze.tdx.quant.backtest.v2.engine;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DaySnapshot;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks.MaskedCombo;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2CondV2;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2Evaluator;
import com.bebopze.tdx.quant.common.constant.StockLimitEnum;
import com.bebopze.tdx.quant.common.constant.StockTypeEnum;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.LocalDate;
import java.util.*;

import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.*;


/**
 * v2 "v1 语义" 引擎：门禁（主线板块/大盘）+ 完整卖出规则 + 等比减仓 + 信号冲突 + 涨停次日开盘买。
 *
 * <p>
 * 与 {@link BtV2SweepEngine}（简化规则）并存，由调用方选择。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@Slf4j
@Component
public class BtV2V1Engine {

    private List<BtV2Recorder> detailRecorders;


    public record ComboResult(String buyStrategy,
                              int signalCount,
                              int candidateCount,
                              int trades,
                              int holdingDays,
                              double finalNav,
                              double totalReturnPct,
                              double annualReturnPct,
                              double maxDrawdownPct,
                              double sharpe,
                              double winPct,
                              double avgPositionPct,
                              double totalTradeAmount,
                              int days,
                              boolean failFast,
                              int lastDayIdx,
                              double profitFactor,
                              double profitDaysPct,
                              double drawDaysPct,
                              double lossDaysPct,
                              double holdPosDaysPct,
                              double avgPosWhenHoldPct) {
    }


    public record SweepResult(int comboCount, int dayCount, String startDate, String endDate,
                              long elapsedMs, boolean gates, List<ComboResult> list) {
    }


    // =================================================================================================================

    public SweepResult run(BtV2Dataset ds,
                           BtV2Gates gates,
                           List<MaskedCombo> combos,
                           LocalDate startDate,
                           LocalDate endDate,
                           BtV2EngineConfig cfg) throws IOException {
        return run(ds, gates, combos, startDate, endDate, cfg, (BtV2Recorder) null);
    }


    public SweepResult run(BtV2Dataset ds,
                           BtV2Gates gates,
                           List<MaskedCombo> combos,
                           LocalDate startDate,
                           LocalDate endDate,
                           BtV2EngineConfig cfg,
                           BtV2Recorder recorder) throws IOException {

        int s0 = dayIndex(ds, startDate, true);
        int s1 = dayIndex(ds, endDate, false);
        if (s0 < 0 || s1 < 0 || s0 > s1) {
            throw new IllegalArgumentException("日期区间无交易日：" + startDate + " ~ " + endDate);
        }

        int n = ds.stockCount();
        long poolMask = combos.stream().mapToLong(MaskedCombo::mask).reduce(-1L, (a, b) -> a & b);

        boolean[] is20cm = new boolean[n];
        boolean[] isEtf = new boolean[n];
        for (int s = 0; s < n; s++) {
            String code = ds.universe().code(s);
            String name = ds.universe().name(s);
            is20cm[s] = StockLimitEnum.is20CM(code, name);
            isEtf[s] = Objects.equals(ds.universe().type(s), StockTypeEnum.ETF.type);
        }

        BtV2DaySnapshot prev = s0 > 0 ? ds.newSnapshot() : null;
        BtV2DaySnapshot today = ds.newSnapshot();
        if (prev != null) {
            ds.readDay(s0 - 1, prev);
        }
        ds.readDay(s0, today);

        long[] bits = new long[n];
        long[] bitsV2 = new long[n];
        long[] cv2 = new long[2];
        int words = (n + 63) / 64;
        long[][] condBitsets = cfg.useCondV2 ? new long[BtV2CondV2.BUY_COUNT][words] : null;
        long[] hitBits = cfg.v3FastCandidates ? new long[words] : null;
        int[] pool = new int[n];
        int[] cand = new int[n];
        int[] bList = new int[n + 1024];
        double[] bKey = new double[n];
        double[] lastClose = new double[n];
        Arrays.fill(lastClose, Double.NaN);
        if (prev != null) {
            updateLastClose(prev, lastClose);
        }

        Book[] books = new Book[combos.size()];
        for (int i = 0; i < books.length; i++) {
            BtV2Recorder br = detailRecorders != null
                    ? (i < detailRecorders.size() ? detailRecorders.get(i) : null)
                    : booksRecorder(recorder, combos.size(), i);
            books[i] = new Book(cfg, combos.get(i).buyStrategy(), n, is20cm, isEtf, br);
            books[i].startDate(startDate);
        }

        long t0 = System.currentTimeMillis();
        int days = s1 - s0 + 1;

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

            if (cfg.useCondV2) {
                for (int s = 0; s < n; s++) {
                    BtV2CondV2.eval(today, prev, s, cv2, cfg.pllDeviationMode, cfg.pllPct);
                    bitsV2[s] = cv2[0];
                }
                if (cfg.v3FastCandidates) {
                    for (long[] row : condBitsets) Arrays.fill(row, 0L);
                    for (int s = 0; s < n; s++) {
                        long v = bitsV2[s];
                        int word = s >>> 6;
                        long mask = 1L << (s & 63);
                        while (v != 0L) {
                            int bit = Long.numberOfTrailingZeros(v);
                            condBitsets[bit][word] |= mask;
                            v &= v - 1;
                        }
                    }
                }
            }

            long[] bsrc = cfg.useCondV2 ? bitsV2 : bits;

            int poolSize = 0;
            if (!cfg.v3FastCandidates) {
                for (int s = 0; s < n; s++) {
                    long b = bsrc[s];
                    if (b != 0L && (b & poolMask) == poolMask) {
                        pool[poolSize++] = s;
                    }
                }
            }

            // 当日 topN 主线板块（用于 S_topBlock）
            HashSet<String> topSet = topSet(gates, d);

            for (int c = 0; c < books.length; c++) {
                MaskedCombo combo = combos.get(c);
                Book book = books[c];

                // 0、failFast（用昨日净值；命中则本组合提前结束）
                book.maybeFailFast(d, ds.calendar().date(d), cfg);
                if (book.failed) {
                    continue;
                }

                book.beginDay();

                // 1、开盘：昨日涨停待买
                book.openPhase(d, today, gates, lastClose);

                // 2、卖出（S）
                book.sellPhase(d, today, gates, topSet, cfg);

                // 3、等比减仓
                book.trimPhase(d, today, gates, cfg);

                // 4、买入（B）
                int hitCount = 0;
                if (cfg.v3FastCandidates) {
                    Arrays.fill(hitBits, -1L);
                    long cm = combo.mask();
                    while (cm != 0L) {
                        int bit = Long.numberOfTrailingZeros(cm);
                        long[] cb = condBitsets[bit];
                        for (int w = 0; w < words; w++) {
                            hitBits[w] &= cb[w];
                        }
                        cm &= cm - 1;
                    }
                    for (int w = 0; w < words; w++) {
                        long v = hitBits[w];
                        int base = w << 6;
                        while (v != 0L) {
                            int b = Long.numberOfTrailingZeros(v);
                            int s = base + b;
                            if (s < n) cand[hitCount++] = s;
                            v &= v - 1;
                        }
                    }
                } else {
                    for (int k = 0; k < poolSize; k++) {
                        int s = pool[k];
                        if ((bsrc[s] & combo.mask()) == combo.mask()) {
                            cand[hitCount++] = s;
                        }
                    }
                }
                book.signalCount += hitCount;

                book.buyPhase(d, today, gates, cand, hitCount, isEtf, cfg, bList, bKey, topSet);

                // 5、日终
                double limitPct = gates == null ? 100 : gates.positionLimitRate(d) * 100;
                book.endOfDay(d, today, lastClose, limitPct);
            }

            if ((d - s0) % 240 == 0) {
                log.info("BtV2 v1-engine     >>>     day {}/{} , date : {} , valid : {} , pool : {} , elapsed : {}s",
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

        log.info("BtV2 v1-engine end     >>>     combos : {} , days : {} , gates : {} , elapsed : {}s , top : {} {}%",
                 combos.size(), days, gates != null, elapsed / 1000,
                 results.isEmpty() ? "-" : results.get(0).buyStrategy(),
                 results.isEmpty() ? 0 : results.get(0).totalReturnPct());

        return new SweepResult(combos.size(), days,
                               ds.calendar().date(s0).toString(), ds.calendar().date(s1).toString(),
                               elapsed, gates != null, results);
    }


    /**
     * TOP N 批量重放：每个组合对应一个 recorder（需要一一对应 combos 顺序）。
     */
    public SweepResult run(BtV2Dataset ds,
                           BtV2Gates gates,
                           List<MaskedCombo> combos,
                           LocalDate startDate,
                           LocalDate endDate,
                           BtV2EngineConfig cfg,
                           List<BtV2Recorder> recorders) throws IOException {
        this.detailRecorders = recorders;
        try {
            return run(ds, gates, combos, startDate, endDate, cfg, (BtV2Recorder) null);
        } finally {
            this.detailRecorders = null;
        }
    }

    /**
     * 信号轨迹（对账用）：dayIdx → 命中股票 ordinal
     */
    public Map<Integer, int[]> signalTrace(BtV2Dataset ds,
                                           BtV2Gates gates,
                                           MaskedCombo combo,
                                           LocalDate startDate,
                                           LocalDate endDate) throws IOException {
        return signalTrace(ds, gates, combo, startDate, endDate, true);
    }


    public Map<Integer, int[]> signalTrace(BtV2Dataset ds,
                                           BtV2Gates gates,
                                           MaskedCombo combo,
                                           LocalDate startDate,
                                           LocalDate endDate,
                                           boolean requireGate) throws IOException {

        int s0 = dayIndex(ds, startDate, true);
        int s1 = dayIndex(ds, endDate, false);

        int n = ds.stockCount();
        BtV2DaySnapshot prev = s0 > 0 ? ds.newSnapshot() : null;
        BtV2DaySnapshot today = ds.newSnapshot();
        if (prev != null) {
            ds.readDay(s0 - 1, prev);
        }
        ds.readDay(s0, today);

        long[] bits = new long[n];
        long[] bitsV2 = new long[n];
        long[] cv2 = new long[2];
        int[] hits = new int[n];
        Map<Integer, int[]> trace = new LinkedHashMap<>();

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
            BtV2Evaluator.eval(today, prev, bits);

            int k = 0;
            for (int s = 0; s < n; s++) {
                if ((bits[s] & combo.mask()) == combo.mask()
                        && (!requireGate || gates == null || gates.inTopBlock(d, s))) {
                    hits[k++] = s;
                }
            }
            if (k > 0) {
                trace.put(d, Arrays.copyOf(hits, k));
            }
        }
        return trace;
    }


    private static BtV2Recorder booksRecorder(BtV2Recorder recorder, int comboCount, int idx) {
        // 只有"单组合（=1）"的落库重放才记录，避免 sweep 时 867 份明细把内存打爆
        return (recorder != null && comboCount == 1) ? recorder : null;
    }


    private static HashSet<String> topSet(BtV2Gates gates, int d) {
        if (gates == null) {
            return null;
        }
        String[] codes = gates.topBlockCodes(d);
        return codes == null || codes.length == 0 ? new HashSet<>() : new HashSet<>(Arrays.asList(codes));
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
    // 虚拟账户（v1 语义）

    private static final class Book {

        private final BtV2EngineConfig cfg;
        private final String buyStrategy;
        private final boolean[] is20cm;
        private final boolean[] isEtf;

        private int[] ord = new int[64];
        private int[] qty = new int[64];
        private double[] costBasis = new double[64];
        private int[] buyDay = new int[64];
        private double[] buyPrice = new double[64];
        private int size;

        private final BtV2Recorder recorder;
        private LocalDate startDate;
        private double dayBuyCapital;
        private double daySellCapital;

        private int[] pendingOpen = new int[128];
        private int pendingSize;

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
        private double sumPosPctWhenHold;
        private int posDaysWhenHold;
        private int profitDays;
        private int drawDays;
        private int lossDays;
        private double sumWinRet;
        private int winDays;
        private double sumLossRet;
        private int lossDayCount;

        private int trades;
        private double totalTradeAmount;
        private boolean failed;
        private int lastDayIdx = -1;
        private int wins;
        private int closed;
        private int holdingDays;
        private int candidateCount;

        int signalCount;

        Book(BtV2EngineConfig cfg, String buyStrategy, int n, boolean[] is20cm, boolean[] isEtf,
             BtV2Recorder recorder) {
            this.cfg = cfg;
            this.recorder = recorder;
            this.buyStrategy = buyStrategy;
            this.is20cm = is20cm;
            this.isEtf = isEtf;
            this.cash = cfg.initialCapital;
            this.capital = cfg.initialCapital;
            this.prevCapital = cfg.initialCapital;
        }


        // ---------------------------------------------------------------- 0、failFast

        void maybeFailFast(int d, LocalDate tradeDate, BtV2EngineConfig cfg) {
            if (!cfg.failFast || failed || retDays == 0) {
                return;
            }

            double ztRatio = Boolean.TRUE.equals(cfg.ztFlag) ? 0.7 : 1.0;
            ztRatio = cfg.stockType == StockTypeEnum.ETF.type ? 0.5 : ztRatio;
            int minDiff = cfg.stockType == StockTypeEnum.ETF.type
                    ? cfg.failFastMinDiffEtf : cfg.failFastMinDiffAStock;

            double curNav = nav;
            long diff = java.time.temporal.ChronoUnit.DAYS.between(
                    startDate == null ? tradeDate : startDate, tradeDate);

            if (diff > minDiff) {
                long n = diff / 30;
                boolean hit =
                        (n >= 2 && n <= 3 && curNav < 1 + (0.001 * n * ztRatio))
                                || (n >= 4 && n <= 6 && curNav < 1 + (0.005 * n * ztRatio))
                                || (n >= 7 && n <= 12 && curNav < 1 + (0.010 * n * ztRatio))
                                || (n >= 13 && n <= 24 && curNav < 1 + (0.020 * n * ztRatio))
                                || (n >= 25 && curNav < 1 + (0.025 * n * ztRatio));
                if (hit) {
                    failed = true;
                    lastDayIdx = d - 1;
                }
            } else if (diff > 100 && curNav < 0.90) {
                failed = true;
                lastDayIdx = d - 1;
            }
        }


        // ---------------------------------------------------------------- 1、开盘

        void openPhase(int d, BtV2DaySnapshot today, BtV2Gates gates, double[] lastClose) {
            if (pendingSize == 0 || cfg.signalOnly) {
                return;
            }
            int n = pendingSize;
            pendingSize = 0;

            double mkt = marketValue(today, lastClose);
            double capitalNow = cash + mkt;
            double perMax = capitalNow * cfg.singleStockMaxPosPct / 100.0;

            for (int i = 0; i < n; i++) {
                int s = pendingOpen[i];
                double px = today.open[s];
                if (Double.isNaN(px) || px <= 0) {
                    continue;
                }
                if (contains(s)) {
                    continue;
                }
                buyOne(d, s, px, perMax, 0, today);
            }
        }


        // ---------------------------------------------------------------- 2、卖出

        void sellPhase(int d, BtV2DaySnapshot today, BtV2Gates gates, HashSet<String> topSet, BtV2EngineConfig cfg) {
            if (size == 0 || cfg.signalOnly) {
                return;
            }

            boolean skipEtfSell = gates != null && (gates.isBottom(d) || con2(gates, d));

            for (int i = size - 1; i >= 0; i--) {
                int s = ord[i];
                if (buyDay[i] >= d) {
                    continue;
                }

                double px = today.close[s];
                if (Double.isNaN(px) || px <= 0) {
                    continue;
                }
                if (skipEtfSell && isEtf[s]) {
                    continue;
                }

                boolean sTopBlock = sTopBlock(gates, topSet, s, d);
                double avgCost = qty[i] == 0 ? 0 : costBasis[i] / qty[i];

                if (!BtV2SellRule.sell(today, s, avgCost, is20cm[s], sTopBlock, Boolean.TRUE.equals(cfg.ztFlag))) {
                    continue;
                }

                sellAll(i, px, d, today);
            }
        }


        // ---------------------------------------------------------------- 3、等比减仓

        void trimPhase(int d, BtV2DaySnapshot today, BtV2Gates gates, BtV2EngineConfig cfg) {
            if (size == 0 || cfg.signalOnly || gates == null || !cfg.marketPositionLimit) {
                return;
            }

            double limitRate = gates.positionLimitRate(d);
            double totalMv = marketValue(today, null);
            double capitalNow = cash + totalMv;
            double limitAmount = capitalNow * limitRate;
            double reduction = totalMv - limitAmount;

            if (reduction <= 0 || totalMv <= 0 || reduction / totalMv < 0.05) {
                return;
            }

            for (int i = size - 1; i >= 0; i--) {
                int s = ord[i];
                double px = today.close[s];
                if (Double.isNaN(px) || px <= 0) {
                    continue;
                }
                double mv = px * qty[i];
                double reduceAmount = mv / totalMv * reduction;
                int reduceQty = (int) (reduceAmount / px);
                reduceQty = Math.min(reduceQty, qty[i]);
                if (reduceQty <= 0) {
                    continue;
                }

                double amount = reduceQty * px;
                double fee = cfg.feeSell(amount);
                cash += amount - fee;
                daySellCapital += amount;
                trades++;
                totalTradeAmount += amount;
                if (recorder != null) {
                    recorder.sell(d, s, today, px, reduceQty, amount, fee, 91, "v2-S91",
                                  qty[i] + reduceQty == 0 ? 0 : costBasis[i] / (qty[i] + reduceQty),
                                  buyPrice[i], buyDay[i]);
                }
                qty[i] -= reduceQty;
                costBasis[i] -= (costBasis[i] / (qty[i] + reduceQty)) * reduceQty;
                if (qty[i] <= 0) {
                    removeAt(i);
                }
            }
        }


        // ---------------------------------------------------------------- 4、买入

        void buyPhase(int d, BtV2DaySnapshot today, BtV2Gates gates, int[] cand, int candCount,
                      boolean[] isEtf, BtV2EngineConfig cfg, int[] list, double[] key, HashSet<String> topSet) {

            if (cfg.signalOnly) {
                candidateCount += candCount;
                return;
            }

            double mkt = marketValue(today, null);
            double capitalNow = cash + mkt;
            double posRate = capitalNow <= 0 ? 0 : mkt / capitalNow;

            // 候选集合（复用外部 scratch）
            int n = 0;

            boolean bear = gates != null && gates.isBear(d);
            boolean bottom = gates != null && gates.isBottom(d);

            if (bear) {
                // 熊市：只有 大盘底 -> ETF 策略
                if (bottom && cfg.etfFallback) {
                    n = etfCandidates(today, isEtf, list);
                }
            } else {
                // 牛市/非熊：主线板块过滤
                for (int k = 0; k < candCount; k++) {
                    int s = cand[k];
                    if (gates == null || gates.inTopBlock(d, s)) {
                        list[n++] = s;
                    }
                }
                // 无股可买 或 仓位<50% -> 大盘底 ETF 策略
                if ((n == 0 || posRate < 0.5) && bottom && cfg.etfFallback) {
                    n = etfCandidates(today, isEtf, list);
                }
            }

            if (n == 0) {
                return;
            }

            candidateCount += n;

            // ScoreSort（AMO + RPS五线和）
            n = scoreSort(today, list, n, cfg.scoreSortN, key);

            // 信号冲突：将要卖出的个股 -> 不买
            int keep = 0;
            for (int k = 0; k < n; k++) {
                int s = list[k];
                double avgCost = avgCostOf(s);
                boolean sTopBlock = sTopBlock(gates, topSet, s, d);
                if (!BtV2SellRule.sell(today, s, avgCost, is20cm[s], sTopBlock, Boolean.TRUE.equals(cfg.ztFlag))) {
                    list[keep++] = s;
                }
            }
            n = keep;

            if (n == 0) {
                return;
            }

            // 涨停 -> 次日开盘买；其余 -> 收盘买
            int buyNow = 0;
            for (int k = 0; k < n; k++) {
                int s = list[k];
                boolean limitUp = today.hasFlag(s, FLAG_LIMIT_UP);
                if (cfg.ztFlag != null && cfg.ztFlag != limitUp) {
                    continue;
                }
                if (limitUp) {
                    if (pendingSize == pendingOpen.length) {
                        pendingOpen = Arrays.copyOf(pendingOpen, pendingOpen.length * 2);
                    }
                    pendingOpen[pendingSize++] = s;
                } else {
                    list[buyNow++] = s;
                }
            }

            if (buyNow == 0) {
                return;
            }

            // 单一个股总持仓上限（占账户总资金比例）
            double perMax = capitalNow * cfg.singleStockMaxPosPct / 100.0;
            // 等权 + 单次买入下限
            double avg = cash / buyNow;
            double minBuy = capitalNow * cfg.singleStockMinBuyPosPct / 100.0;
            int use = buyNow;
            while (avg < minBuy && use >= 2) {
                use = use / 2;
                avg = cash / use;
            }
            avg = Math.min(avg, cash * cfg.singleStockMaxBuyAvlPct / 100.0);

            for (int k = 0; k < use; k++) {
                int s = list[k];
                double px = today.close[s];
                if (Double.isNaN(px) || px <= 0) {
                    continue;
                }
                if (today.changePct[s] > 35) {
                    continue;
                }
                buyOne(d, s, px, perMax, avg, today);
            }
        }


        private int etfCandidates(BtV2DaySnapshot today, boolean[] isEtf, int[] out) {
            int n = 0;
            for (int s = 0; s < isEtf.length; s++) {
                if (isEtf[s] && !Double.isNaN(today.close[s])) {
                    out[n++] = s;
                }
            }
            return n;
        }


        private int scoreSort(BtV2DaySnapshot today, int[] list, int n, int limit, double[] key) {
            // 过滤 + 按 RPS五线和 降序
            int keep = 0;
            for (int k = 0; k < n; k++) {
                int s = list[k];
                double amount = today.amo[s];
                double minAmo = isEtf[s] ? 500_0000 : 5_0000_0000;
                boolean limitUp = today.hasFlag(s, FLAG_LIMIT_UP);
                double rps5 = today.rpsSum5[s];
                if ((amount < minAmo && !limitUp) || Double.isNaN(rps5)) {
                    continue;
                }
                list[keep] = s;
                key[keep] = rps5;
                keep++;
            }
            // 插入排序（keep 通常 < 200）
            for (int i = 1; i < keep; i++) {
                int v = list[i];
                double kv = key[i];
                int j = i - 1;
                while (j >= 0 && key[j] < kv) {
                    list[j + 1] = list[j];
                    key[j + 1] = key[j];
                    j--;
                }
                list[j + 1] = v;
                key[j + 1] = kv;
            }
            return Math.min(keep, Math.max(1, limit));
        }


        private void buyOne(int d, int s, double px, double perMax, double avgHint, BtV2DaySnapshot today) {
            double budget = Math.min(perMax, cash);
            if (avgHint > 0) {
                budget = Math.min(budget, avgHint);
            }
            if (budget <= 0) {
                return;
            }
            int lot = cfg.lot();
            int q = (int) (budget / px / lot) * lot;
            while (q > 0 && q * px + cfg.feeBuy(q * px) > cash) {
                q -= lot;
            }
            if (q <= 0) {
                return;
            }
            double amount = q * px;
            cash -= amount + cfg.feeBuy(amount);

            if (size == ord.length) {
                int newCap = ord.length * 2;
                ord = Arrays.copyOf(ord, newCap);
                qty = Arrays.copyOf(qty, newCap);
                costBasis = Arrays.copyOf(costBasis, newCap);
                buyDay = Arrays.copyOf(buyDay, newCap);
                buyPrice = Arrays.copyOf(buyPrice, newCap);
            }
            double fee = cfg.feeBuy(amount);
            ord[size] = s;
            qty[size] = q;
            costBasis[size] = amount + fee;
            buyDay[size] = d;
            buyPrice[size] = px;
            size++;
            trades++;
            totalTradeAmount += amount;
            dayBuyCapital += amount;

            if (recorder != null && !cfg.signalOnly) {
                recorder.buy(d, s, today, px, q, amount, fee);
            }
        }


        // ---------------------------------------------------------------- 5、日终

        void startDate(LocalDate startDate) {
            this.startDate = startDate;
        }


        void beginDay() {
            dayBuyCapital = 0;
            daySellCapital = 0;
        }


        void endOfDay(int d, BtV2DaySnapshot today, double[] lastClose, double limitPct) {
            if (cfg.signalOnly) {
                return;
            }
            double mkt = marketValue(today, lastClose);
            capital = cash + mkt;

            double prev = prevCapital;
            double dr = prev <= 0 ? 0 : capital / prev - 1;
            double pnl = capital - prev;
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

            if (dr > 0) {
                profitDays++;
                sumWinRet += dr;
                winDays++;
            } else if (dr < 0) {
                lossDays++;
                sumLossRet += Math.abs(dr);
                lossDayCount++;
            } else {
                drawDays++;
            }

            if (size > 0) {
                holdingDays++;
                sumPosPctWhenHold += posPct;
                posDaysWhenHold++;
            }

            if (recorder != null) {
                recorder.day(d, today, nav, capital, mkt, cash, dayBuyCapital, daySellCapital,
                             dr, pnl, size, posPct, limitPct);
                for (int i = 0; i < size; i++) {
                    recorder.position(d, ord[i], today, qty[i], qty[i],
                                      qty[i] == 0 ? 0 : costBasis[i] / qty[i], buyPrice[i], buyDay[i], 1);
                }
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

            return new ComboResult(buyStrategy, signalCount, candidateCount, trades, holdingDays,
                                   round(nav, 4), round(totalReturn, 2), round(annual * 100, 2),
                                   round(maxDrawdown * 100, 2), round(sharpe, 4), round(winPct, 2),
                                   round(posDays == 0 ? 0 : sumPosPct / posDays, 2),
                                   round(totalTradeAmount, 2),
                                   retDays, failed, lastDayIdx,
                                   round(winDays == 0 || lossDayCount == 0
                                                 ? 0
                                                 : (sumWinRet / winDays) / (sumLossRet / lossDayCount), 4),
                                   round(posDays == 0 ? 0 : profitDays * 100.0 / posDays, 2),
                                   round(posDays == 0 ? 0 : drawDays * 100.0 / posDays, 2),
                                   round(posDays == 0 ? 0 : lossDays * 100.0 / posDays, 2),
                                   round(posDays == 0 ? 0 : posDaysWhenHold * 100.0 / posDays, 2),
                                   round(posDaysWhenHold == 0 ? 0 : sumPosPctWhenHold / posDaysWhenHold, 2));
        }


        // ---------------------------------------------------------------- helpers

        private static byte gatesFlags(BtV2Gates gates, int d) {
            return gates.marketFlags(d);
        }

        private boolean sTopBlock(BtV2Gates gates, HashSet<String> topSet, int s, int d) {
            if (gates == null || topSet == null) {
                return false;
            }
            int from = gates.stockBlockStart()[s];
            int to = gates.stockBlockStart()[s + 1];

            boolean anyNotWeak = false;
            for (int k = from; k < to; k++) {
                int b = gates.stockBlockList()[k];
                String code = gates.blockCode(b);
                if (!topSet.contains(code)) {
                    continue;
                }
                short bf = gates.blockFlags(b, d);
                boolean weak;
                if ((bf & BtV2Gates.B_VALID) == 0) {
                    weak = false;
                } else {
                    weak = (bf & (BtV2Gates.B_MA5_BEAR | BtV2Gates.B_SSF_BEAR
                            | BtV2Gates.B_MA10_BEAR | BtV2Gates.B_MA20_BEAR)) != 0
                            || (bf & BtV2Gates.B_MONTH_BULL) == 0;
                }
                if (!weak) {
                    anyNotWeak = true;
                    break;
                }
            }
            return !anyNotWeak;
        }


        private boolean con2(BtV2Gates gates, int d) {
            // v1: marketMidStatus==2 && (marketLowDay<10 || ma50Pct<25) && (牛市条件 || 熊市条件)
            if ((gatesFlags(gates, d) & BtV2Gates.M_MID2) == 0) {
                return false;
            }
            double[] m = gates.market(d);
            // [ma50Pct, lowDay, stockMonthBullPct, blockMonthBullPct, highLowDiff, rightSellPct]
            double ma50Pct = m[0];
            double lowDay = m[1];
            double stockMonthBullPct = m[2];
            double blockMonthBullPct = m[3];
            double highLowDiff = m[4];
            double rightSellPct = m[5];

            if (gates.isBear(d)) {
                // 熊市条件
                boolean con2_2 = highLowDiff < -500 || stockMonthBullPct < 5 || blockMonthBullPct < 2 || rightSellPct > 90;
                return (lowDay < 10 || ma50Pct < 25) && con2_2;
            }
            boolean con2_1 = highLowDiff < 0 || stockMonthBullPct < 10 || blockMonthBullPct < 3 || rightSellPct > 85;
            return (lowDay < 10 || ma50Pct < 25) && con2_1;
        }


        private boolean contains(int s) {
            for (int i = 0; i < size; i++) {
                if (ord[i] == s) {
                    return true;
                }
            }
            return false;
        }


        private double avgCostOf(int s) {
            for (int i = 0; i < size; i++) {
                if (ord[i] == s && qty[i] > 0) {
                    return costBasis[i] / qty[i];
                }
            }
            return 0;
        }


        private void sellAll(int i, double px, int dayIdx, BtV2DaySnapshot today) {
            int s = ord[i];
            int q = qty[i];
            double amount = px * q;
            double fee = cfg.feeSell(amount);
            double proceeds = amount - fee;
            cash += proceeds;
            daySellCapital += amount;
            trades++;
            totalTradeAmount += amount;
            closed++;
            if (proceeds > costBasis[i]) {
                wins++;
            }
            if (recorder != null) {
                recorder.sell(dayIdx, s, today, px, q, amount, fee, 2, "v2-S",
                              qty[i] == 0 ? 0 : costBasis[i] / qty[i], buyPrice[i], buyDay[i]);
            }
            removeAt(i);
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

        private static double round(double v, int scale) {
            if (Double.isNaN(v) || Double.isInfinite(v)) {
                return 0;
            }
            return java.math.BigDecimal.valueOf(v).setScale(scale, java.math.RoundingMode.HALF_UP).doubleValue();
        }
    }

}

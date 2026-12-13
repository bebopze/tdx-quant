package com.bebopze.tdx.quant.backtest.v2.eval;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DaySnapshot;

import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import java.util.stream.IntStream;

import static com.bebopze.tdx.quant.backtest.v2.eval.BtV2CondV2.*;


/**
 * 动态 B/S 组合 - 支持度扫描（P1）。
 *
 * <p>
 * 扫描一遍 10 年数据集，产出：
 * <ol>
 *     <li>90 个原子条件的 support（stock-day 数）；</li>
 *     <li>随机抽样 N 个 buy / sell 组合的 support 分布（分位数 + 阈值存活率）；</li>
 *     <li>按抽样比例外推的"全空间存活组合数"。</li>
 * </ol>
 *
 * <p>
 * 精确全空间 support（DFS 前缀交集）留作 P1b；抽样 5 万在 95% 置信下误差 &lt; 0.5%。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2SupportScan {


    public record Report(int days,
                         int stocks,
                         long validStockDays,
                         long[] buyCondSupport,
                         long[] sellCondSupport,
                         int buySamples,
                         long[] buySampleSupport,
                         int sellSamples,
                         long[] sellSampleSupport,
                         long buyCombos,
                         long buyNonRedundant,
                         long sellCombos,
                         long elapsedMs) {
    }


    public static Report run(BtV2Dataset ds, int samples, long seed) throws IOException {

        long t0 = System.currentTimeMillis();

        int days = ds.dayCount();
        int n = ds.stockCount();
        int words = (n + 63) / 64;

        // 每日每条件的 bitset
        long[][][] buyDay = new long[days][BUY_COUNT][words];
        long[][][] sellDay = new long[days][SELL_MARKET_COUNT][words];

        BtV2DaySnapshot prev = null;
        BtV2DaySnapshot today = ds.newSnapshot();
        long[] out = new long[2];
        long valid = 0;

        for (int d = 0; d < days; d++) {
            if (d > 0) {
                prev = today;
                today = ds.newSnapshot();
            }
            ds.readDay(d, today);

            long[][] bd = buyDay[d];
            long[][] sd = sellDay[d];

            for (int s = 0; s < n; s++) {
                BtV2CondV2.eval(today, prev, s, out);

                if (!Double.isNaN(today.close[s])) {
                    valid++;
                }

                int word = s >>> 6;
                long mask = 1L << (s & 63);

                long v = out[0];
                while (v != 0) {
                    int b = Long.numberOfTrailingZeros(v);
                    bd[b][word] |= mask;
                    v &= v - 1;
                }

                v = out[1];
                while (v != 0) {
                    int b = Long.numberOfTrailingZeros(v);
                    sd[b][word] |= mask;
                    v &= v - 1;
                }
            }
        }

        // 条件 support
        long[] buyCondSupport = new long[BUY_COUNT];
        long[] sellCondSupport = new long[SELL_MARKET_COUNT];
        for (int d = 0; d < days; d++) {
            for (int c = 0; c < BUY_COUNT; c++) {
                for (long w : buyDay[d][c]) {
                    buyCondSupport[c] += Long.bitCount(w);
                }
            }
            for (int c = 0; c < SELL_MARKET_COUNT; c++) {
                for (long w : sellDay[d][c]) {
                    sellCondSupport[c] += Long.bitCount(w);
                }
            }
        }

        // 抽样组合
        Random rnd = new Random(seed);
        long[] buyIds = new long[samples];
        int[][] buyBits = new int[samples][];
        for (int i = 0; i < samples; i++) {
            long id = BtV2ComboCodec.randomBuyId(rnd);
            buyIds[i] = id;
            int[] digits = BtV2ComboCodec.decodeBuy(id);
            long m = BtV2ComboCodec.buyMask(digits);
            buyBits[i] = bitsOf(m, BUY_COUNT);
        }

        long[] sellIds = new long[samples];
        int[][] sellBits = new int[samples][];
        for (int i = 0; i < samples; i++) {
            long id = BtV2ComboCodec.randomSellId(rnd);
            sellIds[i] = id;
            int[] digits = BtV2ComboCodec.decodeSell(id);
            long m = BtV2ComboCodec.sellMarketMask(digits);
            sellBits[i] = bitsOf(m, SELL_MARKET_COUNT);
        }

        long[] buySupport = new long[samples];
        IntStream.range(0, samples).parallel().forEach(i ->
                buySupport[i] = support(buyDay, buyBits[i], days, words));

        long[] sellSupport = new long[samples];
        IntStream.range(0, samples).parallel().forEach(i ->
                sellSupport[i] = support(sellDay, sellBits[i], days, words));

        long elapsed = System.currentTimeMillis() - t0;

        return new Report(days, n, valid,
                          buyCondSupport, sellCondSupport,
                          samples, buySupport, samples, sellSupport,
                          BtV2ComboCodec.BUY_COUNT, BtV2ComboCodec.countBuyNonRedundant(), BtV2ComboCodec.SELL_COUNT,
                          elapsed);
    }


    /**
     * 组合 support = Σ_days popcount(∩ selected condition bitsets)
     */
    private static long support(long[][][] dayCond, int[] condBits, int days, int words) {
        if (condBits.length == 0) {
            return 0;
        }
        long sum = 0;
        for (int d = 0; d < days; d++) {
            long[][] arr = dayCond[d];
            for (int w = 0; w < words; w++) {
                long v = -1L;
                for (int c : condBits) {
                    v &= arr[c][w];
                    if (v == 0) {
                        break;
                    }
                }
                if (v != 0) {
                    sum += Long.bitCount(v);
                }
            }
        }
        return sum;
    }


    private static int[] bitsOf(long mask, int count) {
        int k = Long.bitCount(mask);
        int[] out = new int[k];
        int i = 0;
        for (int b = 0; b < count; b++) {
            if ((mask & (1L << b)) != 0) {
                out[i++] = b;
            }
        }
        return out;
    }


    // =================================================================================================================

    public static void print(Report r) {
        System.out.printf("support scan: days=%d stocks=%d valid=%d elapsed=%ds%n",
                          r.days(), r.stocks(), r.validStockDays(), r.elapsedMs() / 1000);
        System.out.printf("combos: buy=%d (non-redundant=%d) , sell=%d%n",
                          r.buyCombos(), r.buyNonRedundant(), r.sellCombos());

        System.out.println("\n== buy 条件 support（Top 15 / Bottom 10）");
        Integer[] idx = new Integer[BUY_COUNT];
        for (int i = 0; i < BUY_COUNT; i++) {
            idx[i] = i;
        }
        Arrays.sort(idx, (a, b) -> Long.compare(r.buyCondSupport()[b], r.buyCondSupport()[a]));
        for (int i = 0; i < Math.min(15, idx.length); i++) {
            System.out.printf("  %-28s %,12d%n", BUY_NAMES[idx[i]], r.buyCondSupport()[idx[i]]);
        }
        System.out.println("  ...");
        for (int i = Math.max(0, idx.length - 10); i < idx.length; i++) {
            System.out.printf("  %-28s %,12d%n", BUY_NAMES[idx[i]], r.buyCondSupport()[idx[i]]);
        }

        System.out.println("\n== sell 条件 support（全部）");
        Integer[] sidx = new Integer[SELL_MARKET_COUNT];
        for (int i = 0; i < SELL_MARKET_COUNT; i++) {
            sidx[i] = i;
        }
        Arrays.sort(sidx, (a, b) -> Long.compare(r.sellCondSupport()[b], r.sellCondSupport()[a]));
        for (int i : sidx) {
            System.out.printf("  %-28s %,12d%n", SELL_NAMES[i], r.sellCondSupport()[i]);
        }

        printDistribution("buy", r.buySampleSupport(), r.buyNonRedundant(), r.validStockDays());
        printDistribution("sell", r.sellSampleSupport(), r.sellCombos(), r.validStockDays());
    }


    private static void printDistribution(String tag, long[] support, long space, long validStockDays) {
        long[] s = support.clone();
        Arrays.sort(s);
        System.out.printf("%n== %s 抽样 support 分布（n=%d, space=%d）%n", tag, s.length, space);
        if (s.length == 0) {
            return;
        }
        System.out.printf("  min=%,d  p10=%,d  p50=%,d  p90=%,d  p99=%,d  max=%,d%n",
                          s[0], pct(s, 0.10), pct(s, 0.50), pct(s, 0.90), pct(s, 0.99), s[s.length - 1]);

        long[] thresholds = {100, 500, 1000, 2000, 5000, 10000, 20000};
        System.out.println("  阈值          抽样存活率       外推存活组合数       信号/有效stock-day");
        for (long t : thresholds) {
            long hit = 0;
            for (long v : s) {
                if (v >= t) {
                    hit++;
                }
            }
            double ratio = (double) hit / s.length;
            System.out.printf("  >=%-8d   %8.2f%%   %,14d   %10.4f%%%n",
                              t, ratio * 100, (long) (ratio * space), t * 100.0 / validStockDays);
        }
    }

    private static long pct(long[] sorted, double p) {
        int i = (int) Math.min(sorted.length - 1, Math.max(0, Math.round(p * (sorted.length - 1))));
        return sorted[i];
    }

}

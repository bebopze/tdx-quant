package com.bebopze.tdx.quant.backtest.v2.eval;

import java.util.Random;


/**
 * 动态 B/S 组合编码（混合进制），与 {@link BtV2CondV2} 的分组严格对应。
 *
 * <p>
 * 每位数字 0 表示"该组不选"，1..n 表示选该组第 i 个条件。
 * 编码为小端混合进制：{@code id = d0 + r0*(d1 + r1*(d2 + ...))}，可逆、可哈希分片、可随机采样。
 *
 * <p>
 * 去重规则：{@code MA_N多} 与 {@code 上MA_N}（同 N，含 SSF）同时选中 → 信号等价，视为冗余。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2ComboCodec {


    private BtV2ComboCodec() {
    }


    // =================================================================================================================
    // buy：8 组

    public static final int[] BUY_RADIX = radix(BtV2CondV2.BUY_GROUPS);
    public static final long BUY_COUNT = product(BUY_RADIX);

    // sell：7 组（前 5 组为市场条件，后 2 组为账户级盈亏）
    public static final int[] SELL_RADIX = radix(new int[][]{
            BtV2CondV2.SELL_GROUPS[0], BtV2CondV2.SELL_GROUPS[1], BtV2CondV2.SELL_GROUPS[2],
            BtV2CondV2.SELL_GROUPS[3], BtV2CondV2.SELL_GROUPS[4],
            new int[]{0}, new int[]{0}
    });
    public static final long SELL_COUNT = product(SELL_RADIX);


    // =================================================================================================================
    // encode / decode

    public static long encode(int[] digits, int[] radix) {
        long id = 0;
        long mul = 1;
        for (int i = 0; i < radix.length; i++) {
            id += (long) digits[i] * mul;
            mul *= radix[i];
        }
        return id;
    }


    public static int[] decode(long id, int[] radix) {
        int[] d = new int[radix.length];
        long v = id;
        for (int i = 0; i < radix.length; i++) {
            d[i] = (int) (v % radix[i]);
            v /= radix[i];
        }
        return d;
    }


    public static long encodeBuy(int[] digits) {
        return encode(digits, BUY_RADIX);
    }

    public static int[] decodeBuy(long id) {
        return decode(id, BUY_RADIX);
    }

    public static long encodeSell(int[] digits) {
        return encode(digits, SELL_RADIX);
    }

    public static int[] decodeSell(long id) {
        return decode(id, SELL_RADIX);
    }


    // =================================================================================================================
    // mask

    /**
     * buy 组合 → 条件位图
     */
    public static long buyMask(int[] digits) {
        long m = 0L;
        for (int g = 0; g < digits.length; g++) {
            int d = digits[g];
            if (d > 0) {
                m |= 1L << BtV2CondV2.BUY_GROUPS[g][d - 1];
            }
        }
        return m;
    }

    /**
     * sell 组合 → 市场条件位图（不含账户级盈亏）
     */
    public static long sellMarketMask(int[] digits) {
        long m = 0L;
        for (int g = 0; g < 5; g++) {
            int d = digits[g];
            if (d > 0) {
                m |= 1L << BtV2CondV2.SELL_GROUPS[g][d - 1];
            }
        }
        return m;
    }

    /**
     * sell 组合 → 账户级标志：[0]=盈亏>50，[1]=盈亏<-7
     */
    public static boolean[] sellAccountFlags(int[] digits) {
        return new boolean[]{digits[5] > 0, digits[6] > 0};
    }


    // =================================================================================================================
    // 组合属性

    public static int condCount(int[] digits) {
        int n = 0;
        for (int d : digits) {
            if (d > 0) {
                n++;
            }
        }
        return n;
    }

    /**
     * 冗余：MA_N多 与 上MA_N（同 N，含 SSF）同时选中
     */
    public static boolean redundantBuy(int[] digits) {
        return digits[2] > 0 && digits[2] == digits[3];
    }


    /**
     * 随机一个合法 buy 组合 id（N≥2 且非冗余）
     */
    public static long randomBuyId(Random rnd) {
        while (true) {
            long id = (long) (rnd.nextDouble() * BUY_COUNT);
            int[] d = decodeBuy(id);
            if (condCount(d) >= BtV2CondV2.BUY_MIN_COND && !redundantBuy(d)) {
                return id;
            }
        }
    }

    /**
     * 随机一个合法 sell 组合 id（N≥1）
     */
    public static long randomSellId(Random rnd) {
        while (true) {
            long id = (long) (rnd.nextDouble() * SELL_COUNT);
            int[] d = decodeSell(id);
            if (condCount(d) >= BtV2CondV2.SELL_MIN_COND) {
                return id;
            }
        }
    }


    public static String buyName(long id) {
        return name(decodeBuy(id), BtV2CondV2.BUY_NAMES, BtV2CondV2.BUY_GROUPS);
    }

    public static String sellName(long id) {
        int[] d = decodeSell(id);
        String s = name(d, BtV2CondV2.SELL_NAMES, BtV2CondV2.SELL_GROUPS);
        StringBuilder sb = new StringBuilder(s);
        if (d[5] > 0) {
            sb.append(sb.length() == 0 ? "" : ",").append(BtV2CondV2.SELL_ACCOUNT_NAMES[0]);
        }
        if (d[6] > 0) {
            sb.append(sb.length() == 0 ? "" : ",").append(BtV2CondV2.SELL_ACCOUNT_NAMES[1]);
        }
        return sb.toString();
    }


    private static String name(int[] digits, String[] names, int[][] groups) {
        StringBuilder sb = new StringBuilder();
        for (int g = 0; g < digits.length; g++) {
            if (digits[g] > 0) {
                int bit = groups[g][digits[g] - 1];
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(names[bit]);
            }
        }
        return sb.toString();
    }


    // =================================================================================================================
    // 数量（含 N 过滤）

    public static long countAtLeast(int[] radix, int minCond) {
        long[] dp = new long[radix.length + 1];
        dp[0] = 1;
        for (int r : radix) {
            long[] nd = new long[radix.length + 1];
            for (int k = 0; k <= radix.length; k++) {
                if (dp[k] == 0) {
                    continue;
                }
                nd[k] += dp[k];                      // 不选
                if (k + 1 <= radix.length) {
                    nd[k + 1] += dp[k] * (r - 1);    // 选其中一个
                }
            }
            dp = nd;
        }
        long sum = 0;
        for (int k = Math.max(0, minCond); k <= radix.length; k++) {
            sum += dp[k];
        }
        return sum;
    }


    /**
     * 非冗余 buy 组合数（遍历 395 万，毫秒级）
     */
    public static long countBuyNonRedundant() {
        long c = 0;
        int[] d = new int[BUY_RADIX.length];
        for (long id = 0; id < BUY_COUNT; id++) {
            decodeInto(id, BUY_RADIX, d);
            if (condCount(d) >= BtV2CondV2.BUY_MIN_COND && !redundantBuy(d)) {
                c++;
            }
        }
        return c;
    }

    public static long countSellValid() {
        return countAtLeast(SELL_RADIX, BtV2CondV2.SELL_MIN_COND);
    }


    private static void decodeInto(long id, int[] radix, int[] out) {
        long v = id;
        for (int i = 0; i < radix.length; i++) {
            out[i] = (int) (v % radix[i]);
            v /= radix[i];
        }
    }


    // =================================================================================================================

    private static int[] radix(int[][] groups) {
        int[] r = new int[groups.length];
        for (int i = 0; i < groups.length; i++) {
            r[i] = groups[i].length + 1;
        }
        return r;
    }

    private static long product(int[] radix) {
        long p = 1;
        for (int r : radix) {
            p *= r;
        }
        return p;
    }


    public static String describe() {
        return String.format("BtV2ComboCodec{buy=%d(radix=%s), sell=%d(radix=%s), buyValid=%d, buyNonRedundant=%d}",
                             BUY_COUNT, java.util.Arrays.toString(BUY_RADIX),
                             SELL_COUNT, java.util.Arrays.toString(SELL_RADIX),
                             countAtLeast(BUY_RADIX, BtV2CondV2.BUY_MIN_COND),
                             countBuyNonRedundant());
    }

}

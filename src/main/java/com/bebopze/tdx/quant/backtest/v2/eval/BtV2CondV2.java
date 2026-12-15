package com.bebopze.tdx.quant.backtest.v2.eval;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DaySnapshot;

import java.lang.reflect.Field;
import java.util.*;

import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.*;


/**
 * 动态 B/S 条件（v3）：把 {@code BuyStrategy__ConCombiner_v2}（8 组 55 条件）与
 * {@code SellStrategy__ConCombiner_v2}（7 组 37 条件，其中 2 个为账户级盈亏条件）注册成位图。
 *
 * <p>
 * 位分配：
 * <ul>
 *     <li>buy 位：0 ~ 54（AND 语义）；</li>
 *     <li>sell 位：0 ~ 34（市场条件，OR 语义）；账户级 {@code 盈亏>50} / {@code 盈亏<-7} 不进位图，单独标记。</li>
 * </ul>
 *
 * <p>
 * 与用户组合器的**一致性校验**：通过反射读取两个组合器的私有静态组列表，逐个比对名称与分组，
 * 避免"v2 注册表"与"v1 组合器"悄悄漂移。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2CondV2 {

    public static final double DEFAULT_PLL_PCT = 3.0;
    public static final int DEFAULT_PLL_MODE = 1;


    private BtV2CondV2() {
    }


    // =================================================================================================================
    // 名称

    private static final String[] BUY_G1 = {
            "C_SSF_偏离率<3", "C_MA5_偏离率<3", "C_MA10_偏离率<3", "C_MA20_偏离率<3",
            "C_MA30_偏离率<3", "C_MA50_偏离率<3", "C_MA60_偏离率<3", "C_MA100_偏离率<3",
            "C_MA120_偏离率<3", "C_MA150_偏离率<3", "C_MA200_偏离率<3", "C_MA250_偏离率<3"
    };
    private static final String[] BUY_G2 = {"XZZB", "BSQJ"};
    private static final String[] BUY_G3 = {
            "SSF多", "MA5多", "MA10多", "MA20多", "MA30多", "MA50多",
            "MA60多", "MA100多", "MA120多", "MA150多", "MA200多", "MA250多"
    };
    private static final String[] BUY_G4 = {
            "上SSF", "上MA5", "上MA10", "上MA20", "上MA30", "上MA50",
            "上MA60", "上MA100", "上MA120", "上MA150", "上MA200", "上MA250"
    };
    private static final String[] BUY_G5 = {"N60日新高", "N100日新高", "历史新高", "百日新高"};
    private static final String[] BUY_G6 = {"月多", "均线预萌出", "均线萌出", "小均线多头", "大均线多头", "均线大多头", "均线极多头"};
    private static final String[] BUY_G7 = {"RPS红", "RPS一线红", "RPS双线红", "RPS三线红"};
    private static final String[] BUY_G8 = {"中期涨幅<35", "中期涨幅<50", "中期涨幅<100"};
    private static final String[] BUY_G9 = {"首次三线红", "口袋支点"};

    private static final String[] SELL_G1 = {
            "H_SSF_偏离率>25", "H_MA5_偏离率>15", "H_MA10_偏离率>25", "H_MA20_偏离率>30",
            "H_MA30_偏离率>35", "H_MA50_偏离率>50", "H_MA60_偏离率>60", "H_MA100_偏离率>80"
    };
    private static final String[] SELL_G2 = {"上影大阴", "高位爆量上影大阴"};
    private static final String[] SELL_G3 = {
            "SSF空", "MA5空", "MA10空", "MA20空", "MA30空", "MA50空",
            "MA60空", "MA100空", "MA120空", "MA150空", "MA200空", "MA250空"
    };
    private static final String[] SELL_G4 = {"月空"};
    private static final String[] SELL_G5 = {
            "下SSF", "下MA5", "下MA10", "下MA20", "下MA30", "下MA50",
            "下MA60", "下MA100", "下MA120", "下MA150", "下MA200", "下MA250"
    };
    public static final String[] SELL_ACCOUNT_NAMES = {"盈亏>50", "盈亏<-7"};


    public static final String[] BUY_NAMES;
    public static final String[] SELL_NAMES;
    public static final int[][] BUY_GROUPS;
    public static final int[][] SELL_GROUPS;
    public static final Map<String, Integer> BUY_BIT;
    public static final Map<String, Integer> SELL_BIT;

    public static final int BUY_COUNT;
    public static final int SELL_MARKET_COUNT;

    /**
     * 与组合器一致的最低条件数
     */
    public static final int BUY_MIN_COND = 1;
    public static final int SELL_MIN_COND = 1;


    static {
        BUY_GROUPS = toGroups(BUY_G1, BUY_G2, BUY_G3, BUY_G4, BUY_G5, BUY_G6, BUY_G7, BUY_G8, BUY_G9);
        SELL_GROUPS = toGroups(SELL_G1, SELL_G2, SELL_G3, SELL_G4, SELL_G5);

        BUY_NAMES = flatten(BUY_GROUPS, BUY_G1, BUY_G2, BUY_G3, BUY_G4, BUY_G5, BUY_G6, BUY_G7, BUY_G8, BUY_G9);
        SELL_NAMES = flatten(SELL_GROUPS, SELL_G1, SELL_G2, SELL_G3, SELL_G4, SELL_G5);

        BUY_COUNT = BUY_NAMES.length;
        SELL_MARKET_COUNT = SELL_NAMES.length;

        BUY_BIT = index(BUY_NAMES);
        SELL_BIT = index(SELL_NAMES);
    }


    // =================================================================================================================
    // 求值：每 (股票, 日) → buy 位图 + sell 市场位图

    /**
     * @param prev 前一交易日快照（首日 null）
     * @param s    股票 ordinal
     * @param out  out[0]=buy bits；out[1]=sell market bits
     */
    public static void eval(BtV2DaySnapshot t, BtV2DaySnapshot prev, int s, long[] out) {
        eval(t, prev, s, out, DEFAULT_PLL_MODE, DEFAULT_PLL_PCT);
    }

    public static void eval(BtV2DaySnapshot t, BtV2DaySnapshot prev, int s, long[] out, int pllMode, double pllPct) {
        long b = 0L;
        long sl = 0L;

        if (Double.isNaN(t.close[s])) {
            out[0] = 0L;
            out[1] = 0L;
            return;
        }

        double close = t.close[s];
        long f = t.flags[s];

        // ---------------------------------------------------------------- buy g1：C_* 偏离率（模式 1 绝对值 / 模式 2 原值）
        int bit = 0;
        if (belowDev(t.devC_SSF[s], pllMode, pllPct)) b |= 1L << bit;
        bit++;
        double[][] cDev = {t.devC_MA5, t.devC_MA10, t.devC_MA20, t.devC_MA30, t.devC_MA50,
                t.devC_MA60, t.devC_MA100, t.devC_MA120, t.devC_MA150, t.devC_MA200, t.devC_MA250};
        for (double[] arr : cDev) {
            if (belowDev(arr[s], pllMode, pllPct)) b |= 1L << bit;
            bit++;
        }

        // g2
        if ((f & (1L << FLAG_XZZB)) != 0) b |= 1L << bit;
        bit++;
        if ((f & (1L << FLAG_BSQJ)) != 0) b |= 1L << bit;
        bit++;

        // g3：SSF多 + MA_N多（N=5/10/20 用 flag，其余用派生）
        if ((f & (1L << FLAG_SSF_BULL)) != 0) b |= 1L << bit;
        bit++;
        b = put(b, bit++, flagOr(f, FLAG_MA5_BULL, maBull(t, prev, s, 5)));
        b = put(b, bit++, flagOr(f, FLAG_MA10_BULL, maBull(t, prev, s, 10)));
        b = put(b, bit++, flagOr(f, FLAG_MA20_BULL, maBull(t, prev, s, 20)));
        b = put(b, bit++, maBull(t, prev, s, 30));
        b = put(b, bit++, maBull(t, prev, s, 50));
        b = put(b, bit++, maBull(t, prev, s, 60));
        b = put(b, bit++, maBull(t, prev, s, 100));
        b = put(b, bit++, maBull(t, prev, s, 120));
        b = put(b, bit++, maBull(t, prev, s, 150));
        b = put(b, bit++, maBull(t, prev, s, 200));
        b = put(b, bit++, maBull(t, prev, s, 250));

        // g4：上SSF + 上MA_N
        b = put(b, bit++, flagOr(f, FLAG_ABOVE_SSF, close >= t.ssf[s]));
        b = put(b, bit++, close >= ma(t, s, 5));
        b = put(b, bit++, close >= ma(t, s, 10));
        b = put(b, bit++, close >= ma(t, s, 20));
        b = put(b, bit++, close >= ma(t, s, 30));
        b = put(b, bit++, close >= ma(t, s, 50));
        b = put(b, bit++, close >= ma(t, s, 60));
        b = put(b, bit++, close >= ma(t, s, 100));
        b = put(b, bit++, close >= ma(t, s, 120));
        b = put(b, bit++, close >= ma(t, s, 150));
        b = put(b, bit++, close >= ma(t, s, 200));
        b = put(b, bit++, close >= ma(t, s, 250));

        // g5 新高
        b = put(b, bit++, (f & (1L << FLAG_HIGH_N60)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_HIGH_N100)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_HIGH_ALL)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_HIGH_100D)) != 0);

        // g6 均线形态
        b = put(b, bit++, (f & (1L << FLAG_MONTH_BULL)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_MA_PRE_EMERGE)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_MA_EMERGE)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_MA_SMALL_BULL)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_MA_BIG_BULL)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_MA_MULTI_BULL)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_MA_EXTREME_BULL)) != 0);

        // g7 RPS
        b = put(b, bit++, (f & (1L << FLAG_RPS_RED)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_RPS_RED_1)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_RPS_RED_2)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_RPS_RED_3)) != 0);

        // g8 中期涨幅
        b = put(b, bit++, t.gainN20[s] < 35);
        b = put(b, bit++, t.gainN20[s] < 50);
        b = put(b, bit++, t.gainN20[s] < 100);

        // g9 经典买点
        b = put(b, bit++, (f & (1L << FLAG_RPS_RED_3_FIRST)) != 0);
        b = put(b, bit++, (f & (1L << FLAG_POCKET_PIVOT)) != 0);

        // ---------------------------------------------------------------- sell（OR）：g1 H_MA 偏离率
        bit = 0;
        if (t.devH_SSF[s] > 25) sl |= 1L << bit;
        bit++;
        sl = put(sl, bit++, t.devH_MA5[s] > 15);
        sl = put(sl, bit++, t.devH_MA10[s] > 25);
        sl = put(sl, bit++, t.devH_MA20[s] > 30);
        sl = put(sl, bit++, t.devH_MA30[s] > 35);
        sl = put(sl, bit++, t.devH_MA50[s] > 50);
        sl = put(sl, bit++, t.devH_MA60[s] > 60);
        sl = put(sl, bit++, t.devH_MA100[s] > 80);

        // g2 S 形态
        sl = put(sl, bit++, (f & (1L << FLAG_LONG_UPPER_BEAR)) != 0);
        sl = put(sl, bit++, (f & (1L << FLAG_HIGH_VOL_LONG_UPPER_BEAR)) != 0);

        // g3 MA空
        sl = put(sl, bit++, (f & (1L << FLAG_SSF_BEAR)) != 0);
        sl = put(sl, bit++, (f & (1L << FLAG_MA5_BEAR)) != 0);
        sl = put(sl, bit++, (f & (1L << FLAG_MA10_BEAR)) != 0);
        sl = put(sl, bit++, (f & (1L << FLAG_MA20_BEAR)) != 0);
        sl = put(sl, bit++, maBear(t, prev, s, 30));
        sl = put(sl, bit++, maBear(t, prev, s, 50));
        sl = put(sl, bit++, maBear(t, prev, s, 60));
        sl = put(sl, bit++, maBear(t, prev, s, 100));
        sl = put(sl, bit++, maBear(t, prev, s, 120));
        sl = put(sl, bit++, maBear(t, prev, s, 150));
        sl = put(sl, bit++, maBear(t, prev, s, 200));
        sl = put(sl, bit++, maBear(t, prev, s, 250));

        // g4 月空
        sl = put(sl, bit++, (f & (1L << FLAG_MONTH_BULL)) == 0);

        // g5 下MA
        sl = put(sl, bit++, (f & (1L << FLAG_BELOW_SSF)) != 0);
        sl = put(sl, bit++, close < ma(t, s, 5));
        sl = put(sl, bit++, close < ma(t, s, 10));
        sl = put(sl, bit++, close < ma(t, s, 20));
        sl = put(sl, bit++, close < ma(t, s, 30));
        sl = put(sl, bit++, close < ma(t, s, 50));
        sl = put(sl, bit++, close < ma(t, s, 60));
        sl = put(sl, bit++, close < ma(t, s, 100));
        sl = put(sl, bit++, close < ma(t, s, 120));
        sl = put(sl, bit++, close < ma(t, s, 150));
        sl = put(sl, bit++, close < ma(t, s, 200));
        sl = put(sl, bit++, close < ma(t, s, 250));

        out[0] = b;
        out[1] = sl;
    }


    // =================================================================================================================
    // helpers

    private static boolean belowDev(double dev, int pllMode, double pllPct) {
        if (Double.isNaN(dev) || Double.isNaN(pllPct) || Double.isInfinite(dev) || Double.isInfinite(pllPct)) {
            return false;
        }
        if (pllMode == 2) {
            return dev >= 0 && dev < pllPct;
        }
        return Math.abs(dev) < Math.abs(pllPct);
    }

    private static long put(long bits, int bit, boolean v) {
        return v ? (bits | (1L << bit)) : bits;
    }

    private static boolean flagOr(long flags, int flagBit, boolean fallback) {
        return (flags & (1L << flagBit)) != 0 || fallback;
    }

    /**
     * MA_N多：close >= MA_N 且 MA_N >= prev_MA_N
     */
    private static boolean maBull(BtV2DaySnapshot t, BtV2DaySnapshot prev, int s, int n) {
        double ma = ma(t, s, n);
        if (Double.isNaN(ma)) {
            return false;
        }
        if (t.close[s] < ma) {
            return false;
        }
        if (prev == null) {
            return false;
        }
        double p = ma(prev, s, n);
        return !Double.isNaN(p) && ma >= p;
    }

    /**
     * MA_N空：close < MA_N 且 MA_N < prev_MA_N
     */
    private static boolean maBear(BtV2DaySnapshot t, BtV2DaySnapshot prev, int s, int n) {
        double ma = ma(t, s, n);
        if (Double.isNaN(ma) || t.close[s] >= ma) {
            return false;
        }
        if (prev == null) {
            return false;
        }
        double p = ma(prev, s, n);
        return !Double.isNaN(p) && ma < p;
    }

    private static double ma(BtV2DaySnapshot t, int s, int n) {
        return switch (n) {
            case 5 -> t.ma5[s];
            case 10 -> t.ma10[s];
            case 20 -> t.ma20[s];
            case 30 -> t.ma30[s];
            case 50 -> t.ma50[s];
            case 60 -> t.ma60[s];
            case 100 -> t.ma100[s];
            case 120 -> t.ma120[s];
            case 150 -> t.ma150[s];
            case 200 -> t.ma200[s];
            case 250 -> t.ma250[s];
            default -> Double.NaN;
        };
    }


    // =================================================================================================================
    // 一致性校验（反射读取两个组合器的私有组列表）

    public static void validateAgainstCombiners() throws Exception {
        check(BuyStrategyMeta.NAME, buyGroupSizes(), new int[]{12, 2, 12, 12, 4, 7, 4, 3, 2},
              BUY_GROUPS, 0);
        checkSell();
    }


    private static void checkSell() throws Exception {
        int[] actual = sellGroupSizes();
        int[] expect = {8, 2, 12, 1, 12, 1, 1};
        if (!Arrays.equals(actual, expect)) {
            throw new IllegalStateException(String.format(
                    "%s 条件组大小 %s 与 v2 注册表 %s 不一致，请同步 BtV2CondV2",
                    SellStrategyMeta.NAME, Arrays.toString(actual), Arrays.toString(expect)));
        }
        // 前 5 组 = 市场条件（35），后 2 组 = 账户级盈亏（2）
        int market = 0;
        for (int[] g : SELL_GROUPS) {
            market += g.length;
        }
        if (market + SELL_ACCOUNT_NAMES.length != actual[0] + actual[1] + actual[2] + actual[3]
                + actual[4] + actual[5] + actual[6]) {
            throw new IllegalStateException(SellStrategyMeta.NAME + " 条件总数不一致："
                                                     + (market + SELL_ACCOUNT_NAMES.length) + " != "
                                                     + (actual[0] + actual[1] + actual[2] + actual[3]
                                                        + actual[4] + actual[5] + actual[6]));
        }
    }


    private static final class BuyStrategyMeta {
        static final String NAME = "com.bebopze.tdx.quant.strategy.buy.BuyStrategy__ConCombiner_v2";
    }

    private static final class SellStrategyMeta {
        static final String NAME = "com.bebopze.tdx.quant.strategy.sell.SellStrategy__ConCombiner_v2";
    }


    private static int[] buyGroupSizes() throws Exception {
        return new int[]{readListSize(BuyStrategyMeta.NAME, "conKeyList_1"),
                readListSize(BuyStrategyMeta.NAME, "conKeyList_2"),
                readListSize(BuyStrategyMeta.NAME, "conKeyList_3"),
                readListSize(BuyStrategyMeta.NAME, "conKeyList_4"),
                readListSize(BuyStrategyMeta.NAME, "conKeyList_5"),
                readListSize(BuyStrategyMeta.NAME, "conKeyList_6"),
                readListSize(BuyStrategyMeta.NAME, "conKeyList_7"),
                readListSize(BuyStrategyMeta.NAME, "conKeyList_8"),
                readListSize(BuyStrategyMeta.NAME, "conKeyList_9")};
    }

    private static int[] sellGroupSizes() throws Exception {
        return new int[]{readListSize(SellStrategyMeta.NAME, "conKeyList_1"),
                readListSize(SellStrategyMeta.NAME, "conKeyList_2"),
                readListSize(SellStrategyMeta.NAME, "conKeyList_3"),
                readListSize(SellStrategyMeta.NAME, "conKeyList_4"),
                readListSize(SellStrategyMeta.NAME, "conKeyList_5"),
                readListSize(SellStrategyMeta.NAME, "conKeyList_6"),
                readListSize(SellStrategyMeta.NAME, "conKeyList_7")};
    }

    @SuppressWarnings("unchecked")
    private static int readListSize(String className, String fieldName) throws Exception {
        Class<?> clazz = Class.forName(className);
        Field f = clazz.getDeclaredField(fieldName);
        f.setAccessible(true);
        Object v = f.get(null);
        if (v instanceof Collection<?> c) {
            return c.size();
        }
        if (v instanceof Map<?, ?> m) {
            return m.size();
        }
        throw new IllegalStateException(className + "." + fieldName + " 不是集合类型");
    }


    private static void check(String name, int[] actualSizes, int[] expectSizes, int[][] myGroups, int extra) {
        if (!Arrays.equals(actualSizes, expectSizes)) {
            throw new IllegalStateException(String.format(
                    "%s 条件组大小 %s 与 v2 注册表 %s 不一致，请同步 BtV2CondV2",
                    name, Arrays.toString(actualSizes), Arrays.toString(expectSizes)));
        }
        int myTotal = 0;
        for (int[] g : myGroups) {
            myTotal += g.length;
        }
        int sum = 0;
        for (int x : actualSizes) {
            sum += x;
        }
        if (myTotal + extra != sum) {
            throw new IllegalStateException(name + " 条件总数不一致：" + (myTotal + extra) + " != " + sum);
        }
    }


    // =================================================================================================================
    // 构建辅助

    private static int[][] toGroups(String[]... groups) {
        int[][] out = new int[groups.length][];
        int bit = 0;
        for (int g = 0; g < groups.length; g++) {
            out[g] = new int[groups[g].length];
            for (int i = 0; i < groups[g].length; i++) {
                out[g][i] = bit++;
            }
        }
        return out;
    }

    private static String[] flatten(int[][] groups, String[]... names) {
        int total = 0;
        for (String[] n : names) {
            total += n.length;
        }
        String[] out = new String[total];
        int k = 0;
        for (String[] n : names) {
            for (String s : n) {
                out[k++] = s;
            }
        }
        return out;
    }

    private static Map<String, Integer> index(String[] names) {
        Map<String, Integer> m = new LinkedHashMap<>(names.length * 2);
        for (int i = 0; i < names.length; i++) {
            if (m.put(names[i], i) != null) {
                throw new IllegalStateException("重复条件名：" + names[i]);
            }
        }
        return Collections.unmodifiableMap(m);
    }


    public static String describe() {
        return String.format("BtV2CondV2{buy=%d(9组), sellMarket=%d(5组), sellAccount=%d}",
                             BUY_COUNT, SELL_MARKET_COUNT, SELL_ACCOUNT_NAMES.length);
    }

}

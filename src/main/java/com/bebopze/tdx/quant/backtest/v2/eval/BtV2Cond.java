package com.bebopze.tdx.quant.backtest.v2.eval;

import java.util.LinkedHashMap;
import java.util.Map;


/**
 * v2 原子条件（位编号）。
 *
 * <p>
 * 只覆盖 {@code BuyStrategy__ConCombiner.generateCombinations(3)} 实际会引用到的 key（17 个），
 * 组合求值退化为「位图 AND」：{@code (bits & mask) == mask}。
 *
 * <p>
 * 若 v1 以后新增条件组/条件 key，{@link BtV2ComboMasks} 会在构造组合掩码时**直接抛错**，
 * 避免"静默漏条件"导致回测结果悄悄变化。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2Cond {


    private BtV2Cond() {
    }


    public static final int MA20_BULL = 0;
    public static final int HIGH_100D = 1;
    public static final int HIGH_N60 = 2;
    public static final int MONTH_BULL = 3;
    public static final int MA_PRE_EMERGE = 4;
    public static final int MA_SMALL_BULL = 5;
    public static final int MA_BIG_BULL = 6;
    public static final int RPS_RED = 7;
    public static final int DEV_C_SSF_LT5 = 8;
    public static final int DEV_C_MA20_LT5 = 9;
    public static final int DEV_C_MA60_LT5 = 10;
    public static final int GAIN20_LT35 = 11;
    public static final int GAIN20_LT50 = 12;
    public static final int GAIN20_LT100 = 13;
    public static final int XZZB = 14;
    public static final int SSF_BULL = 15;
    public static final int MA200_BULL = 16;
    public static final int MA_EMERGE = 17;
    public static final int MA_MULTI_BULL = 18;
    public static final int MA_EXTREME_BULL = 19;
    public static final int HIGH_N100 = 20;
    public static final int HIGH_ALL = 21;

    public static final int COND_COUNT = 22;


    /**
     * v1 条件 key → 位编号
     */
    public static final Map<String, Integer> KEY_TO_BIT;

    static {
        Map<String, Integer> m = new LinkedHashMap<>(32);
        m.put("MA20多", MA20_BULL);
        m.put("百日新高", HIGH_100D);
        m.put("N60日新高", HIGH_N60);
        m.put("月多", MONTH_BULL);
        m.put("均线预萌出", MA_PRE_EMERGE);
        m.put("均线萌出", MA_EMERGE);
        m.put("均线大多头", MA_MULTI_BULL);
        m.put("均线极多头", MA_EXTREME_BULL);
        m.put("N100日新高", HIGH_N100);
        m.put("历史新高", HIGH_ALL);
        m.put("小均线多头", MA_SMALL_BULL);
        m.put("大均线多头", MA_BIG_BULL);
        m.put("RPS红", RPS_RED);
        m.put("C_SSF_偏离率<5", DEV_C_SSF_LT5);
        m.put("C_MA20_偏离率<5", DEV_C_MA20_LT5);
        m.put("C_MA60_偏离率<5", DEV_C_MA60_LT5);
        m.put("中期涨幅<35", GAIN20_LT35);
        m.put("中期涨幅<50", GAIN20_LT50);
        m.put("中期涨幅<100", GAIN20_LT100);
        m.put("XZZB", XZZB);
        m.put("SSF多", SSF_BULL);
        m.put("MA200多", MA200_BULL);
        KEY_TO_BIT = Map.copyOf(m);
    }


    public static String name(int bit) {
        return KEY_TO_BIT.entrySet().stream()
                         .filter(e -> e.getValue() == bit)
                         .map(Map.Entry::getKey)
                         .findFirst()
                         .orElse("?");
    }

}

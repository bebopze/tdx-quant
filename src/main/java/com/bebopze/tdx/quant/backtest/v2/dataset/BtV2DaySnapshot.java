package com.bebopze.tdx.quant.backtest.v2.dataset;

import java.util.Arrays;


/**
 * v2 单日截面（稠密下标 = {@link BtV2Universe} 的 ordinal）。
 *
 * <p>
 * 由 {@link BtV2ChunkStore#readDay} 填充为**副本**（不引用压缩块缓冲），
 * 因此引擎只保留「今日 / 昨日」两个快照即可，堆占用 ≈ 2 × 1.5 MB。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2DaySnapshot {


    public int dayIdx;
    public int size;

    // ---------------- kline
    public final double[] close;
    public final double[] open;
    public final double[] high;
    public final double[] low;
    public final double[] amo;
    public final double[] changePct;

    // ---------------- ext 数值
    public final double[] ma5;
    public final double[] ma10;
    public final double[] ma20;
    public final double[] ma200;
    public final double[] ma250;
    public final double[] ssf;

    public final double[] rps10;
    public final double[] rps20;
    public final double[] rps50;
    public final double[] rps120;
    public final double[] rps250;

    public final double[] gainN20;
    public final double[] gainN250;

    public final double[] devC_SSF;
    public final double[] devC_MA5;
    public final double[] devC_MA10;
    public final double[] devC_MA20;
    public final double[] devC_MA30;
    public final double[] devC_MA50;
    public final double[] devC_MA60;
    public final double[] devC_MA100;
    public final double[] devC_MA120;
    public final double[] devC_MA150;
    public final double[] devC_MA200;
    public final double[] devC_MA250;
    public final double[] devH_SSF;
    public final double[] rpsSum5;

    // v3：动态 B/S 组合需要的 MA 与 H_MA 偏离率
    public final double[] ma30;
    public final double[] ma50;
    public final double[] ma60;
    public final double[] ma100;
    public final double[] ma120;
    public final double[] ma150;
    public final double[] devH_MA5;
    public final double[] devH_MA10;
    public final double[] devH_MA20;
    public final double[] devH_MA30;
    public final double[] devH_MA50;
    public final double[] devH_MA60;
    public final double[] devH_MA100;
    public final double[] devH_MA120;
    public final double[] devH_MA150;
    public final double[] devH_MA200;
    public final double[] devH_MA250;

    // ---------------- ext 标记位 / 整数
    public final long[] flags;
    public final int[] supShort;
    public final int[] supMid;
    public final int[] supLong;
    public final int[] klineType;

    /**
     * 快照中「有效」的股票（close 非 NaN），避免引擎逐只判空
     */
    public int validCount;


    public BtV2DaySnapshot(int size) {
        this.size = size;
        this.close = new double[size];
        this.open = new double[size];
        this.high = new double[size];
        this.low = new double[size];
        this.amo = new double[size];
        this.changePct = new double[size];

        this.ma5 = new double[size];
        this.ma10 = new double[size];
        this.ma20 = new double[size];
        this.ma200 = new double[size];
        this.ma250 = new double[size];
        this.ssf = new double[size];

        this.rps10 = new double[size];
        this.rps20 = new double[size];
        this.rps50 = new double[size];
        this.rps120 = new double[size];
        this.rps250 = new double[size];

        this.gainN20 = new double[size];
        this.gainN250 = new double[size];

        this.devC_SSF = new double[size];
        this.devC_MA5 = new double[size];
        this.devC_MA10 = new double[size];
        this.devC_MA20 = new double[size];
        this.devC_MA30 = new double[size];
        this.devC_MA50 = new double[size];
        this.devC_MA60 = new double[size];
        this.devC_MA100 = new double[size];
        this.devC_MA120 = new double[size];
        this.devC_MA150 = new double[size];
        this.devC_MA200 = new double[size];
        this.devC_MA250 = new double[size];
        this.devH_SSF = new double[size];
        this.rpsSum5 = new double[size];
        this.ma30 = new double[size];
        this.ma50 = new double[size];
        this.ma60 = new double[size];
        this.ma100 = new double[size];
        this.ma120 = new double[size];
        this.ma150 = new double[size];
        this.devH_MA5 = new double[size];
        this.devH_MA10 = new double[size];
        this.devH_MA20 = new double[size];
        this.devH_MA30 = new double[size];
        this.devH_MA50 = new double[size];
        this.devH_MA60 = new double[size];
        this.devH_MA100 = new double[size];
        this.devH_MA120 = new double[size];
        this.devH_MA150 = new double[size];
        this.devH_MA200 = new double[size];
        this.devH_MA250 = new double[size];

        this.flags = new long[size];
        this.supShort = new int[size];
        this.supMid = new int[size];
        this.supLong = new int[size];
        this.klineType = new int[size];
    }


    /**
     * 清空为「无数据」：数值 NaN、标记位 0
     */
    public void clear(int dayIdx) {
        this.dayIdx = dayIdx;
        this.validCount = 0;

        fillNaN(close);
        fillNaN(open);
        fillNaN(high);
        fillNaN(low);
        fillNaN(amo);
        fillNaN(changePct);

        fillNaN(ma5);
        fillNaN(ma10);
        fillNaN(ma20);
        fillNaN(ma200);
        fillNaN(ma250);
        fillNaN(ssf);

        fillNaN(rps10);
        fillNaN(rps20);
        fillNaN(rps50);
        fillNaN(rps120);
        fillNaN(rps250);

        fillNaN(gainN20);
        fillNaN(gainN250);

        fillNaN(devC_SSF);
        fillNaN(devC_MA5);
        fillNaN(devC_MA10);
        fillNaN(devC_MA20);
        fillNaN(devC_MA30);
        fillNaN(devC_MA50);
        fillNaN(devC_MA60);
        fillNaN(devC_MA100);
        fillNaN(devC_MA120);
        fillNaN(devC_MA150);
        fillNaN(devC_MA200);
        fillNaN(devC_MA250);
        fillNaN(devH_SSF);
        fillNaN(rpsSum5);
        fillNaN(ma30);
        fillNaN(ma50);
        fillNaN(ma60);
        fillNaN(ma100);
        fillNaN(ma120);
        fillNaN(ma150);
        fillNaN(devH_MA5);
        fillNaN(devH_MA10);
        fillNaN(devH_MA20);
        fillNaN(devH_MA30);
        fillNaN(devH_MA50);
        fillNaN(devH_MA60);
        fillNaN(devH_MA100);
        fillNaN(devH_MA120);
        fillNaN(devH_MA150);
        fillNaN(devH_MA200);
        fillNaN(devH_MA250);

        Arrays.fill(flags, 0L);
        Arrays.fill(supShort, 0);
        Arrays.fill(supMid, 0);
        Arrays.fill(supLong, 0);
        Arrays.fill(klineType, 0);
    }


    private static void fillNaN(double[] arr) {
        Arrays.fill(arr, Double.NaN);
    }


    public boolean hasFlag(int ordinal, int bit) {
        return (flags[ordinal] & (1L << bit)) != 0;
    }

    /**
     * 是否存在该日行情（停牌/未上市 → false）
     */
    public boolean valid(int ordinal) {
        return !Double.isNaN(close[ordinal]);
    }

    /**
     * 根据支撑线 N 取 C_MA 偏离率列（无对应列 → NaN）
     */
    public double devC_MA(int ordinal, int supportN) {
        return switch (supportN) {
            case 5 -> devC_MA5[ordinal];
            case 10 -> devC_MA10[ordinal];
            case 20 -> devC_MA20[ordinal];
            case 30 -> devC_MA30[ordinal];
            case 50 -> devC_MA50[ordinal];
            case 60 -> devC_MA60[ordinal];
            case 100 -> devC_MA100[ordinal];
            case 120 -> devC_MA120[ordinal];
            case 150 -> devC_MA150[ordinal];
            case 200 -> devC_MA200[ordinal];
            case 250 -> devC_MA250[ordinal];
            default -> Double.NaN;
        };
    }

}

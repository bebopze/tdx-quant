package com.bebopze.tdx.quant.backtest.v4;

import com.bebopze.tdx.quant.common.tdxfun.TdxExtFun;
import com.bebopze.tdx.quant.common.tdxfun.TdxFun;

/**
 * 动量妖股 - 买入信号计算
 *
 * <p>输入为单只股票完整历史的日线数组；输出与当前 {@code 动量妖股.txt} 完全对应：</p>
 *
 * <pre>
 * 下MA200_天数 : COUNT(下MA(200), 200);
 * 新启动       : 下MA200_天数 > 100;
 * 倍量         : 放量 >= 1;
 * 动量股       : 新启动 AND N100日新高 AND COUNT(倍量,5)
 *                AND (小均线多头 OR 均线预萌出) AND RPS红 AND 中期涨幅N50 < 75;
 * 妖股         : 动量股 AND (一字板 OR COUNT(涨停,5) >= 2);
 * 一字板       : 涨停 AND O==H==L==C;
 * </pre>
 *
 * @author: bebopze
 * @date: 2026/12/30
 */
public final class BtV4SignalCalculator {


    /**
     * 排除新股：上市满 250 个交易日后才允许产生买入信号。
     *
     * <p>实际动量信号需要约 300 根 K 线，因此该条件主要体现“新股不交易”的原则，
     * 不改变正常老股票的信号。</p>
     */
    public static final int NEW_STOCK_MIN_LISTED_BARS = 250;


    private BtV4SignalCalculator() {
    }


    public static final class Result {

        public final boolean[] momentum;
        public final boolean[] yao;
        public final boolean[] newStart;

        public Result(boolean[] momentum, boolean[] yao, boolean[] newStart) {
            this.momentum = momentum;
            this.yao = yao;
            this.newStart = newStart;
        }
    }


    public static Result compute(double[] open,
                                 double[] high,
                                 double[] low,
                                 double[] close,
                                 int[] 放量,
                                 boolean[] 涨停,
                                 boolean[] 小均线多头,
                                 boolean[] 均线预萌出,
                                 boolean[] RPS红,
                                 boolean[] N100日新高,
                                 double[] 中期涨幅N50) {

        int len = close.length;

        // 下MA200_天数 : COUNT(下MA(200), 200)
        boolean[] 下MA200 = TdxExtFun.下MA(close, 200);
        int[] 下MA200_天数 = TdxFun.COUNT(下MA200, 200);
        boolean[] 新启动 = new boolean[len];

        // 倍量 : 放量 >= 1；COUNT(倍量,5)
        boolean[] 倍量 = new boolean[len];
        for (int i = 0; i < len; i++) {
            倍量[i] = 放量[i] >= 1;
        }
        int[] 倍量_5日 = TdxFun.COUNT(倍量, 5);
        int[] 涨停_5日 = TdxFun.COUNT(涨停, 5);

        boolean[] 动量股 = new boolean[len];
        boolean[] 妖股 = new boolean[len];

        for (int i = 0; i < len; i++) {
            新启动[i] = 下MA200_天数[i] > 100;

            // 排除新股
            boolean 上市满_250日 = i + 1 >= NEW_STOCK_MIN_LISTED_BARS;

            // 一字板 := 涨停 AND O==H==L==C
            boolean 一字板 = 涨停[i]
                    && open[i] == high[i]
                    && high[i] == low[i]
                    && low[i] == close[i];

            boolean 动量 = 上市满_250日
                    && 新启动[i]
                    && N100日新高[i]
                    && 倍量_5日[i] > 0
                    && (小均线多头[i] || 均线预萌出[i])
                    && RPS红[i]
                    && 中期涨幅N50[i] < 75;

            boolean 妖 = 动量 && (一字板 || 涨停_5日[i] >= 2);

            动量股[i] = 动量;
            妖股[i] = 妖;
        }

        return new Result(动量股, 妖股, 新启动);
    }

}

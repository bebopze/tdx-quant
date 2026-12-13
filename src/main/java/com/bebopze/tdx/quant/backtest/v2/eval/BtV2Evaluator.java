package com.bebopze.tdx.quant.backtest.v2.eval;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DaySnapshot;

import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.*;


/**
 * v2 条件求值器：把「每只股票每一天」的 17 个原子条件算成一个 {@code long} 位图。
 *
 * <p>
 * 零分配、无反射；与 v1 {@code BacktestBuyStrategyD.conMap + BuyStrategy__ConCombiner.calcCon}
 * 的结果语义一一对应（见 {@link BtV2Cond}）。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2Evaluator {


    private BtV2Evaluator() {
    }


    /**
     * 计算当日全部股票的原子条件位图
     *
     * @param today 当日快照
     * @param prev  前一交易日快照（首日为 null）
     * @param out   输出（长度 &gt;= today.size）
     * @return 有效（当日有行情且 rps50 非 NaN）的股票数
     */
    public static int eval(BtV2DaySnapshot today, BtV2DaySnapshot prev, long[] out) {
        int n = today.size;
        int valid = 0;

        for (int s = 0; s < n; s++) {
            long bits = 0L;

            // v1 前置过滤：当日停牌 / 扩展数据缺失（rps50 = NaN）
            if (Double.isNaN(today.rps50[s])) {
                out[s] = 0L;
                continue;
            }
            valid++;

            long flags = today.flags[s];
            if ((flags & (1L << FLAG_MA20_BULL)) != 0) {
                bits |= 1L << BtV2Cond.MA20_BULL;
            }
            if ((flags & (1L << FLAG_HIGH_100D)) != 0) {
                bits |= 1L << BtV2Cond.HIGH_100D;
            }
            if ((flags & (1L << FLAG_HIGH_N60)) != 0) {
                bits |= 1L << BtV2Cond.HIGH_N60;
            }
            if ((flags & (1L << FLAG_MONTH_BULL)) != 0) {
                bits |= 1L << BtV2Cond.MONTH_BULL;
            }
            if ((flags & (1L << FLAG_MA_PRE_EMERGE)) != 0) {
                bits |= 1L << BtV2Cond.MA_PRE_EMERGE;
            }
            if ((flags & (1L << FLAG_MA_SMALL_BULL)) != 0) {
                bits |= 1L << BtV2Cond.MA_SMALL_BULL;
            }
            if ((flags & (1L << FLAG_MA_BIG_BULL)) != 0) {
                bits |= 1L << BtV2Cond.MA_BIG_BULL;
            }
            if ((flags & (1L << FLAG_RPS_RED)) != 0) {
                bits |= 1L << BtV2Cond.RPS_RED;
            }
            if ((flags & (1L << FLAG_XZZB)) != 0) {
                bits |= 1L << BtV2Cond.XZZB;
            }
            if ((flags & (1L << FLAG_SSF_BULL)) != 0) {
                bits |= 1L << BtV2Cond.SSF_BULL;
            }

            // 偏离率桶：D 策略显式覆盖为「真阈值 <5」
            double devC_SSF = today.devC_SSF[s];
            if (devC_SSF < 5) {
                bits |= 1L << BtV2Cond.DEV_C_SSF_LT5;
            }
            if (today.devC_MA20[s] < 5) {
                bits |= 1L << BtV2Cond.DEV_C_MA20_LT5;
            }
            if (today.devC_MA60[s] < 5) {
                bits |= 1L << BtV2Cond.DEV_C_MA60_LT5;
            }

            // 中期涨幅（D 策略作用在 中期涨幅N20）
            double gain20 = today.gainN20[s];
            if (gain20 < 35) {
                bits |= 1L << BtV2Cond.GAIN20_LT35;
            }
            if (gain20 < 50) {
                bits |= 1L << BtV2Cond.GAIN20_LT50;
            }
            if (gain20 < 100) {
                bits |= 1L << BtV2Cond.GAIN20_LT100;
            }

            // MA200多 = idx>0 && close>=MA200 && MA200>=prev_MA200
            double ma200 = today.ma200[s];
            if (prev != null && !Double.isNaN(ma200) && !Double.isNaN(prev.ma200[s])
                    && today.close[s] >= ma200 && ma200 >= prev.ma200[s]) {
                bits |= 1L << BtV2Cond.MA200_BULL;
            }

            out[s] = bits;
        }

        return valid;
    }


    /**
     * 命中某组合掩码的股票 ordinal（写入 out，返回个数）
     */
    public static int hits(long[] bits, long mask, int n, int[] out) {
        int k = 0;
        for (int s = 0; s < n; s++) {
            long b = bits[s];
            if (b != 0L && (b & mask) == mask) {
                out[k++] = s;
            }
        }
        return k;
    }

}

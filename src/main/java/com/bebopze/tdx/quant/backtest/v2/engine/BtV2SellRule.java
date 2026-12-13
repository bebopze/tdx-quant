package com.bebopze.tdx.quant.backtest.v2.engine;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DaySnapshot;

import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.*;


/**
 * v2 卖出规则（逐条对齐 v1 {@code BacktestSellStrategy.signal_S}，默认 ztFlag=false 分支）。
 *
 * <p>
 * 顺序（与 v1 一致）：
 * <ol>
 *     <li>S_topBlock：持仓个股所属 topN 主线板块 → 全部转弱（MA5空/SSF空/MA10空/MA20空/月空）→ 卖；
 *     但若个股仍 {@code SSF多 && MA20多 && SSF>MA20}（强势）→ 不因该规则卖出；</li>
 *     <li>月空 && MA20空；</li>
 *     <li>MA20空；</li>
 *     <li>SSF空；</li>
 *     <li>高位爆量上影大阴 && 短期支撑线 <= 5；</li>
 *     <li>跌停 && MA5空 && MA10空；</li>
 *     <li>C_SSF_偏离率 > 30（20CM 35）；</li>
 *     <li>H_SSF_偏离率 > 35（20CM 40）；</li>
 *     <li>止损：close/avgCost < 0.95 && (下SSF || MA5空 || 下MA20)。</li>
 * </ol>
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2SellRule {


    private BtV2SellRule() {
    }


    /**
     * @param sTopBlock 个股所属 topN 主线板块是否全部转弱（含"不属于任何主线板块"= true）
     */
    public static boolean sell(BtV2DaySnapshot t,
                               int s,
                               double avgCost,
                               boolean is20cm,
                               boolean sTopBlock,
                               boolean ztFlag) {

        long f = t.flags[s];

        boolean ssfBull = (f & (1L << FLAG_SSF_BULL)) != 0;
        boolean ma20Bull = (f & (1L << FLAG_MA20_BULL)) != 0;
        boolean ssfBear = (f & (1L << FLAG_SSF_BEAR)) != 0;
        boolean ma20Bear = (f & (1L << FLAG_MA20_BEAR)) != 0;
        boolean ma5Bear = (f & (1L << FLAG_MA5_BEAR)) != 0;
        boolean ma10Bear = (f & (1L << FLAG_MA10_BEAR)) != 0;
        boolean limitDown = (f & (1L << FLAG_LIMIT_DOWN)) != 0;
        boolean highVolLongUpper = (f & (1L << FLAG_HIGH_VOL_LONG_UPPER_BEAR)) != 0;
        boolean monthBull = (f & (1L << FLAG_MONTH_BULL)) != 0;
        boolean belowSsf = (f & (1L << FLAG_BELOW_SSF)) != 0;
        boolean belowMa20 = (f & (1L << FLAG_BELOW_MA20)) != 0;

        // ---------- 1、S_topBlock
        if (sTopBlock) {
            boolean strong = ssfBull && ma20Bull && t.ssf[s] > t.ma20[s];
            if (!strong) {
                return true;
            }
        }

        // ---------- ztFlag（打板）分支：v1 在此分支内 return false，不再走后续规则
        if (ztFlag) {
            if (limitDown) {
                return false;
            }
            if (t.close[s] < t.ssf[s]) {
                return true;
            }
            if (t.close[s] < t.ma5[s]) {
                return true;
            }
            if (t.close[s] < t.ma10[s]) {
                return true;
            }
            if (ssfBear || ma20Bear || highVolLongUpper) {
                return true;
            }
            if (t.devC_SSF[s] > (is20cm ? 40 : 35)) {
                return true;
            }
            if (t.devH_SSF[s] > (is20cm ? 45 : 40)) {
                return true;
            }
            return false;
        }

        // ---------- 2、破位
        boolean monthBear = !monthBull;
        if (monthBear && ma20Bear) {
            return true;
        }
        if (ma20Bear) {
            return true;
        }
        if (ssfBear) {
            return true;
        }
        if (highVolLongUpper && t.supShort[s] <= 5) {
            return true;
        }

        // ---------- 3、破位 + 跌停
        if (limitDown && ma5Bear && ma10Bear) {
            return true;
        }

        // ---------- 4、高抛
        if (t.devC_SSF[s] > (is20cm ? 35 : 30)) {
            return true;
        }
        if (t.devH_SSF[s] > (is20cm ? 40 : 35)) {
            return true;
        }

        // ---------- 5、止损
        if (avgCost > 0 && t.close[s] / avgCost < 0.95) {
            return belowSsf || ma5Bear || belowMa20;
        }

        return false;
    }

}

package com.bebopze.tdx.quant.common.tdxfun;

import com.bebopze.tdx.quant.common.domain.dto.fun.MidAdjustResult;
import com.bebopze.tdx.quant.common.util.NumUtil;
import com.google.common.collect.Lists;
import lombok.extern.slf4j.Slf4j;

import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static com.bebopze.tdx.quant.common.tdxfun.TdxFun.*;
import static com.bebopze.tdx.quant.common.tdxfun.TdxFun.EMA;
import static com.bebopze.tdx.quant.common.util.BoolUtil.bool2Int;


/**
 * 通达信 - 扩展指标（自定义指标）                           Java实现
 *
 * @author: bebopze
 * @date: 2025/5/17
 */
@Slf4j
public class TdxExtFun {


    // -----------------------------------------------------------------------------------------------------------------
    //                                                  周期转换 指标
    // -----------------------------------------------------------------------------------------------------------------


//    public static List<KlineAggregator.PeriodDTO> toWeek(String[] date, double[] value) {
//        return KlineAggregator.toWeekly(date, value);
//        // List<MonthlyBullSignal.KlineBar> weeklyBarList = MonthlyBullSignal.aggregateToWeekly(dailyKlines);
//    }
//
//    public static List<KlineAggregator.PeriodDTO> toMonth(String[] date, double[] value) {
//        return KlineAggregator.toMonthly(date, value);
//        // List<MonthlyBullSignal.KlineBar> monthlyBarList = MonthlyBullSignal.aggregateToMonthly(dailyKlines);
//    }


    // -----------------------------------------------------------------------------------------------------------------
    //                                                  简单指标
    // -----------------------------------------------------------------------------------------------------------------


    // -----------------------------------------------------------------------------------------------------------------
    //                                                      MA
    // -----------------------------------------------------------------------------------------------------------------


    public static boolean[] 上MA(double[] close, int N) {
        int len = close.length;
        boolean[] result = new boolean[len];


        // MA20
        double[] MA20 = MA(close, N);


        for (int i = 0; i < len; i++) {
            result[i] = close[i] >= MA20[i];
        }


        return result;
    }

    public static boolean[] 下MA(double[] close, int N) {
        int len = close.length;
        boolean[] result = new boolean[len];


        // MA20
        double[] MA20 = MA(close, N);


        for (int i = 0; i < len; i++) {
            result[i] = close[i] < MA20[i];
        }


        return result;
    }


    public static boolean[] MA向上(double[] close, int N) {
        int len = close.length;
        boolean[] result = new boolean[len];


        // MA20
        double[] MA20 = MA(close, N);


        for (int i = 0; i < len; i++) {
            if (i == 0) {
                result[i] = false;
            } else {
                result[i] = MA20[i] >= MA20[i - 1];
            }
        }


        return result;
    }


    public static boolean[] MA向下(double[] close, int N) {
        int len = close.length;
        boolean[] result = new boolean[len];


        // MA20
        double[] MA20 = MA(close, N);


        for (int i = 0; i < len; i++) {
            if (i == 0) {
                result[i] = false;
            } else {
                result[i] = MA20[i] < MA20[i - 1];
            }
        }

        return result;
    }


    public static boolean[] MA多(double[] close, int N) {
        return con_and(上MA(close, N), MA向上(close, N));
    }


    public static boolean[] MA空(double[] close, int N) {
        return con_and(下MA(close, N), MA向下(close, N));
    }


    // -----------------------------------------------------------------------------------------------------------------
    //                                                      SSF
    // -----------------------------------------------------------------------------------------------------------------


    public static boolean[] 上SSF(double[] close, double[] ssf) {
        int len = close.length;
        boolean[] result = new boolean[len];


        for (int i = 0; i < len; i++) {
            result[i] = close[i] >= ssf[i];
        }


        return result;
    }

    public static boolean[] 下SSF(double[] close, double[] ssf) {
        int len = close.length;
        boolean[] result = new boolean[len];


        for (int i = 0; i < len; i++) {
            result[i] = close[i] < ssf[i];
        }

        return result;
    }


    public static boolean[] SSF向上(double[] close, double[] ssf) {
        int len = close.length;
        boolean[] result = new boolean[len];


        for (int i = 0; i < len; i++) {
            if (i == 0) {
                result[i] = false;
            } else {
                result[i] = ssf[i] >= ssf[i - 1];
            }
        }

        return result;
    }

    public static boolean[] SSF向下(double[] close, double[] ssf) {
        int len = close.length;
        boolean[] result = new boolean[len];


        for (int i = 0; i < len; i++) {
            if (i == 0) {
                result[i] = false;
            } else {
                result[i] = ssf[i] < ssf[i - 1];
            }
        }

        return result;
    }


    public static boolean[] SSF多(double[] close, double[] ssf) {
        return con_and(上SSF(close, ssf), SSF向上(close, ssf));
    }


    public static boolean[] SSF空(double[] close, double[] ssf) {
        return con_and(下SSF(close, ssf), SSF向下(close, ssf));
    }


    public static double[] C_SSF_偏离率(double[] close, double[] ssf) {
        int n = close.length;
        double[] result = new double[n];


        for (int i = 0; i < n; i++) {
            result[i] = NumUtil.of((close[i] / ssf[i] - 1) * 100);
        }


        return result;
    }

    public static double[] C_MA_偏离率(double[] close, int N) {
        return H_MA_偏离率(close, close, N);
    }


    public static double[] H_MA_偏离率(double[] high, double[] close, int N) {
        int n = close.length;
        double[] result = new double[n];


        double[] MA = MA(close, N);


        for (int i = 0; i < n; i++) {
            result[i] = NumUtil.of((high[i] / MA[i] - 1) * 100);
        }


        return result;
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 结果合并   -   AND
     *
     * @param arr_list
     * @return
     */
    public static boolean[] con_and(boolean[]... arr_list) {
        int len = arr_list[0].length;
        boolean[] result = new boolean[len];


        for (int i = 0; i < len; i++) {
            boolean acc = true;
            for (boolean[] arr : arr_list) {
                acc = arr[i];
                if (!acc) break;
            }
            result[i] = acc;
        }


        return result;
    }

    /**
     * 结果合并   -   OR
     *
     * @param arr_list
     * @return
     */
    public static boolean[] con_or(boolean[]... arr_list) {
        int len = arr_list[0].length;
        boolean[] result = new boolean[len];


        for (int i = 0; i < len; i++) {
            boolean acc = false;
            for (boolean[] arr : arr_list) {
                acc = arr[i];
                if (acc) break;
            }
            result[i] = acc;
        }


        return result;
    }


    /**
     * 结果合并   -   求和 -> 比较
     *
     * @param N        sum >= N
     * @param arr_list
     * @return
     */
    public static boolean[] con_sumCompare(int N, boolean[]... arr_list) {
        int len = arr_list[0].length;
        boolean[] result = new boolean[len];


        for (int i = 0; i < len; i++) {

            int count = 0;
            boolean acc = false;

            for (boolean[] arr : arr_list) {
                count += bool2Int(arr[i]);
                if (count >= N) {
                    acc = true;
                    break;
                }
            }

            result[i] = acc;
        }

        return result;
    }


    // -----------------------------------------------------------------------------------------------------------------
    //                                                  基础指标
    // -----------------------------------------------------------------------------------------------------------------


    /**
     * SSF 指标                          ->   已验证 ✅
     *
     *
     * N = 3, M = 21
     * ------------------------------
     * X1 = |C - REF(C, 11)|
     * X2 = SUM(|C - REF(C,1)|, 11)
     * X3 = |X1 / X2|
     * X4 = X3*(2/N - 2/M) + 2/M
     * X5 = X4^2
     * SSF = EMA( DMA(C, X5), 2 )
     */
    public static double[] SSF(double[] close) {
        int len = close.length;
        int N = 3, M = 21;

        // X1: |C - REF(C,11)|
        double[] ref11 = REF(close, 11);
        double[] x1 = new double[len];
        for (int i = 0; i < len; i++) {
            x1[i] = Math.abs(close[i] - ref11[i]);
        }

        // X2: SUM(|C - REF(C,1)|, 11)
        double[] ref1 = REF(close, 1);
        double[] absDiff1 = new double[len];
        for (int i = 0; i < len; i++) {
            absDiff1[i] = Math.abs(close[i] - ref1[i]);
        }
        double[] x2 = SUM(absDiff1, 11);

        // X3: |X1 / X2|
        double[] x3 = new double[len];
        for (int i = 0; i < len; i++) {
            x3[i] = Math.abs(x2[i] != 0 ? x1[i] / x2[i] : 0.0);
        }

        // X4: X3*(2/N - 2/M) + 2/M
        double factor1 = 2.0 / N - 2.0 / M;
        double factor2 = 2.0 / M;
        double[] x4 = new double[len];
        for (int i = 0; i < len; i++) {
            x4[i] = x3[i] * factor1 + factor2;
        }

        // X5: X4^2
        double[] x5 = new double[len];
        for (int i = 0; i < len; i++) {
            x5[i] = x4[i] * x4[i];
        }

        // SSF = EMA(DMA(C, X5), 2)
        double[] dmaC = DMA(close, x5);         // 先动态移动平均，平滑因子序列为 X5
        double[] ssf = EMA(dmaC, 2);         // 再对结果做 2 周期指数平滑

        return ssf;
    }


    /**
     * 中期涨幅N                          ->   已验证 ✅
     *
     * @param high
     * @param low
     * @param close
     * @param N
     * @return
     */
    public static double[] 中期涨幅N(double[] high, double[] low, double[] close, int N) {
        int len = close.length;


        // L_DAY :   BARSLAST(MA空)  +  NL_DAY
        int[] L_DAY = BARSLAST(MA空(close, N));


        for (int i = 0; i < L_DAY.length; i++) {
            // + NL_DAY （ 10~20 ）
            L_DAY[i] += 15;
        }
        // log.debug("中期涨幅N     >>>     L_DAY : {}", JSON.toJSONString(L_DAY));


        // _L    :   LLV(L,   L_DAY)
        double[] L = LLV(low, L_DAY);


        // 中期涨幅 :   IF(上MA || MA向上,           H / _L  *100 -100,     0)

        boolean[] 上MA = 上MA(close, N);
        boolean[] MA向上 = MA向上(close, N);


        double[] 中期涨幅 = new double[len];
        for (int i = 0; i < L.length; i++) {
            if (Double.isNaN(L[i]) || L[i] == 0) continue;
            中期涨幅[i] = (上MA[i] || MA向上[i]) ? (high[i] / L[i] - 1) * 100.00f : 0.0;
        }
        // log.debug("中期涨幅N     >>>     中期涨幅 : {}", 中期涨幅);


        return 中期涨幅;
    }


    /**
     * 中期调整 指标计算                          ->   已验证 ✅
     *
     *
     * ————————————————————————————————————————————————————————
     * N : IF(MA多(100),   100,   200)       NODRAW;
     *
     * _H    : HHV(H, N);
     * H_DAY : HHVBARS(H, N) + 1;
     *
     * _L    : LLV(L, H_DAY);
     * L_DAY : LLVBARS(L, H_DAY) + 1;
     *
     * 调整幅度  : _L / _H * 100 - 100;
     * 调整天数  : H_DAY - L_DAY;
     *
     * 调整幅度2 : L / _H * 100 - 100;
     * 调整天数2 : H_DAY - 1;
     * ————————————————————————————————————————————————————————
     *
     * @param high  最高价 H
     * @param low   最低价 L
     * @param close 收盘价（用于 MA多）
     */
    public static MidAdjustResult 中期调整(double[] high, double[] low, double[] close) {

        int len = close.length;


        // ================= 1. 计算 N =================
        boolean[] MA多100 = MA多(close, 100);


        // N仅有2个值：100/200
        int[] N = new int[len];
        for (int i = 0; i < len; i++) {
            N[i] = MA多100[i] ? 100 : 200;
        }


        // ================= 2. _H / H_DAY =================
        double[] _H = HHV(high, N);


        // H_DAY : HHVBARS(H, N) + 1;
        int[] H_DAY_N100 = HHVBARS(high, 100);
        int[] H_DAY_N200 = HHVBARS(high, 200);

        int[] H_DAY = new int[len];
        for (int i = 0; i < len; i++) {
            int n = N[i];
            if (n == 100) {
                H_DAY[i] = H_DAY_N100[i] + 1;
            } else if (n == 200) {
                H_DAY[i] = H_DAY_N200[i] + 1;
            }
        }


        // ================= 3. _L / L_DAY =================
        double[] _L = LLV(low, H_DAY);

        // L_DAY : LLVBARS(L, H_DAY) + 1;
        int[] L_DAY = LLVBARS(low, H_DAY);
        for (int i = 0; i < len; i++) {
            L_DAY[i] += 1;
        }


        // ================= 4. 调整幅度 / 天数 =================
        double[] adjustPct1 = new double[len];
        int[] adjustDays1 = new int[len];

        double[] adjustPct2 = new double[len];
        int[] adjustDays2 = new int[len];

        Arrays.fill(adjustPct1, Double.NaN);
        Arrays.fill(adjustPct2, Double.NaN);

        for (int i = 0; i < len; i++) {

            if (!Double.isNaN(_H[i]) && !Double.isNaN(_L[i]) && _H[i] != 0) {
                adjustPct1[i] = _L[i] / _H[i] * 100 - 100;
            }

            adjustDays1[i] = H_DAY[i] - L_DAY[i];

            if (!Double.isNaN(_H[i]) && _H[i] != 0) {
                adjustPct2[i] = low[i] / _H[i] * 100 - 100;
            }

            adjustDays2[i] = H_DAY[i] - 1;
        }


        // ================= 5. 封装结果 =================
        MidAdjustResult r = new MidAdjustResult();
        r.H = _H;
        r.H_DAY = H_DAY;
        r.L = _L;
        r.L_DAY = L_DAY;
        r.adjustPct1 = adjustPct1;
        r.adjustDays1 = adjustDays1;
        r.adjustPct2 = adjustPct2;
        r.adjustDays2 = adjustDays2;


        return r;
    }


    /**
     * 高位 - 爆量/上影/大阴
     *
     * @param high
     * @param low
     * @param close
     * @param amo
     * @param is20CM
     * @param date
     * @return
     */
    public static boolean[] 高位爆量上影大阴(double[] high,
                                             double[] low,
                                             double[] close,
                                             double[] amo,
                                             boolean is20CM,

                                             LocalDate[] date) {


        int len = close.length;
        boolean[] result = new boolean[len];


        // { ------------------ 高位爆量 }
        //
        // AMO_MA5  :=  MA(AMO, 5);
        // AMO_MA10 :=  MA(AMO,10);
        // 上影大阴 :=  上影大阴.上影大阴;
        //
        //
        // 高位爆量_1 :=  AMO/AMO_MA5>=1.9   AND   AMO/AMO_MA10>=2.1;
        //
        // 高位爆量_2 :=  NOT(高位爆量_1)    AND   AMO / REF( HHV(AMO,10) ,1) >= 1.35     {AND     AMO_亿>=10};
        //
        //
        //
        // 高位爆量上影 :=  (倍  AND  (高位爆量_1  ||  高位爆量_2   ||   上影大阴)  )   ||   (中期涨幅>100 AND 上影大阴  AND  高位爆量_1)       NODRAW;


        // 高位
        double[] 中期涨幅 = 中期涨幅N(high, low, close, 20);

        // 爆量
        boolean[] 爆量 = 爆量(amo);

        // 上影大阴
        boolean[] 上影大阴 = 上影大阴(high, low, close, is20CM);


        for (int i = 0; i < len; i++) {

//            if (date[i].isAfter(LocalDate.of(2020, 7, 10))) {
//                log.debug("------- date : {} , 中期涨幅 : {}", date[i], 中期涨幅[i]);
//                int x = 0;
//            }


            // 高位
            // boolean 高位 = is20CM ? 中期涨幅[i] >= 115 : 中期涨幅[i] >= 85;
            double 中期涨幅_H5 = max(中期涨幅, i, 5);
            boolean 高位1 = is20CM ? 中期涨幅_H5 >= 115 : 中期涨幅_H5 >= 85;
            boolean 高位2 = is20CM ? 中期涨幅_H5 >= 95 : 中期涨幅_H5 >= 75;
            boolean 高位3 = is20CM ? 中期涨幅_H5 >= 90 : 中期涨幅_H5 >= 70;


            // 高位- 爆量/上影/大阴
            boolean b1 = 高位1 && (爆量[i] || 上影大阴[i]);     // 强势卖[强]   ->   高位 - 爆量（大涨）
            boolean b2 = 高位2 && 上影大阴[i];                 // 左侧卖[中]   ->   高位 - 长上影/大阴线
            boolean b3 = 高位3 && 爆量[i] && 上影大阴[i];       // 右侧卖[弱]   ->  "高位" - 爆量 + 上影大阴（主力  ->  提前[做盘失败]  清仓式 跑路）


            result[i] = b1 || b2 || b3;


//            if (高位 && i > 2000) {
//                log.debug("高位爆量上影大阴     >>>     idx : {} , date : {} , 高位 : {} , 中期涨幅 : {} , 爆量 : {} , 上影大阴 : {} , result : {}", i, date[i], 高位, 中期涨幅[i], 爆量[i], 上影大阴[i], result[i]);
//                int x = 1;
//            }
        }

        return result;
    }


    /**
     * 是否涨停                          ->   已验证 ✅
     *
     * @param close
     * @param changePctLimit
     * @return
     */
    public static boolean[] 涨停(double[] close, Integer changePctLimit) {
        int len = close.length;
        boolean[] result = new boolean[len];


        // double changeLimit = changePctLimit * 0.98 * 0.01;   // 涨跌停（%）：9.8% / 19.8% / 29.8%


        for (int i = 1; i < len; i++) {
            // result[i] = close[i] >= close[i - 1] * (1 + changeLimit);


            double zt_price = close[i - 1] * (1 + changePctLimit * 0.01);
            double aStock__zt_price = NumUtil.of(zt_price, 2, RoundingMode.HALF_UP);   // A股 涨跌停价格（规则：保留2位小数 -> 四舍五入）

            result[i] = close[i] >= aStock__zt_price;
        }

        return result;
    }

    /**
     * 是否跌停                          ->   已验证 ✅
     *
     * @param close
     * @param changePctLimit
     * @return
     */
    public static boolean[] 跌停(double[] close, Integer changePctLimit) {
        int len = close.length;
        boolean[] result = new boolean[len];


        // double changeLimit = changePctLimit * 0.998 * 0.01;   // 涨跌停（%）：9.98% / 19.98% / 29.98%


        for (int i = 1; i < len; i++) {
            // result[i] = close[i] <= close[i - 1] * (1 - changeLimit);


            double dt_price = close[i - 1] * (1 - changePctLimit * 0.01);
            double aStock__dt_price = NumUtil.of(dt_price, 2, RoundingMode.HALF_UP);   // A股 涨跌停价格（规则：保留2位小数 -> 四舍五入）

            result[i] = close[i] <= aStock__dt_price;
        }

        return result;
    }


    /**
     * 放量                          ->   0-未放量；1-倍量；2-爆量；3-天量
     *
     * <pre>
     * 涨停       : 涨停.涨停;
     * 一字板     : 一字板.一字板;
     *
     * _AMO       : IF(一字板, AMO*5, IF(涨停, AMO*1.5, AMO));
     *
     * _AMO_MA5_比率  : _AMO / MA(AMO, 5);
     * _AMO_MA10_比率 : _AMO / MA(AMO,10);
     * _AMO_MA50_比率 : _AMO / MA(AMO,50);
     *
     * _倍量 : _AMO_MA5_比率>1.2 AND _AMO_MA10_比率>1.5 AND _AMO_MA50_比率>3;
     *
     * 启动_距今 : BARSLAST(REF(_倍量,1)=0 AND _倍量=1) + 1;
     *
     * AMO_MA5_比率  : _AMO / REF(MA(AMO, 5), 启动_距今);
     * AMO_MA10_比率 : _AMO / REF(MA(AMO,10), 启动_距今);
     * AMO_MA50_比率 : _AMO / REF(MA(AMO,50), 启动_距今);
     *
     * 倍量 : AMO_MA5_比率>1.2 AND AMO_MA10_比率>1.5 AND AMO_MA50_比率>3;
     * 爆量 : AMO_MA5_比率>1.3 AND AMO_MA10_比率>1.7 AND AMO_MA50_比率>4;
     * 天量 : AMO_MA5_比率>2   AND AMO_MA10_比率>3   AND AMO_MA50_比率>10;
     * </pre>
     *
     * @param open  开盘价
     * @param high  最高价
     * @param low   最低价
     * @param close 收盘价
     * @param amo   成交额（原始 AMO）
     * @param 涨停    是否涨停（现有 StockFun.涨停() 口径）
     * @return 放量等级（0/1/2/3）
     */
    public static int[] 放量(double[] open,
                             double[] high,
                             double[] low,
                             double[] close,
                             double[] amo,
                             boolean[] 涨停) {


        int len = amo.length;
        int[] result = new int[len];
        if (len == 0) {
            return result;
        }


        // 一字板 := 涨停 AND O==H==L==C
        boolean[] 一字板 = new boolean[len];
        for (int i = 0; i < len; i++) {
            一字板[i] = 涨停[i] && open[i] == high[i] && high[i] == low[i] && low[i] == close[i];
        }


        // _AMO := IF(一字板, AMO*5, IF(涨停, AMO*1.5, AMO))
        // 注意：MA 的分母仍使用原始 AMO
        double[] _AMO = new double[len];
        for (int i = 0; i < len; i++) {
            _AMO[i] = amo[i] * (一字板[i] ? 5 : (涨停[i] ? 1.5 : 1));
        }


        double[] MA5 = MA(amo, 5);
        double[] MA10 = MA(amo, 10);
        double[] MA50 = MA(amo, 50);


        // _倍量 := _AMO/MA(AMO,5)>1.2 AND _AMO/MA(AMO,10)>1.5 AND _AMO/MA(AMO,50)>3
        boolean[] _倍量 = new boolean[len];
        for (int i = 0; i < len; i++) {
            _倍量[i] = _AMO[i] / MA5[i] > 1.2
                    && _AMO[i] / MA10[i] > 1.5
                    && _AMO[i] / MA50[i] > 3;
        }


        // REF(_倍量,1)=0 AND _倍量=1
        // TdxFun.REF 入参为 double 序列，boolean 先转 0/1
        double[] 倍量_01 = new double[len];
        for (int i = 0; i < len; i++) {
            倍量_01[i] = _倍量[i] ? 1 : 0;
        }
        double[] 前一日_倍量 = REF(倍量_01, 1);

        boolean[] 启动 = new boolean[len];
        for (int i = 0; i < len; i++) {
            启动[i] = 前一日_倍量[i] == 0 && _倍量[i];
        }


        // 启动_距今 := BARSLAST(REF(_倍量,1)=0 AND _倍量=1) + 1
        int[] 启动_距今 = BARSLAST(启动);
        for (int i = 0; i < len; i++) {
            启动_距今[i] = 启动_距今[i] + 1;
        }


        for (int i = 0; i < len; i++) {
            // REF(MA(AMO,N), 启动_距今)：偏移量为变量，按启动_距今取历史 MA
            int 基准_idx = i - 启动_距今[i];
            if (基准_idx < 0) {
                continue;
            }

            double MA5_基准 = MA5[基准_idx];
            double MA10_基准 = MA10[基准_idx];
            double MA50_基准 = MA50[基准_idx];

            // MA 不足 N 根为 NaN；分母无效时当天不成立
            if (!(MA5_基准 > 0 && MA10_基准 > 0 && MA50_基准 > 0)) {
                continue;
            }


            double r5 = _AMO[i] / MA5_基准;
            double r10 = _AMO[i] / MA10_基准;
            double r50 = _AMO[i] / MA50_基准;


            // 1-倍量；2-爆量；3-天量（取最高档）
            if (r5 > 2 && r10 > 3 && r50 > 10) {
                result[i] = 3;
            } else if (r5 > 1.3 && r10 > 1.7 && r50 > 4) {
                result[i] = 2;
            } else if (r5 > 1.2 && r10 > 1.5 && r50 > 3) {
                result[i] = 1;
            }
        }


        return result;
    }


    /**
     * 近N日   最大值
     *
     * @param arr 序列
     * @param idx 当日 - idx
     * @param N   近N日
     * @return
     */
    private static double max(double[] arr, int idx, int N) {
        int len = arr.length;
        double max = 0;

        for (int i = 0; i < N; i++) {

            int _idx = idx - i;
            if (_idx >= 0 && _idx < len) {

                double v = arr[_idx];
                max = Math.max(max, v);
            }
        }

        return max;
    }


    /**
     * N日涨幅：C/REF(C, N)  *100-100                          ->   已验证 ✅
     *
     *
     * -   用于计算 RPS   原始指标               ==>          EXTRS : C/REF(C,N) -1;（陶博士）
     *
     *
     * -
     *
     * @param close 收盘价序列
     * @param N     周期天数
     * @return 与原序列等长的数组，第 i 位为 (close[i] / close[i - N])  *100-100
     */
    public static double[] changePct(double[] close, int N) {
        int len = close.length;
        double[] ref = REF(close, N);
        double[] pct = new double[len];
        for (int i = 0; i < len; i++) {
            if (Double.isNaN(ref[i]) || ref[i] == 0) {
                pct[i] = Double.NaN;  // 无法计算或除以0时返回 NaN
            } else {
                pct[i] = (close[i] / ref[i] - 1) * 100.0;
                // pct[i] = close[i] / ref[i] * 100.0 - 100.0;
            }
        }
        return pct;
    }


    // -----------------------------------------------------------------------------------------------------------------
    //                                                  高级指标
    // -----------------------------------------------------------------------------------------------------------------


    /**
     * N日新高                                       - isNDaysHigh
     *
     * @param high 原始序列（如 最高价序列）
     * @param N    周期天数
     * @return 布尔数组，第 i 位为 true 时表示 high[i] 刚好等于过去 N 期（含当期）的最高值
     */
    public static boolean[] N日新高(double[] high, int N) {
        double[] hhv = HHV(high, N);

        int len = high.length;
        boolean[] signal = new boolean[len];

        for (int i = 0; i < len; i++) {
            // 当期值等于 N 期内最高值，且不是 NaN 时视为新高
            signal[i] = !Double.isNaN(hhv[i]) && high[i] == hhv[i];
        }

        return signal;
    }

    /**
     * 历史新高
     *
     * @param high 原始序列（如 最高价序列）
     * @return 布尔数组，第 i 位为 true 时表示 high[i] 刚好等于过去 全期 的最高值
     */
    public static boolean[] 历史新高(double[] high) {
        double[] hhv = HHV2(high, high.length);

        int len = high.length;
        boolean[] signal = new boolean[len];

        // 上市100日（过滤 新股）
        for (int i = 100; i < len; i++) {
            // 当期值等于 N 期内最高值，且不是 NaN 时视为新高
            signal[i] = high[i] == hhv[i];
        }

        return signal;
    }


    /**
     * 均线预萌出信号                         MAPreBreakout
     *
     *
     *
     * 通达信公式：
     *
     *
     * MA5   := MA(C, 5);
     * MA10  := MA(C,10);
     * MA20  := MA(C,20);
     * MA50  := IF(MA(C,50)=DRAWNULL,0,MA(C,50));
     * MA100 := IF(MA(C,100)=DRAWNULL,0,MA(C,100));
     * MA120 := IF(MA(C,120)=DRAWNULL,0,MA(C,120));
     * MA150 := IF(MA(C,150)=DRAWNULL,0,MA(C,150));
     * MA200 := IF(MA(C,200)=DRAWNULL,0,MA(C,200));
     *
     *
     * 预萌出1 :=
     * (C>=MA10 AND MA10>=MA20 AND MA20>=MA50 AND C>=MA100 AND C>=MA200)
     * AND
     * (MA10>=REF(MA10,1) AND MA20>=REF(MA20,1) AND MA50>=REF(MA50,1))
     * AND
     * (MA100>=REF(MA100,1) || MA200>=REF(MA200,1));
     *
     *
     * 预萌出2 :=
     * MA多(5) AND MA多(10) AND MA多(20) AND MA多(50) AND MA多(100) AND MA多(200)
     * AND
     * (MA50≥MA100 AND MA100≥MA200);
     *
     *
     * 均线预萌出 :=  预萌出1 || 预萌出2;
     */
    public static boolean[] 均线预萌出(double[] close) {
        int len = close.length;


        // 计算各条均线
        double[] MA5 = MA(close, 5);
        double[] MA10 = MA(close, 10);
        double[] MA20 = MA(close, 20);
        double[] MA50 = MA(close, 50);
        double[] MA100 = MA(close, 100);
        double[] MA200 = MA(close, 200);

        // 将不足周期时的 NaN 置为 0（对应 DRAWNULL）
        MA50 = Arrays.stream(MA50).map(v -> Double.isNaN(v) ? 0.0 : v).toArray();
        MA100 = Arrays.stream(MA100).map(v -> Double.isNaN(v) ? 0.0 : v).toArray();
        MA200 = Arrays.stream(MA200).map(v -> Double.isNaN(v) ? 0.0 : v).toArray();

        // 准备上一期均线
        double[] MA5_1 = REF(MA5, 1);
        double[] MA10_1 = REF(MA10, 1);
        double[] MA20_1 = REF(MA20, 1);
        double[] MA50_1 = REF(MA50, 1);
        double[] MA100_1 = REF(MA100, 1);
        double[] MA200_1 = REF(MA200, 1);


        boolean[] result = new boolean[len];
        for (int i = 0; i < len; i++) {

            // 预萌出1 条件
            boolean cond1 =
                    close[i] >= MA10[i]
                            && MA10[i] >= MA20[i]
                            && MA20[i] >= MA50[i]
                            && close[i] >= MA100[i]
                            && close[i] >= MA200[i]
                            && MA10[i] >= MA10_1[i]
                            && MA20[i] >= MA20_1[i]
                            && MA50[i] >= MA50_1[i]
                            && (MA100[i] >= MA100_1[i] || MA200[i] >= MA200_1[i]);


            // 预萌出2 条件：MA多(N) 定义为 close>=MA(N) 且 MA(N)>=REF(MA(N),1)
            boolean ma5Up = close[i] >= MA5[i] && MA5[i] >= MA5_1[i];
            boolean ma10Up = close[i] >= MA10[i] && MA10[i] >= MA10_1[i];
            boolean ma20Up = close[i] >= MA20[i] && MA20[i] >= MA20_1[i];
            boolean ma50Up = close[i] >= MA50[i] && MA50[i] >= MA50_1[i];
            boolean ma100Up = close[i] >= MA100[i] && MA100[i] >= MA100_1[i];
            boolean ma200Up = close[i] >= MA200[i] && MA200[i] >= MA200_1[i];

            // 大均线多头排列：MA50 ≥ MA100 ≥ MA200
            boolean bigMaBull =
                    MA50[i] >= MA100[i]
                            && MA100[i] >= MA200[i];

            boolean cond2 = ma5Up && ma10Up && ma20Up && ma50Up && ma100Up && ma200Up && bigMaBull;


            result[i] = cond1 || cond2;
        }


        return result;
    }


    /**
     * 均线萌出（多头排列 且 各均线向上）       - MABreakout
     *
     * @param close 收盘价序列
     * @return 每个周期是否满足均线萌出
     */
    public static boolean[] 均线萌出(double[] close) {
        int len = close.length;


        // 计算各周期均线
        double[] MA10 = MA(close, 10);
        double[] MA20 = MA(close, 20);
        double[] MA50 = MA(close, 50);
        double[] MA100 = MA(close, 100);
        double[] MA200 = MA(close, 200);

        // 将 NaN（不足周期时产生）替换为 0
        MA50 = Arrays.stream(MA50).map(v -> Double.isNaN(v) ? 0.0 : v).toArray();
        MA100 = Arrays.stream(MA100).map(v -> Double.isNaN(v) ? 0.0 : v).toArray();
        MA200 = Arrays.stream(MA200).map(v -> Double.isNaN(v) ? 0.0 : v).toArray();


        boolean[] result = new boolean[len];
        for (int i = 0; i < len; i++) {

            boolean bullOrder = close[i] >= MA10[i]
                    && MA10[i] >= MA20[i]
                    && MA20[i] >= MA50[i]
                    && MA50[i] >= MA100[i]
                    && MA50[i] >= MA200[i];

            boolean maUp = i > 0
                    && MA10[i] >= MA10[i - 1]
                    && MA20[i] >= MA20[i - 1]
                    && MA50[i] >= MA50[i - 1]
                    && MA100[i] >= MA100[i - 1]
                    && MA200[i] >= MA200[i - 1];

            result[i] = bullOrder && maUp;
        }


        return result;
    }


    /**
     * 小均线多头       - SmallMABull
     *
     *
     * MA10 :=IF(MA(C, 10)=DRAWNULL, 0, MA(C, 10));
     * MA20 :=IF(MA(C, 20)=DRAWNULL, 0, MA(C, 20));
     * MA50 :=IF(MA(C, 50)=DRAWNULL, 0, MA(C, 50));
     * MA60 :=IF(MA(C, 60)=DRAWNULL, 0, MA(C, 60));
     * MA100:=IF(MA(C,100)=DRAWNULL, 0, MA(C,100));
     * MA200:=IF(MA(C,200)=DRAWNULL, 0, MA(C,200));
     *
     *
     *
     * 小均线多头 :   C>MA10 AND MA10>MA20 AND MA20>MA50     AND     MA10>MA100 AND MA10>MA200
     * AND       MA10>=REF(MA10,1)  AND  MA20>=REF(MA20,1)
     * AND   (   MA50>=REF(MA50,1)  ||  MA60>=REF(MA60,1)   )
     * AND   MA100>=REF(MA100,1)  AND  MA200>=REF(MA200,1)       COLORMAGENTA;
     *
     * @param close 收盘价序列
     * @return 每个周期是否满足小均线多头排列
     */
    public static boolean[] 小均线多头(double[] close) {
        int n = close.length;


        // 1. 计算原始各周期移动平均
        double[] MA10 = MA(close, 10);
        double[] MA20 = MA(close, 20);
        double[] MA50 = MA(close, 50);
        double[] MA60 = MA(close, 60);
        double[] MA100 = MA(close, 100);
        double[] MA200 = MA(close, 200);

        // 2. 将 NaN（周期不足）替换为 0
        MA10 = NaN_2_0(MA10);
        MA20 = NaN_2_0(MA20);
        MA50 = NaN_2_0(MA50);
        MA60 = NaN_2_0(MA60);
        MA100 = NaN_2_0(MA100);
        MA200 = NaN_2_0(MA200);

        // 3. 计算上一日同周期均线（REF）
        double[] MA10_1 = REF(MA10, 1);
        double[] MA20_1 = REF(MA20, 1);
        double[] MA50_1 = REF(MA50, 1);
        double[] MA60_1 = REF(MA60, 1);
        double[] MA100_1 = REF(MA100, 1);
        double[] MA200_1 = REF(MA200, 1);


        // 4. 遍历逐日判断
        boolean[] result = new boolean[n];


        for (int i = 1; i < n; i++) {
            result[i] = close[i] > MA10[i]
                    && MA10[i] > MA20[i]
                    && MA20[i] > MA50[i]
                    && MA10[i] >= MA100[i]
                    && MA10[i] >= MA200[i]
                    && MA10[i] >= MA10_1[i]
                    && MA20[i] >= MA20_1[i]
                    && (MA50[i] >= MA50_1[i] || MA60[i] >= MA60_1[i])
                    && MA100[i] >= MA100_1[i]
                    && MA200[i] >= MA200_1[i];
        }


        return result;
    }


    /**
     * MA5  :=IF(MA(C,  5)=DRAWNULL, 0, MA(C,  5));
     * MA10 :=IF(MA(C, 10)=DRAWNULL, 0, MA(C, 10));
     * MA20 :=IF(MA(C, 20)=DRAWNULL, 0, MA(C, 20));
     * MA50 :=IF(MA(C, 50)=DRAWNULL, 0, MA(C, 50));
     * MA60 :=IF(MA(C, 60)=DRAWNULL, 0, MA(C, 60));
     * MA100:=IF(MA(C,100)=DRAWNULL, 0, MA(C,100));
     * MA200:=IF(MA(C,200)=DRAWNULL, 0, MA(C,200));
     * MA250:=IF(MA(C,250)=DRAWNULL, 0, MA(C,250));
     *
     *
     *
     *
     *
     * 小均线多头1 :   C>{MA5 AND MA5>}MA10 AND MA10>MA20 AND MA20>MA50     AND     MA10>MA100 AND {MA10}C>MA200
     *
     *
     * AND   {MA5>=REF(MA5,1)  AND}  MA10>=REF(MA10,1)  AND  MA20>=REF(MA20,1)
     *
     * AND   (   MA50>=REF(MA50,1)  ||  MA60>=REF(MA60,1)   )
     *
     * AND   MA100>=REF(MA100,1)  AND  MA200>=REF(MA200,1)       COLORMAGENTA NODRAW;
     *
     *
     *
     * 小均线多头2 :   C>MA5 AND MA5>MA10 AND MA10>MA20
     *
     * AND     MA10>MA50 AND MA10>MA100     AND     C>MA200 AND C>MA250
     *
     *
     * AND   MA5>=REF(MA5,1)  AND  MA10>=REF(MA10,1)  AND  MA20>=REF(MA20,1)
     *
     * AND   (   MA50>=REF(MA50,1)  ||  MA60>=REF(MA60,1)   )
     *
     * AND   MA100>=REF(MA100,1)       COLORMAGENTA NODRAW;
     *
     *
     *
     * 小均线多头3 :   C>MA5 AND MA5>MA10 AND MA10>MA20
     *
     * AND    MA5>MA50 AND MA5>MA100     AND     C>MA200 AND C>MA250
     *
     *
     * AND   MA5>=REF(MA5,1)  AND  MA10>=REF(MA10,1)  AND  MA20>=REF(MA20,1)
     *
     * AND   (   MA50>=REF(MA50,1)  ||  MA60>=REF(MA60,1)   )
     *
     * AND   MA100>=REF(MA100,1)       COLORMAGENTA NODRAW;
     *
     *
     *
     *
     * 小均线多头 :     小均线多头1 || 小均线多头2 || 小均线多头3       COLORMAGENTA;
     *
     * @param close
     * @return
     */
    public static boolean[] 小均线多头_2(double[] close) {
        int n = close.length;

        // MA(C,N)=DRAWNULL -> 0
        double[] MA5 = NaN_2_0(MA(close, 5));
        double[] MA10 = NaN_2_0(MA(close, 10));
        double[] MA20 = NaN_2_0(MA(close, 20));
        double[] MA50 = NaN_2_0(MA(close, 50));
        double[] MA60 = NaN_2_0(MA(close, 60));
        double[] MA100 = NaN_2_0(MA(close, 100));
        double[] MA200 = NaN_2_0(MA(close, 200));
        double[] MA250 = NaN_2_0(MA(close, 250));

        // REF(X,1)
        double[] MA5_1 = REF(MA5, 1);
        double[] MA10_1 = REF(MA10, 1);
        double[] MA20_1 = REF(MA20, 1);
        double[] MA50_1 = REF(MA50, 1);
        double[] MA60_1 = REF(MA60, 1);
        double[] MA100_1 = REF(MA100, 1);
        double[] MA200_1 = REF(MA200, 1);

        boolean[] result = new boolean[n];

        for (int i = 1; i < n; i++) {
            boolean maUp_5_10_20 = MA5[i] >= MA5_1[i]
                    && MA10[i] >= MA10_1[i]
                    && MA20[i] >= MA20_1[i];
            boolean maUp_50_or_60 = MA50[i] >= MA50_1[i] || MA60[i] >= MA60_1[i];
            boolean maUp_100 = MA100[i] >= MA100_1[i];
            boolean maUp_200 = MA200[i] >= MA200_1[i];

            // 小均线多头1
            boolean cond1 = close[i] > MA10[i]
                    && MA10[i] > MA20[i]
                    && MA20[i] > MA50[i]
                    && MA10[i] > MA100[i]
                    && close[i] > MA200[i]
                    && MA10[i] >= MA10_1[i]
                    && MA20[i] >= MA20_1[i]
                    && maUp_50_or_60
                    && maUp_100
                    && maUp_200;

            // 小均线多头2
            boolean cond2 = close[i] > MA5[i]
                    && MA5[i] > MA10[i]
                    && MA10[i] > MA20[i]
                    && MA10[i] > MA50[i]
                    && MA10[i] > MA100[i]
                    && close[i] > MA200[i]
                    && close[i] > MA250[i]
                    && maUp_5_10_20
                    && maUp_50_or_60
                    && maUp_100;

            // 小均线多头3
            boolean cond3 = close[i] > MA5[i]
                    && MA5[i] > MA10[i]
                    && MA10[i] > MA20[i]
                    && MA5[i] > MA50[i]
                    && MA5[i] > MA100[i]
                    && close[i] > MA200[i]
                    && close[i] > MA250[i]
                    && maUp_5_10_20
                    && maUp_50_or_60
                    && maUp_100;

            // 小均线多头 = 小均线多头1 || 小均线多头2 || 小均线多头3
            result[i] = cond1 || cond2 || cond3;
        }

        return result;
    }


    /**
     * 计算“大均线多头”布尔序列                            - bigMaBull
     *
     *
     *
     * 通达信公式：
     *
     *
     * MA50 := IF(MA(C, 50)=DRAWNULL, 0, MA(C, 50));
     * MA60 := IF(MA(C, 60)=DRAWNULL, 0, MA(C, 60));
     * MA100:= IF(MA(C,100)=DRAWNULL, 0, MA(C,100));
     * MA120:= IF(MA(C,120)=DRAWNULL, 0, MA(C,120));
     * MA200:= IF(MA(C,200)=DRAWNULL, 0, MA(C,200));
     * MA250:= IF(MA(C,250)=DRAWNULL, 0, MA(C,250));
     *
     *
     *
     * 大均线多头 :=   (C > MA50 && MA50 > MA100 && MA100 > MA200 && MA50 >= REF(MA50,1) && MA100 >= REF(MA100,1) && MA200 >= REF(MA200,1))
     * ||   (C > MA60 && MA60 > MA100 && MA100 > MA200 && MA60 >= REF(MA60,1) && MA100 >= REF(MA100,1) && MA200 >= REF(MA200,1))
     * ||   (C > MA50 && MA50 > MA120 && MA120 > MA250 && MA50 >= REF(MA50,1) && MA120 >= REF(MA120,1) && MA250 >= REF(MA250,1))
     * ||   (C > MA60 && MA60 > MA120 && MA120 > MA250 && MA60 >= REF(MA60,1) && MA120 >= REF(MA120,1) && MA250 >= REF(MA250,1));
     *
     * @param close 日线收盘价数组
     * @return 与 close 等长的布尔数组，true 表示当日满足“大均线多头”
     */
    public static boolean[] 大均线多头(double[] close) {
        int n = close.length;


        // 1. 计算原始各周期移动平均
        double[] MA50 = MA(close, 50);
        double[] MA60 = MA(close, 60);
        double[] MA100 = MA(close, 100);
        double[] MA120 = MA(close, 120);
        double[] MA200 = MA(close, 200);
        double[] MA250 = MA(close, 250);

        // 2. 将 NaN（周期不足）替换为 0
        MA50 = NaN_2_0(MA50);
        MA60 = NaN_2_0(MA60);
        MA100 = NaN_2_0(MA100);
        MA120 = NaN_2_0(MA120);
        MA200 = NaN_2_0(MA200);
        MA250 = NaN_2_0(MA250);

        // 3. 计算上一日同周期均线（REF）
        double[] MA50_1 = REF(MA50, 1);
        double[] MA60_1 = REF(MA60, 1);
        double[] MA100_1 = REF(MA100, 1);
        double[] MA120_1 = REF(MA120, 1);
        double[] MA200_1 = REF(MA200, 1);
        double[] MA250_1 = REF(MA250, 1);


        // 4. 遍历逐日判断
        boolean[] result = new boolean[n];


        for (int i = 1; i < n; i++) {

            boolean cond1 = close[i] > MA50[i]
                    && MA50[i] > MA100[i]
                    && MA100[i] > MA200[i]
                    && MA50[i] >= MA50_1[i]
                    && MA100[i] >= MA100_1[i]
                    && MA200[i] >= MA200_1[i];

            boolean cond2 = close[i] > MA60[i]
                    && MA60[i] > MA100[i]
                    && MA100[i] > MA200[i]
                    && MA60[i] >= MA60_1[i]
                    && MA100[i] >= MA100_1[i]
                    && MA200[i] >= MA200_1[i];

            boolean cond3 = close[i] > MA50[i]
                    && MA50[i] > MA120[i]
                    && MA120[i] > MA250[i]
                    && MA50[i] >= MA50_1[i]
                    && MA120[i] >= MA120_1[i]
                    && MA250[i] >= MA250_1[i];

            boolean cond4 = close[i] > MA60[i]
                    && MA60[i] > MA120[i]
                    && MA120[i] > MA250[i]
                    && MA60[i] >= MA60_1[i]
                    && MA120[i] >= MA120_1[i]
                    && MA250[i] >= MA250_1[i];


            result[i] = cond1 || cond2 || cond3 || cond4;
        }


        return result;
    }


    /**
     * 均线大多头
     *
     *
     *
     * 通达信公式：
     *
     *
     * MA5  :=MA(C, 5);
     * MA10 :=MA(C,10);
     * MA20 :=MA(C,20);
     * MA50 :=IF(MA(C, 50)=DRAWNULL, 0, MA(C, 50));
     * MA100:=IF(MA(C,100)=DRAWNULL, 0, MA(C,100));
     * MA120:=IF(MA(C,120)=DRAWNULL, 0, MA(C,120));
     * MA150:=IF(MA(C,150)=DRAWNULL, 0, MA(C,150));
     * MA200:=IF(MA(C,200)=DRAWNULL, 0, MA(C,200));
     * MA250:=IF(MA(C,250)=DRAWNULL, 0, MA(C,250));
     *
     *
     *
     * 均线大多头 : ( C>=MA10 AND MA10>=MA20 AND MA20>=MA50 AND MA50>=MA100 AND MA100>=MA200 )
     *
     * AND        ( MA10>=REF(MA10,1) AND MA20>=REF(MA20,1) AND MA50>=REF(MA50,1) AND MA100>=REF(MA100,1) AND MA200>=REF(MA200,1) )     COLORRED;
     *
     * @param close
     * @return
     */
    public static boolean[] 均线大多头(double[] close) {
        int n = close.length;


        // 1. 计算原始各周期移动平均
        double[] MA10 = MA(close, 10);
        double[] MA20 = MA(close, 20);
        double[] MA50 = MA(close, 50);
        double[] MA100 = MA(close, 100);
        double[] MA200 = MA(close, 200);

        // 2. 将 NaN（周期不足）替换为 0
        MA10 = NaN_2_0(MA10);
        MA20 = NaN_2_0(MA20);
        MA50 = NaN_2_0(MA50);
        MA100 = NaN_2_0(MA100);
        MA200 = NaN_2_0(MA200);

        // // 3. 计算上一日同周期均线（REF）
        // double[] MA10_1 = REF(MA10, 1);
        // double[] MA20_1 = REF(MA20, 1);
        // double[] MA50_1 = REF(MA50, 1);
        // double[] MA100_1 = REF(MA100, 1);
        // double[] MA200_1 = REF(MA200, 1);


        // 4. 遍历逐日判断
        boolean[] result = new boolean[n];


        for (int i = 0; i < n; i++) {

            // 均线大多头 : ( C>=MA10 AND MA10>=MA20 AND MA20>=MA50 AND MA50>=MA100 AND MA100>=MA200 )
            //
            //  AND        ( MA10>=REF(MA10,1) AND MA20>=REF(MA20,1) AND MA50>=REF(MA50,1) AND MA100>=REF(MA100,1) AND MA200>=REF(MA200,1) )

            result[i] = i > 0
                    && close[i] >= MA10[i] && MA10[i] >= MA20[i] && MA20[i] >= MA50[i] && MA50[i] >= MA100[i] && MA100[i] >= MA200[i]
                    && MA10[i] >= MA10[i - 1] && MA20[i] >= MA20[i - 1] && MA50[i] >= MA50[i - 1] && MA100[i] >= MA100[i - 1] && MA200[i] >= MA200[i - 1];
        }


        return result;
    }


    /**
     * 均线极多头
     *
     *
     *
     * 通达信公式：
     *
     *
     * { ----------------------------------------------------------------------------------------------------------------------------- 均线X/Y  ->  均线多头排列 }
     * X1   :    ABS(C>MA5) + ABS(MA5>MA10) + ABS(MA10>MA20) + ABS(MA20>MA50) + ABS(MA50>MA60) + ABS(MA60>MA100)       NODRAW;
     *
     * X2_1 :=   MA100>MA120 AND MA120>MA200 AND MA200>MA250       NODRAW;
     * X2_2 :=   MA100>MA150 AND MA150>MA200 AND MA200>MA250       NODRAW;
     * X2   :    X2_1 || X2_2                                      NODRAW;
     *
     *
     *
     * Y    :    MA5>=REF(MA5,1) AND MA10>=REF(MA10,1) AND MA20>=REF(MA20,1) AND MA50>=REF(MA50,1) AND MA60>=REF(MA60,1)
     *
     * AND MA100>=REF(MA100,1) AND MA120>=REF(MA120,1) AND MA150>=REF(MA150,1) AND MA200>=REF(MA200,1) AND MA250>=REF(MA250,1)       NODRAW;
     *
     *
     *
     * 均线极多头_2   :   X1>=6 AND X2   AND   Y       COLORRED     DOTLINE;
     *
     *
     *
     * { ----------------------------------------------------------------------------------------------------------------------------- 均线Z  ->  均线间隔 }
     * 均线极多头 :     EVERY(均线极多头_2,   2)       AND       ( MA5/MA10>1.01  AND   MA10/MA20>1.01 AND MA20/MA50>1.03 )       COLORYELLOW;
     *
     * @param close
     * @return
     */
    public static boolean[] 均线极多头(double[] close) {
        int n = close.length;


        // 1. 计算原始各周期移动平均
        double[] MA5 = MA(close, 5);
        double[] MA10 = MA(close, 10);
        double[] MA20 = MA(close, 20);
        double[] MA50 = MA(close, 50);
        double[] MA60 = MA(close, 60);
        double[] MA100 = MA(close, 100);
        double[] MA120 = MA(close, 120);
        double[] MA150 = MA(close, 150);
        double[] MA200 = MA(close, 200);
        double[] MA250 = MA(close, 250);


        // // 2. 将 NaN（周期不足）替换为 0
        // MA5 = NaN_2_0(MA5);
        // MA10 = NaN_2_0(MA10);
        // MA20 = NaN_2_0(MA20);
        // MA50 = NaN_2_0(MA50);
        // MA60 = NaN_2_0(MA60);
        // MA100 = NaN_2_0(MA100);
        // MA120 = NaN_2_0(MA120);
        // MA150 = NaN_2_0(MA150);
        // MA200 = NaN_2_0(MA200);
        // MA250 = NaN_2_0(MA250);


        boolean[] X2 = new boolean[n];
        boolean[] Y = new boolean[n];
        boolean[] JDT_2 = new boolean[n];


        // 4. 遍历逐日判断
        boolean[] result = new boolean[n];


        for (int i = 0; i < n; i++) {


            // X1   :    ABS(C>MA5) + ABS(MA5>MA10) + ABS(MA10>MA20) + ABS(MA20>MA50) + ABS(MA50>MA60) + ABS(MA60>MA100)       NODRAW;

            int X1 = 0;
            if (!Double.isNaN(MA5[i]) && close[i] > MA5[i]) X1++;
            if (!Double.isNaN(MA10[i]) && MA5[i] > MA10[i]) X1++;
            if (!Double.isNaN(MA20[i]) && MA10[i] > MA20[i]) X1++;
            if (!Double.isNaN(MA50[i]) && MA20[i] > MA50[i]) X1++;
            if (!Double.isNaN(MA60[i]) && MA50[i] > MA60[i]) X1++;
            if (!Double.isNaN(MA100[i]) && MA60[i] > MA100[i]) X1++;


            // X2_1 :=   MA100>MA120 AND MA120>MA200 AND MA200>MA250       NODRAW;
            // X2_2 :=   MA100>MA150 AND MA150>MA200 AND MA200>MA250       NODRAW;
            // X2   :    X2_1 || X2_2                                      NODRAW;

            boolean X2_1 = (!Double.isNaN(MA250[i]) && MA100[i] > MA120[i] && MA120[i] > MA200[i] && MA200[i] > MA250[i]);
            boolean X2_2 = (!Double.isNaN(MA250[i]) && MA100[i] > MA150[i] && MA150[i] > MA200[i] && MA200[i] > MA250[i]);
            X2[i] = X2_1 || X2_2;


            // Y    :    MA5>=REF(MA5,1) AND MA10>=REF(MA10,1) AND MA20>=REF(MA20,1) AND MA50>=REF(MA50,1) AND MA60>=REF(MA60,1)
            //
            //          AND MA100>=REF(MA100,1) AND MA120>=REF(MA120,1) AND MA150>=REF(MA150,1) AND MA200>=REF(MA200,1) AND MA250>=REF(MA250,1)       NODRAW;

            Y[i] = (i > 0
                    && MA5[i] >= MA5[i - 1]
                    && MA10[i] >= MA10[i - 1]
                    && MA20[i] >= MA20[i - 1]
                    && MA50[i] >= MA50[i - 1]
                    && MA60[i] >= MA60[i - 1]
                    && MA100[i] >= MA100[i - 1]
                    && MA120[i] >= MA120[i - 1]
                    && MA150[i] >= MA150[i - 1]
                    && MA200[i] >= MA200[i - 1]
                    && MA250[i] >= MA250[i - 1]);


            // 均线极多头_2   :   X1>=6 AND X2   AND   Y       COLORRED     DOTLINE;
            JDT_2[i] = X1 >= 6 && X2[i] && Y[i];


            // 均线极多头 :     EVERY(均线极多头_2,   2)       AND       ( MA5/MA10>1.01  AND   MA10/MA20>1.01 AND MA20/MA50>1.03 )       COLORYELLOW;
            result[i] = i > 0

                    && JDT_2[i] && JDT_2[i - 1]

                    && MA5[i] / MA10[i] > 1.01
                    && MA10[i] / MA20[i] > 1.01
                    && MA20[i] / MA50[i] > 1.03;
        }


        return result;
    }


    /**
     * 大均线空头
     *
     *
     *
     * 通达信公式：
     *
     *
     * MA50_MA100跌幅  :   MA_MA跌幅( 50,100)     NODRAW;
     * MA100_MA200跌幅 :   MA_MA跌幅(100,200)     NODRAW;
     *
     * CON_0          :   MA50_MA100跌幅>3 || MA100_MA200跌幅>3       NODRAW;
     *
     *
     * 大均线空头 :       (CON_0)   AND (
     *
     * (        C<MA50 AND MA50<MA100 AND MA100<MA200     AND     MA50<REF(MA50,1) AND MA100<REF(MA100,1) AND MA200<REF(MA200,1)   )
     * ||   (   C<MA60 AND MA60<MA100 AND MA100<MA200     AND     MA60<REF(MA60,1) AND MA100<REF(MA100,1) AND MA200<REF(MA200,1)   )
     *
     *
     * ||   (   C<MA50 AND MA50<MA120 AND MA120<MA250     AND     MA50<REF(MA50,1) AND MA120<REF(MA120,1) AND MA250<REF(MA250,1)   )
     * ||   (   C<MA60 AND MA60<MA120 AND MA120<MA250     AND     MA60<REF(MA60,1) AND MA120<REF(MA120,1) AND MA250<REF(MA250,1)   )       )COLORCYAN;
     *
     * @param close
     * @return
     */
    public static boolean[] 大均线空头(double[] close) {
        int n = close.length;


        // 1. 计算原始各周期移动平均
        double[] MA50 = MA(close, 50);
        double[] MA60 = MA(close, 60);
        double[] MA100 = MA(close, 100);
        double[] MA120 = MA(close, 120);
        double[] MA200 = MA(close, 200);
        double[] MA250 = MA(close, 250);

        // 2. 将 NaN（周期不足）替换为 0
        MA50 = NaN_2_0(MA50);
        MA60 = NaN_2_0(MA60);
        MA100 = NaN_2_0(MA100);
        MA120 = NaN_2_0(MA120);
        MA200 = NaN_2_0(MA200);
        MA250 = NaN_2_0(MA250);

        // // 3. 计算上一日同周期均线（REF）
        // double[] MA50_1 = REF(MA50, 1);
        // double[] MA60_1 = REF(MA60, 1);
        // double[] MA100_1 = REF(MA100, 1);
        // double[] MA120_1 = REF(MA120, 1);
        // double[] MA200_1 = REF(MA200, 1);
        // double[] MA250_1 = REF(MA250, 1);


        // 4. 遍历逐日判断
        boolean[] result = new boolean[n];


        for (int i = 0; i < n; i++) {


            //  MA50_MA100跌幅 :   MA_MA跌幅( 50,100)     NODRAW;
            // MA100_MA200跌幅 :   MA_MA跌幅(100,200)     NODRAW;
            //
            // CON_0           :   MA50_MA100跌幅>3 || MA100_MA200跌幅>3       NODRAW;

            boolean con_0 = MA100[i] / MA50[i] >= 1.03 && MA200[i] / MA100[i] >= 1.03;


            //
            //
            // 大均线空头 :       (CON_0)   AND (
            //
            //               (   C<MA50 AND MA50<MA100 AND MA100<MA200     AND     MA50<REF(MA50,1) AND MA100<REF(MA100,1) AND MA200<REF(MA200,1)   )
            //          ||   (   C<MA60 AND MA60<MA100 AND MA100<MA200     AND     MA60<REF(MA60,1) AND MA100<REF(MA100,1) AND MA200<REF(MA200,1)   )
            //
            //
            //          ||   (   C<MA50 AND MA50<MA120 AND MA120<MA250     AND     MA50<REF(MA50,1) AND MA120<REF(MA120,1) AND MA250<REF(MA250,1)   )
            //          ||   (   C<MA60 AND MA60<MA120 AND MA120<MA250     AND     MA60<REF(MA60,1) AND MA120<REF(MA120,1) AND MA250<REF(MA250,1)   )       )COLORCYAN;


            result[i] = i > 0 && con_0 &&

                    (
                            (close[i] < MA50[i] && MA50[i] < MA100[i] && MA100[i] < MA200[i] && MA50[i] < MA50[i - 1] && MA100[i] < MA100[i - 1] && MA200[i] < MA200[i - 1])
                                    || (close[i] < MA60[i] && MA60[i] < MA100[i] && MA100[i] < MA200[i] && MA60[i] < MA60[i - 1] && MA100[i] < MA100[i - 1] && MA200[i] < MA200[i - 1])

                                    || (close[i] < MA50[i] && MA50[i] < MA120[i] && MA120[i] < MA250[i] && MA50[i] < MA50[i - 1] && MA120[i] < MA120[i - 1] && MA250[i] < MA250[i - 1])
                                    || (close[i] < MA60[i] && MA60[i] < MA120[i] && MA120[i] < MA250[i] && MA60[i] < MA60[i - 1] && MA120[i] < MA120[i - 1] && MA250[i] < MA250[i - 1])
                    );
        }


        return result;
    }


    /**
     * 均线大空头
     *
     *
     *
     * 通达信公式：
     *
     * 均线大空头 :   ( C<MA10 AND MA10<MA20 AND MA20<MA50 AND MA50<MA100 AND MA100<MA200 )
     *
     * AND            ( MA10<REF(MA10,1) AND MA20<REF(MA20,1) AND MA50<REF(MA50,1) AND MA100<REF(MA100,1) AND MA200<REF(MA200,1) )       COLORCYAN;
     *
     * @param close
     * @return
     */
    public static boolean[] 均线大空头(double[] close) {
        int n = close.length;


        // 1. 计算原始各周期移动平均
        double[] MA10 = MA(close, 10);
        double[] MA20 = MA(close, 20);
        double[] MA50 = MA(close, 50);
        double[] MA100 = MA(close, 100);
        double[] MA200 = MA(close, 200);

        // 2. 将 NaN（周期不足）替换为 0
        MA10 = NaN_2_0(MA10);
        MA20 = NaN_2_0(MA20);
        MA50 = NaN_2_0(MA50);
        MA100 = NaN_2_0(MA100);
        MA200 = NaN_2_0(MA200);

        // // 3. 计算上一日同周期均线（REF）
        // double[] MA50_1 = REF(MA50, 1);
        // double[] MA60_1 = REF(MA60, 1);
        // double[] MA100_1 = REF(MA100, 1);
        // double[] MA120_1 = REF(MA120, 1);
        // double[] MA200_1 = REF(MA200, 1);
        // double[] MA250_1 = REF(MA250, 1);


        // 4. 遍历逐日判断
        boolean[] result = new boolean[n];


        for (int i = 0; i < n; i++) {


            // 均线大空头 :   ( C<MA10 AND MA10<MA20 AND MA20<MA50 AND MA50<MA100 AND MA100<MA200 )
            //
            //    AND       ( MA10<REF(MA10,1) AND MA20<REF(MA20,1) AND MA50<REF(MA50,1) AND MA100<REF(MA100,1) AND MA200<REF(MA200,1) )       COLORCYAN;


            result[i] = i > 0 &&
                    close[i] < MA10[i] && MA10[i] < MA20[i] && MA20[i] < MA50[i] && MA50[i] < MA100[i] && MA100[i] < MA200[i]
                    && MA10[i] < MA10[i - 1] && MA20[i] < MA20[i - 1] && MA50[i] < MA50[i - 1] && MA100[i] < MA100[i - 1] && MA200[i] < MA200[i - 1];
        }


        return result;
    }


    public static int[] klineType(double[] close) {
        int n = close.length;
        int[] result = new int[n];


        for (int i = 0; i < n; i++) {

        }


        return result;
    }


    // -----------------------------------------------------------------------------------------------------------------
    //                                                  复杂指标
    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 月多
     *
     * @param date
     * @param open
     * @param high
     * @param low
     * @param close
     * @return
     */
    public static boolean[] 月多(LocalDate[] date, double[] open, double[] high, double[] low, double[] close) {

        List<MonthlyBullSignal.KlineBar> dailyKlines = Lists.newArrayList();
        for (int i = 0; i < date.length; i++) {
            MonthlyBullSignal.KlineBar klineBar = new MonthlyBullSignal.KlineBar(date[i], open[i], high[i], low[i], close[i]);
            dailyKlines.add(klineBar);
        }


        // return MonthlyBullSignal.computeMonthlyBull(dailyKlines);
        return MonthlyBullSignal2.computeMonthlyBull(dailyKlines);
    }


    public static boolean[] 口袋支点(double[] open,
                                     double[] high,
                                     double[] low,
                                     double[] close,
                                     double[] amo,
                                     double[] MA10,
                                     double[] MA20,
                                     double[] MA50,
                                     double[] MA100,
                                     double[] MA120,
                                     double[] MA200,
                                     double[] MA250,
                                     double[] SAR,
                                     MidAdjustResult 中期调整,
                                     boolean[] RPS红,
                                     boolean[] 均线预萌出,
                                     boolean[] N60日新高,
                                     double[] 中期涨幅N20,
                                     boolean[] 上影大阴) {


        int n = close.length;


        // -------------------------------------------------------------------------------------------------------------


        double[] C_H10 = HHV(close, 10);

        double[] AMO_H10 = HHV(amo, 10);
        double[] AMO_MA10 = MA(amo, 10);


        double[][] MACD_arr = MACD(close);
        double[] DIF = MACD_arr[0];
        double[] DEA = MACD_arr[1];
        double[] MACD = MACD_arr[2];

        double[] MACD_H5 = HHV(MACD, 5);
        double[] MACD_H10 = HHV(MACD, 10);


        // ---------------

        int[] 中期调整天数 = 中期调整.adjustDays1;
        int[] 中期调整天数2 = 中期调整.adjustDays2;


        boolean[] result__中期天数_大于10 = new boolean[n];
        boolean[] result__中期天数2_大于20 = new boolean[n];
        for (int i = 0; i < n; i++) {
            result__中期天数_大于10[i] = 中期调整天数[i] > 10;
            result__中期天数2_大于20[i] = 中期调整天数2[i] > 20;
        }

        int[] BARSLAST__中期天数_大于10 = BARSLAST(result__中期天数_大于10);
        int[] BARSLAST__中期天数2_大于20 = BARSLAST(result__中期天数2_大于20);


        // ---------------
        boolean[] result__C_大于MA250 = new boolean[n];
        boolean[] result__C_大于MA200 = new boolean[n];
        for (int i = 0; i < n; i++) {
            result__C_大于MA250[i] = close[i] > MA250[i];
            result__C_大于MA200[i] = close[i] > MA200[i];
        }

        int[] COUNT__C_大于MA250 = COUNT(result__C_大于MA250, 30);
        int[] COUNT__C_大于MA200 = COUNT(result__C_大于MA200, 30);


        // -------------------------------------------------------------------------------------------------------------


        boolean[] result = new boolean[n];


        for (int i = 1; i < n; i++) {


            // MA5  :=MA(C, 5);
            // MA10 :=MA(C,10);
            // MA20 :=MA(C,20);
            // MA50 :=IF(MA(C, 50)=DRAWNULL, 0, MA(C, 50));
            // MA100:=IF(MA(C,100)=DRAWNULL, 0, MA(C,100));
            // MA120:=IF(MA(C,120)=DRAWNULL, 0, MA(C,120));
            // MA150:=IF(MA(C,150)=DRAWNULL, 0, MA(C,150));
            // MA200:=IF(MA(C,200)=DRAWNULL, 0, MA(C,200));
            // MA250:=IF(MA(C,250)=DRAWNULL, 0, MA(C,250));
            //
            //
            // RPS10 := TOOLS_RPS.RPS10;
            // RPS20 := TOOLS_RPS.RPS20;
            // RPS50 := TOOLS_RPS.RPS50;
            // RPS120:= TOOLS_RPS.RPS120;
            // RPS250:= TOOLS_RPS.RPS250;
            //
            //
            // 中期调整幅度  :=  中期调整幅度 ;
            // 中期调整天数  :=  中期调整天数 ;
            // 中期调整天数2 :=  中期调整天数2;
            //
            //
            // 中期涨幅_MA20 :=  中期涨幅N(20);
            //
            //
            // 均线预萌出    :=  均线预萌出.均线预萌出;
            //
            //
            // C_60日新高     :=  C=HHV(C,60);
            //
            //
            //
            //
            //
            // { ----------------------------------- 6、口袋支点 ------------------------------------- }
            //
            //
            // {口袋支点公式的基本要素一：50日、120日和250日的RPS，至少有一条是红的}
            //
            //
            //
            // {RPS > 85 }
            // A1 :=  RPS50 >=RPS;
            // A2 :=  RPS120>=RPS;
            // A3 :=  RPS250>=RPS;


            //
            //
            // { 上市一年内的票  -  无RPS要求 }
            // A_DAY:= BARSCOUNT(C); {上市天数}
            // A4 :=  50 <= A_DAY AND A_DAY <= 150        AND     (RPS10>=RPS || RPS20>=RPS);     { - DEL   主动放弃 一些计划外的机会 }
            //
            // { 无RPS}
            // A5 :=  (RPS250=DRAWNULL  ||  RPS250=0)     AND     (RPS10>=RPS || RPS20>=RPS);     { - DEL }
            //
            //
            // KD1 :   A1 || A2 || A3 || A4 || A5       NODRAW;


            boolean KD1 = RPS红[i];   // 一线红(95) || 双线红(90) || 三线红(85)


            //
            //
            //
            //
            // {阶段最大调整幅度的限制 - 完美中期调整}
            //
            // {个人经验，10倍牛股的第一波调整幅度 有可能偏大到达-40%左右（一般超过-50%的就不建议跟踪了），但后期的中期调整以-25%左右的居多}
            // {
            // B_H_120     :=  HHV(H,120);                        {120日内的 最高点
            // B_H_120_DAY :=  HHVBARS(H,120);   				   {120日内的 最高点  距今天的天数
            // B_L_120     :=  LLV(L, B_H_120_DAY + 1);           {120日内的 最低点  ->   120日内 最高点~至今，这个区间内的最低点
            //
            // B_1 :=  LLV(L,40) / HHV(H,120) > 0.5;              {40日内最低价  >  120日内最高价 的一半
            // B_2 :=  B_L_120   / B_H_120    > 0.48;             {120日内       最低点 / 最高点 >  48%   -   阶段最大下跌幅度不超过-52%
            //
            //
            // KD2 :   B_1 AND B_2       NODRAW;
            // }
            //
            // KD2 :   中期调整幅度> -52       NODRAW;
            double[] 中期调整幅度 = 中期调整.adjustPct1;

            boolean KD2 = 中期调整幅度[i] > -52;


            //
            //
            //
            //
            //
            //
            //{均线粘合 OR 多头趋势}
            //
            //
            //
            // {二阶段 - 均线多头排列}
            // C_1 :=  MA50  > MA100;
            // C_2 :=  MA100 > MA200;
            // KD3_1 :=  C_1 || C_2   ||   A4;
            //
            // KD3_2 :=  均线预萌出   AND   C_60日新高;
            //
            //
            // KD3 :   KD3_1 || KD3_2       NODRAW;


            boolean KD3_1 = MA50[i] > MA100[i] || MA100[i] > MA200[i];
            boolean KD3_2 = 均线预萌出[i] && N60日新高[i];
            boolean KD3 = KD3_1 || KD3_2;


            //
            //
            //
            //
            //
            //
            //
            // {均线2}
            //
            // {50日均线}
            // D_50_1 :=  C > MA50;                      { 收盘价     站上50日均线线 }
            // D_50_2 :=  MA50 > REF(MA50,5);            { 50日均线   呈上升趋势        -  当日 50日均线    >  5日前的 50日均线   }
            // D_50   :=  D_50_1 AND D_50_2;
            //
            //
            // {120日均线}
            // D_120_1 :=  C > MA120;                    { 收盘价     站上120日均线线 }
            // D_120_2 :=  MA120 > REF(MA120,5);         { 120日均线  呈上升趋势        -  当日 120日均线   >  5日前的 120日均线  }
            // D_120   :=  D_120_1 AND D_120_2;
            //
            //
            // {250日均线}
            // D_250_1 :=  C > MA250;                    { 收盘价      站上250日均线线 }
            // D_250_2 :=  MA250 > REF(MA250,5);         { 250日均线   呈上升趋势       -   当日 250日均线  >  5日前的 250日均线  }
            // D_250   :=  D_250_1 AND D_250_2;
            //
            //
            //
            // KD4 :   D_50   ||   D_120   ||   D_250       NODRAW;

            boolean D_50 = close[i] > MA50[i] && MA50[i] > MA50[Math.max(0, i - 5)];
            boolean D_120 = close[i] > MA120[i] && MA120[i] > MA120[Math.max(0, i - 5)];
            boolean D_250 = close[i] > MA250[i] && MA250[i] > MA250[Math.max(0, i - 5)];

            boolean KD4 = D_50 || D_120 || D_250;


            //
            //
            //
            //
            //
            // { 量价突破 }
            //
            // E_1 :=  AMO = HHV(AMO,10);   		                 { 成交额 - 创10日新高 }
            // E_2 :=  C / REF(C,1) >= 1.098   AND   C=H;            { 涨停   - 狗屎脑残 社会主义     涨跌停机制  BUG }
            // E_3 :=  AMO / REF(MA(AMO,10), 1) >= 1.5;              { 当日成交金额 比 10日内平均成交额  多1倍以上     -    当日成交额 / 10日平均成交额 >= 2 }
            //
            // KD5 :   E_1 OR E_2 OR E_3       NODRAW;               { 成交额创10日新高  ||  涨停（一字板） ||  当日成交金额 比 10日内平均成交额  多1倍以上 }

            boolean E_1 = amo[i] == AMO_H10[i];
            boolean E_2 = close[i] / close[i - 1] >= 1.098 && close[i] == high[i];
            boolean E_3 = amo[i] / AMO_MA10[i - 1] >= 1.5;

            boolean KD5 = E_1 || E_2 || E_3;


            // {买点}
            //
            // {买点1  收盘价 > 20日线}
            // G_1 :=  C >= MA20;
            //
            //
            // MACD :=  MACD.MACD;
            // {买点2_1    MACD金叉多头   -  MACD值(=DIF-DEA) > 0   || MACD,DIF(快) > MACD,DEA(慢)    }
            // G_2_1 :=  MACD >= 0;
            //
            // {买点2_2    MACD 接近金叉多头   -  当前MACD值 为 最近10日最大值    }
            // G_2_2 :=  MACD < 0   AND   MACD = HHV(MACD, 10);
            //
            // {买点2_3  MACD站上0轴    -  MACD,DIF(快) > 0   AND   MACD,DEA(慢) > 0        AND   MACD接近金叉       }
            // G_2_3 :=  MACD.DIF>=0  AND  MACD.DEA>=0     AND     MACD = HHV(MACD, 5) AND ( MACD>= -0.15   ||   (MACD>= -0.5 AND C_60日新高) );
            //
            // G_2 :=  G_2_1 || G_2_2 || G_2_3;
            //
            //
            // {买点3    SAR多头（红色） -  C > SAR }
            // G_3_1:=   C >= SAR.SAR;
            // {买点3_2  收盘价 与 SAR 差值在5%以内 }
            // G_3_2_VAL:= ABS(C/SAR.SAR  -1) * 100;
            // G_3_2:=     G_3_2_VAL <= 5 ;
            //
            // G_3 :=  G_3_1 || G_3_2;
            //
            //
            // KD6 :   G_1 AND G_2 AND G_3       NODRAW;


            boolean G_1 = close[i] >= MA20[i];


            boolean G_2_1 = MACD[i] >= 0;
            boolean G_2_2 = MACD[i] < 0 && MACD[i] == MACD_H10[i];
            boolean G_2_3 = DIF[i] >= 0 && DEA[i] >= 0 && MACD[i] == MACD_H5[i] && (MACD[i] >= -0.15 || (MACD[i] >= -0.5 && N60日新高[i]));
            boolean G_2 = G_2_1 || G_2_2 || G_2_3;


            boolean G_3_1 = close[i] >= SAR[i];
            boolean G_3_2 = Math.abs(close[i] / SAR[i] - 1) * 100 <= 5;
            boolean G_3 = G_3_1 || G_3_2;


            boolean KD6 = G_1 && G_2 && G_3;


            // { 昨天的最低价 偏离50日线的幅度小于24%，或者 昨天的最低价 偏离10日线的幅度小于3% }
            // KD7 :   REF(L,1) <= REF(MA50,1)*1.24     ||     REF(L,1) <= REF(MA10,1)*1.03       NODRAW;

            boolean KD7 = low[i - 1] <= MA50[i - 1] * 1.24 || low[i - 1] <= MA10[i - 1] * 1.03;


            //
            //
            //
            // { 收阳收红 }
            // KD8 :   C>REF(C,1)   AND   C>=O       NODRAW;
            boolean KD8 = close[i] > close[i - 1] && close[i] >= open[i];


            //
            //
            //
            //
            //
            // { NOT 长上影线/大阴线 }
            // KD9 :   NOT(上影大阴.上影大阴)       NODRAW;
            boolean KD9 = !上影大阴[i];


            //
            //
            //
            //
            //
            // { 收盘价 - 10/60日新高 }
            // KD10 :   C=HHV(C,10)       NODRAW;
            boolean KD10 = close[i] == C_H10[i];

            //
            //
            //
            //
            //
            // { 涨幅限制 }
            // KD11_1 :=  中期涨幅_MA20 <= 55       ||              中期调整天数>10          ||              中期调整天数2>20             NODRAW;       { 中期调整     ->  不下MA20 （中期涨幅  -改用->  中期调整天数 ） }
            // KD11_2 :=  中期涨幅_MA20 <= 70       AND   (BARSLAST(中期调整天数>10) < 5     ||     BARSLAST(中期调整天数2>20) < 5)       NODRAW;       { 中期突破     ->  突破初期 }
            //
            // KD11   :   KD11_1 || KD11_2       NODRAW;


            boolean KD11_1 = 中期涨幅N20[i] <= 55 || 中期调整天数[i] > 10 || 中期调整天数2[i] > 20;
            boolean KD11_2 = 中期涨幅N20[i] <= 70 && (BARSLAST__中期天数_大于10[i] < 5 || BARSLAST__中期天数2_大于20[i] < 5);
            boolean KD11 = KD11_1 || KD11_2;

            //
            //
            //
            //
            //
            // { 近30天  上MA200/MA250 的天数限制 }
            // CON_12_1 :=  COUNT(C>MA250,30)>=27;       { 过去30天  收盘价 高于MA250  的天数   大于等于29天 （最多只允许 1天 收盘 低于MA250）}
            // CON_12_2 :=  COUNT(C>MA200,30)>=24;       { 过去30天  收盘价 高于MA200  的天数   大于等于24天 （即占 80% 以上的日子）          }
            // CON_12_3 :=  均线预萌出;
            //
            // CON_12_4 :=  C>MA200   AND   C_60日新高;
            //
            // KD12 :   CON_12_1 || CON_12_2 || CON_12_3 || CON_12_4       NODRAW;


            boolean CON_12_1 = COUNT__C_大于MA250[i] >= 27;
            boolean CON_12_2 = COUNT__C_大于MA200[i] >= 24;
            boolean CON_12_3 = 均线预萌出[i];
            boolean CON_12_4 = close[i] > MA200[i] && N60日新高[i];
            boolean KD12 = CON_12_1 || CON_12_2 || CON_12_3 || CON_12_4;


            //
            //
            //
            //
            //
            //
            //
            // 口袋支点 :   KD1 AND KD2 AND KD3 AND KD4 AND KD5 AND KD6 AND KD7 AND KD8 AND KD9 AND KD10 AND KD11 AND KD12       COLOR0080FF NODRAW;

            result[i] = KD1 && KD2 && KD3 && KD4 && KD5 && KD6 && KD7 && KD8 && KD9 && KD10 && KD11 && KD12;


            //
            //
            //
            //
            //
            // { ----------------------------------------------------------------- }
            // MA20向上 :=  MA向上(20);
            //
            //
            //
            // 口袋支点     AND     NOT(MA20向上)       COLOR0080FF DOTLINE;
            // 口袋支点     AND         MA20向上        COLOR0080FF;
        }


        return result;
    }


    /**
     * XZZB指标                           ->   已验证 ✅
     *
     *
     *
     * {
     * X_1 :=  ( EMA(C, 4) + MA(C, 4*2) + MA(C, 4*4) )  /  3;
     * X_2 :=  ( EMA(C, 6) + MA(C, 6*2) + MA(C, 6*4) )  /  3;
     * X_3 :=  ( EMA(C, 9) + MA(C, 9*2) + MA(C, 9*4) )  /  3;
     * X_4 :=  ( EMA(C,13) + MA(C,13*2) + MA(C,13*4) )  /  3;
     *
     * X_5 :=  LLV(L,27);
     * X_6 :=  HHV(H,34);
     * X_7 :=  EMA((C-X_5) / (X_6-X_5)  *4,   4)  *25;
     * }
     *
     *
     * X_8 :=  HHV(H, 30);
     * X_9 :=  LLV(L, 30);
     *
     * {
     * X_10:=  HHV(H, 60);
     * X_11:=  LLV(L, 60);
     * }
     *
     *
     * X_12:=  100 * EMA(C,50);
     * X_13:=  100 * C;
     *
     *
     *
     * X_14:=  X_8  - X_9;
     *
     *
     * {
     * X_15:=  X_10 - X_11;
     * }
     *
     * X_16:=  (C    - X_9 ) / X_14   *10000;
     * X_17:=  (X_8  - C   ) / X_14   *10000;
     *
     * {
     * X_18:=  (C    - X_11) / X_15   *10000;
     * X_19:=  (X_10 - C   ) / X_15   *10000;
     * }
     *
     * X_20:=  EMA(X_16,   2);
     * X_21:=  EMA(X_17, 250);
     *
     *
     *
     *
     *
     * XZZB涨 :  X_20>=X_21 AND X_13>=X_12     COLORRED   NODRAW;
     * XZZB跌 :  NOT(XZZB涨)                   COLORGREEN NODRAW;
     *
     * @return
     */
    public static boolean[] XZZB(double[] high, double[] low, double[] close) {
        if (high == null || low == null || close == null) {
            throw new IllegalArgumentException("high/low/close must not be null");
        }
        int n = close.length;
        if (high.length != n || low.length != n) {
            throw new IllegalArgumentException("high, low, close must have same length");
        }

        boolean[] result = new boolean[n];
        if (n == 0) {
            return result;
        }


        final double EPS = 1e-12;


        // 1) 基础序列（假设 HHV/LLV/EMA 已在类中实现，返回与输入等长数组，窗口不足处为 NaN）
        // X_8 :=  HHV(H, 30);
        double[] X_8 = HHV(high, 30);
        // X_9 :=  LLV(L, 30);
        double[] X_9 = LLV(low, 30);

        // X_12:=  100 * EMA(C,50);
        double[] ema50 = EMA(close, 50); // 注意：你原来是 X_12 = EMA(close,50) 再 *100，在这里先拿 ema50


        // 2) 预分配并初始化
        double[] X_12 = new double[n];
        double[] X_13 = new double[n];   // ✅ 分配新数组
        // double[] X_13 = close;        // ❌❌❌bug：这会导致 close[] 数组的数据 被永久污染 扩大100倍（close[] = X_13[]  =>  X_13[] *100）！！！❌❌❌
        double[] X_16 = new double[n];
        double[] X_17 = new double[n];
        Arrays.fill(X_12, Double.NaN);
        Arrays.fill(X_13, Double.NaN);
        Arrays.fill(X_16, Double.NaN);
        Arrays.fill(X_17, Double.NaN);


        // 3) 计算中间量并做防御性检查（避免除 0 / NaN 传播）
        for (int i = 0; i < n; i++) {

            double x8 = X_8[i];
            double x9 = X_9[i];
            double c = close[i];


            // X_12 := 100 * EMA(C,50)
            if (Double.isFinite(ema50[i])) {
                X_12[i] = ema50[i] * 100.0;
            } else {
                X_12[i] = Double.NaN;
            }


            // X_13 := 100 * C  (复制，不改 close)
            if (Double.isFinite(c)) {
                X_13[i] = c * 100.0;
            } else {
                X_13[i] = Double.NaN;
            }


            // 计算 X_16 / X_17: 需保证 x8, x9, c 都是 finite，并且 x14 非 0
            if (Double.isFinite(x8) && Double.isFinite(x9) && Double.isFinite(c)) {

                // X_14:=  X_8  - X_9;
                double x14 = x8 - x9;


                // X_16:=  (C    - X_9 ) / X_14   *10000;
                // X_17:=  (X_8  - C   ) / X_14   *10000;
                if (Math.abs(x14) > EPS) {
                    X_16[i] = (c - x9) / x14 * 10000.0;
                    X_17[i] = (x8 - c) / x14 * 10000.0;
                } else {
                    // x14 太小或为 0 -> 无法可靠计算，保留为 NaN
                    X_16[i] = Double.NaN;
                    X_17[i] = Double.NaN;
                }
            } else {
                X_16[i] = Double.NaN;
                X_17[i] = Double.NaN;
            }
        }


        // 4) 平滑
        // X_20:=  EMA(X_16,   2);
        double[] X_20 = EMA(X_16, 2);   // 可能在前期有 NaN
        // X_21:=  EMA(X_17, 250);
        double[] X_21 = EMA(X_17, 250); // 需要较长历史才能为 finite


        // 5) 最终判断：仅当参与比较的值均为 finite 时才比较，否则为 false
        for (int i = 0; i < n; i++) {

            double x_12 = X_12[i];
            double x_13 = X_13[i];
            double x_20 = X_20[i];
            double x_21 = X_21[i];


            // XZZB涨 :  X_20>=X_21 AND X_13>=X_12     COLORRED   NODRAW;
            // XZZB跌 :  NOT(XZZB涨)                   COLORGREEN NODRAW;
            if (Double.isFinite(x_12) && Double.isFinite(x_13) && Double.isFinite(x_20) && Double.isFinite(x_21)) {
                result[i] = x_20 >= x_21 && x_13 >= x_12;
            } else {
                result[i] = false;
            }
        }


        return result;
    }


    /**
     * BS区间
     *
     *
     *
     *       买线 := EMA(C,2);
     *       卖线 := EMA(SLOPE(C,21) *20 +C, 42);
     *
     *
     *       指导:=EMA((EMA(CLOSE,4)+EMA(CLOSE,6)+EMA(CLOSE,12)+EMA(CLOSE,24))/4,2);
     *       界:=MA(CLOSE,27);
     *
     *
     *       B买:IF(CROSS(指导,界) OR CROSS(买线,卖线),C,DRAWNULL),COLORMAGENTA,NODRAW;
     *       持仓（含B）:IF(买线>=卖线,C,DRAWNULL),COLORRED,NODRAW;
     *
     *       S卖:IF(CROSS(界,指导) OR CROSS(卖线,买线),C,DRAWNULL),COLORLIGRAY,NODRAW;
     *       空仓（含S）:IF(买线<卖线,C,DRAWNULL),COLORGREEN,NODRAW;
     *
     *
     * @param close
     * @return
     */
    /**
     * BS区间
     *
     * @param close 收盘价数组（必需）
     * @return 与输入等长的布尔数组，表示“持仓（含B）”：买线 >= 卖线 为 true
     */
    public static boolean[] BSQJ(double[] close) {
        if (close == null) {
            throw new IllegalArgumentException("close must not be null");
        }


        int n = close.length;
        boolean[] result = new boolean[n];
        if (n == 0) {
            return result;
        }


        // 此方法只用到 close，因此高/低暂时不需要
        // 买线 := EMA(C,2);
        double[] buyLine = EMA(close, 2);
        // 2) 计算卖线原始基线 := SLOPE(C,21) ，注意不要原地修改 slope 数组
        double[] slope = SLOPE(close, 21);


        // 防御性：如果 slope 返回 null（实现有误），不要直接 NPE
        if (slope == null) {
            log.warn("SLOPE(close,21) returned null — treating as all NaN");
            slope = new double[n];
            Arrays.fill(slope, Double.NaN);
        }


        // 生成用于 EMA 的数组（slope * 20 + close），不破坏 slope 原数组
        double[] slopeAdjusted = new double[n];
        for (int i = 0; i < n; i++) {
            double s = slope[i];
            double c = close[i];
            if (Double.isFinite(s) && Double.isFinite(c)) {
                slopeAdjusted[i] = s * 20.0 + c;
            } else {
                slopeAdjusted[i] = Double.NaN;
            }
        }


        // 3) 卖线 := EMA(slopeAdjusted, 42)
        double[] sellLine = EMA(slopeAdjusted, 42);


        // 4) 结果计算：仅当 buyLine 和 sellLine 在该点均为 finite 时才进行比较，否则为 false
        for (int i = 0; i < n; i++) {
            double b = buyLine != null && i < buyLine.length ? buyLine[i] : Double.NaN;
            double sAdj = sellLine != null && i < sellLine.length ? sellLine[i] : Double.NaN;
            if (Double.isFinite(b) && Double.isFinite(sAdj)) {
                result[i] = b >= sAdj;
            } else {
                result[i] = false;
            }
        }

        // 可选：如果大量点为非 finite（数据不足/质量问题），记录一次告警（便于排查）
        int bad = 0;
        for (boolean r : result) if (!r) bad++;
        double badRatio = n == 0 ? 0.0 : (double) bad / n;
        if (badRatio > 0.5) { // 阈值可调整：这里如果超过半数为 false，可能提示数据或参数问题
            log.debug("BSQJ: large fraction of result false (可能数据不足或指标前期为 NaN). falseRatio={}, length={}", badRatio, n);
        }


        return result;
    }


    /**
     * RPS三线和 - sum value
     *
     * @param rps10
     * @param rps20
     * @param rps50
     * @param rps120
     * @param rps250
     * @return
     */
    public static double[] RPS三线和(double[] rps10,
                                     double[] rps20,
                                     double[] rps50,
                                     double[] rps120,
                                     double[] rps250) {

        int n = rps50.length;

        double[] result = new double[n];
        for (int i = 0; i < n; i++) {

            double v1 = rps10[i] + rps20[i] + rps50[i];
            double v2 = rps50[i] + NumUtil.NaN_0(rps120[i]) + NumUtil.NaN_0(rps250[i]);

            result[i] = Math.max(v1, v2);
        }

        return result;
    }

    /**
     * RPS五线和 - sum value
     *
     * @param rps10
     * @param rps20
     * @param rps50
     * @param rps120
     * @param rps250
     * @return
     */
    public static double[] RPS五线和(double[] rps10,
                                     double[] rps20,
                                     double[] rps50,
                                     double[] rps120,
                                     double[] rps250) {

        int n = rps50.length;

        double[] result = new double[n];
        for (int i = 0; i < n; i++) {
            result[i] = rps10[i] + rps20[i] + rps50[i] + NumUtil.NaN_0(rps120[i]) + NumUtil.NaN_0(rps250[i]);
        }

        return result;
    }

    /**
     * RPS三线和 - sum value >= RPS
     *
     * @param rps10
     * @param rps20
     * @param rps50
     * @param rps120
     * @param rps250
     * @param RPS
     * @return
     */
    public static boolean[] RPS三线和2(double[] rps10,
                                       double[] rps20,
                                       double[] rps50,
                                       double[] rps120,
                                       double[] rps250,
                                       double RPS) {

        int n = rps50.length;

        boolean[] result = new boolean[n];
        for (int i = 0; i < n; i++) {

            double v1 = rps10[i] + rps20[i] + rps50[i];
            double v2 = rps50[i] + NumUtil.NaN_0(rps120[i]) + NumUtil.NaN_0(rps250[i]);

            result[i] = Math.max(v1, v2) >= RPS;
        }

        return result;
    }


    /**
     * RPS一线红(95) || RPS双线红(90) || RPS三线红(85);
     *
     * @param rps10
     * @param rps20
     * @param rps50
     * @param rps120
     * @param rps250
     * @param RPS
     * @return
     */
    public static boolean[] RPS红(double[] rps10,
                                  double[] rps20,
                                  double[] rps50,
                                  double[] rps120,
                                  double[] rps250,
                                  double RPS) {

        // RPS一线红(95) || RPS双线红(90) || RPS三线红(85);
        double RPS1 = Math.min(RPS + 10, 100);
        double RPS2 = Math.min(RPS + 5, 100);


        int n = rps50.length;

        boolean[] result = new boolean[n];
        for (int i = 0; i < n; i++) {


            double rps_10 = rps10[i];
            double rps_20 = rps20[i];
            double rps_50 = rps50[i];
            double rps_120 = rps120[i];
            double rps_250 = rps250[i];


            boolean RPS一线红 = rps_50 >= RPS1 || rps_120 >= RPS1 || rps_250 >= RPS1;

            boolean RPS双线红 = bool2Int(rps_50 >= RPS2) + bool2Int(rps_120 >= RPS2) + bool2Int(rps_250 >= RPS2) >= 2;

            boolean RPS三线红_1 = rps_10 >= RPS2 && rps_20 >= RPS2 && rps_50 >= RPS2;
            boolean RPS三线红_2 = rps_50 >= RPS && rps_120 >= RPS && rps_250 >= RPS;
            boolean RPS三线红 = RPS三线红_1 || RPS三线红_2;


            result[i] = RPS一线红 || RPS双线红 || RPS三线红;
        }

        return result;
    }


    /**
     * RPS 首次三线翻红
     *
     * 完全等价于原始公式：
     *
     * RPS_3H_1 := BARSSINCEN(RPS250>=RPS AND RPS120>=RPS AND RPS50>=RPS ,20)=0;
     * RPS_3H_2 := BARSSINCEN(RPS250>=RPS AND RPS120>=RPS AND RPS20>=RPS ,20)=0;
     * RPS_3H_3 := BARSSINCEN(RPS250>=RPS AND RPS50 >=RPS AND RPS20>=RPS ,20)=0;
     * RPS_3H_4 := BARSSINCEN(RPS120>=RPS AND RPS50 >=RPS AND RPS20>=RPS ,20)=0;
     * RPS_3H_5 := BARSSINCEN(RPS50 >=RPS AND RPS20>=RPS AND RPS10>=RPS ,50)=0;
     */
    public static boolean[] 首次三线红(double[] rps10,
                                       double[] rps20,
                                       double[] rps50,
                                       double[] rps120,
                                       double[] rps250,
                                       double RPS) {

        int len = rps10.length;
        boolean[] result = new boolean[len];


        // ---------------- 1. 单线是否翻红 ----------------
        boolean[] RPS_H_1 = new boolean[len]; // 250
        boolean[] RPS_H_2 = new boolean[len]; // 120
        boolean[] RPS_H_3 = new boolean[len]; // 50
        boolean[] RPS_H_4 = new boolean[len]; // 20
        boolean[] RPS_H_5 = new boolean[len]; // 10


        for (int i = 0; i < len; i++) {
            RPS_H_1[i] = !Double.isNaN(rps250[i]) && rps250[i] >= RPS;
            RPS_H_2[i] = !Double.isNaN(rps120[i]) && rps120[i] >= RPS;
            RPS_H_3[i] = !Double.isNaN(rps50[i]) && rps50[i] >= RPS;
            RPS_H_4[i] = !Double.isNaN(rps20[i]) && rps20[i] >= RPS;
            RPS_H_5[i] = !Double.isNaN(rps10[i]) && rps10[i] >= RPS;
        }


        // ---------------- 2. 三线同时翻红 ----------------
        boolean[] C1 = new boolean[len]; // 250 + 120 + 50
        boolean[] C2 = new boolean[len]; // 250 + 120 + 20
        boolean[] C3 = new boolean[len]; // 250 + 50  + 20
        boolean[] C4 = new boolean[len]; // 120 + 50  + 20
        boolean[] C5 = new boolean[len]; // 50  + 20  + 10


        for (int i = 0; i < len; i++) {
            C1[i] = RPS_H_1[i] && RPS_H_2[i] && RPS_H_3[i];
            C2[i] = RPS_H_1[i] && RPS_H_2[i] && RPS_H_4[i];
            C3[i] = RPS_H_1[i] && RPS_H_3[i] && RPS_H_4[i];
            C4[i] = RPS_H_2[i] && RPS_H_3[i] && RPS_H_4[i];
            C5[i] = RPS_H_3[i] && RPS_H_4[i] && RPS_H_5[i];
        }


        // ---------------- 3. BARSSINCEN 判定“首次” ----------------
        int N = 20;
        int[] B1 = BARSSINCEN(C1, N);
        int[] B2 = BARSSINCEN(C2, N);
        int[] B3 = BARSSINCEN(C3, N);
        int[] B4 = BARSSINCEN(C4, N);

        // 50  + 20  + 10
        int[] B5 = BARSSINCEN(C5, 50);


        // ---------------- 4. 最终信号 ----------------
        for (int i = 0; i < len; i++) {
            result[i] = B1[i] == 0 || B2[i] == 0 || B3[i] == 0 || B4[i] == 0 || B5[i] == 0;
        }


        return result;
    }


    public static boolean[] RPS一线红(double[] rps50, double[] rps120, double[] rps250, double RPS) {
        RPS = Math.min(RPS, 100);


        int n = rps50.length;

        boolean[] result = new boolean[n];
        for (int i = 0; i < n; i++) {

            result[i] = rps50[i] >= RPS
                    || rps120[i] >= RPS
                    || rps250[i] >= RPS;
        }

        return result;
    }

    public static boolean[] RPS双线红(double[] rps50, double[] rps120, double[] rps250, double RPS) {
        RPS = Math.min(RPS, 100);


        int n = rps50.length;

        boolean[] result = new boolean[n];
        for (int i = 0; i < n; i++) {

            boolean c1 = rps50[i] >= RPS;
            boolean c2 = rps120[i] >= RPS;
            boolean c3 = rps250[i] >= RPS;

            result[i] = bool2Int(c1) + bool2Int(c2) + bool2Int(c3) >= 2;
        }

        return result;
    }


    /**
     * RPS三线红
     *
     * @param rps50
     * @param rps120
     * @param rps250
     * @param RPS
     * @return
     */
    public static boolean[] RPS三线红(double[] rps10,
                                      double[] rps20,
                                      double[] rps50,
                                      double[] rps120,
                                      double[] rps250,
                                      double RPS) {
        RPS = Math.min(RPS, 100);
        double RPS2 = Math.min(RPS + 5, 100);


        int n = rps50.length;

        boolean[] result = new boolean[n];
        for (int i = 0; i < n; i++) {

            boolean RPS三线红_1 = rps10[i] >= RPS2 && rps20[i] >= RPS2 && rps50[i] >= RPS2;
            boolean RPS三线红_2 = rps50[i] >= RPS && rps120[i] >= RPS && rps250[i] >= RPS;

            result[i] = RPS三线红_1 || RPS三线红_2;
        }

        return result;
    }


    /**
     * 上影大阴                                     - upperShadowBigBear
     *
     *
     * - TODO       高位 - 爆量/上影/大阴
     *
     * @param high   最高价序列
     * @param low    最低价序列
     * @param close  收盘价序列
     * @param is20CM 涨跌幅限制 20%/30%     true/false
     * @return 布尔序列，true 表示当天为上影大阴
     */
    public static boolean[] 上影大阴(double[] high, double[] low, double[] close, boolean is20CM) {

        int n = close.length;
        if (high.length != n || low.length != n) {
            throw new IllegalArgumentException("非法数据：数组长度不一致");
        }


        boolean[] result = new boolean[n];


        // 计算 涨幅、振幅、上影线比例
        double[] pctChange = new double[n];
        double[] amplitude = new double[n];
        double[] upperShadowRatio = new double[n];

        // Arrays.fill(pctChange, Double.NaN);
        // Arrays.fill(amplitude, Double.NaN);
        // Arrays.fill(upperShadowRatio, Double.NaN);


        for (int i = 0; i < n; i++) {
            // 涨幅： (C/REF(C,1) -1) *100
            if (i > 0 && close[i - 1] != 0) {
                pctChange[i] = (close[i] / close[i - 1] - 1.0) * 100.0;
            }
            // 振幅： (H/L -1) *100
            if (low[i] != 0) {
                amplitude[i] = (high[i] / low[i] - 1.0) * 100.0;
            }
            // 上影线比例： (C - L)/(H - L)
            double range = high[i] - low[i];
            if (range != 0) {
                upperShadowRatio[i] = (close[i] - low[i]) / range;
            }
        }


        // 计算上影大阴： 上影线比例 < 0.4   并且 (跌幅 或 振幅 超限)          ==>          收盘价 位于振幅 下1/3

        // 上影线_比例 < 0.4     AND     (  IF(_20CM, 涨幅<-9, 涨幅<-4.5)   ||   IF(_20CM, 振幅>10, 振幅>5)  )


        for (int i = 0; i < n; i++) {
            boolean condShadow = /*!Double.isNaN(upperShadowRatio[i]) &&*/ upperShadowRatio[i] < 0.4;
            boolean condFall;
            boolean condAmp;

            if (is20CM) {
                condFall = pctChange[i] < -9.0;
                condAmp = amplitude[i] > 10.0;
            } else {
                condFall = pctChange[i] < -4.5;
                condAmp = amplitude[i] > 5.0;
            }

            result[i] = condShadow && (condFall || condAmp);
        }


        return result;
    }


    public static boolean[] 爆量(double[] amo) {
        int n = amo.length;
        boolean[] result = new boolean[n];


        // { ------------------ 高位爆量 }
        //
        // AMO_MA5  :=  MA(AMO, 5);
        // AMO_MA10 :=  MA(AMO,10);
        // 上影大阴 :=  上影大阴.上影大阴;
        //
        //
        // 高位爆量_1 :=  AMO/AMO_MA5>=1.9   AND   AMO/AMO_MA10>=2.1;
        //
        // 高位爆量_2 :=  NOT(高位爆量_1)    AND   AMO / REF( HHV(AMO,10) ,1) >= 1.35     {AND     AMO_亿>=10};
        //
        //
        //
        // 高位爆量上影 :=  (倍  AND  (高位爆量_1  ||  高位爆量_2   ||   上影大阴)  )   ||   (中期涨幅>100 AND 上影大阴  AND  高位爆量_1)       NODRAW;


        // AMO_MA5  :=  MA(AMO, 5);
        // AMO_MA10 :=  MA(AMO,10);
        double[] AMO_MA5 = MA(amo, 5);
        double[] AMO_MA10 = MA(amo, 10);


        double[] AMO_H10 = HHV(amo, 10);
        double[] REF1_AMO_H10 = REF(AMO_H10, 1);


        for (int i = 0; i < n; i++) {

            // 高位爆量_1 :=  AMO/AMO_MA5>=1.9   AND   AMO/AMO_MA10>=2.1;
            boolean 高位爆量_1 = amo[i] / AMO_MA5[i] >= 1.9 && amo[i] / AMO_MA10[i] >= 2.1;

            // 高位爆量_2 :=  NOT(高位爆量_1)    AND   AMO / REF( HHV(AMO,10) ,1) >= 1.35     {AND     AMO_亿>=10};
            boolean 高位爆量_2 = !高位爆量_1 && amo[i] / REF1_AMO_H10[i] >= 1.35;


            result[i] = 高位爆量_1 || 高位爆量_2;
        }


        return result;
    }


    // -----------------------------------------------------------------------------------------------------------------
    //                                                  趋势指标
    // -----------------------------------------------------------------------------------------------------------------


    public static void 趋势股() {

        // 1、60日新高

        // 2、大均线多头 / 均线预萌出

        // 3、小均线多头              ->      MA20


        // 4、强趋势   ->   MA10支撑
        // 4、趋势股   ->   MA20支撑
        // 5、慢趋势   ->   MA50支撑


        // C_MA_偏离率();


    }


    /**
     * 短期支撑线
     *
     *
     *
     * 小均线多头 :=  小均线多头.小均线多头;
     * 均线大多头 :=  均线大多头.均线大多头;
     *
     *
     *
     * { -------------------------------------------------------------------------- }
     * 短期支撑线 :
     *
     * IF(MA多(  2) AND COUNT(MA多(  2),  7)>= 7   AND   小均线多头,      5,
     * IF(MA多(  5) AND COUNT(MA多(  5), 10)>= 9   AND   小均线多头,      5,
     * IF(MA多( 10) AND COUNT(MA多( 10), 12)>=11   AND   均线大多头,     10,
     * IF(MA多( 20) AND COUNT(MA多( 20), 15)>=14,     20,
     * IF(MA多( 30) AND COUNT(MA多( 30), 20)>=19,     30,
     * IF(MA多( 50) AND COUNT(MA多( 50), 25)>=23,     50,
     * IF(MA多( 60) AND COUNT(MA多( 60), 30)>=27,     60,
     * IF(MA多(100) AND COUNT(MA多(100), 50)>=45,    100,
     * IF(MA多(120) AND COUNT(MA多(120), 60)>=55,    120,
     * IF(MA多(150) AND COUNT(MA多(150), 70)>=65,    150,
     * IF(MA多(200) AND COUNT(MA多(200), 80)>=75,    200,
     * IF(MA多(250) AND COUNT(MA多(250), 90)>=85,    250,
     *
     * 250))))))))))))       COLORYELLOW NODRAW;
     *
     * @param close
     * @return
     */
    public static int[] 短期支撑线(double[] close) {
        int n = close.length;
        int[] MA = new int[n];


        // 小均线多头 :=  小均线多头.小均线多头;
        // 均线大多头 :=  均线大多头.均线大多头;
        boolean[] 小均线多头 = 小均线多头_2(close);
        boolean[] 均线大多头 = 均线大多头(close);


        // { -------------------------------------------------------------------------- }
        // 短期支撑线 :
        //
        //   IF(MA多(  2) AND COUNT(MA多(  2),  7)>= 7   AND   小均线多头,      5,
        //   IF(MA多(  5) AND COUNT(MA多(  5), 10)>= 9   AND   小均线多头,      5,
        //   IF(MA多( 10) AND COUNT(MA多( 10), 12)>=11   AND   均线大多头,     10,
        //   IF(MA多( 20) AND COUNT(MA多( 20), 15)>=14,     20,
        //   IF(MA多( 30) AND COUNT(MA多( 30), 20)>=19,     30,
        //   IF(MA多( 50) AND COUNT(MA多( 50), 25)>=23,     50,
        //   IF(MA多( 60) AND COUNT(MA多( 60), 30)>=27,     60,
        //   IF(MA多(100) AND COUNT(MA多(100), 50)>=45,    100,
        //   IF(MA多(120) AND COUNT(MA多(120), 60)>=55,    120,
        //   IF(MA多(150) AND COUNT(MA多(150), 70)>=65,    150,
        //   IF(MA多(200) AND COUNT(MA多(200), 80)>=75,    200,
        //   IF(MA多(250) AND COUNT(MA多(250), 90)>=85,    250,
        //
        //   250))))))))))))       COLORYELLOW NODRAW;


        boolean[] MA2_多 = MA多(close, 2);
        boolean[] MA5_多 = MA多(close, 5);
        boolean[] MA10_多 = MA多(close, 10);
        boolean[] MA20_多 = MA多(close, 20);
        boolean[] MA30_多 = MA多(close, 30);
        boolean[] MA50_多 = MA多(close, 50);
        boolean[] MA60_多 = MA多(close, 60);
        boolean[] MA100_多 = MA多(close, 100);
        boolean[] MA120_多 = MA多(close, 120);
        boolean[] MA150_多 = MA多(close, 150);
        boolean[] MA200_多 = MA多(close, 200);
        boolean[] MA250_多 = MA多(close, 250);


        int[] count_MA2_多 = COUNT(MA2_多, 7);
        int[] count_MA5_多 = COUNT(MA5_多, 10);
        int[] count_MA10_多 = COUNT(MA10_多, 12);
        int[] count_MA20_多 = COUNT(MA20_多, 15);
        int[] count_MA30_多 = COUNT(MA20_多, 20);
        int[] count_MA50_多 = COUNT(MA50_多, 25);
        int[] count_MA60_多 = COUNT(MA60_多, 30);
        int[] count_MA100_多 = COUNT(MA100_多, 50);
        int[] count_MA120_多 = COUNT(MA120_多, 60);
        int[] count_MA150_多 = COUNT(MA150_多, 70);
        int[] count_MA200_多 = COUNT(MA200_多, 80);
        int[] count_MA250_多 = COUNT(MA250_多, 90);


        for (int i = 0; i < n; i++) {
            if (MA2_多[i] && count_MA2_多[i] >= 7 && 小均线多头[i]) {
                MA[i] = 5;
            } else if (MA5_多[i] && count_MA5_多[i] >= 9 && 小均线多头[i]) {
                MA[i] = 5;
            } else if (MA10_多[i] && count_MA10_多[i] >= 11 && 均线大多头[i]) {
                MA[i] = 10;
            } else if (MA20_多[i] && count_MA20_多[i] >= 14) {
                MA[i] = 20;
            } else if (MA30_多[i] && count_MA30_多[i] >= 19) {
                MA[i] = 20;
            } else if (MA50_多[i] && count_MA50_多[i] >= 23) {
                MA[i] = 50;
            } else if (MA60_多[i] && count_MA60_多[i] >= 27) {
                MA[i] = 60;
            } else if (MA100_多[i] && count_MA100_多[i] >= 45) {
                MA[i] = 100;
            } else if (MA120_多[i] && count_MA120_多[i] >= 55) {
                MA[i] = 120;
            } else if (MA150_多[i] && count_MA150_多[i] >= 65) {
                MA[i] = 150;
            } else if (MA200_多[i] && count_MA200_多[i] >= 75) {
                MA[i] = 200;
            } else if (MA250_多[i] && count_MA250_多[i] >= 85) {
                MA[i] = 250;
            } else {
                // default
                MA[i] = 250;
            }
        }


        return MA;
    }

    /**
     * 中期支撑线
     *
     *
     *
     * { -------------------------------------------------------------------------- }
     * 中期支撑线 :
     *
     * IF(短期支撑线<= 10,      20,
     * IF(短期支撑线<= 30,      50,
     *
     * IF(短期支撑线<= 50 AND MA多( 50) AND COUNT(MA多( 50),  50)>=45,     50,
     * IF(短期支撑线<= 60 AND MA多( 60) AND COUNT(MA多( 60),  60)>=55,     60,
     *
     * IF(短期支撑线<=100 AND MA多(100) AND COUNT(MA多(100), 100)>=95,    100,
     * IF(短期支撑线<=120 AND MA多(120) AND COUNT(MA多(120), 100)>=95,    120,
     * IF(短期支撑线<=150 AND MA多(150) AND COUNT(MA多(150), 100)>=95,    150,
     *
     * IF(短期支撑线<=200 AND MA多(200) AND COUNT(MA多(200), 100)>=95,    200,
     * IF(短期支撑线<=250 AND MA多(250) AND COUNT(MA多(250), 100)>=95,    250,
     *
     * 250)))))))))       COLORMAGENTA NODRAW;
     *
     * @param close
     * @param 短期支撑线
     * @return
     */
    public static int[] 中期支撑线(double[] close, int[] 短期支撑线) {
        int n = close.length;
        int[] MA = new int[n];


        // { -------------------------------------------------------------------------- }
        // 中期支撑线 :
        //
        //   IF(短期支撑线<= 10,      20,
        //   IF(短期支撑线<= 30,      50,
        //
        //   IF(短期支撑线<= 50 AND MA多( 50) AND COUNT(MA多( 50),  50)>=45,     50,
        //   IF(短期支撑线<= 60 AND MA多( 60) AND COUNT(MA多( 60),  60)>=55,     60,
        //
        //   IF(短期支撑线<=100 AND MA多(100) AND COUNT(MA多(100), 100)>=95,    100,
        //   IF(短期支撑线<=120 AND MA多(120) AND COUNT(MA多(120), 100)>=95,    120,
        //   IF(短期支撑线<=150 AND MA多(150) AND COUNT(MA多(150), 100)>=95,    150,
        //
        //   IF(短期支撑线<=200 AND MA多(200) AND COUNT(MA多(200), 100)>=95,    200,
        //   IF(短期支撑线<=250 AND MA多(250) AND COUNT(MA多(250), 100)>=95,    250,
        //
        //   250)))))))))       COLORMAGENTA NODRAW;


        boolean[] MA50_多 = MA多(close, 50);
        boolean[] MA60_多 = MA多(close, 60);
        boolean[] MA100_多 = MA多(close, 100);
        boolean[] MA120_多 = MA多(close, 120);
        boolean[] MA150_多 = MA多(close, 150);
        boolean[] MA200_多 = MA多(close, 200);
        boolean[] MA250_多 = MA多(close, 250);


        int[] count_MA50_多 = COUNT(MA50_多, 50);
        int[] count_MA60_多 = COUNT(MA60_多, 60);
        int[] count_MA100_多 = COUNT(MA100_多, 100);
        int[] count_MA120_多 = COUNT(MA120_多, 100);
        int[] count_MA150_多 = COUNT(MA150_多, 100);
        int[] count_MA200_多 = COUNT(MA200_多, 100);
        int[] count_MA250_多 = COUNT(MA250_多, 100);


        for (int i = 0; i < n; i++) {
            if (短期支撑线[i] <= 10) {
                MA[i] = 20;
            } else if (短期支撑线[i] <= 30) {
                MA[i] = 50;
            } else if (短期支撑线[i] <= 50 && MA50_多[i] && count_MA50_多[i] >= 45) {
                MA[i] = 50;
            } else if (短期支撑线[i] <= 60 && MA60_多[i] && count_MA60_多[i] >= 55) {
                MA[i] = 60;
            } else if (短期支撑线[i] <= 100 && MA100_多[i] && count_MA100_多[i] >= 95) {
                MA[i] = 100;
            } else if (短期支撑线[i] <= 120 && MA120_多[i] && count_MA120_多[i] >= 95) {
                MA[i] = 120;
            } else if (短期支撑线[i] <= 150 && MA150_多[i] && count_MA150_多[i] >= 95) {
                MA[i] = 150;
            } else if (短期支撑线[i] <= 200 && MA200_多[i] && count_MA200_多[i] >= 95) {
                MA[i] = 200;
            } else if (短期支撑线[i] <= 250 && MA250_多[i] && count_MA250_多[i] >= 95) {
                MA[i] = 250;
            } else {
                // default
                MA[i] = 250;
            }
        }


        return MA;
    }


    /**
     * 长期支撑线
     *
     *
     *
     * { -------------------------------------------------------------------------- }
     * 长期支撑线 :
     *
     * IF(中期支撑线<= 30,      50,
     *
     * IF(中期支撑线<= 50 AND MA多( 50) AND COUNT(MA多( 50),  55)>=50,     50,
     * IF(中期支撑线<= 60 AND MA多( 60) AND COUNT(MA多( 60),  65)>=60,     60,
     *
     * IF(中期支撑线<=100 AND MA多(100) AND COUNT(MA多(100), 100)>=95,    100,
     * IF(中期支撑线<=120 AND MA多(120) AND COUNT(MA多(120), 100)>=95,    120,
     * IF(中期支撑线<=150 AND MA多(150) AND COUNT(MA多(150), 100)>=95,    150,
     *
     * IF(中期支撑线<=200 AND MA多(200) AND COUNT(MA多(200), 100)>=95,    200,
     * IF(中期支撑线<=250 AND MA多(250) AND COUNT(MA多(250), 100)>=95,    250,
     *
     * 250))))))))        COLORGREEN NODRAW;
     *
     * @param close
     * @param 中期支撑线
     * @return
     */
    public static int[] 长期支撑线(double[] close, int[] 中期支撑线) {
        int n = close.length;
        int[] MA = new int[n];


        // { -------------------------------------------------------------------------- }
        // 长期支撑线 :
        //
        //   IF(中期支撑线<= 30,      50,
        //
        //   IF(中期支撑线<= 50 AND MA多( 50) AND COUNT(MA多( 50),  55)>=50,     50,
        //   IF(中期支撑线<= 60 AND MA多( 60) AND COUNT(MA多( 60),  65)>=60,     60,
        //
        //   IF(中期支撑线<=100 AND MA多(100) AND COUNT(MA多(100), 100)>=95,    100,
        //   IF(中期支撑线<=120 AND MA多(120) AND COUNT(MA多(120), 100)>=95,    120,
        //   IF(中期支撑线<=150 AND MA多(150) AND COUNT(MA多(150), 100)>=95,    150,
        //
        //   IF(中期支撑线<=200 AND MA多(200) AND COUNT(MA多(200), 100)>=95,    200,
        //   IF(中期支撑线<=250 AND MA多(250) AND COUNT(MA多(250), 100)>=95,    250,
        //
        //   250))))))))        COLORGREEN NODRAW;


        boolean[] MA50_多 = MA多(close, 50);
        boolean[] MA60_多 = MA多(close, 60);
        boolean[] MA100_多 = MA多(close, 100);
        boolean[] MA120_多 = MA多(close, 120);
        boolean[] MA150_多 = MA多(close, 150);
        boolean[] MA200_多 = MA多(close, 200);
        boolean[] MA250_多 = MA多(close, 250);


        int[] count_MA50_多 = COUNT(MA50_多, 55);
        int[] count_MA60_多 = COUNT(MA60_多, 65);
        int[] count_MA100_多 = COUNT(MA100_多, 100);
        int[] count_MA120_多 = COUNT(MA120_多, 100);
        int[] count_MA150_多 = COUNT(MA150_多, 100);
        int[] count_MA200_多 = COUNT(MA200_多, 100);
        int[] count_MA250_多 = COUNT(MA250_多, 100);


        for (int i = 0; i < n; i++) {
            if (中期支撑线[i] <= 30) {
                MA[i] = 50;
            } else if (中期支撑线[i] <= 50 && MA50_多[i] && count_MA50_多[i] >= 50) {
                MA[i] = 50;
            } else if (中期支撑线[i] <= 60 && MA60_多[i] && count_MA60_多[i] >= 60) {
                MA[i] = 60;
            } else if (中期支撑线[i] <= 100 && MA100_多[i] && count_MA100_多[i] >= 95) {
                MA[i] = 100;
            } else if (中期支撑线[i] <= 120 && MA120_多[i] && count_MA120_多[i] >= 95) {
                MA[i] = 120;
            } else if (中期支撑线[i] <= 150 && MA150_多[i] && count_MA150_多[i] >= 95) {
                MA[i] = 150;
            } else if (中期支撑线[i] <= 200 && MA200_多[i] && count_MA200_多[i] >= 95) {
                MA[i] = 200;
            } else if (中期支撑线[i] <= 250 && MA250_多[i] && count_MA250_多[i] >= 95) {
                MA[i] = 250;
            } else {
                // default
                MA[i] = 250;
            }
        }


        return MA;
    }


    public static int[] 趋势支撑线_2(double[] close, double[] ssf) {
        int n = close.length;
        int[] MA = new int[n];


        // -------------------------------------------------- 当日

        double[] C_MA50_偏离率 = C_MA_偏离率(close, 50);
        double[] C_MA20_偏离率 = C_MA_偏离率(close, 20);
        double[] C_MA10_偏离率 = C_MA_偏离率(close, 10);

//        double[] C_MA5_偏离率 = C_MA_偏离率(close, 5);
//        double[] C_SSF_偏离率 = C_SSF_偏离率(close, ssf);


        // -------------------------------------------------- 近日
        int N = 10;

        double[] C_MA50_偏离率_H = HHV(C_MA50_偏离率, 10);
        double[] C_MA20_偏离率_H = HHV(C_MA20_偏离率, 10);
        double[] C_MA10_偏离率_H = HHV(C_MA10_偏离率, 10);

//        double[] C_MA5_偏离率_H = HHV(C_MA5_偏离率, 10);
//        double[] C_SSF_偏离率_H = HHV(C_SSF_偏离率, 10);


        // ----------------------------------------------------------------------------------------------------


        for (int i = 0; i < n; i++) {

            double MA50_偏离率 = C_MA50_偏离率[i];
            double MA20_偏离率 = C_MA20_偏离率[i];
            double MA10_偏离率 = C_MA10_偏离率[i];

//            double MA5_偏离率 = C_MA5_偏离率[i];
//            double SSF_偏离率 = C_SSF_偏离率[i];


            double MA50_偏离率_H = C_MA50_偏离率_H[i];
            double MA20_偏离率_H = C_MA20_偏离率_H[i];
            double MA10_偏离率_H = C_MA10_偏离率_H[i];

//            double MA5_偏离率_H = C_MA5_偏离率_H[i];
//            double SSF_偏离率_H = C_SSF_偏离率_H[i];


            // 10CM


            // --------------------------------------------------


            // 默认值：MA20
            MA[i] = 20;


            // -------------------------------------------------- 当日


            if (MA10_偏离率 > 20) {
                MA[i] = 5;
                continue;
            }

            if (MA20_偏离率 > 25) {
                MA[i] = 10;
                continue;
            }

            if (MA50_偏离率 > 30) {
                MA[i] = 20;
                continue;
            }


            // -------------------------------------------------- 近日


            if (MA10_偏离率_H > 25) {
                MA[i] = 5;
                continue;
            }

            if (MA20_偏离率_H > 30) {
                MA[i] = 10;
                continue;
            }

            if (MA50_偏离率_H > 35) {
                MA[i] = 20;
                continue;
            }
        }


        return MA;
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 将 NaN（周期不足）替换为 0
     *
     * @param arr
     * @return
     */
    private static double[] NaN_2_0(double[] arr) {
        return Arrays.stream(arr).map(v -> Double.isNaN(v) ? 0.0 : v).toArray();
    }


}

package com.bebopze.tdx.quant.backtest.v2.dataset;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.*;


/**
 * v2 CSV 编解码（无反射、无对象分配）。
 *
 * <p>
 * 输入是与 v1 完全相同的存储格式：
 * <ul>
 *     <li>K 线：{@code 日期,O,H,L,C,VOL,AMO,振幅,涨跌幅,涨跌额,换手率,流通股本,总股本}</li>
 *     <li>扩展：{@code 日期} + 112 个值字段（顺序 == {@code ExtDataDTO} 声明顺序）</li>
 * </ul>
 *
 * <p>
 * 对齐 v1 的两处数值口径（保证可对账）：
 * <ol>
 *     <li>K 线数值：v1 走 {@code NumUtil.of(Number)} → {@code BigDecimal#setScale(5, HALF_UP)}；
 *     小数位 ≤5 时为恒等变换，这里走快路径，>5 位才回退 BigDecimal。</li>
 *     <li>扩展数值：v1 走 {@code Double.parseDouble}，**不做四舍五入**。</li>
 * </ol>
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2Codec {


    private BtV2Codec() {
    }


    public static ByteBuffer newBuffer(int bytes) {
        return ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }


    // =================================================================================================================
    // date

    /**
     * 解析首列日期 {@code yyyy-MM-dd} → {@code yyyyMMdd}（非法返回 -1）
     */
    public static int parseYmd(String row) {
        if (row == null || row.length() < 10) {
            return -1;
        }
        if (row.charAt(4) != '-' || row.charAt(7) != '-') {
            return -1;
        }
        int y = digits(row, 0, 4);
        int m = digits(row, 5, 7);
        int d = digits(row, 8, 10);
        if (y < 0 || m < 0 || d < 0) {
            return -1;
        }
        return y * 10000 + m * 100 + d;
    }


    // =================================================================================================================
    // kline

    /**
     * 解析一行 K 线 CSV，写入 {@code buf} 的 {@code base} 起始处
     */
    public static void parseKline(String row, ByteBuffer buf, int base) {
        int len = row.length();
        int col = 0;
        int start = 0;

        for (int i = 0; i <= len; i++) {
            if (i == len || row.charAt(i) == ',') {
                switch (col) {
                    case 1 -> putKlineDouble(buf, base + OFF_OPEN, row, start, i);
                    case 2 -> putKlineDouble(buf, base + OFF_HIGH, row, start, i);
                    case 3 -> putKlineDouble(buf, base + OFF_LOW, row, start, i);
                    case 4 -> putKlineDouble(buf, base + OFF_CLOSE, row, start, i);
                    case 5 -> { /* vol：回测未用，丢弃 */ }
                    case 6 -> putKlineDouble(buf, base + OFF_AMO, row, start, i);
                    case 8 -> putKlineDouble(buf, base + OFF_CHANGE_PCT, row, start, i);
                    default -> { /* rangePct/changePrice/turnoverPct/ltgb/zgb：丢弃 */ }
                }
                col++;
                start = i + 1;
                if (col > 12) {
                    break;
                }
            }
        }
    }


    private static void putKlineDouble(ByteBuffer buf, int off, String row, int from, int to) {
        if (to <= from) {
            buf.putDouble(off, Double.NaN);
            return;
        }
        // blank -> NaN（对齐 ConvertStockKline.of）
        char c0 = row.charAt(from);
        if (c0 == ' ') {
            buf.putDouble(off, Double.NaN);
            return;
        }

        int frac = fractionDigits(row, from, to);
        double v = d(row, from, to);
        if (frac > 5 && !Double.isNaN(v)) {
            // 与 NumUtil.of(v) 完全一致：BigDecimal(String.valueOf(v)).setScale(5, HALF_UP)
            v = java.math.BigDecimal.valueOf(v).setScale(5, java.math.RoundingMode.HALF_UP).doubleValue();
        }
        buf.putDouble(off, v);
    }


    // =================================================================================================================
    // extData

    /**
     * 解析一行 ext CSV，写入 {@code buf} 的 {@code base} 起始处（未出现的列保持 0/false，与 v1 一致）
     */
    public static void parseExt(String row, ByteBuffer buf, int base) {
        int len = row.length();
        int col = 0;
        int start = 0;
        long flags = 0L;

        for (int i = 0; i <= len; i++) {
            if (i == len || row.charAt(i) == ',') {
                // 注意：ExtDataDTO 的声明顺序 == CSV 列序（date 也是第 0 个声明字段），
                // 所以「声明下标」直接就是「CSV 列下标」，见 BtV2Schema 的静态初始化。
                int c = col;
                if (c < COL_TO_NUM_OFFSET.length) {
                    int numOff = COL_TO_NUM_OFFSET[c];
                    if (numOff >= 0) {
                        buf.putDouble(base + numOff, d(row, start, i));
                    } else {
                        int intOff = COL_TO_INT_OFFSET[c];
                        if (intOff >= 0) {
                            buf.putInt(base + intOff, toInt(row, start, i));
                        } else {
                            int bit = COL_TO_FLAG_BIT[c];
                            if (bit >= 0 && isOne(row, start, i)) {
                                flags |= (1L << bit);
                            }
                        }
                    }
                }
                col++;
                start = i + 1;
            }
        }

        buf.putLong(base + OFF_FLAGS, flags);
    }


    /**
     * 仅校验列数（构建时对首行调用一次）
     */
    public static int countColumns(String row) {
        int n = 1;
        for (int i = 0, len = row.length(); i < len; i++) {
            if (row.charAt(i) == ',') {
                n++;
            }
        }
        return n;
    }


    // =================================================================================================================
    // 基础解析

    /**
     * 手写 double 解析：{@code mantissa / 10^frac}（单次舍入，与 Double.parseDouble 一致）
     */
    public static double d(String s, int from, int to) {
        if (to <= from) {
            return Double.NaN;
        }

        int i = from;
        char c = s.charAt(i);

        // NaN / Infinity / null
        if (c == 'N' || c == 'n' || c == 'I' || c == 'i') {
            if (regionMatches(s, from, to, "NaN")) {
                return Double.NaN;
            }
            return Double.NaN;
        }
        if (c == '-' && to - from == 4 && regionMatches(s, from + 1, to, "NaN")) {
            return Double.NaN;
        }

        boolean neg = false;
        if (c == '-') {
            neg = true;
            i++;
        } else if (c == '+') {
            i++;
        }

        long mantissa = 0;
        int frac = 0;
        boolean dot = false;

        for (; i < to; i++) {
            char ch = s.charAt(i);
            if (ch == '.') {
                dot = true;
                continue;
            }
            if (ch < '0' || ch > '9') {
                // 非法字符（如 E 科学计数法）→ 回退
                try {
                    return Double.parseDouble(s.substring(from, to));
                } catch (Exception e) {
                    return Double.NaN;
                }
            }
            mantissa = mantissa * 10 + (ch - '0');
            if (dot) {
                frac++;
            }
        }

        if (frac > 18) {
            try {
                return Double.parseDouble(s.substring(from, to));
            } catch (Exception e) {
                return Double.NaN;
            }
        }
        if (mantissa < 0) {
            // long 溢出 → 回退
            try {
                return Double.parseDouble(s.substring(from, to));
            } catch (Exception e) {
                return Double.NaN;
            }
        }

        double v = frac == 0 ? mantissa : mantissa / POW10[frac];
        return neg ? -v : v;
    }


    private static final double[] POW10 = {
            1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9,
            1e10, 1e11, 1e12, 1e13, 1e14, 1e15, 1e16, 1e17, 1e18
    };


    public static int toInt(String s, int from, int to) {
        double v = d(s, from, to);
        return Double.isNaN(v) ? 0 : (int) v;
    }


    private static int digits(String s, int from, int to) {
        int v = 0;
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            v = v * 10 + (c - '0');
        }
        return v;
    }


    private static int fractionDigits(String s, int from, int to) {
        int frac = 0;
        boolean dot = false;
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c == '.') {
                dot = true;
            } else if (dot) {
                frac++;
            }
        }
        return frac;
    }


    private static boolean isOne(String s, int from, int to) {
        return to - from == 1 && s.charAt(from) == '1';
    }


    private static boolean regionMatches(String s, int from, int to, String target) {
        if (to - from != target.length()) {
            return false;
        }
        for (int i = 0; i < target.length(); i++) {
            if (s.charAt(from + i) != target.charAt(i)) {
                return false;
            }
        }
        return true;
    }

}

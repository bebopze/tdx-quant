package com.bebopze.tdx.quant.backtest.v2.dataset;

import com.bebopze.tdx.quant.common.domain.dto.kline.ExtDataDTO;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


/**
 * v2 数据集 Schema。
 *
 * <p>
 * 只保留回测真正读取的列（K 线 6 列 + ext 数值 25 列 + ext 布尔 35 位 + ext 整数 4 列），
 * 单条记录定长 {@link #RECORD_BYTES} 字节，day-major 存放（同一天的所有股票连续存放前，
 * 先按「股票序 × 块内天序」组织，见 {@link BtV2ChunkStore}）。
 *
 * <p>
 * 这里**不依赖** {@code KlineDTO/ExtDataDTO} 的 getter，只依赖它们的**声明顺序**（与 CSV 列序一致），
 * 该约定是 v1 {@@code ConvertStockExtData.str2DTO} 已经在用的，见 {@code ConvertStockExtData.java:51-80}。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2Schema {


    private BtV2Schema() {
    }


    /**
     * Schema 版本：列集合/布局变更时 +1（数据集 meta 里校验，不一致直接拒绝打开）
     */
    public static final int VERSION = 2;

    /**
     * 单条记录字节数（8 字节对齐）
     */
    public static final int RECORD_BYTES = 424;

    /**
     * 每个数据块包含的交易日数（压缩块）
     */
    public static final int CHUNK_DAYS = 64;


    // =================================================================================================================
    // K 线字段偏移（double）

    public static final int OFF_CLOSE = 0;
    public static final int OFF_OPEN = 8;
    public static final int OFF_HIGH = 16;
    public static final int OFF_LOW = 24;
    public static final int OFF_AMO = 32;
    public static final int OFF_CHANGE_PCT = 40;


    // =================================================================================================================
    // ext 数值字段偏移（double）

    public static final int OFF_MA5 = 48;
    public static final int OFF_MA10 = 56;
    public static final int OFF_MA20 = 64;
    public static final int OFF_MA200 = 72;
    public static final int OFF_MA250 = 80;

    public static final int OFF_SSF = 88;
    public static final int OFF_RPS10 = 96;
    public static final int OFF_RPS20 = 104;
    public static final int OFF_RPS50 = 112;
    public static final int OFF_RPS120 = 120;
    public static final int OFF_RPS250 = 128;

    public static final int OFF_GAIN_N20 = 136;
    public static final int OFF_GAIN_N250 = 144;

    public static final int OFF_DEV_C_SSF = 152;

    public static final int OFF_DEV_C_MA5 = 160;
    public static final int OFF_DEV_C_MA10 = 168;
    public static final int OFF_DEV_C_MA20 = 176;
    public static final int OFF_DEV_C_MA30 = 184;
    public static final int OFF_DEV_C_MA50 = 192;
    public static final int OFF_DEV_C_MA60 = 200;
    public static final int OFF_DEV_C_MA100 = 208;
    public static final int OFF_DEV_C_MA120 = 216;
    public static final int OFF_DEV_C_MA150 = 224;
    public static final int OFF_DEV_C_MA200 = 232;
    public static final int OFF_DEV_C_MA250 = 240;


    /**
     * H_SSF_偏离率（卖出规则用）
     */
    public static final int OFF_DEV_H_SSF = 272;

    /**
     * RPS五线和（ScoreSort 排序用）
     */
    public static final int OFF_RPS_SUM5 = 280;

    // --------------------------------------------------- v3 扩展（动态 B/S 组合用）

    public static final int OFF_MA30 = 288;
    public static final int OFF_MA50 = 296;
    public static final int OFF_MA60 = 304;
    public static final int OFF_MA100 = 312;
    public static final int OFF_MA120 = 320;
    public static final int OFF_MA150 = 328;

    public static final int OFF_H_MA5 = 336;
    public static final int OFF_H_MA10 = 344;
    public static final int OFF_H_MA20 = 352;
    public static final int OFF_H_MA30 = 360;
    public static final int OFF_H_MA50 = 368;
    public static final int OFF_H_MA60 = 376;
    public static final int OFF_H_MA100 = 384;
    public static final int OFF_H_MA120 = 392;
    public static final int OFF_H_MA150 = 400;
    public static final int OFF_H_MA200 = 408;
    public static final int OFF_H_MA250 = 416;

    /**
     * ext 布尔位图（long）
     */
    public static final int OFF_FLAGS = 248;

    /**
     * ext 整数（int × 4）
     */
    public static final int OFF_SUP_SHORT = 256;
    public static final int OFF_SUP_MID = 260;
    public static final int OFF_SUP_LONG = 264;
    public static final int OFF_KLINE_TYPE = 268;


    // =================================================================================================================
    // 需要落盘的 ext 数值字段（顺序即 CSV 解析目标）

    /**
     * ext 数值字段名（与 {@link #EXT_NUM_OFFSETS} 一一对应）
     */
    public static final String[] EXT_NUM_FIELDS = {
            "MA5", "MA10", "MA20", "MA200", "MA250",
            "SSF",
            "rps10", "rps20", "rps50", "rps120", "rps250",
            "中期涨幅N20", "中期涨幅N250",
            "C_SSF_偏离率",
            "C_MA5_偏离率", "C_MA10_偏离率", "C_MA20_偏离率", "C_MA30_偏离率",
            "C_MA50_偏离率", "C_MA60_偏离率", "C_MA100_偏离率", "C_MA120_偏离率",
            "C_MA150_偏离率", "C_MA200_偏离率", "C_MA250_偏离率",
            "H_SSF_偏离率",
            "RPS五线和",
            "MA30", "MA50", "MA60", "MA100", "MA120", "MA150",
            "H_MA5_偏离率", "H_MA10_偏离率", "H_MA20_偏离率", "H_MA30_偏离率",
            "H_MA50_偏离率", "H_MA60_偏离率", "H_MA100_偏离率",
            "H_MA120_偏离率", "H_MA150_偏离率", "H_MA200_偏离率", "H_MA250_偏离率"
    };

    public static final int[] EXT_NUM_OFFSETS = {
            OFF_MA5, OFF_MA10, OFF_MA20, OFF_MA200, OFF_MA250,
            OFF_SSF,
            OFF_RPS10, OFF_RPS20, OFF_RPS50, OFF_RPS120, OFF_RPS250,
            OFF_GAIN_N20, OFF_GAIN_N250,
            OFF_DEV_C_SSF,
            OFF_DEV_C_MA5, OFF_DEV_C_MA10, OFF_DEV_C_MA20, OFF_DEV_C_MA30,
            OFF_DEV_C_MA50, OFF_DEV_C_MA60, OFF_DEV_C_MA100, OFF_DEV_C_MA120,
            OFF_DEV_C_MA150, OFF_DEV_C_MA200, OFF_DEV_C_MA250,
            OFF_DEV_H_SSF,
            OFF_RPS_SUM5,
            OFF_MA30, OFF_MA50, OFF_MA60, OFF_MA100, OFF_MA120, OFF_MA150,
            OFF_H_MA5, OFF_H_MA10, OFF_H_MA20, OFF_H_MA30,
            OFF_H_MA50, OFF_H_MA60, OFF_H_MA100,
            OFF_H_MA120, OFF_H_MA150, OFF_H_MA200, OFF_H_MA250
    };

    /**
     * ext 整数字段名（与 {@link #EXT_INT_OFFSETS} 一一对应）
     */
    public static final String[] EXT_INT_FIELDS = {
            "短期支撑线", "中期支撑线", "长期支撑线", "klineType"
    };

    public static final int[] EXT_INT_OFFSETS = {
            OFF_SUP_SHORT, OFF_SUP_MID, OFF_SUP_LONG, OFF_KLINE_TYPE
    };


    // =================================================================================================================
    // 布尔位定义（按 ExtDataDTO 声明顺序分配，最多 64 个）

    public static final int FLAG_MONTH_BULL;              // 月多
    public static final int FLAG_MA_PRE_EMERGE;           // 均线预萌出
    public static final int FLAG_RPS_RED;                 // RPS红
    public static final int FLAG_SSF_BULL;                // SSF多
    public static final int FLAG_MA20_BULL;               // MA20多
    public static final int FLAG_MA5_BULL;                // MA5多
    public static final int FLAG_MA5_BEAR;                // MA5空
    public static final int FLAG_MA10_BULL;               // MA10多
    public static final int FLAG_MA10_BEAR;               // MA10空
    public static final int FLAG_MA20_BEAR;               // MA20空
    public static final int FLAG_SSF_BEAR;                // SSF空
    public static final int FLAG_ABOVE_MA20;              // 上MA20
    public static final int FLAG_BELOW_MA20;              // 下MA20
    public static final int FLAG_ABOVE_SSF;               // 上SSF
    public static final int FLAG_BELOW_SSF;               // 下SSF
    public static final int FLAG_HIGH_N60;                // N60日新高
    public static final int FLAG_HIGH_N100;               // N100日新高
    public static final int FLAG_HIGH_ALL;                // 历史新高
    public static final int FLAG_HIGH_100D;               // 百日新高
    public static final int FLAG_MA_EMERGE;               // 均线萌出
    public static final int FLAG_MA_SMALL_BULL;           // 小均线多头
    public static final int FLAG_MA_BIG_BULL;             // 大均线多头
    public static final int FLAG_MA_MULTI_BULL;           // 均线大多头
    public static final int FLAG_MA_EXTREME_BULL;         // 均线极多头
    public static final int FLAG_RPS_RED_1;               // RPS一线红
    public static final int FLAG_RPS_RED_2;               // RPS双线红
    public static final int FLAG_RPS_RED_3;               // RPS三线红
    public static final int FLAG_RPS_RED_3_FIRST;         // 首次三线红
    public static final int FLAG_POCKET_PIVOT;            // 口袋支点
    public static final int FLAG_LONG_UPPER_BEAR;         // 上影大阴
    public static final int FLAG_HIGH_VOL_LONG_UPPER_BEAR;// 高位爆量上影大阴
    public static final int FLAG_LIMIT_UP;                // 涨停
    public static final int FLAG_LIMIT_DOWN;              // 跌停
    public static final int FLAG_XZZB;                    // XZZB
    public static final int FLAG_BSQJ;                    // BSQJ


    /**
     * ext：字段名 → CSV 列下标
     */
    public static final Map<String, Integer> EXT_CSV_INDEX;

    /**
     * ext：CSV 列数（校验用）
     */
    public static final int EXT_CSV_COLUMNS;


    /**
     * 列下标 → 记录内偏移（-1 表示该列不落盘）；数值/整数/布尔各一张
     */
    public static final int[] COL_TO_NUM_OFFSET;
    public static final int[] COL_TO_INT_OFFSET;
    public static final int[] COL_TO_FLAG_BIT;


    static {
        List<Field> extFields = declaredValueFields(ExtDataDTO.class);
        EXT_CSV_COLUMNS = extFields.size();

        Map<String, Integer> csvIndex = new HashMap<>(EXT_CSV_COLUMNS * 2);
        for (int i = 0; i < extFields.size(); i++) {
            csvIndex.put(extFields.get(i).getName(), i);
        }
        EXT_CSV_INDEX = Collections.unmodifiableMap(csvIndex);

        COL_TO_NUM_OFFSET = new int[EXT_CSV_COLUMNS];
        COL_TO_INT_OFFSET = new int[EXT_CSV_COLUMNS];
        COL_TO_FLAG_BIT = new int[EXT_CSV_COLUMNS];
        java.util.Arrays.fill(COL_TO_NUM_OFFSET, -1);
        java.util.Arrays.fill(COL_TO_INT_OFFSET, -1);
        java.util.Arrays.fill(COL_TO_FLAG_BIT, -1);

        for (int i = 0; i < EXT_NUM_FIELDS.length; i++) {
            COL_TO_NUM_OFFSET[requireCol(EXT_NUM_FIELDS[i])] = EXT_NUM_OFFSETS[i];
        }
        for (int i = 0; i < EXT_INT_FIELDS.length; i++) {
            COL_TO_INT_OFFSET[requireCol(EXT_INT_FIELDS[i])] = EXT_INT_OFFSETS[i];
        }

        // 布尔位：按声明顺序给每个 boolean 字段分配 0..34
        int bit = 0;
        for (Field f : extFields) {
            if (f.getType() == boolean.class || f.getType() == Boolean.class) {
                COL_TO_FLAG_BIT[requireCol(f.getName())] = bit++;
            }
        }
        if (bit > 64) {
            throw new IllegalStateException("ext boolean 字段数超过 64：" + bit);
        }

        FLAG_MONTH_BULL = flagBit("月多");
        FLAG_MA_PRE_EMERGE = flagBit("均线预萌出");
        FLAG_RPS_RED = flagBit("RPS红");
        FLAG_SSF_BULL = flagBit("SSF多");
        FLAG_MA20_BULL = flagBit("MA20多");
        FLAG_MA5_BULL = flagBit("MA5多");
        FLAG_MA5_BEAR = flagBit("MA5空");
        FLAG_MA10_BULL = flagBit("MA10多");
        FLAG_MA10_BEAR = flagBit("MA10空");
        FLAG_MA20_BEAR = flagBit("MA20空");
        FLAG_SSF_BEAR = flagBit("SSF空");
        FLAG_ABOVE_MA20 = flagBit("上MA20");
        FLAG_BELOW_MA20 = flagBit("下MA20");
        FLAG_ABOVE_SSF = flagBit("上SSF");
        FLAG_BELOW_SSF = flagBit("下SSF");
        FLAG_HIGH_N60 = flagBit("N60日新高");
        FLAG_HIGH_N100 = flagBit("N100日新高");
        FLAG_HIGH_ALL = flagBit("历史新高");
        FLAG_HIGH_100D = flagBit("百日新高");
        FLAG_MA_EMERGE = flagBit("均线萌出");
        FLAG_MA_SMALL_BULL = flagBit("小均线多头");
        FLAG_MA_BIG_BULL = flagBit("大均线多头");
        FLAG_MA_MULTI_BULL = flagBit("均线大多头");
        FLAG_MA_EXTREME_BULL = flagBit("均线极多头");
        FLAG_RPS_RED_1 = flagBit("RPS一线红");
        FLAG_RPS_RED_2 = flagBit("RPS双线红");
        FLAG_RPS_RED_3 = flagBit("RPS三线红");
        FLAG_RPS_RED_3_FIRST = flagBit("首次三线红");
        FLAG_POCKET_PIVOT = flagBit("口袋支点");
        FLAG_LONG_UPPER_BEAR = flagBit("上影大阴");
        FLAG_HIGH_VOL_LONG_UPPER_BEAR = flagBit("高位爆量上影大阴");
        FLAG_LIMIT_UP = flagBit("涨停");
        FLAG_LIMIT_DOWN = flagBit("跌停");
        FLAG_XZZB = flagBit("XZZB");
        FLAG_BSQJ = flagBit("BSQJ");
    }


    private static List<Field> declaredValueFields(Class<?> clazz) {
        List<Field> list = new ArrayList<>();
        for (Field f : clazz.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) {
                continue;
            }
            list.add(f);
        }
        return list;
    }

    private static int requireCol(String name) {
        Integer idx = EXT_CSV_INDEX.get(name);
        if (idx == null) {
            throw new IllegalStateException("ExtDataDTO 中不存在字段：" + name);
        }
        return idx;
    }

    private static int flagBit(String name) {
        Integer idx = EXT_CSV_INDEX.get(name);
        if (idx == null || COL_TO_FLAG_BIT[idx] < 0) {
            throw new IllegalStateException("不是 Boolean 字段：" + name);
        }
        return COL_TO_FLAG_BIT[idx];
    }


    // =================================================================================================================


    /**
     * 校验一行 ext CSV 的列数（首行校验一次即可）
     */
    public static void validateExtColumns(int csvColumns) {
        if (csvColumns != EXT_CSV_COLUMNS) {
            throw new IllegalStateException(String.format(
                    "ext CSV 列数[%s] != ExtDataDTO 字段数[%s]，数据格式已变化，请升级 BtV2Schema",
                    csvColumns, EXT_CSV_COLUMNS));
        }
    }


    public static String describe() {
        return String.format("BtV2Schema{v=%s, record=%sB, chunkDays=%s, extCols=%s}",
                             VERSION, RECORD_BYTES, CHUNK_DAYS, EXT_CSV_COLUMNS);
    }

}
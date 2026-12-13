package com.bebopze.tdx.quant.backtest.v2.dataset;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;


/**
 * v2 每日门禁（由 v1 语义预计算得到，引擎只读）。
 *
 * <p>
 * 包含：
 * <ul>
 *     <li>主线板块 topN（LV3 月多/预萌出 + RPS红 + SSF多，再按 涨停榜TOP5 + 百日新高TOP1 过滤）；</li>
 *     <li>个股 → 是否 IN 主线板块（按日 bitset）；</li>
 *     <li>板块每日强弱位（月多/预萌出/RPS红/SSF多/MA5空/SSF空/MA10空/MA20空）——卖出 S_topBlock 要用；</li>
 *     <li>大盘每日：牛熊、中期顶底、仓位上限、MA50占比等；</li>
 *     <li>个股 → 所属板块（CSR）。</li>
 * </ul>
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2Gates {


    public static final int MAGIC = 0x42545633;   // "BTV3"
    public static final int VERSION = 1;

    /**
     * 板块位
     */
    public static final int B_VALID = 1;
    public static final int B_MONTH_BULL = 1 << 1;
    public static final int B_MA_PRE_EMERGE = 1 << 2;
    public static final int B_RPS_RED = 1 << 3;
    public static final int B_SSF_BULL = 1 << 4;
    public static final int B_MA5_BEAR = 1 << 5;
    public static final int B_SSF_BEAR = 1 << 6;
    public static final int B_MA10_BEAR = 1 << 7;
    public static final int B_MA20_BEAR = 1 << 8;

    /**
     * 大盘位
     */
    public static final int M_BEAR = 1;
    public static final int M_BOTTOM = 1 << 1;
    public static final int M_MID2 = 1 << 2;


    private final int dayCount;
    private final int stockCount;
    private final int blockCount;

    private final String[] blockCodes;

    /**
     * [block][day] 位集合
     */
    private final short[][] blockFlags;

    /**
     * 个股 → 板块（CSR）
     */
    private final int[] stockBlockStart;
    private final int[] stockBlockList;

    /**
     * [day][ceil(stockCount/64)] 是否 IN 主线板块
     */
    private final long[][] inTopBlockBits;

    /**
     * [day] 仓位上限（0~1）
     */
    private final double[] positionLimitRate;

    /**
     * [day] {@link #M_BEAR} / {@link #M_BOTTOM}
     */
    private final byte[] marketFlags;

    /**
     * [day] [ma50Pct, marketLowDay, stockMonthBullPct, blockMonthBullPct, highLowDiff, rightSellPct]
     */
    private final double[][] market;

    /**
     * [day] 主线板块 code 列表（日志/排查用）
     */
    private final String[][] topBlockCodes;


    public BtV2Gates(int dayCount, int stockCount, String[] blockCodes,
                     short[][] blockFlags,
                     int[] stockBlockStart, int[] stockBlockList,
                     long[][] inTopBlockBits, double[] positionLimitRate,
                     byte[] marketFlags, double[][] market, String[][] topBlockCodes) {
        this.dayCount = dayCount;
        this.stockCount = stockCount;
        this.blockCount = blockCodes.length;
        this.blockCodes = blockCodes;
        this.blockFlags = blockFlags;
        this.stockBlockStart = stockBlockStart;
        this.stockBlockList = stockBlockList;
        this.inTopBlockBits = inTopBlockBits;
        this.positionLimitRate = positionLimitRate;
        this.marketFlags = marketFlags;
        this.market = market;
        this.topBlockCodes = topBlockCodes;
    }


    public int dayCount() {
        return dayCount;
    }

    public int stockCount() {
        return stockCount;
    }

    public int blockCount() {
        return blockCount;
    }

    public String blockCode(int blockIdx) {
        return blockCodes[blockIdx];
    }

    public short blockFlags(int blockIdx, int dayIdx) {
        return blockFlags[blockIdx][dayIdx];
    }

    public boolean inTopBlock(int dayIdx, int stockOrdinal) {
        long[] words = inTopBlockBits[dayIdx];
        return (words[stockOrdinal >>> 6] & (1L << (stockOrdinal & 63))) != 0;
    }

    public double positionLimitRate(int dayIdx) {
        return positionLimitRate[dayIdx];
    }

    public byte marketFlags(int dayIdx) {
        return marketFlags[dayIdx];
    }

    public boolean isBear(int dayIdx) {
        return (marketFlags[dayIdx] & M_BEAR) != 0;
    }

    public boolean isBottom(int dayIdx) {
        return (marketFlags[dayIdx] & M_BOTTOM) != 0;
    }

    public double[] market(int dayIdx) {
        return market[dayIdx];
    }

    public String[] topBlockCodes(int dayIdx) {
        return topBlockCodes[dayIdx];
    }

    /**
     * 个股所属板块（blockIdx）
     */
    public int[] blocksOf(int stockOrdinal) {
        int from = stockBlockStart[stockOrdinal];
        int to = stockBlockStart[stockOrdinal + 1];
        int[] out = new int[to - from];
        System.arraycopy(stockBlockList, from, out, 0, out.length);
        return out;
    }

    public int[] stockBlockStart() {
        return stockBlockStart;
    }

    public int[] stockBlockList() {
        return stockBlockList;
    }


    // =================================================================================================================
    // I/O

    public static void write(Path file, BtV2Gates g) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(
                new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16))) {

            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeInt(g.dayCount);
            out.writeInt(g.stockCount);
            out.writeInt(g.blockCount);

            for (String code : g.blockCodes) {
                out.writeUTF(code == null ? "" : code);
            }
            for (int b = 0; b < g.blockCount; b++) {
                for (int d = 0; d < g.dayCount; d++) {
                    out.writeShort(g.blockFlags[b][d]);
                }
            }
            for (int i = 0; i < g.stockCount + 1; i++) {
                out.writeInt(g.stockBlockStart[i]);
            }
            for (int v : g.stockBlockList) {
                out.writeInt(v);
            }
            for (int d = 0; d < g.dayCount; d++) {
                for (long v : g.inTopBlockBits[d]) {
                    out.writeLong(v);
                }
            }
            for (double v : g.positionLimitRate) {
                out.writeDouble(v);
            }
            for (byte b : g.marketFlags) {
                out.writeByte(b);
            }
            for (int d = 0; d < g.dayCount; d++) {
                for (double v : g.market[d]) {
                    out.writeDouble(v);
                }
            }
            for (int d = 0; d < g.dayCount; d++) {
                String[] codes = g.topBlockCodes[d];
                out.writeInt(codes == null ? 0 : codes.length);
                if (codes != null) {
                    for (String c : codes) {
                        out.writeUTF(c);
                    }
                }
            }
        }
        Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }


    public static BtV2Gates read(Path file) throws IOException {
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(Files.newInputStream(file), 1 << 16))) {

            if (in.readInt() != MAGIC) {
                throw new IOException("gates.bin magic 非法");
            }
            int version = in.readInt();
            if (version != VERSION) {
                throw new IOException("gates.bin 版本不兼容：" + version);
            }
            int dayCount = in.readInt();
            int stockCount = in.readInt();
            int blockCount = in.readInt();

            String[] codes = new String[blockCount];
            for (int i = 0; i < blockCount; i++) {
                codes[i] = in.readUTF();
            }
            short[][] blockFlags = new short[blockCount][dayCount];
            for (int b = 0; b < blockCount; b++) {
                for (int d = 0; d < dayCount; d++) {
                    blockFlags[b][d] = in.readShort();
                }
            }
            int[] start = new int[stockCount + 1];
            for (int i = 0; i <= stockCount; i++) {
                start[i] = in.readInt();
            }
            int[] list = new int[start[stockCount]];
            for (int i = 0; i < list.length; i++) {
                list[i] = in.readInt();
            }
            int words = (stockCount + 63) / 64;
            long[][] bits = new long[dayCount][words];
            for (int d = 0; d < dayCount; d++) {
                for (int w = 0; w < words; w++) {
                    bits[d][w] = in.readLong();
                }
            }
            double[] limit = new double[dayCount];
            for (int d = 0; d < dayCount; d++) {
                limit[d] = in.readDouble();
            }
            byte[] mf = new byte[dayCount];
            for (int d = 0; d < dayCount; d++) {
                mf[d] = in.readByte();
            }
            double[][] market = new double[dayCount][6];
            for (int d = 0; d < dayCount; d++) {
                for (int i = 0; i < 6; i++) {
                    market[d][i] = in.readDouble();
                }
            }
            String[][] topCodes = new String[dayCount][];
            for (int d = 0; d < dayCount; d++) {
                int n = in.readInt();
                topCodes[d] = new String[n];
                for (int i = 0; i < n; i++) {
                    topCodes[d][i] = in.readUTF();
                }
            }

            return new BtV2Gates(dayCount, stockCount, codes, blockFlags, start, list,
                                 bits, limit, mf, market, topCodes);
        }
    }


    public static Path fileOf(Path datasetDir) {
        return datasetDir.resolve("gates.bin");
    }

    public static boolean exists(Path datasetDir) {
        return Files.exists(fileOf(datasetDir));
    }

    public static Map<String, Integer> indexOf(String[] codes) {
        Map<String, Integer> m = new java.util.HashMap<>(codes.length * 2);
        for (int i = 0; i < codes.length; i++) {
            m.put(codes[i], i);
        }
        return m;
    }

}

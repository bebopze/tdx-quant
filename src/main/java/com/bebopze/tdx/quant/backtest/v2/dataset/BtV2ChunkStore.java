package com.bebopze.tdx.quant.backtest.v2.dataset;

import com.github.luben.zstd.Zstd;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.*;


/**
 * v2 分块列存读取器。
 *
 * <p>
 * 布局：数据集目录下 {@code chunk-000.zst, chunk-001.zst, ...}，每块覆盖 {@link #chunkDays()} 个交易日。
 * 块内：{@code [股票序 × 块内天序] × RECORD_BYTES}，即同一只股票的块内切片连续。
 *
 * <p>
 * 读取按「天」进行：解压整块 → 逐股票把当天 272 B 拷进 {@link BtV2DaySnapshot}。
 * 块缓存最多 {@link #CHUNK_CACHE} 个（每块 ≈ 5859 × 64 × 272 ≈ 102 MB），
 * 因此堆占用 ≈ 300 MB 上限；实际扫描时顺序推进，通常只驻留 1~2 块。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2ChunkStore implements Closeable {


    private static final int CHUNK_CACHE = 3;


    private final Path dir;
    private final int chunkDays;
    private final int stockCount;
    private final int dayCount;
    private final int recordBytes;

    private final Map<Integer, ByteBuffer> cache = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, ByteBuffer> eldest) {
            return size() > CHUNK_CACHE;
        }
    };


    public BtV2ChunkStore(Path dir, int chunkDays, int stockCount, int dayCount, int recordBytes) {
        this.dir = dir;
        this.chunkDays = chunkDays;
        this.stockCount = stockCount;
        this.dayCount = dayCount;
        this.recordBytes = recordBytes;
    }


    public int chunkDays() {
        return chunkDays;
    }

    public int chunkCount() {
        return (dayCount + chunkDays - 1) / chunkDays;
    }

    public int daysInChunk(int chunkIdx) {
        return Math.min(chunkDays, dayCount - chunkIdx * chunkDays);
    }


    /**
     * 读取某一天的截面，填入 snapshot
     */
    public void readDay(int dayIdx, BtV2DaySnapshot snap) throws IOException {
        if (dayIdx < 0 || dayIdx >= dayCount) {
            throw new IllegalArgumentException("dayIdx out of range: " + dayIdx);
        }

        int chunkIdx = dayIdx / chunkDays;
        int inChunk = dayIdx % chunkDays;
        int days = daysInChunk(chunkIdx);

        ByteBuffer buf = chunk(chunkIdx);

        int valid = 0;
        for (int s = 0; s < stockCount; s++) {
            int base = (s * days + inChunk) * recordBytes;

            double close = buf.getDouble(base + OFF_CLOSE);
            snap.close[s] = close;

            snap.open[s] = buf.getDouble(base + OFF_OPEN);
            snap.high[s] = buf.getDouble(base + OFF_HIGH);
            snap.low[s] = buf.getDouble(base + OFF_LOW);
            snap.amo[s] = buf.getDouble(base + OFF_AMO);
            snap.changePct[s] = buf.getDouble(base + OFF_CHANGE_PCT);

            snap.ma5[s] = buf.getDouble(base + OFF_MA5);
            snap.ma10[s] = buf.getDouble(base + OFF_MA10);
            snap.ma20[s] = buf.getDouble(base + OFF_MA20);
            snap.ma200[s] = buf.getDouble(base + OFF_MA200);
            snap.ma250[s] = buf.getDouble(base + OFF_MA250);
            snap.ssf[s] = buf.getDouble(base + OFF_SSF);

            snap.rps10[s] = buf.getDouble(base + OFF_RPS10);
            snap.rps20[s] = buf.getDouble(base + OFF_RPS20);
            snap.rps50[s] = buf.getDouble(base + OFF_RPS50);
            snap.rps120[s] = buf.getDouble(base + OFF_RPS120);
            snap.rps250[s] = buf.getDouble(base + OFF_RPS250);

            snap.gainN20[s] = buf.getDouble(base + OFF_GAIN_N20);
            snap.gainN250[s] = buf.getDouble(base + OFF_GAIN_N250);

            snap.devC_SSF[s] = buf.getDouble(base + OFF_DEV_C_SSF);
            snap.devC_MA5[s] = buf.getDouble(base + OFF_DEV_C_MA5);
            snap.devC_MA10[s] = buf.getDouble(base + OFF_DEV_C_MA10);
            snap.devC_MA20[s] = buf.getDouble(base + OFF_DEV_C_MA20);
            snap.devC_MA30[s] = buf.getDouble(base + OFF_DEV_C_MA30);
            snap.devC_MA50[s] = buf.getDouble(base + OFF_DEV_C_MA50);
            snap.devC_MA60[s] = buf.getDouble(base + OFF_DEV_C_MA60);
            snap.devC_MA100[s] = buf.getDouble(base + OFF_DEV_C_MA100);
            snap.devC_MA120[s] = buf.getDouble(base + OFF_DEV_C_MA120);
            snap.devC_MA150[s] = buf.getDouble(base + OFF_DEV_C_MA150);
            snap.devC_MA200[s] = buf.getDouble(base + OFF_DEV_C_MA200);
            snap.devC_MA250[s] = buf.getDouble(base + OFF_DEV_C_MA250);
            snap.devH_SSF[s] = buf.getDouble(base + OFF_DEV_H_SSF);
            snap.rpsSum5[s] = buf.getDouble(base + OFF_RPS_SUM5);
            snap.ma30[s] = buf.getDouble(base + OFF_MA30);
            snap.ma50[s] = buf.getDouble(base + OFF_MA50);
            snap.ma60[s] = buf.getDouble(base + OFF_MA60);
            snap.ma100[s] = buf.getDouble(base + OFF_MA100);
            snap.ma120[s] = buf.getDouble(base + OFF_MA120);
            snap.ma150[s] = buf.getDouble(base + OFF_MA150);
            snap.devH_MA5[s] = buf.getDouble(base + OFF_H_MA5);
            snap.devH_MA10[s] = buf.getDouble(base + OFF_H_MA10);
            snap.devH_MA20[s] = buf.getDouble(base + OFF_H_MA20);
            snap.devH_MA30[s] = buf.getDouble(base + OFF_H_MA30);
            snap.devH_MA50[s] = buf.getDouble(base + OFF_H_MA50);
            snap.devH_MA60[s] = buf.getDouble(base + OFF_H_MA60);
            snap.devH_MA100[s] = buf.getDouble(base + OFF_H_MA100);
            snap.devH_MA120[s] = buf.getDouble(base + OFF_H_MA120);
            snap.devH_MA150[s] = buf.getDouble(base + OFF_H_MA150);
            snap.devH_MA200[s] = buf.getDouble(base + OFF_H_MA200);
            snap.devH_MA250[s] = buf.getDouble(base + OFF_H_MA250);

            snap.flags[s] = buf.getLong(base + OFF_FLAGS);
            snap.supShort[s] = buf.getInt(base + OFF_SUP_SHORT);
            snap.supMid[s] = buf.getInt(base + OFF_SUP_MID);
            snap.supLong[s] = buf.getInt(base + OFF_SUP_LONG);
            snap.klineType[s] = buf.getInt(base + OFF_KLINE_TYPE);

            if (!Double.isNaN(close)) {
                valid++;
            }
        }

        snap.dayIdx = dayIdx;
        snap.validCount = valid;
    }


    private ByteBuffer chunk(int chunkIdx) throws IOException {
        ByteBuffer cached = cache.get(chunkIdx);
        if (cached != null) {
            return cached;
        }

        Path file = dir.resolve(String.format("chunk-%03d.zst", chunkIdx));
        byte[] compressed = Files.readAllBytes(file);

        int rawSize = stockCount * daysInChunk(chunkIdx) * recordBytes;
        byte[] raw = Zstd.decompress(compressed, rawSize);
        if (raw.length != rawSize) {
            throw new IOException(String.format("chunk-%03d 解压长度异常：%s != %s", chunkIdx, raw.length, rawSize));
        }

        ByteBuffer buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        cache.put(chunkIdx, buf);
        return buf;
    }


    @Override
    public void close() {
        cache.clear();
    }

}

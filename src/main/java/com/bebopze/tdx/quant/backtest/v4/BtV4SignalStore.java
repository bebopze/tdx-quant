package com.bebopze.tdx.quant.backtest.v4;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Calendar;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * v4 动量/妖股信号缓存。
 *
 * <p>day-major 存储：每个交易日依次存放全部股票的一个字节。</p>
 * <ul>
 *     <li>bit0：动量股</li>
 *     <li>bit1：妖股</li>
 * </ul>
 *
 * <p>另存每只股票在回测起始日之前最后一个交易日（或最后一条可用 K 线）的
 * 动量/妖股状态，用于判断回测首日是否真的发生 false→true。</p>
 *
 * @author: bebopze
 * @date: 2026/12/30
 */
public final class BtV4SignalStore {


    public static final String FILE_NAME = "v4_signals.bin";

    private static final int MAGIC = 0x56345331;  // "V4S1"
    // v2：中期涨幅由 N20 切换为 N50（2026-12-30），公式变更必须废弃旧信号缓存。
    private static final int VERSION = 2;

    private final int dayCount;
    private final int stockCount;
    private final byte[] signals;
    private final byte[] initSignals;


    public BtV4SignalStore(int dayCount, int stockCount, byte[] signals, byte[] initSignals) {
        if (signals == null || signals.length != dayCount * stockCount) {
            throw new IllegalArgumentException("signals length mismatch");
        }
        if (initSignals == null || initSignals.length != stockCount) {
            throw new IllegalArgumentException("initSignals length mismatch");
        }
        this.dayCount = dayCount;
        this.stockCount = stockCount;
        this.signals = signals;
        this.initSignals = initSignals;
    }


    public static BtV4SignalStore loadOrNull(BtV2Dataset ds) throws IOException {
        Path file = ds.dir().resolve(FILE_NAME);
        if (!Files.exists(file)) {
            return null;
        }
        // 数据集被重建后（meta.bin 更新）信号缓存必须重算，避免新旧行情不一致。
        Path meta = ds.dir().resolve("meta.bin");
        if (Files.exists(meta)
                && Files.getLastModifiedTime(file).compareTo(Files.getLastModifiedTime(meta)) < 0) {
            return null;
        }
        BtV2Calendar calendar = ds.calendar();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 16))) {
            int magic = in.readInt();
            int version = in.readInt();
            int dayCount = in.readInt();
            int stockCount = in.readInt();
            int firstYmd = in.readInt();
            int lastYmd = in.readInt();

            if (magic != MAGIC || version != VERSION
                    || dayCount != ds.dayCount() || stockCount != ds.stockCount()
                    || firstYmd != calendar.ymd(0) || lastYmd != calendar.ymd(dayCount - 1)) {
                return null;
            }

            byte[] initSignals = new byte[stockCount];
            in.readFully(initSignals);
            byte[] signals = new byte[Math.multiplyExact(dayCount, stockCount)];
            in.readFully(signals);

            return new BtV4SignalStore(dayCount, stockCount, signals, initSignals);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }


    public static void save(BtV2Dataset ds, byte[] signals, byte[] initSignals) throws IOException {
        BtV2Calendar calendar = ds.calendar();
        int dayCount = ds.dayCount();
        int stockCount = ds.stockCount();

        Path target = ds.dir().resolve(FILE_NAME);
        Path tmp = ds.dir().resolve(FILE_NAME + ".tmp");
        try (DataOutputStream out = new DataOutputStream(
                new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16))) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeInt(dayCount);
            out.writeInt(stockCount);
            out.writeInt(calendar.ymd(0));
            out.writeInt(calendar.ymd(dayCount - 1));
            out.write(initSignals);
            out.write(signals);
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }


    public boolean momentum(int dayIdx, int stockOrdinal) {
        return (signals[dayIdx * stockCount + stockOrdinal] & 1) != 0;
    }

    public boolean yao(int dayIdx, int stockOrdinal) {
        return (signals[dayIdx * stockCount + stockOrdinal] & 2) != 0;
    }

    public boolean initMomentum(int stockOrdinal) {
        return (initSignals[stockOrdinal] & 1) != 0;
    }

    public boolean initYao(int stockOrdinal) {
        return (initSignals[stockOrdinal] & 2) != 0;
    }

    public int dayCount() {
        return dayCount;
    }

    public int stockCount() {
        return stockCount;
    }

}

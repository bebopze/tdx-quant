package com.bebopze.tdx.quant.backtest.v2.dataset;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Set;

import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.*;


/**
 * v2 数据集（只读）。
 *
 * <p>
 * 目录结构：
 * <pre>
 * data/v2/&lt;key&gt;/
 *   meta.bin
 *   chunk-000.zst
 *   chunk-001.zst
 *   ...
 * </pre>
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
public final class BtV2Dataset implements Closeable {


    public static final int MAGIC = 0x42545632;   // "BTV2"

    private final String key;
    private final Path dir;
    private final int schemaVersion;
    private final int recordBytes;
    private final int chunkDays;
    private final BtV2Calendar calendar;
    private final BtV2Universe universe;
    private final Set<Integer> stockTypes;
    private final LocalDate buildDate;

    private final BtV2ChunkStore store;


    private BtV2Dataset(String key,
                        Path dir,
                        int schemaVersion,
                        int recordBytes,
                        int chunkDays,
                        BtV2Calendar calendar,
                        BtV2Universe universe,
                        Set<Integer> stockTypes,
                        LocalDate buildDate) {
        this.key = key;
        this.dir = dir;
        this.schemaVersion = schemaVersion;
        this.recordBytes = recordBytes;
        this.chunkDays = chunkDays;
        this.calendar = calendar;
        this.universe = universe;
        this.stockTypes = stockTypes;
        this.buildDate = buildDate;
        this.store = new BtV2ChunkStore(dir, chunkDays, universe.size(), calendar.size(), recordBytes);
    }


    // =================================================================================================================
    // open / meta

    public static BtV2Dataset open(Path dir) throws IOException {
        Path meta = dir.resolve("meta.bin");
        if (!Files.exists(meta)) {
            throw new IOException("数据集不存在：" + dir);
        }

        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(meta), 1 << 16))) {
            int magic = in.readInt();
            if (magic != MAGIC) {
                throw new IOException("meta.bin 非法（magic=" + Integer.toHexString(magic) + "）");
            }

            int version = in.readInt();
            int recordBytes = in.readInt();
            int chunkDays = in.readInt();
            int dayCount = in.readInt();
            int stockCount = in.readInt();

            int[] ymd = new int[dayCount];
            for (int i = 0; i < dayCount; i++) {
                ymd[i] = in.readInt();
            }

            long[] ids = new long[stockCount];
            String[] codes = new String[stockCount];
            String[] names = new String[stockCount];
            int[] types = new int[stockCount];
            for (int i = 0; i < stockCount; i++) {
                ids[i] = in.readLong();
                codes[i] = in.readUTF();
                names[i] = in.readUTF();
                types[i] = in.readInt();
            }

            LocalDate buildDate = LocalDate.ofEpochDay(in.readLong());
            int typeCount = in.readInt();
            java.util.LinkedHashSet<Integer> typeSet = new java.util.LinkedHashSet<>();
            for (int i = 0; i < typeCount; i++) {
                typeSet.add(in.readInt());
            }

            if (version != VERSION || recordBytes != RECORD_BYTES) {
                throw new IOException(String.format(
                        "数据集 schema 不兼容：dataset{v=%s, record=%s} != code{v=%s, record=%s}，请重建",
                        version, recordBytes, VERSION, RECORD_BYTES));
            }

            BtV2Calendar calendar = new BtV2Calendar(ymd);
            BtV2Universe universe = new BtV2Universe(ids, codes, names, types);

            return new BtV2Dataset(dir.getFileName().toString(), dir, version, recordBytes, chunkDays,
                                   calendar, universe, typeSet, buildDate);
        }
    }


    public static void writeMeta(Path dir,
                          int dayCount,
                          int[] ymd,
                          int stockCount,
                          long[] ids,
                          String[] codes,
                          String[] names,
                          int[] types,
                          Set<Integer> stockTypes) throws IOException {
        Path tmp = dir.resolve("meta.bin.tmp");
        try (DataOutputStream out = new DataOutputStream(
                new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16))) {

            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeInt(RECORD_BYTES);
            out.writeInt(CHUNK_DAYS);
            out.writeInt(dayCount);
            out.writeInt(stockCount);

            for (int i = 0; i < dayCount; i++) {
                out.writeInt(ymd[i]);
            }

            for (int i = 0; i < stockCount; i++) {
                out.writeLong(ids[i]);
                out.writeUTF(codes[i]);
                out.writeUTF(names[i] == null ? "" : names[i]);
                out.writeInt(types[i]);
            }

            out.writeLong(LocalDate.now().toEpochDay());
            out.writeInt(stockTypes.size());
            for (Integer t : stockTypes) {
                out.writeInt(t);
            }
        }
        Files.move(tmp, dir.resolve("meta.bin"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }


    // =================================================================================================================

    public String key() {
        return key;
    }

    public Path dir() {
        return dir;
    }

    public BtV2Calendar calendar() {
        return calendar;
    }

    public BtV2Universe universe() {
        return universe;
    }

    public int dayCount() {
        return calendar.size();
    }

    public int stockCount() {
        return universe.size();
    }

    public LocalDate buildDate() {
        return buildDate;
    }

    public Set<Integer> stockTypes() {
        return stockTypes;
    }

    public BtV2DaySnapshot newSnapshot() {
        return new BtV2DaySnapshot(stockCount());
    }

    public void readDay(int dayIdx, BtV2DaySnapshot snap) throws IOException {
        store.readDay(dayIdx, snap);
    }

    /**
     * 数据集占用磁盘（Chunk 文件合计）
     */
    public long diskBytes() throws IOException {
        try (var stream = Files.list(dir)) {
            return stream.filter(p -> p.getFileName().toString().endsWith(".zst"))
                         .mapToLong(p -> {
                             try {
                                 return Files.size(p);
                             } catch (IOException e) {
                                 return 0L;
                             }
                         })
                         .sum();
        }
    }


    @Override
    public void close() {
        store.close();
    }

}

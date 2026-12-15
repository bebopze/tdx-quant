package com.bebopze.tdx.quant.backtest.v2.dataset;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.common.constant.TdxConst;
import com.bebopze.tdx.quant.common.domain.dto.kline.KlineDTO;
import com.bebopze.tdx.quant.common.util.CompressUtil;
import com.bebopze.tdx.quant.dal.entity.BaseBlockDO;
import com.bebopze.tdx.quant.dal.entity.BaseStockDO;
import com.bebopze.tdx.quant.dal.mapper.BaseStockMapper;
import com.bebopze.tdx.quant.dal.service.IBaseBlockService;
import com.github.luben.zstd.ZstdOutputStream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.*;


/**
 * v2 数据集构建器。
 *
 * <p>
 * 一次构建、多次复用：把 {@code base_stock.kline_his / ext_data_his}（zstd + JSON String[]）
 * 转成 day-major 定长记录 + zstd 分块，落盘为可重复读取的数据集。
 *
 * <p>
 * 内存：逐页（默认 32 只）读取源数据，单页峰值 ≈ 100 MB；不保留任何 DTO 列表。
 * 磁盘：10 年 A+ETF 约 1.2 ~ 1.5 GB（压缩后）。
 *
 * <p>
 * 核心构建逻辑做成 {@code static} + {@link PageSource}，便于：Spring 注入的 Mapper、
 * 以及无 Spring 的 {@code BtV2DatasetCli}（纯 JDBC）共用同一份实现。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@Slf4j
@Component
public class BtV2DatasetBuilder {


    public static final String DEFAULT_DATA_DIR = "data/v2";
    public static final int PAGE_SIZE = 32;


    /**
     * 分页数据源（按 id 升序）
     */
    @FunctionalInterface
    public interface PageSource {
        List<BaseStockDO> page(Long afterId, Set<Integer> types, int limit) throws Exception;
    }


    @Autowired
    private BaseStockMapper baseStockMapper;

    @Autowired
    private IBaseBlockService baseBlockService;

    @Value("${bt.v2.data-dir:" + DEFAULT_DATA_DIR + "}")
    private String dataDir = DEFAULT_DATA_DIR;


    public void setDataDir(String dataDir) {
        this.dataDir = dataDir;
    }


    // =================================================================================================================
    // 公共 API

    public Path root() {
        return Paths.get(dataDir).toAbsolutePath().normalize();
    }


    public String datasetKey(LocalDate start, LocalDate end, Set<Integer> typeSet) {
        String types = typeSet.stream().sorted().map(String::valueOf).collect(Collectors.joining("-"));
        return String.format("%s_%s_t%s_v%s", start, end, types, VERSION);
    }


    public Path datasetDir(LocalDate start, LocalDate end, Set<Integer> typeSet) {
        return root().resolve(datasetKey(start, end, typeSet));
    }


    /**
     * 查找能覆盖请求区间的已有数据集。
     *
     * <p>精确 key 不存在时，允许复用 start <= 请求 start 且 end >= 请求 end 的同类型数据集。
     * 注意：目录 end 只是构建时请求区间，实际数据日仍以 meta/calendar 的 lastDate 为准。</p>
     */
    public Path findContaining(LocalDate start, LocalDate end, Set<Integer> typeSet) {
        Path exact = datasetDir(start, end, typeSet);
        if (Files.exists(exact.resolve("meta.bin"))) return exact;
        Path root = root();
        if (!Files.isDirectory(root)) return null;
        String types = normalizeTypes(typeSet).stream().sorted().map(String::valueOf)
                                              .collect(Collectors.joining("-"));
        Pattern p = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})_(\\d{4}-\\d{2}-\\d{2})_t([\\d-]+)_v(\\d+)$");
        Path best = null;
        LocalDate bestEnd = null;
        try (var stream = Files.list(root)) {
            for (Path dir : stream.filter(Files::isDirectory).collect(Collectors.toList())) {
                Matcher m = p.matcher(dir.getFileName().toString());
                if (!m.matches()) continue;
                LocalDate ds = LocalDate.parse(m.group(1));
                LocalDate de = LocalDate.parse(m.group(2));
                String dt = m.group(3);
                int version = Integer.parseInt(m.group(4));
                if (version != VERSION || !types.equals(dt)) continue;
                if (ds.isAfter(start) || de.isBefore(end)) continue;
                if (!Files.exists(dir.resolve("meta.bin"))) continue;
                if (best == null || de.isBefore(bestEnd)) {
                    best = dir;
                    bestEnd = de;
                }
            }
        } catch (IOException e) {
            log.warn("findContaining fail: {}", e.getMessage());
        }
        return best;
    }

    public Path resolveDatasetDir(LocalDate start, LocalDate end, Set<Integer> typeSet) {
        return findContaining(start, end, typeSet);
    }

    public boolean exists(LocalDate start, LocalDate end, Set<Integer> typeSet) {
        return Files.exists(datasetDir(start, end, typeSet).resolve("meta.bin"));
    }


    /**
     * 存在则打开，否则构建
     */
    public BtV2Dataset openOrBuild(LocalDate start,
                                   LocalDate end,
                                   Set<Integer> typeSet,
                                   boolean force) throws IOException {
        Path dir = datasetDir(start, end, typeSet);
        if (force || !Files.exists(dir.resolve("meta.bin"))) {
            build(start, end, typeSet, force);
        }
        return BtV2Dataset.open(dir);
    }


    /**
     * 构建数据集（Spring 环境）
     */
    public BuildReport build(LocalDate start, LocalDate end, Set<Integer> typeSet, boolean force) throws IOException {
        final Set<Integer> types = normalizeTypes(typeSet);
        final Path dir = datasetDir(start, end, types);

        int[] ymd = loadCalendar(start, end);
        if (ymd.length == 0) {
            throw new IllegalStateException("交易日历为空：" + start + " ~ " + end);
        }

        return buildStatic(dir, ymd, types,
                           (afterId, ts, limit) -> baseStockMapper.listByCursor(3, ts, afterId, limit),
                           force);
    }


    public int[] loadCalendar(LocalDate start, LocalDate end) {
        BaseBlockDO indexBlock = baseBlockService.getByCodeAndUpdateType(TdxConst.INDEX_BLOCK, 3);
        if (indexBlock == null) {
            throw new IllegalStateException("指数板块不存在：" + TdxConst.INDEX_BLOCK);
        }
        List<KlineDTO> klineList = indexBlock.getKlineDTOList();
        if (klineList == null || klineList.isEmpty()) {
            throw new IllegalStateException("指数板块无 K 线：" + TdxConst.INDEX_BLOCK);
        }

        return klineList.stream()
                        .map(KlineDTO::getDate)
                        .filter(Objects::nonNull)
                        .filter(d -> !d.isBefore(start) && !d.isAfter(end))
                        .distinct()
                        .sorted()
                        .mapToInt(d -> d.getYear() * 10000 + d.getMonthValue() * 100 + d.getDayOfMonth())
                        .toArray();
    }


    // =================================================================================================================
    // 核心实现（无 Spring 依赖）

    public static BuildReport buildStatic(Path dir,
                                          int[] ymd,
                                          Set<Integer> typeSet,
                                          PageSource source,
                                          boolean force) throws IOException {

        final Set<Integer> types = normalizeTypes(typeSet);
        Path root = dir.getParent();
        if (root != null && !dir.normalize().startsWith(root)) {
            throw new IllegalStateException("非法数据集目录：" + dir);
        }
        Files.createDirectories(dir);
        if (force) {
            cleanDir(dir);
        }

        long t0 = System.currentTimeMillis();
        BtV2Calendar calendar = new BtV2Calendar(ymd);
        int chunkCount = (ymd.length + CHUNK_DAYS - 1) / CHUNK_DAYS;

        log.info("BtV2 dataset build start     >>>     dir : {} , days : {} , chunks : {} , types : {}",
                 dir, ymd.length, chunkCount, types);

        ZstdOutputStream[] zouts = new ZstdOutputStream[chunkCount];
        OutputStream[] raws = new OutputStream[chunkCount];
        for (int c = 0; c < chunkCount; c++) {
            Path tmp = dir.resolve(String.format("chunk-%03d.zst.tmp", c));
            OutputStream os = new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16);
            ZstdOutputStream zos = new ZstdOutputStream(os);
            zos.setLevel(3);
            zouts[c] = zos;
            raws[c] = os;
        }

        byte[] emptyRecord = emptyRecord();
        byte[] record = new byte[RECORD_BYTES];
        ByteBuffer rec = ByteBuffer.wrap(record).order(ByteOrder.LITTLE_ENDIAN);

        List<Long> idList = new ArrayList<>(8192);
        List<String> codeList = new ArrayList<>(8192);
        List<String> nameList = new ArrayList<>(8192);
        List<Integer> typeList = new ArrayList<>(8192);

        Long lastId = null;
        int scanned = 0;
        int skippedNoKline = 0;
        boolean extColsChecked = false;

        try {
            while (true) {
                List<BaseStockDO> page;
                try {
                    page = source.page(lastId, types, PAGE_SIZE);
                } catch (Exception e) {
                    throw new IOException("分页读取股票数据失败", e);
                }
                if (page == null || page.isEmpty()) {
                    break;
                }

                for (BaseStockDO stockDO : page) {
                    lastId = stockDO.getId();
                    scanned++;

                    byte[] klineRaw = decompress(stockDO.getKlineHis(), stockDO.getKlineHisRawLen());
                    byte[] klineNdRaw = decompress(stockDO.getKlineNd(), stockDO.getKlineNdRawLen());
                    List<String> klineRows = mergeJsonRows(klineRaw, klineNdRaw);
                    if (klineRows.isEmpty()) {
                        skippedNoKline++;
                        continue;
                    }

                    byte[] extRaw = decompress(stockDO.getExtDataHis(), stockDO.getExtDataHisRawLen());
                    byte[] extNdRaw = decompress(stockDO.getExtDataNd(), stockDO.getExtDataNdRawLen());
                    List<String> extRows = mergeJsonRows(extRaw, extNdRaw);

                    if (!extColsChecked && !extRows.isEmpty()) {
                        BtV2Schema.validateExtColumns(BtV2Codec.countColumns(extRows.get(0)));
                        extColsChecked = true;
                    }

                    int ordinal = idList.size();
                    idList.add(stockDO.getId());
                    codeList.add(stockDO.getCode());
                    nameList.add(stockDO.getName());
                    typeList.add(stockDO.getType());

                    int[] klineRowOfDay = mapRowsToDays(klineRows, calendar);
                    int[] extRowOfDay = mapRowsToDays(extRows, calendar);

                    for (int d = 0; d < ymd.length; d++) {
                        System.arraycopy(emptyRecord, 0, record, 0, RECORD_BYTES);

                        int kRow = klineRowOfDay[d];
                        if (kRow >= 0) {
                            BtV2Codec.parseKline(klineRows.get(kRow), rec, 0);
                        }
                        int eRow = extRowOfDay[d];
                        if (eRow >= 0) {
                            BtV2Codec.parseExt(extRows.get(eRow), rec, 0);
                        }

                        zouts[d / CHUNK_DAYS].write(record, 0, RECORD_BYTES);
                    }

                    if (ordinal % 500 == 0) {
                        log.info("BtV2 dataset build     >>>     ordinal : {} , code : {} , scanned : {} , elapsed : {}s",
                                 ordinal, stockDO.getCode(), scanned, (System.currentTimeMillis() - t0) / 1000);
                    }
                }
            }
        } finally {
            for (int c = 0; c < chunkCount; c++) {
                closeQuietly(zouts[c]);
                closeQuietly(raws[c]);
            }
        }

        for (int c = 0; c < chunkCount; c++) {
            Path tmp = dir.resolve(String.format("chunk-%03d.zst.tmp", c));
            Files.move(tmp, dir.resolve(String.format("chunk-%03d.zst", c)), StandardCopyOption.REPLACE_EXISTING);
        }

        int stockCount = idList.size();
        if (stockCount == 0) {
            throw new IllegalStateException("没有任何股票数据，构建中止：" + dir);
        }

        long[] ids = idList.stream().mapToLong(Long::longValue).toArray();
        String[] codes = codeList.toArray(new String[0]);
        String[] names = nameList.toArray(new String[0]);
        int[] stockTypes = typeList.stream().mapToInt(Integer::intValue).toArray();

        BtV2Dataset.writeMeta(dir, ymd.length, ymd, stockCount, ids, codes, names, stockTypes, types);

        long elapsed = System.currentTimeMillis() - t0;
        long diskBytes = 0;
        for (int c = 0; c < chunkCount; c++) {
            diskBytes += Files.size(dir.resolve(String.format("chunk-%03d.zst", c)));
        }

        log.info("BtV2 dataset build end     >>>     dir : {} , scanned : {} , stocks : {} , skipped : {} , days : {} , disk : {} MB , elapsed : {}s",
                 dir, scanned, stockCount, skippedNoKline, ymd.length, diskBytes / 1024 / 1024, elapsed / 1000);

        return new BuildReport(dir, stockCount, ymd.length, chunkCount, diskBytes, elapsed);
    }


    // =================================================================================================================
    // internals

    private static Set<Integer> normalizeTypes(Set<Integer> typeSet) {
        return typeSet == null || typeSet.isEmpty()
                ? new LinkedHashSet<>(List.of(1, 2))
                : new LinkedHashSet<>(typeSet);
    }


    /**
     * 合并历史与近N日数据：HIS 在前、ND 在后；同日以 ND 后写覆盖（mapRowsToDays 取最后一行）。
     */
    private static List<String> mergeJsonRows(byte[] hisRaw, byte[] ndRaw) {
        List<String> out = new ArrayList<>();
        appendJsonRows(out, hisRaw);
        appendJsonRows(out, ndRaw);
        return out;
    }

    private static void appendJsonRows(List<String> out, byte[] raw) {
        if (raw == null || raw.length == 0) return;
        try {
            List<String> rows = JSON.parseArray(new String(raw, StandardCharsets.UTF_8), String.class);
            if (rows != null) out.addAll(rows);
        } catch (Exception e) {
            log.warn("解析股票 K 线 ND/HIS 数据失败，跳过：{}", e.getMessage());
        }
    }


    private static int[] mapRowsToDays(List<String> rows, BtV2Calendar calendar) {
        int[] rowOfDay = new int[calendar.size()];
        Arrays.fill(rowOfDay, -1);
        for (int i = 0; i < rows.size(); i++) {
            int ymd = BtV2Codec.parseYmd(rows.get(i));
            if (ymd < 0) {
                continue;
            }
            int dayIdx = calendar.indexOf(ymd);
            if (dayIdx >= 0) {
                rowOfDay[dayIdx] = i;
            }
        }
        return rowOfDay;
    }


    private static byte[] decompress(byte[] compressed, Integer rawLen) {
        if (compressed == null || compressed.length == 0 || rawLen == null || rawLen <= 0) {
            return null;
        }
        return CompressUtil.zstdDecompress(compressed, rawLen);
    }


    /**
     * 空记录：所有 double = NaN，flags/int = 0
     */
    private static byte[] emptyRecord() {
        ByteBuffer buf = ByteBuffer.allocate(RECORD_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (int off = 0; off < OFF_FLAGS; off += 8) {
            buf.putDouble(off, Double.NaN);
        }
        for (int off = OFF_DEV_H_SSF; off < RECORD_BYTES; off += 8) {
            buf.putDouble(off, Double.NaN);
        }
        buf.putLong(OFF_FLAGS, 0L);
        buf.putInt(OFF_SUP_SHORT, 0);
        buf.putInt(OFF_SUP_MID, 0);
        buf.putInt(OFF_SUP_LONG, 0);
        buf.putInt(OFF_KLINE_TYPE, 0);
        return buf.array();
    }


    private static void cleanDir(Path dir) throws IOException {
        try (var stream = Files.list(dir)) {
            List<Path> files = stream.filter(p -> {
                String name = p.getFileName().toString();
                return name.startsWith("chunk-") || name.equals("meta.bin");
            }).collect(Collectors.toList());
            for (Path p : files) {
                Files.deleteIfExists(p);
            }
        }
    }


    private static void closeQuietly(OutputStream os) {
        if (os == null) {
            return;
        }
        try {
            os.close();
        } catch (IOException ignore) {
            // ignore
        }
    }


    // =================================================================================================================

    public record BuildReport(Path dir, int stockCount, int dayCount, int chunkCount, long diskBytes, long elapsedMs) {
    }

}

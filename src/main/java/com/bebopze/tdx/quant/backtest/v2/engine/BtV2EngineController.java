package com.bebopze.tdx.quant.backtest.v2.engine;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DatasetBuilder;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2GateLoader;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks;
import com.bebopze.tdx.quant.backtest.v2.persist.BtV2PersistService;
import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.service.DataService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;


/**
 * v2 回测引擎入口（数据集 / 867 组合一次扫描）。
 *
 * <p>
 * 与 v1 完全隔离：不读写 v1 的 {@code BacktestCache}，不改任何 v1 类。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@Slf4j
@RestController
@RequestMapping("/api/backtest/v2")
@Tag(name = "回测V2-引擎", description = "v2 数据集 + 867 组合一次扫描")
public class BtV2EngineController {


    @Autowired
    private BtV2DatasetBuilder datasetBuilder;

    @Autowired
    private BtV2SweepEngine sweepEngine;

    @Autowired
    private BtV2V1Engine v1Engine;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private BtV2PersistService persistService;

    @Autowired
    private DataService dataService;


    @Operation(summary = "数据集-状态", description = "查看/预估数据集是否已构建、规模、磁盘占用")
    @GetMapping("/dataset/plan")
    public Result<Map<String, Object>> plan(@RequestParam(required = false) LocalDate startDate,
                                            @RequestParam(required = false) LocalDate endDate,
                                            @RequestParam(required = false, defaultValue = "1,2") String types) throws IOException {

        LocalDate start = startDate == null ? LocalDate.of(2017, 1, 1) : startDate;
        LocalDate end = endDate == null ? LocalDate.now() : endDate;
        if (end.isAfter(LocalDate.now())) throw new IllegalArgumentException("结束日期不能晚于今日 " + LocalDate.now());
        if (start.isAfter(end)) throw new IllegalArgumentException("开始日期不能晚于结束日期");
        Set<Integer> typeSet = parseTypes(types);

        Map<String, Object> m = new LinkedHashMap<>();
        LocalDate latestTradeDate = null;
        try {
            latestTradeDate = dataService.dataInfo().getStock_tradeDate();
        } catch (Exception e) {
            log.warn("获取数据库最新交易日失败：{}", e.getMessage());
        }
        m.put("latestTradeDate", latestTradeDate == null ? null : latestTradeDate.toString());
        Path exactDir = datasetBuilder.datasetDir(start, end, typeSet);
        Path resolvedDir = datasetBuilder.findContaining(start, end, typeSet);
        m.put("requestedDir", exactDir.toString());
        m.put("requestedKey", exactDir.getFileName().toString());
        m.put("reused", resolvedDir != null && !resolvedDir.equals(exactDir));
        m.put("dir", (resolvedDir == null ? exactDir : resolvedDir).toString());
        m.put("exists", resolvedDir != null);
        m.put("recordBytes", com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.RECORD_BYTES);
        m.put("chunkDays", com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.CHUNK_DAYS);
        m.put("schemaVersion", com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.VERSION);
        m.put("gates", resolvedDir != null && BtV2Gates.exists(resolvedDir));

        if (resolvedDir != null) {
            try (BtV2Dataset ds = BtV2Dataset.open(resolvedDir)) {
                m.put("stocks", ds.stockCount());
                m.put("days", ds.dayCount());
                m.put("diskBytes", ds.diskBytes());
                m.put("buildDate", ds.buildDate().toString());
                m.put("firstDate", String.valueOf(ds.calendar().firstDate()));
                m.put("lastDate", String.valueOf(ds.calendar().lastDate()));
                if (latestTradeDate != null) {
                    m.put("datasetStale", ds.calendar().lastDate().isBefore(latestTradeDate));
                    m.put("latestTradeDate", latestTradeDate.toString());
                }
                boolean covers = !ds.calendar().lastDate().isBefore(end);
                m.put("dataCoversEnd", covers);
                if (!covers) {
                    m.put("warning", "数据集目录区间覆盖请求结束日，但实际行情最后日 "
                            + ds.calendar().lastDate() + " 早于请求结束日 " + end + "，任务将按实际行情日截断");
                }
            }
        }
        return Result.SUC(m);
    }


    @Operation(summary = "数据集-构建", description = "从 base_stock 构建 10 年 day-major 数据集（首次约 1~3 分钟）")
    @PostMapping("/dataset/build")
    public Result<BtV2DatasetBuilder.BuildReport> build(@RequestParam(required = false) LocalDate startDate,
                                                        @RequestParam(required = false) LocalDate endDate,
                                                        @RequestParam(required = false, defaultValue = "1,2") String types,
                                                        @RequestParam(required = false, defaultValue = "false") boolean force) throws IOException {

        LocalDate start = startDate == null ? LocalDate.of(2017, 1, 1) : startDate;
        LocalDate end = endDate == null ? LocalDate.now() : endDate;
        if (end.isAfter(LocalDate.now())) throw new IllegalArgumentException("结束日期不能晚于今日 " + LocalDate.now());
        if (start.isAfter(end)) throw new IllegalArgumentException("开始日期不能晚于结束日期");
        Set<Integer> typeSet = parseTypes(types);

        if (!force) {
            Path resolved = datasetBuilder.findContaining(start, end, typeSet);
            if (resolved != null && !resolved.equals(datasetBuilder.datasetDir(start, end, typeSet))) {
                try (BtV2Dataset ds = BtV2Dataset.open(resolved)) {
                    return Result.SUC(new BtV2DatasetBuilder.BuildReport(resolved, ds.stockCount(), ds.dayCount(),
                                                                         (ds.dayCount() + com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.CHUNK_DAYS - 1)
                                                                                 / com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Schema.CHUNK_DAYS,
                                                                         ds.diskBytes(), 0));
                }
            }
        }
        return Result.SUC(datasetBuilder.build(start, end, typeSet, force));
    }


    @Operation(summary = "867 组合-一次扫描", description = "day-major 数据集 + 位图求值；10 年 867 组合通常在 1~3 分钟")
    @PostMapping("/exec/sweep")
    public Result<BtV2SweepEngine.SweepResult> sweep(@RequestParam(required = false) LocalDate startDate,
                                                     @RequestParam(required = false) LocalDate endDate,
                                                     @RequestParam(required = false, defaultValue = "1,2") String types,

                                                     @RequestParam(required = false, defaultValue = "3") int minConditionCount,
                                                     @RequestParam(required = false, defaultValue = "10") int maxHoldings,
                                                     @Parameter(description = "单一个股总持仓上限（占账户总资金比例，%）")
                                                     @RequestParam(required = false, defaultValue = "5") double singleStockMaxPosPct,
                                                     @RequestParam(required = false, defaultValue = "true") boolean compat,
                                                     @RequestParam(required = false, defaultValue = "false") boolean signalOnly)
            throws IOException {

        LocalDate start = startDate == null ? LocalDate.of(2017, 1, 1) : startDate;
        LocalDate end = endDate == null ? LocalDate.now() : endDate;
        Set<Integer> typeSet = parseTypes(types);

        BtV2EngineConfig cfg = new BtV2EngineConfig();
        cfg.maxHoldings = Math.max(1, maxHoldings);
        cfg.singleStockMaxPosPct = singleStockMaxPosPct;
        cfg.compat = compat;
        cfg.signalOnly = signalOnly;

        try (BtV2Dataset ds = datasetBuilder.openOrBuild(start, end, typeSet, false)) {
            var combos = BtV2ComboMasks.all(minConditionCount);
            return Result.SUC(sweepEngine.run(ds, combos, start, end, cfg));
        }
    }


    @Operation(summary = "数据集-门禁构建", description = "构建主线板块/大盘门禁 gates.bin（v1 语义，10 年约 5~30s）")
    @PostMapping("/dataset/gates")
    public Result<Map<String, Object>> gates(@RequestParam(required = false) LocalDate startDate,
                                             @RequestParam(required = false) LocalDate endDate,
                                             @RequestParam(required = false, defaultValue = "1,2") String types,
                                             @RequestParam(required = false, defaultValue = "false") boolean force) throws Exception {

        LocalDate start = startDate == null ? LocalDate.of(2017, 1, 1) : startDate;
        LocalDate end = endDate == null ? LocalDate.now() : endDate;
        if (end.isAfter(LocalDate.now())) throw new IllegalArgumentException("结束日期不能晚于今日 " + LocalDate.now());
        if (start.isAfter(end)) throw new IllegalArgumentException("开始日期不能晚于结束日期");
        Set<Integer> typeSet = parseTypes(types);
        Path exactDir = datasetBuilder.datasetDir(start, end, typeSet);
        Path resolved = datasetBuilder.findContaining(start, end, typeSet);
        Path dir = resolved == null ? exactDir : resolved;

        if (!BtV2Gates.exists(dir) || force) {
            try (BtV2Dataset ds = resolved == null
                    ? datasetBuilder.openOrBuild(start, end, typeSet, false)
                    : BtV2Dataset.open(dir)) {
                String[] codes = new String[ds.stockCount()];
                for (int i = 0; i < codes.length; i++) {
                    codes[i] = ds.universe().code(i);
                }
                long t0 = System.currentTimeMillis();
                try (java.sql.Connection cn = dataSource.getConnection()) {
                    BtV2Gates g = BtV2GateLoader.load(cn, ds.calendar().ymdArray(), ds.calendar(), codes);
                    BtV2Gates.write(BtV2Gates.fileOf(dir), g);
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("dir", dir.toString());
                m.put("elapsedMs", System.currentTimeMillis() - t0);
                return Result.SUC(m);
            }
        }
        return Result.SUC(Map.of("dir", dir.toString(), "exists", true));
    }


    @Operation(summary = "v1 语义-867 组合扫描", description = "门禁 + 完整卖出规则 + 等比减仓 + 信号冲突 + 涨停次日开盘")
    @PostMapping("/exec/v1-sweep")
    public Result<BtV2V1Engine.SweepResult> v1Sweep(@RequestParam(required = false) LocalDate startDate,
                                                    @RequestParam(required = false) LocalDate endDate,
                                                    @RequestParam(required = false, defaultValue = "1,2") String types,
                                                    @RequestParam(required = false, defaultValue = "10") int maxHoldings,
                                                    @Parameter(description = "单一个股总持仓上限（占账户总资金比例，%）")
                                                    @RequestParam(required = false, defaultValue = "5") double singleStockMaxPosPct,
                                                    @RequestParam(required = false, defaultValue = "true") boolean compat,
                                                    @RequestParam(required = false, defaultValue = "true") boolean marketPosLimit)
            throws IOException {

        LocalDate start = startDate == null ? LocalDate.of(2017, 1, 1) : startDate;
        LocalDate end = endDate == null ? LocalDate.now() : endDate;
        Set<Integer> typeSet = parseTypes(types);

        BtV2EngineConfig cfg = new BtV2EngineConfig();
        cfg.maxHoldings = Math.max(1, maxHoldings);
        cfg.singleStockMaxPosPct = singleStockMaxPosPct;
        cfg.compat = compat;
        cfg.marketPositionLimit = marketPosLimit;

        Path exactDir = datasetBuilder.datasetDir(start, end, typeSet);
        Path resolved = datasetBuilder.findContaining(start, end, typeSet);
        Path dir = resolved == null ? exactDir : resolved;
        BtV2Gates gates = BtV2Gates.exists(dir) ? BtV2Gates.read(BtV2Gates.fileOf(dir)) : null;

        try (BtV2Dataset ds = BtV2Dataset.open(dir)) {
            return Result.SUC(v1Engine.run(ds, gates, BtV2ComboMasks.all(3), start, end, cfg));
        }
    }


    @Operation(summary = "v1 语义-扫描并落库", description = "全部组合写 bt_task；收益 TOP N 写 日收益/成交/持仓（分析页可直接打开）")
    @PostMapping("/exec/v1-persist")
    public Result<BtV2PersistService.PersistReport> v1Persist(@RequestParam(required = false) LocalDate startDate,
                                                              @RequestParam(required = false) LocalDate endDate,
                                                              @RequestParam(required = false, defaultValue = "1,2") String types,
                                                              @RequestParam(required = false, defaultValue = "10") int topN,
                                                              @RequestParam(required = false) Integer batchNo,
                                                              @RequestParam(required = false, defaultValue = "10") int maxHoldings,
                                                              @Parameter(description = "单一个股总持仓上限（占账户总资金比例，%）")
                                                              @RequestParam(required = false, defaultValue = "5") double singleStockMaxPosPct,
                                                              @RequestParam(required = false, defaultValue = "true") boolean compat,
                                                              @RequestParam(required = false, defaultValue = "true") boolean marketPosLimit)
            throws Exception {

        LocalDate start = startDate == null ? LocalDate.of(2017, 1, 1) : startDate;
        LocalDate end = endDate == null ? LocalDate.now() : endDate;
        Set<Integer> typeSet = parseTypes(types);

        BtV2EngineConfig cfg = new BtV2EngineConfig();
        cfg.maxHoldings = Math.max(1, maxHoldings);
        cfg.singleStockMaxPosPct = singleStockMaxPosPct;
        cfg.compat = compat;
        cfg.marketPositionLimit = marketPosLimit;

        Path exactDir = datasetBuilder.datasetDir(start, end, typeSet);
        Path resolved = datasetBuilder.findContaining(start, end, typeSet);
        Path dir = resolved == null ? exactDir : resolved;
        BtV2Gates gates = BtV2Gates.exists(dir) ? BtV2Gates.read(BtV2Gates.fileOf(dir)) : null;
        if (gates == null) {
            throw new IllegalStateException("缺少 gates.bin，请先调用 /dataset/gates");
        }

        try (BtV2Dataset ds = BtV2Dataset.open(dir);
             java.sql.Connection cn = dataSource.getConnection()) {
            return Result.SUC(persistService.persist(cn, ds, gates, BtV2ComboMasks.all(3),
                                                     start, end, cfg, batchNo, topN,
                                                     "个股S,板块S,主线S", "LV3", 1));
        }
    }


    @Operation(summary = "数据集-最新行情日", description = "返回当前股票行情最新交易日，供更新数据集使用")
    @GetMapping("/dataset/latest")
    public Result<Map<String, Object>> latest() {
        Map<String, Object> m = new LinkedHashMap<>();
        try {
            m.put("latestTradeDate", dataService.dataInfo().getStock_tradeDate());
        } catch (Exception e) {
            m.put("latestTradeDate", LocalDate.now());
            m.put("warning", e.getMessage());
        }
        return Result.SUC(m);
    }


    private Set<Integer> parseTypes(String types) {
        Set<Integer> set = new LinkedHashSet<>();
        if (types != null) {
            for (String s : types.split(",")) {
                if (!s.isBlank()) {
                    set.add(Integer.parseInt(s.trim()));
                }
            }
        }
        if (set.isEmpty()) {
            set.add(1);
            set.add(2);
        }
        return set;
    }


}
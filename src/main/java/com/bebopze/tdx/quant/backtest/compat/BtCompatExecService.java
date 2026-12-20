package com.bebopze.tdx.quant.backtest.compat;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DatasetBuilder;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2GateLoader;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2EngineConfig;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2CondV2;
import com.bebopze.tdx.quant.backtest.v2.persist.BtV2PersistService;
import com.bebopze.tdx.quant.common.constant.TopBlockStrategyEnum;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtCompareDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtTaskExtDataDTO;
import com.bebopze.tdx.quant.strategy.backtest.BacktestStrategy;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.dal.service.IBtTaskService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * V1 /api/backtest/exec2 的 V2/V3 兼容执行器。
 *
 * <p>对外契约仍由 {@code BacktestController} 的 /v2/exec2、/v3/exec2 提供：
 * 同样的 query + BacktestCompareDTO、立即返回 Result、后台异步执行。
 *
 * <p>内部不再加载 V1 的 {@code BacktestCache}，而是使用 V2 二进制数据集逐日流式执行。
 *
 * <p>条件映射：
 * <ul>
 *     <li>V2 兼容版：C_MA5_偏离率&lt;5 等条件使用 V3 条件注册表 + pllPct=5；</li>
 *     <li>V3 兼容版：C_MA5_偏离率&lt;3 使用 V3 条件注册表 + pllPct=3。</li>
 * </ul>
 */
@Slf4j
@Service
public class BtCompatExecService {

    public static final int API_VERSION_2 = 2;
    public static final int API_VERSION_3 = 3;

    private final BtV2DatasetBuilder datasetBuilder;
    private final BtV2PersistService persistService;
    private final DataSource dataSource;
    private final IBtTaskService btTaskService;

    /**
     * 数据集/gates 构建串行化，避免同一请求并发构建同一个目录。
     */
    private final Object datasetLock = new Object();

    public BtCompatExecService(BtV2DatasetBuilder datasetBuilder,
                               BtV2PersistService persistService,
                               DataSource dataSource,
                               IBtTaskService btTaskService) {
        this.datasetBuilder = datasetBuilder;
        this.persistService = persistService;
        this.dataSource = dataSource;
        this.btTaskService = btTaskService;
    }

    @Async("taskExecutor")
    public void exec2(int apiVersion,
                      TopBlockStrategyEnum topBlockStrategyEnum,
                      Set<String> buyConSet,
                      Set<String> sellConSet,
                      LocalDate startDate,
                      LocalDate endDate,
                      boolean resume,
                      Integer batchNo,
                      BtCompareDTO dto) {
        long t0 = System.currentTimeMillis();
        try {
            run(apiVersion, topBlockStrategyEnum, buyConSet, sellConSet, startDate, endDate, resume, batchNo, dto);
            log.info("BtCompat exec2 end >>> apiVersion : {} , startDate : {} , endDate : {} , elapsedMs : {}",
                     apiVersion, startDate, endDate, System.currentTimeMillis() - t0);
        } catch (Throwable e) {
            log.error("BtCompat exec2 failed >>> apiVersion : {} , buyConSet : {} , startDate : {} , endDate : {} , msg : {}",
                      apiVersion, buyConSet, startDate, endDate, e.getMessage(), e);
        }
    }

    private void run(int apiVersion,
                     TopBlockStrategyEnum topBlockStrategyEnum,
                     Set<String> buyConSet,
                     Set<String> sellConSet,
                     LocalDate startDate,
                     LocalDate endDate,
                     boolean resume,
                     Integer batchNo,
                     BtCompareDTO dto) throws Exception {

        Assert.isTrue(apiVersion == API_VERSION_2 || apiVersion == API_VERSION_3, "不支持的兼容版本：" + apiVersion);
        Assert.notNull(startDate, "开始日期不能为空");
        Assert.notNull(endDate, "结束日期不能为空");
        Assert.isTrue(!startDate.isAfter(endDate), "开始日期不能晚于结束日期");
        Assert.notNull(buyConSet, "buyConList 不能为空");
        Assert.isTrue(!buyConSet.isEmpty(), "buyConList 不能为空");

        // 当前 V1 请求 profile 的等价性约束；不支持时显式报错，绝不静默忽略后得到错误结果。
        Assert.isTrue(topBlockStrategyEnum == TopBlockStrategyEnum.LV3, "兼容版暂只支持 topBlockStrategyEnum=LV3");
        Assert.isTrue("Random".equals(dto.getBuyStrategyKey()), "兼容版暂只支持 buyStrategyKey=Random");
        Assert.isTrue("A".equals(dto.getSellStrategyKey()), "兼容版暂只支持 sellStrategyKey=A");
        Assert.isTrue(sellConSet != null && sellConSet.containsAll(Set.of("个股S", "板块S", "主线S")),
                      "兼容版暂只支持 sellConList=个股S,板块S,主线S");
        Assert.isTrue(!dto.isCheckTradeFlag(), "兼容版暂不支持 checkTradeFlag=true");
        Assert.isTrue(!dto.isTop1TopBlockFlag(), "兼容版暂不支持 top1TopBlockFlag=true");

        int threshold = apiVersion == API_VERSION_2 ? 5 : 3;
        BtV2ComboMasks.MaskedCombo combo = combo(buyConSet, apiVersion, threshold);

        Set<Integer> types = types(dto.getBtStockType());
        Path dir;
        synchronized (datasetLock) {
            dir = datasetBuilder.findContaining(startDate, endDate, types);
            if (dir == null) {
                dir = datasetBuilder.datasetDir(startDate, endDate, types);
                if (!Files.exists(dir.resolve("meta.bin"))) {
                    log.info("BtCompat build dataset >>> {} , startDate : {} , endDate : {} , types : {}",
                             dir.getFileName(), startDate, endDate, types);
                    datasetBuilder.build(startDate, endDate, types, false);
                }
            }
        }

        try (BtV2Dataset ds = BtV2Dataset.open(dir)) {
            BtV2Gates gates;
            synchronized (datasetLock) {
                if (!BtV2Gates.exists(ds.dir())) {
                    log.info("BtCompat build gates >>> {} , days : {}", dir.getFileName(), ds.dayCount());
                    String[] codes = new String[ds.stockCount()];
                    for (int i = 0; i < codes.length; i++) codes[i] = ds.universe().code(i);
                    try (Connection cn = dataSource.getConnection()) {
                        BtV2Gates g = BtV2GateLoader.load(cn, ds.calendar().ymdArray(), ds.calendar(), codes);
                        BtV2Gates.write(BtV2Gates.fileOf(ds.dir()), g);
                    }
                }
                gates = BtV2Gates.read(BtV2Gates.fileOf(ds.dir()));
            }

            BtV2EngineConfig cfg = config(apiVersion, dto, threshold);

            String sellStrategy = String.join(",", sellConSet);
            try (Connection cn = dataSource.getConnection()) {
                BtV2PersistService.PersistReport report = persistService.persist(
                        cn, ds, gates, List.of(combo), startDate, endDate, cfg, batchNo, 1,
                        sellStrategy, topBlockStrategyEnum.getDesc(), dto.getBtStockType());
                // 兼容接口的 V3 结果仍沿用 bt_task 任务表（V2 详情页可查），
                // 但不是 V3 Job 全量组合任务；写入 compatApiVersion 便于区分。
                markCompatTask(report, apiVersion, threshold, dto, batchNo);

                log.info("BtCompat exec2 done >>> apiVersion : {} , threshold : {} , buyConSet : {} , batchNo : {} , detailTaskIds : {} , elapsedMs : {}",
                         apiVersion, threshold, combo.buyStrategy(), report.batchNo(), report.detailTaskIds(), report.elapsedMs());
            }
        }
    }

    private void markCompatTask(BtV2PersistService.PersistReport report,
                                int apiVersion,
                                int threshold,
                                BtCompareDTO dto,
                                Integer batchNo) {
        if (report == null || report.detailTaskIds() == null) return;
        for (Long taskId : report.detailTaskIds()) {
            BtTaskDO task = btTaskService.getById(taskId);
            if (task == null) continue;
            try {
                BtTaskExtDataDTO extDataDTO = BtTaskExtDataDTO.parse(task.getExtData());
                if (extDataDTO == null) {
                    extDataDTO = new BtTaskExtDataDTO();
                }
                Map<String, Object> ext = extDataDTO.getLegacyExtData();
                if (ext == null) {
                    ext = new LinkedHashMap<>();
                    extDataDTO.setLegacyExtData(ext);
                }
                // V2/V3 的 legacyExtData 是 DTO 顶层字段；不要让无关内容留在 Backup 里。
                extDataDTO.setBackup(null);
                ext.put("compatApiVersion", "v" + apiVersion);
                ext.put("compatConditionThreshold", threshold);
                ext.put("buyStrategyKey", dto.getBuyStrategyKey());
                ext.put("sellStrategyKey", dto.getSellStrategyKey());
                task.setExtData(com.alibaba.fastjson2.JSON.toJSONString(extDataDTO));
                if (batchNo != null) task.setBatchNo(batchNo);
                btTaskService.updateById(task);
            } catch (Exception e) {
                log.warn("BtCompat markCompatTask failed >>> taskId : {} , msg : {}", taskId, e.getMessage());
            }
        }
    }

    private static BtV2EngineConfig config(int apiVersion, BtCompareDTO dto, int threshold) {
        BtV2EngineConfig c = new BtV2EngineConfig();
        c.initialCapital = 100_0000;
        c.stockType = dto.getBtStockType();
        c.scoreSortN = dto.getScoreSortN();
        c.singleStockMaxPosPct = dto.getSingleStockMaxPosPct();
        c.singleStockMinBuyPosPct = dto.getSingleStockMinBuyPosPct();
        c.singleStockMaxBuyAvlPct = dto.getSingleStockMaxBuyAvlPct();
        c.ztFlag = dto.getZtFlag();
        c.marketPositionLimit = dto.isMarketPosLimitFlag();
        c.failFast = dto.isFailFastFlag();
        c.compat = true;
        c.signalOnly = false;

        // V1 请求的 C_MA5<5 / C_MA5<3 条件均由 V3CondV2 的同一批条件槽位求值；
        // 阈值由 pllPct 控制，从而区分 V2 (<5) 与 V3 (<3)。
        c.useCondV2 = true;
        c.pllDeviationMode = 1;
        c.pllPct = threshold;
        c.v3FastCandidates = apiVersion == API_VERSION_3;
        return c;
    }

    static BtV2ComboMasks.MaskedCombo combo(Set<String> buyConSet, int apiVersion, int threshold) {
        long mask = 0L;
        Set<String> keys = new LinkedHashSet<>();
        Set<String> normalized = new LinkedHashSet<>();
        for (String con : buyConSet) {
            String key = con;
            // V3CondV2 的条件名固定为 <3；V2 兼容版用同一槽位 + pllPct=5 表达 <5。
            if (apiVersion == API_VERSION_2) {
                if (key.contains("<3")) {
                    throw new IllegalArgumentException("V2 兼容版只接受 <5 条件：" + con);
                }
                key = key.replace("<5", "<3");
            } else {
                if (key.contains("<5")) {
                    throw new IllegalArgumentException("V3 兼容版只接受 <3 条件：" + con);
                }
            }
            Integer bit = BtV2CondV2.BUY_BIT.get(key);
            if (bit == null) {
                throw new IllegalArgumentException("兼容版条件不在 V3 条件注册表中：" + con);
            }
            mask |= 1L << bit;
            normalized.add(key);
            keys.add(con);
        }
        return new BtV2ComboMasks.MaskedCombo(String.join(",", keys), mask, normalized);
    }

    private static Set<Integer> types(int stockType) {
        if (stockType == 2) return Set.of(2);
        if (stockType == 3) return Set.of(3);
        return Set.of(1, 2);
    }
}

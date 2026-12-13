package com.bebopze.tdx.quant.backtest.v2.job;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DatasetBuilder;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2EngineConfig;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks.MaskedCombo;
import com.bebopze.tdx.quant.backtest.v2.persist.BtV2PersistService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CancellationException;


/**
 * V2 异步任务执行器。
 */
@Slf4j
@Component
public class BtV2JobRunner {


    private final BtV2JobRepository jobRepo;
    private final BtV2DatasetBuilder datasetBuilder;
    private final BtV2PersistService persistService;
    private final DataSource dataSource;


    public BtV2JobRunner(BtV2JobRepository jobRepo,
                         BtV2DatasetBuilder datasetBuilder,
                         BtV2PersistService persistService,
                         DataSource dataSource) {

        this.jobRepo = jobRepo;
        this.datasetBuilder = datasetBuilder;
        this.persistService = persistService;
        this.dataSource = dataSource;
    }


    @Async("taskExecutor")
    public void run(long jobId) {
        LocalDateTime started = LocalDateTime.now();
        long t0 = System.currentTimeMillis();
        try {
            String json = jobRepo.config(jobId);
            if (json == null) throw new IllegalStateException("任务配置不存在：" + jobId);
            BtV2CreateTaskRequest req = JSON.parseObject(json, BtV2CreateTaskRequest.class);
            jobRepo.update(jobId, "RUNNING", "PREPARING", 1, 0, null, null, started, null, null);

            BtV2JobDTO job = jobRepo.find(jobId);
            if (job == null) throw new IllegalStateException("Job 不存在：" + jobId);
            Path dir = datasetBuilder.root().resolve(job.getDatasetKey());
            if (!java.nio.file.Files.exists(dir.resolve("meta.bin"))) {
                throw new IllegalStateException("数据集不存在，请先构建：" + job.getDatasetKey());
            }
            if (!BtV2Gates.exists(dir)) {
                throw new IllegalStateException("缺少 gates.bin，请先调用 /dataset/gates");
            }
            jobRepo.progress(jobId, "PREPARING", 3, 0, "数据集校验通过");

            try (BtV2Dataset ds = BtV2Dataset.open(dir);
                 java.sql.Connection cn = dataSource.getConnection()) {
                BtV2Gates gates = BtV2Gates.read(BtV2Gates.fileOf(dir));
                List<MaskedCombo> combos = combos(req);
                BtV2EngineConfig cfg = config(req);
                BtV2PersistService.PersistReport report = persistService.persist(
                        cn, ds, gates, combos, req.getStartDate(), req.getEndDate(), cfg,
                        req.getBatchNo(), Math.max(1, req.getTopN()), join(req.getSellConSet(), "个股S,板块S,主线S"),
                        req.getTopBlockStrategy(), req.getBtStockType(), new BtV2PersistService.ProgressCallback() {
                            @Override
                            public void onProgress(String phase, int progress, int processed, String message) {
                                try {
                                    jobRepo.progress(jobId, phase, progress, processed, message);
                                } catch (Exception e) {
                                    log.warn("job progress update failed: {}", e.getMessage());
                                }
                            }

                            @Override
                            public boolean canceled() {
                                return BtV2JobService.isCanceled(jobId);
                            }
                        });

                LocalDateTime finished = LocalDateTime.now();
                jobRepo.update(jobId, "SUCCESS", "DONE", 100, report.detailCombos(), report.batchNo(),
                               null, null, finished, System.currentTimeMillis() - t0);
                jobRepo.appendLog(jobId, "INFO", "DONE", "成功：batchNo=" + report.batchNo()
                        + "，组合=" + report.combos() + "，明细=" + report.detailCombos());
            }
        } catch (CancellationException e) {
            jobRepo.update(jobId, "CANCELED", "CANCELED", 0, 0, null, e.getMessage(), null,
                           LocalDateTime.now(), System.currentTimeMillis() - t0);
            jobRepo.appendLog(jobId, "WARN", "CANCELED", "任务已取消");
        } catch (Throwable e) {
            log.error("BtV2 job failed, jobId={}", jobId, e);
            jobRepo.update(jobId, "FAILED", "FAILED", 0, 0, null, e.getMessage(), null,
                           LocalDateTime.now(), System.currentTimeMillis() - t0);
            jobRepo.appendLog(jobId, "ERROR", "FAILED", e.getMessage());
        }
    }


    private static List<MaskedCombo> combos(BtV2CreateTaskRequest req) {
        if (req.getBuyConSet() == null || req.getBuyConSet().isEmpty()) {
            return BtV2ComboMasks.all(3);
        }
        return List.of(BtV2ComboMasks.of(new LinkedHashSet<>(req.getBuyConSet())));
    }

    private static BtV2EngineConfig config(BtV2CreateTaskRequest req) {
        BtV2EngineConfig c = new BtV2EngineConfig();
        c.initialCapital = req.getInitialCapital();
        c.stockType = req.getBtStockType();
        c.scoreSortN = req.getScoreSortN();
        c.singleStockMaxPosPct = req.getSingleStockMaxPosPct();
        c.singleStockMinBuyPosPct = req.getSingleStockMinBuyPosPct();
        c.singleStockMaxBuyAvlPct = req.getSingleStockMaxBuyAvlPct();
        c.ztFlag = req.getZtFlag();
        c.marketPositionLimit = req.isMarketPosLimitFlag();
        c.failFast = req.isFailFastFlag();
        c.compat = true;
        c.signalOnly = false;
        return c;
    }

    private static String join(List<String> values, String fallback) {
        return values == null || values.isEmpty() ? fallback : String.join(",", values);
    }


}
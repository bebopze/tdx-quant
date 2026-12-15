package com.bebopze.tdx.quant.backtest.v3;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DatasetBuilder;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2EngineConfig;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2V1Engine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * V3 分块执行器：一个 chunk 完成后原子落指标，再进入下一个 chunk。
 */
@Slf4j
@Component
public class BtV3JobRunner {

    private final BtV3JobRepository repo;
    private final BtV2DatasetBuilder datasetBuilder;
    private final BtV3TopDetailService topDetailService;
    private final BtV3ChunkRunner chunkRunner = new BtV3ChunkRunner();
    private final Set<Long> active = ConcurrentHashMap.newKeySet();

    public BtV3JobRunner(BtV3JobRepository repo, BtV2DatasetBuilder datasetBuilder,
                         BtV3TopDetailService topDetailService) {
        this.repo = repo;
        this.datasetBuilder = datasetBuilder;
        this.topDetailService = topDetailService;
    }

    @Async("taskExecutor")
    public void run(long jobId) {
        if (!active.add(jobId)) return;
        ExecutorService pool = null;
        try {
            BtV3JobDTO job = repo.find(jobId);
            if (job == null) throw new IllegalStateException("V3 job 不存在：" + jobId);
            if ("COMPLETED".equals(job.getStatus())) return;
            BtV3CreateRequest req = JSON.parseObject(job.getRequestJson(), BtV3CreateRequest.class);
            if (req == null) throw new IllegalStateException("V3 request 不存在");
            Path dir = datasetBuilder.root().resolve(job.getDatasetKey());
            if (!java.nio.file.Files.exists(dir.resolve("meta.bin"))) throw new IllegalStateException("数据集不存在：" + dir);
            BtV2Gates gates = BtV2Gates.read(BtV2Gates.fileOf(dir));
            BtV3ComboSpace.Masks space = BtV3ComboSpace.buildAllMasks();
            if (space.size != 14_695_199) throw new IllegalStateException("组合数量异常：" + space.size);

            BtV2EngineConfig cfg = config(req);
            int n = Math.max(1, req.getThreads());
            pool = Executors.newFixedThreadPool(n, r -> {
                Thread t = new Thread(r, "v3-chunk");
                t.setDaemon(true);
                return t;
            });
            repo.markRunning(jobId);

            while (true) {
                if (repo.pauseRequested(jobId)) {
                    repo.markPaused(jobId);
                    return;
                }
                List<int[]> pending = repo.pendingChunks(jobId);
                if (pending.isEmpty()) break;
                int[] c = pending.get(0);
                int chunkId = c[0], from = c[1], to = c[2];
                log.info("V3 job {} chunk {}/{} combos [{} , {})", jobId, chunkId + 1, job.getTotalChunks(), from, to);
                repo.markChunkRunning(jobId, chunkId, from, to);
                try {
                    BtV3ChunkRunner.ChunkResult result = chunkRunner.run(dir, gates, cfg, space, from, to,
                            n, job.getStartDate(), job.getEndDate(), pool);
                    if (result.results().size() != to - from) {
                        throw new IllegalStateException("组合结果数量不一致：expect=" + (to - from) + " actual=" + result.results().size());
                    }
                    repo.replaceChunkResults(jobId, from, to, result.results(), space);
                    repo.markChunkCompleted(jobId, chunkId, to - from);
                    repo.updateCounts(jobId);
                    log.info("V3 job {} chunk {} completed, combos={}", jobId, chunkId, to - from);
                } catch (Exception e) {
                    repo.markChunkFailed(jobId, chunkId, e.getMessage());
                    throw e;
                }
                if (repo.pauseRequested(jobId)) {
                    repo.markPaused(jobId);
                    return;
                }
            }

            // 主指标完成；只有 TOP N 组合做完整明细重放。
            if (job.getTopN() > 0) {
                repo.updateJobStatus(jobId, "RUNNING", "TOP_DETAILS");
                boolean done = topDetailService.persistTop(job, space, gates, cfg, req);
                if (!done) {
                    repo.markPaused(jobId);
                    return;
                }
            }
            repo.markCompleted(jobId);
            log.info("V3 job {} completed", jobId);
        } catch (Throwable e) {
            log.error("V3 job {} failed", jobId, e);
            try { repo.markFailed(jobId, e.getMessage()); } catch (Exception ignored) {}
        } finally {
            if (pool != null) pool.shutdownNow();
            active.remove(jobId);
        }
    }

    public static BtV2EngineConfig config(BtV3CreateRequest req) {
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
        c.useCondV2 = true;
        c.v3FastCandidates = true;
        c.pllDeviationMode = req.getPllMode();
        c.pllPct = req.getPllPct();
        return c;
    }

    public boolean isActive(long jobId) {
        return active.contains(jobId);
    }
}

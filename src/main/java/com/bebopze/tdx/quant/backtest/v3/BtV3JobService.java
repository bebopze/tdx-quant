package com.bebopze.tdx.quant.backtest.v3;

import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DatasetBuilder;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * V3 任务创建/暂停/恢复。
 * 与 V1/V2 的 bt_task 组合模型不兼容。
 */
@Slf4j
@Service
public class BtV3JobService {

    private final BtV3JobRepository repo;
    private final BtV3JobRunner runner;
    private final BtV2DatasetBuilder datasetBuilder;

    public BtV3JobService(BtV3JobRepository repo, BtV3JobRunner runner, BtV2DatasetBuilder datasetBuilder) {
        this.repo = repo;
        this.runner = runner;
        this.datasetBuilder = datasetBuilder;
    }

    @PostConstruct
    public void init() {
        try {
            repo.ensureSchema();
            repo.recoverInterruptedJobs();
        } catch (Exception e) {
            log.warn("V3 schema/中断恢复初始化失败（将在创建任务时重试）：{}", e.getMessage());
        }
    }

    public BtV3JobDTO create(BtV3CreateRequest req) {
        validate(req);
        Set<Integer> types = types(req.getBtStockType());
        Path dir = datasetBuilder.findContaining(req.getStartDate(), req.getEndDate(), types);
        Assert.notNull(dir, "数据集不存在，请覆盖所选区间");
        Assert.isTrue(BtV2Gates.exists(dir), "缺少 gates.bin");
        long total = req.getLimitCombos() > 0 ? Math.min(req.getLimitCombos(), 14_695_199L) : 14_695_199L;
        int chunkSize = req.getChunkSize();
        int totalChunks = (int) ((total + chunkSize - 1) / chunkSize);
        long id = repo.createJob(req, dir.getFileName().toString(), req.getStartDate(), req.getEndDate(), total, totalChunks);
        repo.createChunks(id, totalChunks, total, chunkSize);
        runner.run(id);
        return get(id);
    }

    public BtV3JobDTO get(long id) {
        return enrich(repo.find(id));
    }

    public List<BtV3JobDTO> list(int limit) {
        List<BtV3JobDTO> out = repo.list(limit);
        out.forEach(this::enrich);
        return out;
    }

    public List<BtV3JobIncidentDTO> incidents(long id) {
        return repo.incidents(id);
    }

    private BtV3JobDTO enrich(BtV3JobDTO j) {
        if (j == null) return null;
        boolean active = runner.isActive(j.getId());
        j.setWorkerActive(active);
        boolean running = "RUNNING".equals(j.getStatus()) || "PAUSING".equals(j.getStatus())
                || "TOP_DETAILS".equals(j.getStatus()) || "RESUMING".equals(j.getStatus());
        boolean stale = running && !active;
        if (!stale && "RUNNING".equals(j.getStatus()) && j.getHeartbeatAt() != null) {
            stale = java.time.Duration.between(j.getHeartbeatAt(), java.time.LocalDateTime.now()).getSeconds() > 300;
        }
        j.setStale(stale);
        return j;
    }

    public BtV3ResultPageDTO results(long id, int page, int size, String sort, boolean asc,
                                     String keyword, Double minReturn, Double maxReturn) {
        int p = Math.max(1, page);
        int s = Math.max(10, Math.min(size, 200));
        boolean noFilter = (keyword == null || keyword.isBlank()) && minReturn == null && maxReturn == null;
        BtV3JobDTO job = repo.find(id);
        long total = noFilter && job != null
                ? (job.getCompletedCombos() > 0 ? job.getCompletedCombos() : job.getTotalCombos())
                : repo.countResults(id, keyword, minReturn, maxReturn);
        BtV3ResultPageDTO out = new BtV3ResultPageDTO();
        out.setTotal(total);
        out.setPage(p);
        out.setSize(s);
        out.setPages((int) ((total + s - 1) / s));
        out.setList(repo.results(id, p, s, sort, asc, keyword, minReturn, maxReturn));
        return out;
    }

    public List<BtV3ChunkDTO> chunks(long id) {
        return repo.chunks(id);
    }

    public List<BtV3TopTaskDTO> topTasks(long id) {
        return repo.topTasks(id);
    }

    public BtV3JobDTO pause(long id) {
        BtV3JobDTO j = repo.find(id);
        Assert.notNull(j, "job 不存在");
        repo.requestPause(id);
        return get(id);
    }

    public BtV3JobDTO resume(long id) {
        BtV3JobDTO j = repo.find(id);
        Assert.notNull(j, "job 不存在");
        Assert.isTrue("PAUSED".equals(j.getStatus()) || "FAILED".equals(j.getStatus())
                              || "INTERRUPTED".equals(j.getStatus())
                              || ("RUNNING".equals(j.getStatus()) && !runner.isActive(id)),
                      "只有 PAUSED/INTERRUPTED/FAILED 或已中断的 RUNNING 状态可以恢复");
        repo.resolveOpenIncidents(id);
        repo.updateJobStatus(id, "QUEUED", "RESUMING");
        repo.resetPause(id);
        runner.run(id);
        return get(id);
    }

    private static void validate(BtV3CreateRequest req) {
        Assert.notNull(req.getStartDate(), "开始日期不能为空");
        Assert.notNull(req.getEndDate(), "结束日期不能为空");
        Assert.isTrue(!req.getStartDate().isAfter(req.getEndDate()), "开始日期不能晚于结束日期");
        Assert.isTrue(req.getChunkSize() >= 1000, "chunkSize 不能小于 1000");
        Assert.isTrue(req.getThreads() >= 1 && req.getThreads() <= 32, "threads 范围 1~32");
        Assert.isTrue(req.getTopN() >= 0, "topN 不能为负数");
        Assert.isTrue(req.getPllPct() > 0, "PLL_PCT 必须大于 0");
        Assert.isTrue(req.getPllMode() == 1 || req.getPllMode() == 2, "pllMode 只能是 1 或 2");
        Assert.isTrue(req.getLimitCombos() >= 0, "limitCombos 不能为负数");
    }

    private static Set<Integer> types(int stockType) {
        if (stockType == 2) return Set.of(2);
        if (stockType == 3) return Set.of(3);
        return Set.of(1, 2);
    }
}

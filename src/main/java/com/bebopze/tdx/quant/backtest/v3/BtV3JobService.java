package com.bebopze.tdx.quant.backtest.v3;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DatasetBuilder;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.dal.service.IBtTaskService;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private final IBtTaskService taskService;

    public BtV3JobService(BtV3JobRepository repo, BtV3JobRunner runner, BtV2DatasetBuilder datasetBuilder,
                          IBtTaskService taskService) {
        this.repo = repo;
        this.runner = runner;
        this.datasetBuilder = datasetBuilder;
        this.taskService = taskService;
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
                                     String keyword, Double minReturn, Double maxReturn,
                                     Integer batchNo, Integer status, Integer failFastFlag) {
        int p = Math.max(1, page);
        int s = Math.max(1, Math.min(size, 500));
        BtV3JobDTO job = repo.find(id);
        Integer defaultStatus = job == null ? null : taskStatus(job.getStatus());
        // Job 未开启 failFast 时结果必然全部 fail_fast=0，值 1 可快速返回空；值 0 等价于不过滤。
        Boolean jobFailFast = null;
        if (job != null && job.getRequestJson() != null) {
            try {
                jobFailFast = JSON.parseObject(job.getRequestJson()).getBoolean("failFastFlag");
            } catch (Exception ignore) {
                // requestJson 不可解析时保留结果表过滤。
            }
        }
        Integer failFastFilter = failFastFlag;
        if (Boolean.FALSE.equals(jobFailFast)) {
            if (Integer.valueOf(1).equals(failFastFlag)) {
                BtV3ResultPageDTO empty = new BtV3ResultPageDTO();
                empty.setTotal(0);
                empty.setPage(p);
                empty.setSize(s);
                empty.setPages(0);
                empty.setList(List.of());
                return empty;
            }
            if (Integer.valueOf(0).equals(failFastFlag)) failFastFilter = null;
        }
        boolean noFilter = (keyword == null || keyword.isBlank()) && minReturn == null && maxReturn == null
                && batchNo == null && failFastFilter == null
                && (status == null || java.util.Objects.equals(status, defaultStatus));
        // batch/status 只存在于 TOP N 的 bt_task；先查 TOP 表得到 combo 白名单，避免扫描 14.7m 结果做相关子查询。
        List<Long> comboIds = null;
        if (batchNo != null || (status != null && !java.util.Objects.equals(status, defaultStatus))) {
            comboIds = repo.comboIdsByTaskFilter(id, batchNo, status);
            if (comboIds.isEmpty()) {
                BtV3ResultPageDTO empty = new BtV3ResultPageDTO();
                empty.setTotal(0);
                empty.setPage(p);
                empty.setSize(s);
                empty.setPages(0);
                empty.setList(List.of());
                return empty;
            }
        }
        long total = noFilter && job != null
                ? (job.getCompletedCombos() > 0 ? job.getCompletedCombos() : job.getTotalCombos())
                : repo.countResults(id, keyword, minReturn, maxReturn, failFastFilter, comboIds);
        BtV3ResultPageDTO out = new BtV3ResultPageDTO();
        out.setTotal(total);
        out.setPage(p);
        out.setSize(s);
        out.setPages((int) ((total + s - 1) / s));
        List<BtV3ResultDTO> rows = repo.results(id, p, s, sort, asc, keyword, minReturn, maxReturn,
                                                failFastFilter, comboIds);
        enrichResultRows(job, rows, defaultStatus);
        out.setList(rows);
        if (total == 0 && keyword != null && !keyword.isBlank()) {
            out.setMessage(BtV3ComboSpace.keywordIssue(keyword));
        }
        return out;
    }

    /**
     * V3 结果行补齐 V2 列表字段；TOP N 行用 bt_task 的真实字段覆盖。
     */
    private void enrichResultRows(BtV3JobDTO job, List<BtV3ResultDTO> rows, Integer defaultStatus) {
        if (rows == null || rows.isEmpty()) return;
        double initialCapital = 1_000_000;
        int stockType = 1;
        if (job != null && job.getRequestJson() != null) {
            try {
                JSONObject req = JSON.parseObject(job.getRequestJson());
                Double cap = req.getDouble("initialCapital");
                if (cap != null && cap > 0) initialCapital = cap;
                Integer type = req.getInteger("btStockType");
                if (type != null) stockType = type;
            } catch (Exception ignore) {
                // 老任务 requestJson 不可解析时使用默认初始资金/股票类型。
            }
        }
        LocalDate startDate = job == null ? null : job.getStartDate();
        LocalDate endDate = job == null ? null : job.getEndDate();
        LocalDateTime createdAt = job == null ? null : job.getCreatedAt();
        LocalDateTime updatedAt = job == null ? null : job.getUpdatedAt();
        for (BtV3ResultDTO r : rows) {
            r.setStatus(defaultStatus);
            r.setStockType(stockType);
            r.setFavoriteFlag(0);
            r.setBuyStrategy("v3:" + r.getComboId());
            r.setSellStrategy("V3");
            r.setTopBlockStrategy("V3");
            r.setStartDate(startDate);
            r.setEndDate(endDate);
            r.setInitialCapital(initialCapital);
            r.setFinalCapital(r.getFinalNav() * initialCapital);
            r.setInitialNav(1.0);
            r.setTotalDays(r.getDays());
            r.setTotalTrades(r.getTrades());
            r.setSharpeRatio(r.getSharpe());
            r.setTradeStatResult("{}");
            r.setDrawdownResult("{}");
            r.setGmtCreate(createdAt);
            r.setGmtModify(updatedAt);
            Map<String, Object> ext = new LinkedHashMap<>();
            ext.put("engineVersion", "v3");
            if (job != null) ext.put("jobId", job.getId());
            ext.put("comboId", r.getComboId());
            ext.put("comboMask", r.getComboMask());
            ext.put("conditions", r.getConditions());
            r.setExtDataJson(new JSONObject(ext));
        }
        List<Long> ids = new ArrayList<>();
        for (BtV3ResultDTO r : rows) {
            if (r.getTaskId() != null) ids.add(r.getTaskId());
        }
        if (!ids.isEmpty()) {
            List<BtTaskDO> tasks = taskService.listByIds(ids);
            Map<Long, BtTaskDO> byId = new java.util.HashMap<>();
            if (tasks != null) tasks.forEach(t -> byId.put(t.getId(), t));
            for (BtV3ResultDTO r : rows) {
                BtTaskDO t = r.getTaskId() == null ? null : byId.get(r.getTaskId());
                if (t != null) applyTask(r, t);
            }
        }
    }

    private static void applyTask(BtV3ResultDTO r, BtTaskDO t) {
        r.setTaskId(t.getId());
        r.setBatchNo(t.getBatchNo());
        r.setStatus(t.getStatus());
        r.setStockType(t.getStockType());
        r.setFavoriteFlag(t.getFavoriteFlag());
        r.setFailFastFlag(t.getFailFastFlag());
        r.setBuyStrategy(t.getBuyStrategy());
        r.setSellStrategy(t.getSellStrategy());
        r.setTopBlockStrategy(t.getTopBlockStrategy());
        r.setStartDate(t.getStartDate());
        r.setEndDate(t.getEndDate());
        r.setInitialCapital(dbl(t.getInitialCapital()));
        r.setFinalCapital(dbl(t.getFinalCapital()));
        r.setTotalTrades(t.getTotalTrades());
        r.setTotalTradeAmount(dbl(t.getTotalTradeAmount()));
        r.setInitialNav(dbl(t.getInitialNav()));
        r.setFinalNav(dbl(t.getFinalNav(), r.getFinalNav()));
        r.setTotalDays(t.getTotalDays());
        r.setTotalReturnPct(dbl(t.getTotalReturnPct(), r.getTotalReturnPct()));
        r.setAnnualReturnPct(dbl(t.getAnnualReturnPct(), r.getAnnualReturnPct()));
        r.setWinPct(dbl(t.getWinPct(), r.getWinPct()));
        r.setProfitFactor(dbl(t.getProfitFactor(), r.getProfitFactor()));
        r.setMaxDrawdownPct(dbl(t.getMaxDrawdownPct(), r.getMaxDrawdownPct()));
        r.setProfitDaysPct(dbl(t.getProfitDaysPct()));
        r.setDrawDaysPct(dbl(t.getDrawDaysPct()));
        r.setLossDaysPct(dbl(t.getLossDaysPct()));
        r.setHoldPosDaysPct(dbl(t.getHoldPosDaysPct()));
        r.setClearPosDaysPct(dbl(t.getClearPosDaysPct()));
        r.setAvgPosWhenHoldPct(dbl(t.getAvgPosWhenHoldPct()));
        r.setAvgPosPct(dbl(t.getAvgPosPct()));
        r.setSharpeRatio(dbl(t.getSharpeRatio()));
        r.setTradeStatResult(t.getTradeStatResult());
        r.setDrawdownResult(t.getDrawdownResult());
        r.setExtDataJson(t.getExtDataJson());
        r.setGmtCreate(t.getGmtCreate());
        r.setGmtModify(t.getGmtModify());
    }

    private static Integer taskStatus(String status) {
        if (status == null) return null;
        return "COMPLETED".equals(status) ? 2 : 1;
    }

    private static Double dbl(BigDecimal v) {
        return v == null ? null : v.doubleValue();
    }

    private static double dbl(BigDecimal v, double fallback) {
        return v == null ? fallback : v.doubleValue();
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

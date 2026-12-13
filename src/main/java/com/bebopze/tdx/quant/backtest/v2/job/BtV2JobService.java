package com.bebopze.tdx.quant.backtest.v2.job;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DatasetBuilder;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;


/**
 * V2 创建任务 / Job 查询 / 取消。
 */
@Slf4j
@Service
public class BtV2JobService {

    private static final ConcurrentHashMap<Long, Boolean> CANCEL = new ConcurrentHashMap<>();

    private final BtV2JobRepository jobRepo;
    private final BtV2JobRunner runner;
    private final BtV2DatasetBuilder datasetBuilder;

    public BtV2JobService(BtV2JobRepository jobRepo, BtV2JobRunner runner,
                          BtV2DatasetBuilder datasetBuilder) {
        this.jobRepo = jobRepo;
        this.runner = runner;
        this.datasetBuilder = datasetBuilder;
    }

    public BtV2JobDTO create(BtV2CreateTaskRequest req) {
        validate(req);
        Set<Integer> types = types(req.getBtStockType());
        Path exactDir = datasetBuilder.datasetDir(req.getStartDate(), req.getEndDate(), types);
        Path dir = datasetBuilder.findContaining(req.getStartDate(), req.getEndDate(), types);
        Assert.notNull(dir, "数据集不存在，请先构建：" + exactDir.getFileName());
        Assert.isTrue(BtV2Gates.exists(dir), "缺少 gates.bin，请先调用 /dataset/gates");

        int combos = req.getBuyConSet() == null || req.getBuyConSet().isEmpty()
                ? BtV2ComboMasks.all(3).size() : 1;
        long id = jobRepo.insert(req.getTaskName(), dir.getFileName().toString(),
                                 JSON.toJSONString(req), combos, req.getCreator());
        BtV2JobDTO dto = jobRepo.find(id);
        runner.run(id);
        return dto;
    }

    public BtV2JobDTO get(long id) {
        return jobRepo.find(id);
    }

    public BtV2JobDTO current() {
        return jobRepo.current();
    }

    public BtV2JobDTO byBatchNo(int batchNo) {
        return jobRepo.findByBatchNo(batchNo);
    }

    public com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPageDTO<BtV2JobDTO> page(
            int page, int size, String status, String keyword) {
        int p = Math.max(1, page);
        int s = Math.max(1, Math.min(size, 200));
        com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPageDTO<BtV2JobDTO> dto =
                new com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPageDTO<>();
        dto.setList(jobRepo.page(status, keyword, p, s));
        long total = jobRepo.count(status, keyword);
        dto.setTotal(total);
        dto.setPage(p);
        dto.setSize(s);
        dto.setPages((total + s - 1) / s);
        return dto;
    }

    public List<BtV2JobLogDTO> logs(long id, int limit) {
        return jobRepo.logs(id, limit);
    }

    public BtV2JobDTO cancel(long id) {
        CANCEL.put(id, true);
        BtV2JobDTO job = jobRepo.find(id);
        if (job != null && ("QUEUED".equals(job.getStatus()) || "RUNNING".equals(job.getStatus()))) {
            jobRepo.appendLog(id, "WARN", "CANCELED", "收到取消请求；当前阶段结束后退出");
        }
        return job;
    }

    public static boolean isCanceled(long id) {
        return Boolean.TRUE.equals(CANCEL.get(id));
    }

    private static Set<Integer> types(int stockType) {
        if (stockType == 2) return Set.of(2);
        if (stockType == 3) return Set.of(3);
        return Set.of(1, 2);
    }

    private static void validate(BtV2CreateTaskRequest r) {
        Assert.hasText(r.getTaskName(), "任务名称不能为空");
        Assert.notNull(r.getStartDate(), "开始日期不能为空");
        Assert.notNull(r.getEndDate(), "结束日期不能为空");
        Assert.isTrue(!r.getStartDate().isAfter(r.getEndDate()), "开始日期不能晚于结束日期");
        LocalDate today = LocalDate.now();
        Assert.isTrue(!r.getEndDate().isAfter(today), "结束日期不能晚于今日 " + today);
        Assert.isTrue(!r.getStartDate().isAfter(today), "开始日期不能晚于今日 " + today);
        Assert.isTrue(r.getInitialCapital() >= 10000, "初始资金至少 10,000");
        Assert.isTrue(r.getBtStockType() >= 1 && r.getBtStockType() <= 3, "股票类型不支持");
        Assert.isTrue(r.getTopN() >= 1 && r.getTopN() <= 100, "TOP N 必须为 1~100");
        Assert.isTrue(r.getSingleStockMaxPosPct() > 0 && r.getSingleStockMaxPosPct() <= 100,
                      "单一个股总持仓上限（占账户总资金比例）必须为 0~100");
        Assert.isTrue(r.getScoreSortN() >= 1 && r.getScoreSortN() <= 10000,
                      "买入前 N 支必须为 1~10000");
        Assert.isTrue(r.getSingleStockMinBuyPosPct() >= 0 && r.getSingleStockMinBuyPosPct() <= 100,
                      "单一个股单次买入下限（占账户总资金比例）必须为 0~100");
        Assert.isTrue(r.getSingleStockMaxBuyAvlPct() > 0 && r.getSingleStockMaxBuyAvlPct() <= 100,
                      "单一个股单次买入上限（占剩余资金比例）必须为 0~100");
        Assert.isTrue(r.getStrategyPosPct() >= 0 && r.getStrategyPosPct() <= 100,
                      "B 策略持仓占比（占账户总资金比例）必须为 0~100%");
        Assert.isTrue(r.getCSsfDeviationPct() >= 0 && r.getCSsfDeviationPct() <= 100,
                      "C_SSF 偏离率% 必须为 0~100");
    }


}
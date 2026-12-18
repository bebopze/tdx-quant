package com.bebopze.tdx.quant.backtest.v3;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DatasetBuilder;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2EngineConfig;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2V1Engine;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2Recorder;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks.MaskedCombo;
import com.bebopze.tdx.quant.backtest.v2.persist.BtV2PersistRecorder;
import com.bebopze.tdx.quant.backtest.v2.persist.BtV2ResultPersister;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtTaskExtDataDTO;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TOP N 组合第二轮回放：复用 V1 语义引擎的单组合 recorder，逐条写完整明细。
 * 只处理 TOP N，不处理全量 1469 万组合明细。
 */
@Slf4j
@Service
public class BtV3TopDetailService {

    private final BtV3JobRepository repo;
    private final DataSource dataSource;
    private final BtV2DatasetBuilder datasetBuilder;

    public BtV3TopDetailService(BtV3JobRepository repo, DataSource dataSource, BtV2DatasetBuilder datasetBuilder) {
        this.repo = repo;
        this.dataSource = dataSource;
        this.datasetBuilder = datasetBuilder;
    }

    /**
     * @return true 全部完成；false 收到暂停请求，已保存进度
     */
    public boolean persistTop(BtV3JobDTO job, BtV3ComboSpace.Masks space, BtV2Gates gates,
                              BtV2EngineConfig cfg, BtV3CreateRequest req) throws Exception {
        List<BtV3TopCombo> tops = repo.topCombos(job.getId(), job.getTopN());
        if (tops.isEmpty()) return true;
        Path dir = datasetBuilder.root().resolve(job.getDatasetKey());
        final int batchSize = 100;
        try (BtV2Dataset ds = BtV2Dataset.open(dir)) {
            BtV2V1Engine engine = new BtV2V1Engine();
            for (int pos = 0; pos < tops.size(); pos += batchSize) {
                repo.heartbeat(job.getId());
                if (repo.pauseRequested(job.getId())) return false;
                List<BtV3TopCombo> batchTops = tops.subList(pos, Math.min(tops.size(), pos + batchSize));
                java.util.List<BtV3TopCombo> activeTops = new java.util.ArrayList<>(batchTops.size());
                java.util.List<MaskedCombo> combos = new java.util.ArrayList<>(batchTops.size());
                java.util.List<BtV2Recorder> recorders = new java.util.ArrayList<>(batchTops.size());
                java.util.List<Long> taskIds = new java.util.ArrayList<>(batchTops.size());
                for (BtV3TopCombo top : batchTops) {
                    String state = repo.topTaskStatus(job.getId(), top.getComboId());
                    if ("DONE".equals(state)) continue;
                    Long taskId = repo.topTaskId(job.getId(), top.getComboId());
                    if (taskId == null) {
                        BtTaskDO t = toTask(job, top, req, space);
                        try (Connection cn = dataSource.getConnection()) {
                            taskId = BtV2ResultPersister.insertTask(cn, t);
                        }
                    } else {
                        repo.deleteTaskDetails(taskId);
                    }
                    repo.saveTopTask(job.getId(), top.getComboId(), taskId, "RUNNING");
                    activeTops.add(top);
                    combos.add(new MaskedCombo(Long.toString(top.getComboId()), top.getComboMask(), null));
                    recorders.add(new BtV2PersistRecorder(taskId, ds));
                    taskIds.add(taskId);
                }
                if (combos.isEmpty()) continue;

                // 批量重放：只读一次数据，每个组合独立 recorder，避免 1000 次全量扫描。
                engine.run(ds, gates, combos, job.getStartDate(), job.getEndDate(), cfg, recorders);

                for (int i = 0; i < activeTops.size(); i++) {
                    BtV3TopCombo top = activeTops.get(i);
                    Long taskId = taskIds.get(i);
                    BtV2PersistRecorder recorder = (BtV2PersistRecorder) recorders.get(i);
                    try (Connection cn = dataSource.getConnection()) {
                        BtV2ResultPersister.insertDailyReturns(cn, recorder.dailyReturns);
                        BtV2ResultPersister.insertTrades(cn, taskId, recorder.trades);
                        BtV2ResultPersister.insertPositions(cn, taskId, recorder.positions);
                    }
                    repo.saveTopTask(job.getId(), top.getComboId(), taskId, "DONE");
                    repo.heartbeat(job.getId());
                    log.info("V3 top detail job={} combo={} task={} daily={} trades={} positions={}",
                             job.getId(), top.getComboId(), taskId,
                             recorder.dailyReturns.size(), recorder.trades.size(), recorder.positions.size());
                }
            }
        }
        return true;
    }

    private BtTaskDO toTask(BtV3JobDTO job, BtV3TopCombo r, BtV3CreateRequest req,
                            BtV3ComboSpace.Masks space) {
        BtTaskDO t = new BtTaskDO();
        t.setStockType(req.getBtStockType());
        t.setStatus(2);
        t.setFavoriteFlag(0);
        t.setFailFastFlag(r.isFailFast() ? 1 : 0);
        // bt_task.buy_strategy 是 varchar(100)，用稳定 ID 表示 V3 组合。
        t.setBuyStrategy("v3:" + r.getComboId());
        t.setSellStrategy("V3");
        t.setTopBlockStrategy("V3");
        t.setStartDate(job.getStartDate());
        t.setEndDate(job.getEndDate());
        t.setInitialCapital(BigDecimal.valueOf(req.getInitialCapital()));
        t.setFinalCapital(dec(req.getInitialCapital() * r.getFinalNav()));
        t.setTotalTrades(r.getTrades());
        t.setTotalTradeAmount(dec(r.getTotalTradeAmount()));
        t.setInitialNav(BigDecimal.valueOf(1.0000));
        t.setFinalNav(dec(r.getFinalNav()));
        t.setTotalDays(r.getDays());
        t.setTotalReturnPct(dec(r.getTotalReturnPct()));
        t.setAnnualReturnPct(dec(r.getAnnualReturnPct()));
        t.setWinPct(dec(r.getWinPct()));
        t.setProfitFactor(dec(r.getProfitFactor()));
        t.setMaxDrawdownPct(dec(r.getMaxDrawdownPct()));
        t.setProfitDaysPct(dec(r.getProfitDaysPct()));
        t.setDrawDaysPct(dec(r.getDrawDaysPct()));
        t.setLossDaysPct(dec(r.getLossDaysPct()));
        t.setHoldPosDaysPct(dec(r.getHoldPosDaysPct()));
        t.setClearPosDaysPct(dec(Math.max(0, 100 - r.getHoldPosDaysPct())));
        t.setAvgPosWhenHoldPct(dec(r.getAvgPosWhenHoldPct()));
        t.setAvgPosPct(dec(r.getAvgPositionPct()));
        t.setSharpeRatio(dec(r.getSharpe()));
        t.setTradeStatResult("{}");
        t.setDrawdownResult("{}");
        Map<String, Object> ext = new LinkedHashMap<>();
        ext.put("engineVersion", "v3");
        ext.put("jobId", job.getId());
        ext.put("comboId", r.getComboId());
        ext.put("comboMask", r.getComboMask());
        ext.put("conditions", BtV3ComboSpace.comboNameList(r.getComboMask()));
        ext.put("pllMode", req.getPllMode());
        ext.put("pllPct", req.getPllPct());
        t.setExtData(JSON.toJSONString(BtTaskExtDataDTO.build_legacyExtData(ext)));
        return t;
    }

    private static BigDecimal dec(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return BigDecimal.ZERO;
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP);
    }
}

package com.bebopze.tdx.quant.backtest.v2.persist;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Gates;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2EngineConfig;
import com.bebopze.tdx.quant.backtest.v2.engine.BtV2V1Engine;
import com.bebopze.tdx.quant.backtest.v2.eval.BtV2ComboMasks.MaskedCombo;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.*;


/**
 * v2 结果落库编排：
 * <ol>
 *   <li>先跑一次 v1 语义 sweep（得到 867 组合指标）；</li>
 *   <li>为全部组合写 {@code bt_task}（用于列表/排行）；</li>
 *   <li>对收益 TOP N 组合"重放"一遍并写 {@code bt_daily_return / bt_trade_record / bt_position_record}（分析页可用）。</li>
 * </ol>
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@Slf4j
@Service
public class BtV2PersistService {


    public record PersistReport(int batchNo,
                                int combos,
                                int detailCombos,
                                List<Long> detailTaskIds,
                                long elapsedMs) {
    }


    public PersistReport persist(Connection cn,
                                 BtV2Dataset ds,
                                 BtV2Gates gates,
                                 List<MaskedCombo> combos,
                                 LocalDate start,
                                 LocalDate end,
                                 BtV2EngineConfig cfg,
                                 Integer batchNo,
                                 int topN,
                                 String sellStrategy,
                                 String topBlockStrategy,
                                 int stockType) throws Exception {

        long t0 = System.currentTimeMillis();

        // ------------------------------------------------------------------ 1、sweep
        BtV2V1Engine engine = new BtV2V1Engine();
        BtV2V1Engine.SweepResult sweep = engine.run(ds, gates, combos, start, end, cfg);
        log.info("BtV2 persist - sweep done, combos : {} , elapsed : {}s",
                 sweep.comboCount(), sweep.elapsedMs() / 1000);

        // ------------------------------------------------------------------ 2、batchNo
        int finalBatchNo = batchNo == null || batchNo <= 0 ? nextBatchNo(cn) : batchNo;

        Map<String, MaskedCombo> comboMap = new HashMap<>(combos.size() * 2);
        for (MaskedCombo c : combos) {
            comboMap.put(c.buyStrategy(), c);
        }

        String extDataJson = buildExtDataJson(cfg, stockType, sellStrategy, topBlockStrategy);

        // ------------------------------------------------------------------ 3、bt_task（全部组合）
        Map<String, Long> taskIdOfCombo = new HashMap<>(sweep.list().size() * 2);
        for (BtV2V1Engine.ComboResult r : sweep.list()) {
            LocalDate taskEnd = r.failFast() && r.lastDayIdx() >= 0 ? ds.calendar().date(r.lastDayIdx()) : end;
            BtTaskDO task = toTask(r, taskEnd, finalBatchNo, start, sellStrategy, topBlockStrategy, stockType, extDataJson);
            long taskId = BtV2ResultPersister.insertTask(cn, task);
            taskIdOfCombo.put(r.buyStrategy(), taskId);
        }
        log.info("BtV2 persist - bt_task inserted : {} , batchNo : {}", taskIdOfCombo.size(), finalBatchNo);

        // ------------------------------------------------------------------ 4、TOP N 明细
        List<Long> detailIds = new ArrayList<>();
        int detailCombos = Math.min(Math.max(0, topN), sweep.list().size());

        for (int i = 0; i < detailCombos; i++) {
            BtV2V1Engine.ComboResult r = sweep.list().get(i);
            MaskedCombo combo = comboMap.get(r.buyStrategy());
            Long taskId = taskIdOfCombo.get(r.buyStrategy());
            if (combo == null || taskId == null) {
                continue;
            }

            BtV2PersistRecorder recorder = new BtV2PersistRecorder(taskId, ds);
            engine.run(ds, gates, List.of(combo), start, end, cfg, recorder);

            int daily = BtV2ResultPersister.insertDailyReturns(cn, recorder.dailyReturns);
            int trades = BtV2ResultPersister.insertTrades(cn, taskId, recorder.trades);
            int positions = BtV2ResultPersister.insertPositions(cn, taskId, recorder.positions);

            detailIds.add(taskId);
            log.info("BtV2 persist - top{} taskId : {} , daily : {} , trades : {} , positions : {} , strategy : {}",
                     i + 1, taskId, daily, trades, positions, r.buyStrategy());
        }

        long elapsed = System.currentTimeMillis() - t0;
        return new PersistReport(finalBatchNo, sweep.list().size(), detailCombos, detailIds, elapsed);
    }


    // =================================================================================================================

    private static int nextBatchNo(Connection cn) throws Exception {
        String sql = "SELECT COALESCE(MAX(batch_no), 0) FROM bt_task";
        try (PreparedStatement ps = cn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) + 1 : 1;
        }
    }


    private static BtTaskDO toTask(BtV2V1Engine.ComboResult r,
                                   LocalDate endDate,
                                   int batchNo,
                                   LocalDate start,
                                   String sellStrategy,
                                   String topBlockStrategy,
                                   int stockType,
                                   String extDataJson) {

        BtTaskDO t = new BtTaskDO();
        t.setBatchNo(batchNo);
        t.setStockType(stockType);
        t.setStatus(2);
        t.setFavoriteFlag(0);
        t.setFailFastFlag(r.failFast() ? 1 : 0);
        t.setBuyStrategy(r.buyStrategy());
        t.setSellStrategy(sellStrategy);
        t.setTopBlockStrategy(topBlockStrategy);
        t.setStartDate(start);
        t.setEndDate(endDate);
        t.setInitialCapital(BigDecimal.valueOf(100_0000));

        t.setFinalCapital(dec(100_0000.0 * r.finalNav()));
        t.setTotalTrades(r.trades());
        t.setTotalTradeAmount(dec(r.totalTradeAmount()));
        t.setInitialNav(BigDecimal.valueOf(1.0000));
        t.setFinalNav(dec(r.finalNav()));
        t.setTotalDays(r.days());
        t.setTotalReturnPct(dec(r.totalReturnPct()));
        t.setAnnualReturnPct(dec(r.annualReturnPct()));
        t.setWinPct(dec(r.winPct()));
        t.setProfitFactor(dec(r.profitFactor()));
        t.setMaxDrawdownPct(dec(r.maxDrawdownPct()));
        t.setProfitDaysPct(dec(r.profitDaysPct()));
        t.setDrawDaysPct(dec(r.drawDaysPct()));
        t.setLossDaysPct(dec(r.lossDaysPct()));
        t.setHoldPosDaysPct(dec(r.holdPosDaysPct()));
        t.setClearPosDaysPct(dec(Math.max(0, 100 - r.holdPosDaysPct())));
        t.setAvgPosWhenHoldPct(dec(r.avgPosWhenHoldPct()));
        t.setAvgPosPct(dec(r.avgPositionPct()));
        t.setSharpeRatio(dec(r.sharpe()));
        t.setTradeStatResult("{}");
        t.setDrawdownResult("{}");
        t.setExtData(extDataJson);
        return t;
    }


    private static String buildExtDataJson(BtV2EngineConfig cfg, int stockType,
                                           String sellStrategy, String topBlockStrategy) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("engineVersion", "v2");
        m.put("buyStrategyKey", "D");
        m.put("sellStrategyKey", "A");
        m.put("btStockType", stockType);
        m.put("ztFlag", cfg.ztFlag);
        m.put("marketPosLimitFlag", cfg.marketPositionLimit);
        m.put("singleStockMaxPosPct", cfg.singleStockMaxPosPct);
        m.put("singleStockMinBuyPosPct", cfg.singleStockMinBuyPosPct);
        m.put("singleStockMaxBuyAvlPct", cfg.singleStockMaxBuyAvlPct);
        m.put("scoreSortN", cfg.scoreSortN);
        m.put("sellConSet", sellStrategy);
        m.put("topBlockStrategyEnum", topBlockStrategy);
        m.put("compat", cfg.compat);
        return JSON.toJSONString(m);
    }


    private static BigDecimal dec(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(v).setScale(4, java.math.RoundingMode.HALF_UP);
    }

}

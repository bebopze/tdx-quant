package com.bebopze.tdx.quant.backtest.v4;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2Dataset;
import com.bebopze.tdx.quant.backtest.v2.dataset.BtV2DatasetBuilder;
import com.bebopze.tdx.quant.backtest.v2.persist.BtV2PersistRecorder;
import com.bebopze.tdx.quant.backtest.v2.persist.BtV2ResultPersister;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtTaskExtDataDTO;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.dal.service.IBtTaskService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;


/**
 * v4 回测异步执行器。
 *
 * <p>与 v2 的 async job 解耦：v4 任务以 bt_task.status 作为状态（1-运行中；2-完成；0-失败）。</p>
 *
 * @author: bebopze
 * @date: 2026/12/30
 */
@Slf4j
@Component
public class BtV4TaskRunner {

    private final BtV2DatasetBuilder datasetBuilder;
    private final BtV4SignalBuilder signalBuilder;
    private final IBtTaskService btTaskService;
    private final DataSource dataSource;

    /**
     * v4 数据集/信号构建与回测暂时串行，避免同一数据集目录并发构建。
     */
    private final ReentrantLock runLock = new ReentrantLock();

    public BtV4TaskRunner(BtV2DatasetBuilder datasetBuilder,
                          BtV4SignalBuilder signalBuilder,
                          IBtTaskService btTaskService,
                          DataSource dataSource) {
        this.datasetBuilder = datasetBuilder;
        this.signalBuilder = signalBuilder;
        this.btTaskService = btTaskService;
        this.dataSource = dataSource;
    }


    @Async("taskExecutor")
    public void runAsync(long taskId, BtV4CreateTaskRequest req) {
        runLock.lock();
        try {
            log.info("BtV4 task start     >>>     taskId : {} , range : {} ~ {} , mode : {} , singlePct : {} , totalPct : {}",
                     taskId, req.getStartDate(), req.getEndDate(), req.getCapitalBaseMode(),
                     req.getSingleStockBuyPct(), req.getTotalPositionPct());
            run(taskId, req);
            log.info("BtV4 task end       >>>     taskId : {}", taskId);
        } catch (Throwable e) {
            log.error("BtV4 task failed     >>>     taskId : {}", taskId, e);
            markFailed(taskId, req, e.getMessage());
        } finally {
            runLock.unlock();
        }
    }


    private void run(long taskId, BtV4CreateTaskRequest req) throws Exception {
        // 固定 A 股；排除新股（信号计算中按上市满 250 个交易日过滤）
        Set<Integer> types = Set.of(1);
        try (BtV2Dataset ds = datasetBuilder.openOrBuild(req.getStartDate(), req.getEndDate(), types, false)) {
            BtV4SignalStore signals = signalBuilder.ensure(ds);

            BtV4EngineConfig cfg = new BtV4EngineConfig();
            cfg.initialCapital = req.getInitialCapital();
            cfg.capitalBaseMode = BtV4EngineConfig.CapitalBaseMode.valueOf(normalizeBaseMode(req.getCapitalBaseMode()));
            cfg.singleStockBuyPct = req.getSingleStockBuyPct();
            cfg.totalPositionPct = req.getTotalPositionPct();

            BtV2PersistRecorder recorder = new BtV2PersistRecorder(taskId, ds);
            BtV4Engine.Result result = new BtV4Engine().run(ds, signals, cfg, recorder);

            try (Connection cn = dataSource.getConnection()) {
                BtV2ResultPersister.insertDailyReturns(cn, recorder.dailyReturns);
                BtV2ResultPersister.insertTrades(cn, taskId, recorder.trades);
                BtV2ResultPersister.insertPositions(cn, taskId, recorder.positions);
            }

            markSuccess(taskId, req, result);
        }
    }


    private void markSuccess(long taskId, BtV4CreateTaskRequest req, BtV4Engine.Result r) {
        BtTaskDO task = btTaskService.getById(taskId);
        if (task == null) {
            throw new IllegalStateException("bt_task 不存在：" + taskId);
        }
        task.setStatus(2);
        task.setFinalCapital(dec(r.finalCapital, 2));
        task.setFinalNav(dec(r.finalNav, 4));
        task.setTotalTrades(r.totalTrades);
        task.setTotalTradeAmount(dec(r.totalTradeAmount, 2));
        task.setTotalDays(r.totalDays);
        task.setTotalReturnPct(dec(r.totalReturnPct, 2));
        task.setAnnualReturnPct(dec(r.annualReturnPct, 2));
        task.setWinPct(dec(r.winPct, 2));
        task.setProfitFactor(dec(r.profitFactor, 4));
        task.setMaxDrawdownPct(dec(r.maxDrawdownPct, 2));
        task.setProfitDaysPct(dec(r.profitDaysPct, 2));
        task.setDrawDaysPct(dec(r.drawDaysPct, 2));
        task.setLossDaysPct(dec(r.lossDaysPct, 2));
        task.setHoldPosDaysPct(dec(r.holdPosDaysPct, 2));
        task.setClearPosDaysPct(dec(Math.max(0, 100 - r.holdPosDaysPct), 2));
        task.setAvgPosWhenHoldPct(dec(r.avgPosWhenHoldPct, 2));
        task.setAvgPosPct(dec(r.avgPosPct, 2));
        task.setSharpeRatio(dec(r.sharpe, 4));
        task.setTradeStatResult("{}");
        task.setDrawdownResult("{}");
        task.setExtData(extDataJson(req, null));
        btTaskService.updateById(task);
    }


    private void markFailed(long taskId, BtV4CreateTaskRequest req, String error) {
        try {
            BtTaskDO task = btTaskService.getById(taskId);
            if (task == null) {
                return;
            }
            task.setStatus(0);
            task.setExtData(extDataJson(req, error));
            btTaskService.updateById(task);
        } catch (Exception e) {
            log.error("BtV4 markFailed error     >>>     taskId : {}", taskId, e);
        }
    }


    public static String extDataJson(BtV4CreateTaskRequest req, String error) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("engineVersion", "v4");
        m.put("任务名称", req.getTaskName());
        m.put("策略", "动量妖股");
        m.put("本金基准", "DAILY_CLOSE".equals(normalizeBaseMode(req.getCapitalBaseMode()))
                ? "每日收盘刷新（用于下一交易日仓位计算）" : "初始本金固定");
        m.put("单只个股买入仓位(%)", req.getSingleStockBuyPct());
        m.put("总仓位上限(%)", req.getTotalPositionPct());
        m.put("初始本金", req.getInitialCapital());
        m.put("股票范围", "A股；排除上市不满250个交易日的新股；包含ST");
        m.put("成交口径", "正常日收盘成交；涨停次日开盘买入；跌停次日开盘卖出；次日停牌取消买入；任何持仓停牌后复牌首日开盘清仓");
        m.put("买入轮次", "信号 false→true 仅在空仓时买入；持仓期间不追加；卖出当日不买回");
        m.put("卖出规则", "强势卖出：买入后以买入价为基准，每上涨10%一档（按收盘价），每档卖出当时持仓的20%（动量股）/30%（妖股），同日多档逐档执行，跌停顺延次日开盘；动量股：下MA5/下SSF减半（一次），MA5空/下MA10/SSF空清仓；妖股：下MA5/下SSF清仓；动量持仓后续转妖股升级，妖股不降级");
        m.put("费用/整手", "沿用 v2 默认兼容口径（零费用、1股）");
        m.put("新股过滤", "上市满 " + BtV4SignalCalculator.NEW_STOCK_MIN_LISTED_BARS + " 个交易日");
        if (error != null) {
            m.put("错误信息", error);
        }
        return JSON.toJSONString(BtTaskExtDataDTO.build_legacyExtData(m));
    }


    private static String normalizeBaseMode(String mode) {
        return mode == null || mode.isBlank() ? "DAILY_CLOSE" : mode.trim().toUpperCase();
    }


    private static BigDecimal dec(double v, int scale) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP);
    }

}

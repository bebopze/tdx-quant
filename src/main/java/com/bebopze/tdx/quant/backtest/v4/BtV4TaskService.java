package com.bebopze.tdx.quant.backtest.v4;

import com.bebopze.tdx.quant.backtest.v2.persist.BtV2ResultPersister;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.dal.service.IBtTaskService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.time.LocalDate;


/**
 * v4 任务创建 / 查询。
 *
 * @author: bebopze
 * @date: 2026/12/30
 */
@Slf4j
@Service
public class BtV4TaskService {

    private final DataSource dataSource;
    private final IBtTaskService btTaskService;
    private final BtV4TaskRunner runner;

    public BtV4TaskService(DataSource dataSource, IBtTaskService btTaskService, BtV4TaskRunner runner) {
        this.dataSource = dataSource;
        this.btTaskService = btTaskService;
        this.runner = runner;
    }


    public BtTaskDO create(BtV4CreateTaskRequest req) throws Exception {
        validate(req);

        BtTaskDO task = new BtTaskDO();
        task.setStockType(1);
        task.setStatus(1);
        task.setFavoriteFlag(0);
        task.setFailFastFlag(0);
        task.setBuyStrategy("动量妖股(v4)");
        task.setSellStrategy("动量妖股卖出规则");
        task.setTopBlockStrategy("-");
        task.setStartDate(req.getStartDate());
        task.setEndDate(req.getEndDate());
        task.setInitialCapital(dec(req.getInitialCapital(), 2));
        task.setFinalCapital(dec(req.getInitialCapital(), 2));
        task.setTotalTrades(0);
        task.setTotalTradeAmount(BigDecimal.ZERO);
        task.setInitialNav(BigDecimal.valueOf(1.0000));
        task.setFinalNav(BigDecimal.valueOf(1.0000));
        task.setTotalDays(0);
        task.setTotalReturnPct(BigDecimal.ZERO);
        task.setAnnualReturnPct(BigDecimal.ZERO);
        task.setWinPct(BigDecimal.ZERO);
        task.setProfitFactor(BigDecimal.ZERO);
        task.setMaxDrawdownPct(BigDecimal.ZERO);
        task.setProfitDaysPct(BigDecimal.ZERO);
        task.setDrawDaysPct(BigDecimal.ZERO);
        task.setLossDaysPct(BigDecimal.ZERO);
        task.setHoldPosDaysPct(BigDecimal.ZERO);
        task.setClearPosDaysPct(BigDecimal.ZERO);
        task.setAvgPosWhenHoldPct(BigDecimal.ZERO);
        task.setAvgPosPct(BigDecimal.ZERO);
        task.setSharpeRatio(BigDecimal.ZERO);
        task.setTradeStatResult("{}");
        task.setDrawdownResult("{}");
        task.setExtData(BtV4TaskRunner.extDataJson(req, null));

        long taskId;
        try (Connection cn = dataSource.getConnection()) {
            taskId = BtV2ResultPersister.insertTask(cn, task);
        }
        task.setId(taskId);

        runner.runAsync(taskId, req);
        return task;
    }


    public BtTaskDO get(long taskId) {
        BtTaskDO task = btTaskService.getById(taskId);
        Assert.notNull(task, "任务不存在：" + taskId);
        return task;
    }


    private static void validate(BtV4CreateTaskRequest r) {
        Assert.notNull(r, "请求不能为空");
        Assert.hasText(r.getTaskName(), "任务名称不能为空");
        Assert.notNull(r.getStartDate(), "开始日期不能为空");
        Assert.notNull(r.getEndDate(), "结束日期不能为空");
        Assert.isTrue(!r.getStartDate().isAfter(r.getEndDate()), "开始日期不能晚于结束日期");
        LocalDate today = LocalDate.now();
        Assert.isTrue(!r.getEndDate().isAfter(today), "结束日期不能晚于今日 " + today);
        Assert.isTrue(r.getInitialCapital() >= 10_000, "初始资金至少 10,000");
        Assert.isTrue(r.getSingleStockBuyPct() > 0 && r.getSingleStockBuyPct() <= 100,
                      "单只个股买入仓位必须为 (0,100]");
        Assert.isTrue(r.getTotalPositionPct() > 0 && r.getTotalPositionPct() <= 100,
                      "总仓位上限必须为 (0,100]");
        String mode = r.getCapitalBaseMode();
        Assert.isTrue(!StringUtils.hasText(mode)
                      || "INITIAL".equalsIgnoreCase(mode)
                      || "DAILY_CLOSE".equalsIgnoreCase(mode),
                      "本金基准模式仅支持 INITIAL / DAILY_CLOSE");
    }


    private static BigDecimal dec(double v, int scale) {
        return BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP);
    }

}

package com.bebopze.tdx.quant.backtest.v2.job;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bebopze.tdx.quant.common.domain.dto.kline.KlineDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPageDTO;
import com.bebopze.tdx.quant.dal.entity.BaseStockDO;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.dal.entity.BtTradeRecordDO;
import com.bebopze.tdx.quant.dal.service.IBaseStockService;
import com.bebopze.tdx.quant.dal.service.IBtTaskService;
import com.bebopze.tdx.quant.dal.service.IBtTradeRecordService;
import com.bebopze.tdx.quant.backtest.v2.task.BtV2StockKlineDTO;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * V2 结果列表 / 个股 K 线查询。
 */
@Service
public class BtV2TaskQueryService {

    private final IBtTaskService taskService;
    private final IBaseStockService stockService;
    private final IBtTradeRecordService tradeService;

    public BtV2TaskQueryService(IBtTaskService taskService, IBaseStockService stockService,
                                IBtTradeRecordService tradeService) {
        this.taskService = taskService;
        this.stockService = stockService;
        this.tradeService = tradeService;
    }

    public OptionBsPageDTO<BtTaskDO> page(int page, int size, Long taskId, Integer batchNo, String keyword,
                                          Integer status, Integer favoriteFlag, Integer failFastFlag,
                                          LocalDate startDate, LocalDate endDate,
                                          String sortBy, String sortDir) {
        int p = Math.max(1, page);
        int s = Math.max(1, Math.min(size, 500));
        long total = taskService.count(wrapper(taskId, batchNo, keyword, status, favoriteFlag,
                                               failFastFlag, startDate, endDate));
        LambdaQueryWrapper<BtTaskDO> q = wrapper(taskId, batchNo, keyword, status, favoriteFlag,
                                                 failFastFlag, startDate, endDate);
        applySort(q, sortBy, sortDir);
        q.last("LIMIT " + ((p - 1) * s) + "," + s);
        List<BtTaskDO> list = taskService.list(q);
        OptionBsPageDTO<BtTaskDO> dto = new OptionBsPageDTO<>();
        dto.setList(list == null ? new ArrayList<>() : list);
        dto.setTotal(total);
        dto.setPage(p);
        dto.setSize(s);
        dto.setPages((total + s - 1) / s);
        return dto;
    }

    public BtV2StockKlineDTO stockKline(long taskId, String stockCode) {
        Assert.hasText(stockCode, "stockCode 不能为空");
        BtTaskDO task = taskService.getById(taskId);
        Assert.notNull(task, "任务不存在：" + taskId);
        BaseStockDO stock = stockService.getByCode(stockCode);
        Assert.notNull(stock, "股票不存在：" + stockCode);
        BtV2StockKlineDTO dto = new BtV2StockKlineDTO();
        dto.setStockCode(stockCode);
        dto.setStockName(stock.getName());
        dto.setKlineList(stock.getKlineDTOList() == null ? List.of() : stock.getKlineDTOList());
        dto.setTradeList(tradeService.listByTaskIdAndStockCode(taskId, stockCode));
        return dto;
    }

    private static LambdaQueryWrapper<BtTaskDO> wrapper(Long taskId, Integer batchNo, String keyword,
                                                        Integer status, Integer favoriteFlag,
                                                        Integer failFastFlag, LocalDate startDate,
                                                        LocalDate endDate) {
        LambdaQueryWrapper<BtTaskDO> q = new LambdaQueryWrapper<>();
        // 只取 V2 引擎任务。新格式的 engineVersion 在顶层 legacyExtData；
        // 不能用裸 LIKE 匹配紧凑 JSON——历史迁移后 MySQL JSON 会带空格。
        q.apply("JSON_UNQUOTE(JSON_EXTRACT(ext_data, '$.legacyExtData.engineVersion')) = 'v2'");
        if (taskId != null) q.eq(BtTaskDO::getId, taskId);
        if (batchNo != null) q.eq(BtTaskDO::getBatchNo, batchNo);
        if (status != null) q.eq(BtTaskDO::getStatus, status);
        if (favoriteFlag != null) q.eq(BtTaskDO::getFavoriteFlag, favoriteFlag);
        if (failFastFlag != null) q.eq(BtTaskDO::getFailFastFlag, failFastFlag);
        if (StringUtils.hasText(keyword)) {
            q.and(w -> w.like(BtTaskDO::getBuyStrategy, keyword)
                        .or().like(BtTaskDO::getSellStrategy, keyword)
                        .or().like(BtTaskDO::getTopBlockStrategy, keyword));
        }
        if (startDate != null) q.ge(BtTaskDO::getStartDate, startDate);
        if (endDate != null) q.le(BtTaskDO::getEndDate, endDate);
        return q;
    }

    private static void applySort(LambdaQueryWrapper<BtTaskDO> q, String sortBy, String dir) {
        boolean asc = "asc".equalsIgnoreCase(dir);
        String key = StringUtils.hasText(sortBy) ? sortBy : "totalReturn";
        switch (key) {
            case "id" -> q.orderBy(true, asc, BtTaskDO::getId);
            case "batchNo" -> q.orderBy(true, asc, BtTaskDO::getBatchNo);
            case "finalNav" -> q.orderBy(true, asc, BtTaskDO::getFinalNav);
            case "finalCapital" -> q.orderBy(true, asc, BtTaskDO::getFinalCapital);
            case "annualReturn" -> q.orderBy(true, asc, BtTaskDO::getAnnualReturnPct);
            case "maxDrawdown" -> q.orderBy(true, asc, BtTaskDO::getMaxDrawdownPct);
            case "sharpe" -> q.orderBy(true, asc, BtTaskDO::getSharpeRatio);
            case "winPct" -> q.orderBy(true, asc, BtTaskDO::getWinPct);
            case "profitFactor" -> q.orderBy(true, asc, BtTaskDO::getProfitFactor);
            case "totalTrades" -> q.orderBy(true, asc, BtTaskDO::getTotalTrades);
            case "gmtCreate" -> q.orderBy(true, asc, BtTaskDO::getGmtCreate);
            default -> q.orderBy(true, asc, BtTaskDO::getTotalReturnPct);
        }
    }
}

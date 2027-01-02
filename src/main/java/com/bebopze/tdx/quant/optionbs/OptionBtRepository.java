package com.bebopze.tdx.quant.optionbs;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.bebopze.tdx.quant.dal.entity.*;
import com.bebopze.tdx.quant.dal.mapper.*;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsUnderlyingMetaDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsSellReasonDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsSellReasonContributionDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsContributionDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPeriodContributionDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPhaseDirectionContributionDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsUnrealizedByUnderlyingDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsUnrealizedByDirectionDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsBuyAllocationDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPageDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPositionPageDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsTaskDetailDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


/**
 * 期权 BS 回测 - 持久化 / 查询（MyBatis-Plus Mapper + XML）
 *
 * @author bebopze
 * @date 2026/11/26
 */
@Slf4j
public class OptionBtRepository {

    private static final int BATCH_SIZE = 1000;

    private final ObtTaskMapper taskMapper;
    private final ObtDailyEquityMapper equityMapper;
    private final ObtDailyPositionMapper positionMapper;
    private final ObtTradeMapper tradeMapper;
    private final ObtCloseRecordMapper closeMapper;
    private final ObtSignalEventMapper signalMapper;
    private final ObtTaskLogMapper logMapper;
    private final ObtMetaMapper metaMapper;

    public OptionBtRepository(ObtTaskMapper taskMapper,
                              ObtDailyEquityMapper equityMapper,
                              ObtDailyPositionMapper positionMapper,
                              ObtTradeMapper tradeMapper,
                              ObtCloseRecordMapper closeMapper,
                              ObtSignalEventMapper signalMapper,
                              ObtTaskLogMapper logMapper,
                              ObtMetaMapper metaMapper) {
        this.taskMapper = taskMapper;
        this.equityMapper = equityMapper;
        this.positionMapper = positionMapper;
        this.tradeMapper = tradeMapper;
        this.closeMapper = closeMapper;
        this.signalMapper = signalMapper;
        this.logMapper = logMapper;
        this.metaMapper = metaMapper;
    }


    // =================================================================================================================
    //                                                  任务
    // =================================================================================================================


    public String nextTaskNo() {
        String prefix = "OBT" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-";
        String last = taskMapper.lastTaskNo(prefix);
        int n = 1;
        if (last != null && last.lastIndexOf('-') >= 0) {
            n = Integer.parseInt(last.substring(last.lastIndexOf('-') + 1)) + 1;
        }
        return prefix + String.format("%04d", n);
    }

    public long createTask(OptionBtParams p, String taskNo) {
        ObtTaskDO t = new ObtTaskDO();
        t.setTaskNo(taskNo);
        t.setTaskName(p.getTaskName());
        t.setStatus(0);
        t.setProgress(0);
        t.setStartDate(p.getStartDate());
        t.setEndDate(p.getEndDate());
        t.setInitialCapital(bd(p.getInitialCapital()));
        t.setUnderlyingCodes(String.join(",", p.getUnderlyingCodes()));
        t.setSignalMode(p.getSignalMode());
        t.setMonthMode(p.getMonthMode());
        t.setStrikeMode(String.join(",", p.getStrikes()));
        t.setParamsJson(JSON.toJSONString(p));
        t.setEngineVersion(p.getEngineVersion());
        t.setDataVersion(p.getDataVersion());
        t.setCreator(p.getCreator());
        taskMapper.insert(t);
        return t.getId();
    }

    public void updateTask(long id, int status, int progress, String error) {
        taskMapper.updateStatus(id, status, progress,
                                error != null && error.length() > 1000 ? error.substring(0, 1000) : error);
    }

    public void updateProgress(long id, int progress) {
        taskMapper.updateProgress(id, progress);
    }

    public void favorite(long id, int flag) {
        taskMapper.updateFavorite(id, flag);
    }

    /**
     * 彻底删除单个回测：先删全部关联表，再删主任务；同一事务内完成。
     */
    @Transactional(rollbackFor = Exception.class)
    public int deleteCascade(long id) {
        return deleteCascadeBatch(List.of(id));
    }

    /**
     * 彻底删除回测：obt_close_record / obt_daily_equity / obt_daily_position /
     * obt_signal_event / obt_trade / obt_task_log 全部关联记录 + obt_task 主记录。
     * 全部在一个事务内执行，失败回滚。
     */
    @Transactional(rollbackFor = Exception.class)
    public int deleteCascadeBatch(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return 0;
        List<Long> taskIds = ids.stream().filter(id -> id != null && id > 0).distinct().limit(501).toList();
        if (taskIds.size() > 500) throw new IllegalArgumentException("单次最多删除500个回测任务");
        if (taskIds.isEmpty()) return 0;

        // 子表全部通过 IN 一次删除；MyBatis-Plus 生成 DELETE ... WHERE task_id IN (...)
        closeMapper.delete(new QueryWrapper<ObtCloseRecordDO>().in("task_id", taskIds));
        equityMapper.delete(new QueryWrapper<ObtDailyEquityDO>().in("task_id", taskIds));
        positionMapper.delete(new QueryWrapper<ObtDailyPositionDO>().in("task_id", taskIds));
        signalMapper.delete(new QueryWrapper<ObtSignalEventDO>().in("task_id", taskIds));
        tradeMapper.delete(new QueryWrapper<ObtTradeDO>().in("task_id", taskIds));
        logMapper.delete(new QueryWrapper<ObtTaskLogDO>().in("task_id", taskIds));

        return taskMapper.deleteByIds(taskIds);
    }

    public void log(long taskId, String level, String message) {
        try {
            ObtTaskLogDO e = new ObtTaskLogDO();
            e.setTaskId(taskId);
            e.setLogTime(LocalDateTime.now());
            e.setLevel(level);
            e.setLogger("OptionBsEngine");
            e.setMessage(message != null && message.length() > 1000 ? message.substring(0, 1000) : message);
            logMapper.insert(e);
        } catch (Exception e) {
            log.warn("OptionBsRepository - log fail : {}", e.getMessage());
        }
    }


    // =================================================================================================================
    //                                                  结果落库
    // =================================================================================================================


    @Transactional(rollbackFor = Exception.class)
    public void saveResult(long taskId, OptionBtModels.Result r) {
        equityMapper.deleteByTaskId(taskId);
        positionMapper.deleteByTaskId(taskId);
        tradeMapper.deleteByTaskId(taskId);
        closeMapper.deleteByTaskId(taskId);
        signalMapper.deleteByTaskId(taskId);

        batchInsert(r.equities, (from, to) -> equityMapper.batchInsert(toEquity(taskId, r.equities.subList(from, to))));
        batchInsert(r.positionRows, (from, to) -> positionMapper.batchInsert(toPosition(taskId, r.positionRows.subList(from, to))));
        batchInsert(r.trades, (from, to) -> tradeMapper.batchInsert(toTrade(taskId, r.trades.subList(from, to))));
        batchInsert(r.closeRecords, (from, to) -> closeMapper.batchInsert(toClose(taskId, r.closeRecords.subList(from, to))));
        batchInsert(r.signals, (from, to) -> signalMapper.batchInsert(toSignal(taskId, r.signals.subList(from, to))));

        ObtTaskDO t = new ObtTaskDO();
        t.setId(taskId);
        t.setActualStartDate(r.actualStartDate);
        t.setFinalEquity(bd(r.finalEquity));
        t.setTotalReturnPct(bd(r.totalReturnPct));
        t.setAnnualReturnPct(bd(r.annualReturnPct));
        t.setMaxDrawdownPct(bd(r.maxDrawdownPct));
        t.setStartDrawdownPct(bd(r.maxCycleStartDrawdownPct));
        t.setMaxDrawdownStart(r.maxDrawdownStart);
        t.setMaxDrawdownEnd(r.maxDrawdownEnd);
        t.setMaxDrawdownDays(r.maxDrawdownDays);
        t.setSharpeRatio(bd(r.sharpe));
        t.setSortinoRatio(bd(r.sortino));
        t.setCalmarRatio(bd(r.calmar));
        t.setVolatilityPct(bd(r.volatilityPct));
        t.setWinRatePct(bd(r.winRatePct));
        t.setProfitFactor(bd(r.profitFactor));
        t.setTotalTrades(r.totalTrades);
        t.setBuyTrades(r.buyTrades);
        t.setSellTrades(r.sellTrades);
        t.setTotalDays(r.totalDays);
        t.setAvgPositionPct(bd(r.avgPositionPct));
        t.setTotalFee(bd(r.totalFee));
        t.setSignalCount(r.signalCount);
        t.setDurationMs(r.durationMs);
        t.setStatus(2);
        t.setProgress(100);
        t.setFinishedAt(LocalDateTime.now());
        taskMapper.updateById(t);

        log.info("OptionBsRepository - saveResult done taskId={} equity={} positions={} trades={} closes={}",
                 taskId, r.equities.size(), r.positionRows.size(), r.trades.size(), r.closeRecords.size());
    }

    @FunctionalInterface
    private interface BatchWriter {
        void write(int from, int to);
    }

    private <T> void batchInsert(List<T> list, BatchWriter writer) {
        if (list == null || list.isEmpty()) return;
        for (int from = 0; from < list.size(); from += BATCH_SIZE) {
            writer.write(from, Math.min(list.size(), from + BATCH_SIZE));
        }
    }


    // =================================================================================================================
    //                                                  查询（API）
    // =================================================================================================================


    public OptionBsPageDTO<ObtTaskDO> page(int page,
                                           int size,
                                           String keyword,
                                           Integer status,
                                           String signalMode,
                                           String underlyingCode,
                                           String startDate,
                                           String endDate,
                                           String sortBy,
                                           String sortDir) {
        LocalDate start = parseDate(startDate);
        LocalDate end = parseDate(endDate);
        long total = taskMapper.countPage(keyword, status, signalMode, underlyingCode, start, end);
        int offset = (Math.max(page, 1) - 1) * size;
        List<ObtTaskDO> list = taskMapper.pageList(keyword, status, signalMode, underlyingCode, start, end,
                                                   sortBy, "asc".equalsIgnoreCase(sortDir), offset, size);
        OptionBsPageDTO<ObtTaskDO> result = new OptionBsPageDTO<>();
        result.setList(list);
        result.setTotal(total);
        result.setPage(page);
        result.setSize(size);
        result.setPages((total + size - 1) / size);
        return result;
    }

    public OptionBsTaskDetailDTO getTask(long id) {
        ObtTaskDO task = taskMapper.selectById(id);
        if (task == null) return null;
        OptionBsTaskDetailDTO detail = new OptionBsTaskDetailDTO();
        BeanUtils.copyProperties(task, detail);
        if (task.getParamsJson() != null) {
            try {
                detail.setParams(JSON.parseObject(task.getParamsJson(), OptionBtParams.class));
            } catch (Exception ignore) {
            }
        }
        return detail;
    }

    public List<ObtDailyEquityDO> equity(long id, String from, String to) {
        return equityMapper.listByTaskIdAndRange(id, parseDate(from), parseDate(to));
    }

    public int equityCount(long id) {
        return equityMapper.countByTaskId(id);
    }

    public OptionBsPositionPageDTO positions(long id, String date, int page, int size) {
        OptionBsPositionPageDTO result = new OptionBsPositionPageDTO();
        LocalDate d = parseDate(date);
        if (d == null) {
            d = positionMapper.maxTradeDate(id);
        }
        if (d == null) {
            result.setPage(page);
            result.setSize(size);
            return result;
        }
        int total = positionMapper.countByTaskIdAndTradeDate(id, d);
        result.setList(positionMapper.pageByTaskIdAndTradeDate(id, d, (page - 1) * size, size));
        result.setTotal(total);
        result.setDate(d.toString());
        result.setPage(page);
        result.setSize(size);
        return result;
    }

    public List<String> positionDates(long id) {
        List<String> list = new ArrayList<>();
        for (LocalDate d : positionMapper.listTradeDates(id)) list.add(d.toString());
        return list;
    }

    public OptionBsPageDTO<ObtTradeDO> trades(long id,
                                              int page,
                                              int size,
                                              String type,
                                              String reason,
                                              String optionCode,
                                              String from,
                                              String to) {

        Integer tradeType = type == null || type.isBlank() ? null : Integer.parseInt(type);
        LocalDate start = parseDate(from);
        LocalDate end = parseDate(to);
        long total = tradeMapper.countByTaskId(id, tradeType, reason, optionCode, start, end);
        List<ObtTradeDO> list = tradeMapper.pageByTaskId(id, tradeType, reason, optionCode, start, end, (page - 1) * size, size);
        return pageResult(list, total, page, size);
    }

    public OptionBsPageDTO<ObtCloseRecordDO> closes(long id,
                                                    int page,
                                                    int size,
                                                    String reason,
                                                    String from,
                                                    String to) {
        LocalDate start = parseDate(from);
        LocalDate end = parseDate(to);
        long total = closeMapper.countByTaskId(id, reason, start, end);
        List<ObtCloseRecordDO> list = closeMapper.pageByTaskId(id, reason, start, end, (page - 1) * size, size);
        return pageResult(list, total, page, size);
    }

    public List<ObtSignalEventDO> signals(long id) {
        return signalMapper.listByTaskId(id);
    }

    public List<ObtTaskLogDO> logs(long id, int limit) {
        return logMapper.listByTaskId(id, limit);
    }

    public List<OptionBsSellReasonDTO> sellReasons(long id) {
        return sellReasons(id, null, null);
    }

    public List<OptionBsSellReasonDTO> sellReasons(long id, String from, String to) {
        return tradeMapper.listSellReasons(id, parseDate(from), parseDate(to));
    }

    /**
     * 卖出原因收益贡献：从完整买卖流水逐笔重建移动平均成本，按每次卖出的真实原因归因。
     * 不复用 close_record 的最终平仓原因，否则分批卖出的收益会被错误归到最后一个原因。
     */
    public List<OptionBsSellReasonContributionDTO> sellReasonContribution(long id, String from, String to) {
        return OptionBtSellReasonPnl.aggregate(tradeMapper.listAllByTaskId(id), parseDate(from), parseDate(to));
    }

    public List<OptionBsContributionDTO> contribution(long id) {
        return contribution(id, null, null);
    }

    public List<OptionBsContributionDTO> contribution(long id, String from, String to) {
        return closeMapper.listContribution(id, parseDate(from), parseDate(to));
    }

    /**
     * 阶段区间标的盈亏贡献（与阶段权益收益一致）：
     * 区间卖出已实现盈亏 + 期末未实现 - 期初未实现 - 区间买入费用。
     *
     * <p>from/to 均存在：计算阶段区间；from/to 均为空：计算全区间累计盈亏（期初未实现为 0）。</p>
     */
    public List<OptionBsPeriodContributionDTO> periodContribution(long id, String from, String to) {
        LocalDate start = parseDate(from);
        LocalDate end = parseDate(to);
        if (start == null && end == null) {
            end = positionMapper.maxTradeDate(id);
            if (end == null) return new ArrayList<>();
        } else if (start == null || end == null || end.isBefore(start)) {
            return new ArrayList<>();
        }
        Map<String, Double> uFrom = start == null ? new LinkedHashMap<>()
                : toUnrealizedMap(positionMapper.sumUnrealizedByUnderlying(id, start));
        Map<String, Double> uTo = toUnrealizedMap(positionMapper.sumUnrealizedByUnderlying(id, end));
        return OptionBtPeriodContribution.calculate(tradeMapper.listAllByTaskId(id), start, end, uFrom, uTo);
    }

    private static Map<String, Double> toUnrealizedMap(List<OptionBsUnrealizedByUnderlyingDTO> rows) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (rows == null) return out;
        for (OptionBsUnrealizedByUnderlyingDTO row : rows) {
            if (row == null || row.getUnderlyingCode() == null) continue;
            out.put(row.getUnderlyingCode(), row.getUnrealizedPnl() == null ? 0 : row.getUnrealizedPnl().doubleValue());
        }
        return out;
    }

    /**
     * 阶段方向盈亏拆分：本轮方向由阶段起始信号决定（底→认购、顶→认沽），
     * 反方向为期初已持有的上轮结转仓位。
     */
    public OptionBsPhaseDirectionContributionDTO phaseDirectionContribution(long id,
                                                                            String from,
                                                                            String to,
                                                                            String currentDirection,
                                                                            Double phaseStartEquity,
                                                                            Double phaseEndEquity) {
        LocalDate start = parseDate(from);
        LocalDate end = parseDate(to);
        if (start == null || end == null || end.isBefore(start) || currentDirection == null) return null;
        List<OptionBsUnrealizedByDirectionDTO> startRows = positionMapper.sumUnrealizedByDirection(id, start);
        Map<String, Double> uFrom = toUnrealizedDirectionMap(startRows);
        Map<String, Double> uTo = toUnrealizedDirectionMap(positionMapper.sumUnrealizedByDirection(id, end));
        Map<String, Double> marketValueFrom = toMarketValueDirectionMap(startRows);
        return OptionBtPhaseDirectionContribution.calculate(tradeMapper.listAllByTaskId(id), start, end,
                                                            currentDirection, uFrom, uTo, marketValueFrom,
                                                            phaseStartEquity, phaseEndEquity);
    }

    private static Map<String, Double> toUnrealizedDirectionMap(List<OptionBsUnrealizedByDirectionDTO> rows) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (rows == null) return out;
        for (OptionBsUnrealizedByDirectionDTO row : rows) {
            if (row == null || row.getCallPutType() == null) continue;
            out.put(row.getCallPutType(), row.getUnrealizedPnl() == null ? 0 : row.getUnrealizedPnl().doubleValue());
        }
        return out;
    }

    private static Map<String, Double> toMarketValueDirectionMap(List<OptionBsUnrealizedByDirectionDTO> rows) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (rows == null) return out;
        for (OptionBsUnrealizedByDirectionDTO row : rows) {
            if (row == null || row.getCallPutType() == null) continue;
            out.put(row.getCallPutType(), row.getMarketValue() == null ? 0 : row.getMarketValue().doubleValue());
        }
        return out;
    }

    public List<OptionBsBuyAllocationDTO> buyAllocation(long id) {
        return buyAllocation(id, null, null);
    }

    public List<OptionBsBuyAllocationDTO> buyAllocation(long id, String from, String to) {
        return tradeMapper.listBuyAllocation(id, parseDate(from), parseDate(to));
    }

    public List<OptionBsUnderlyingMetaDTO> underlyings() {
        return metaMapper.listUnderlyings();
    }

    public long tradeCount(long id, String from, String to) {
        return tradeMapper.countByTaskId(id, null, null, null, parseDate(from), parseDate(to));
    }

    public double avgHoldDays(long id) {
        return avgHoldDays(id, null, null);
    }

    public double avgHoldDays(long id, String from, String to) {
        BigDecimal v = closeMapper.avgHoldDays(id, parseDate(from), parseDate(to));
        return v == null ? 0 : v.doubleValue();
    }

    public List<ObtDailyPositionDO> allPositions(long id) {
        return positionMapper.listAllByTaskId(id);
    }

    public List<ObtTradeDO> allTrades(long id) {
        return tradeMapper.listAllByTaskId(id);
    }

    public List<ObtCloseRecordDO> allCloses(long id) {
        return closeMapper.listAllByTaskId(id);
    }


    // =================================================================================================================
    //                                                  转换
    // =================================================================================================================


    private List<ObtDailyEquityDO> toEquity(long taskId, List<OptionBtModels.Equity> list) {
        List<ObtDailyEquityDO> rows = new ArrayList<>(list.size());
        for (OptionBtModels.Equity e : list) {
            ObtDailyEquityDO x = new ObtDailyEquityDO();
            x.setTaskId(taskId);
            x.setTradeDate(e.date);
            x.setNav(bd(e.nav));
            x.setEquity(bd(e.equity));
            x.setCash(bd(e.cash));
            x.setMarketValue(bd(e.marketValue));
            x.setPositionPct(bd(e.positionPct));
            x.setDailyReturnPct(bd(e.dailyReturnPct));
            x.setCumReturnPct(bd(e.cumReturnPct));
            x.setDrawdownPct(bd(e.drawdownPct));
            x.setCycleStartDrawdownPct(bd(e.cycleStartDrawdownPct));
            x.setBenchmarkClose(bd(e.benchmarkClose));
            x.setBenchmarkNav(bd(e.benchmarkNav));
            x.setBenchmarkReturnPct(bd(e.benchmarkReturnPct));
            x.setSignalType(e.signalType);
            x.setSignalStatus(e.signalStatus);
            x.setPositionCount(e.positionCount);
            x.setFee(bd(e.fee));
            x.setStaleFlag(e.stale ? 1 : 0);
            rows.add(x);
        }
        return rows;
    }

    private List<ObtDailyPositionDO> toPosition(long taskId, List<OptionBtModels.PositionRow> list) {
        List<ObtDailyPositionDO> rows = new ArrayList<>(list.size());
        for (OptionBtModels.PositionRow e : list) {
            ObtDailyPositionDO x = new ObtDailyPositionDO();
            x.setTaskId(taskId);
            x.setTradeDate(e.date);
            x.setUnderlyingCode(e.contract.underlyingCode);
            x.setUnderlyingName(e.contract.underlyingName);
            x.setOptionCode(e.contract.code);
            x.setOptionName(e.contract.name);
            x.setCallPutType(e.contract.callPut);
            x.setStrikePrice(bd(e.contract.strike));
            x.setContractMonth(e.contract.month);
            x.setExpiryDate(e.contract.expiryDate);
            x.setMultiplier(e.contract.multiplier);
            x.setQty(e.qty);
            x.setAvgCost(bd(e.avgCost));
            x.setClosePrice(bd(e.closePrice));
            x.setCostAmount(bd(e.costAmount));
            x.setMarketValue(bd(e.marketValue));
            x.setUnrealizedPnl(bd(e.unrealizedPnl));
            x.setPnlPct(bd(e.pnlPct));
            x.setWeightPct(bd(e.weightPct));
            x.setHoldDays(e.holdDays);
            x.setOpenReason(e.openReason);
            x.setMoneyness(e.moneyness);
            x.setStaleFlag(e.stale ? 1 : 0);
            rows.add(x);
        }
        return rows;
    }

    private List<ObtTradeDO> toTrade(long taskId, List<OptionBtModels.Trade> list) {
        List<ObtTradeDO> rows = new ArrayList<>(list.size());
        for (OptionBtModels.Trade e : list) {
            ObtTradeDO x = new ObtTradeDO();
            x.setTaskId(taskId);
            x.setTradeDate(e.date);
            x.setTradeTime(e.time == null ? LocalTime.of(15, 0) : e.time);
            x.setSeq(e.seq);
            x.setTradeType(e.type);
            x.setUnderlyingCode(e.contract.underlyingCode);
            x.setUnderlyingName(e.contract.underlyingName);
            x.setOptionCode(e.contract.code);
            x.setOptionName(e.contract.name);
            x.setCallPutType(e.contract.callPut);
            x.setStrikePrice(bd(e.contract.strike));
            x.setContractMonth(e.contract.month);
            x.setPrice(bd(e.price));
            x.setQty(e.qty);
            x.setMultiplier(e.contract.multiplier);
            x.setAmount(bd(e.amount));
            x.setFee(bd(e.fee));
            x.setReasonCode(e.reasonCode);
            x.setReasonDesc(e.reasonDesc);
            x.setTriggerValue(bd(e.triggerValue));
            x.setCashAfter(bd(e.cashAfter));
            x.setQtyAfter(e.qtyAfter);
            x.setCycleId(e.cycleId);
            x.setSignalDate(e.signalDate);
            x.setDeferredFlag(0);
            rows.add(x);
        }
        return rows;
    }

    private List<ObtCloseRecordDO> toClose(long taskId, List<OptionBtModels.CloseRecord> list) {
        List<ObtCloseRecordDO> rows = new ArrayList<>(list.size());
        for (OptionBtModels.CloseRecord e : list) {
            ObtCloseRecordDO x = new ObtCloseRecordDO();
            x.setTaskId(taskId);
            x.setCycleId(e.cycleId);
            x.setUnderlyingCode(e.underlyingCode);
            x.setOptionCode(e.contract.code);
            x.setOptionName(e.contract.name);
            x.setCallPutType(e.contract.callPut);
            x.setOpenDate(e.openDate);
            x.setCloseDate(e.closeDate);
            x.setQty(e.qty);
            x.setAvgCost(bd(e.avgCost));
            x.setAvgSellPrice(bd(e.avgSellPrice));
            x.setRealizedPnl(bd(e.realizedPnl));
            x.setPnlPct(bd(e.pnlPct));
            x.setHoldDays(e.holdDays);
            x.setMaxPnlPct(bd(e.maxPnlPct));
            x.setMinPnlPct(bd(e.minPnlPct));
            x.setCloseReason(e.closeReason);
            x.setCloseReasonDesc(e.closeReasonDesc);
            rows.add(x);
        }
        return rows;
    }

    private List<ObtSignalEventDO> toSignal(long taskId, List<OptionBtModels.Signal> list) {
        List<ObtSignalEventDO> rows = new ArrayList<>(list.size());
        for (OptionBtModels.Signal e : list) {
            ObtSignalEventDO x = new ObtSignalEventDO();
            x.setTaskId(taskId);
            x.setSignalDate(e.date);
            x.setSourceSignalDate(e.sourceDate == null ? e.date : e.sourceDate);
            x.setAppliedOffsetDays(e.appliedOffsetDays == null ? 0 : e.appliedOffsetDays);
            x.setExecDate(e.date);
            x.setPrevStatus(e.prevStatus);
            x.setSignalType(e.type);
            x.setCycleId(e.cycleId);
            x.setMarketLowDay(e.lowDay);
            x.setMarketHighDay(e.highDay);
            x.setMa50Pct(bd(e.ma50Pct));
            x.setProcessedFlag(1);
            rows.add(x);
        }
        return rows;
    }


    // =================================================================================================================
    //                                                  工具
    // =================================================================================================================


    private <T> OptionBsPageDTO<T> pageResult(List<T> list, long total, int page, int size) {
        OptionBsPageDTO<T> result = new OptionBsPageDTO<>();
        result.setList(list);
        result.setTotal(total);
        result.setPage(page);
        result.setSize(size);
        result.setPages((total + size - 1) / size);
        return result;
    }

    private static LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
        } catch (Exception e) {
            return null;
        }
    }

    private static BigDecimal bd(double v) {
        return Double.isNaN(v) || Double.isInfinite(v) ? BigDecimal.ZERO : BigDecimal.valueOf(v);
    }

    private static BigDecimal bd(Double v) {
        return v == null || Double.isNaN(v) || Double.isInfinite(v) ? null : BigDecimal.valueOf(v);
    }

}

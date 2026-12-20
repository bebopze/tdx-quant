package com.bebopze.tdx.quant.service;

import com.bebopze.tdx.quant.common.constant.TopBlockStrategyEnum;
import com.bebopze.tdx.quant.common.domain.dto.analysis.TopCountDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtAnalysisDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtCompareDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtTaskStatisticsDTO;
import com.bebopze.tdx.quant.dal.entity.BtPositionRecordDO;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.dal.entity.BtTradeRecordDO;
import org.springframework.scheduling.annotation.Async;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;


/**
 * 策略 - 回测
 *
 * @author: bebopze
 * @date: 2025/5/20
 */
public interface BacktestService {


    /**
     * 创建 -> 执行   回测task
     *
     * @param startDate    回测-开始日期
     * @param endDate      回测-结束日期
     * @param resume       回测-是否支持 中断恢复（true：接着上次处理进度，继续执行； false：重开一局 ）
     * @param batchNo      任务批次号（resume=true 生效）
     * @param btCompareDTO
     * @return
     */
    @Async("taskExecutor")
    void execBacktest(LocalDate startDate,
                      LocalDate endDate,
                      boolean resume,
                      Integer batchNo,
                      BtCompareDTO btCompareDTO);


    /**
     * 回测task  ->  执行更新
     *
     * @param batchNo    任务批次号
     * @param taskIdList 任务Id列表
     * @param startDate  更新-开始日期
     * @param endDate    更新-结束日期
     */
    @Async("taskExecutor")
    void execBacktestUpdate(Integer batchNo, List<Long> taskIdList, LocalDate startDate, LocalDate endDate);


    @Async("taskExecutor")
    void backtest2(TopBlockStrategyEnum topBlockStrategyEnum,
                   Set<String> buyConSet,
                   Set<String> sellConSet,
                   LocalDate startDate,
                   LocalDate endDate,
                   boolean resume,
                   Integer batchNo,
                   BtCompareDTO btCompareDTO);


    Long backtestTrade(TopBlockStrategyEnum topBlockStrategyEnum,
                       LocalDate startDate,
                       LocalDate endDate,
                       boolean resume,
                       Integer batchNo,
                       BtCompareDTO btCompareDTO);

    void checkBacktest(Long taskId);


    List<BtTaskDO> listTask(Long taskId,
                            List<Integer> batchNo,
                            Integer favoriteFlag,
                            LocalDateTime startCreateTime,
                            LocalDateTime endCreateTime,
                            String sortBy,
                            String sortDir);

    BtTaskStatisticsDTO statisticsTask(Long taskId,
                                       List<Integer> batchNo,
                                       Integer favoriteFlag,
                                       LocalDateTime startCreateTime,
                                       LocalDateTime endCreateTime,
                                       Integer topN,
                                       String sortBy,
                                       String sortDir);


    // -----------------------------------------------------------------------------------------------------------------


    BtAnalysisDTO analysis(Long taskId, LocalDate startDate, LocalDate endDate);


    /**
     * 回测task - 指定日期 交易记录列表
     *
     * @param taskId
     * @param date
     * @return
     */
    List<BtTradeRecordDO> tradeRecordList(Long taskId, LocalDate date);

    /**
     * 回测task - 指定日期 持仓记录列表
     *
     * @param taskId
     * @param date
     * @return
     */
    List<BtPositionRecordDO> positionRecordList(Long taskId, LocalDate date);

    /**
     * 回测task - 指定日期 清仓记录列表
     *
     * @param taskId
     * @param date
     * @return
     */
    List<BtPositionRecordDO> clearPositionRecordList(Long taskId, LocalDate date);


    /**
     * 回测task - 上榜 次数/涨幅 统计
     *
     * @param taskId
     * @param startDate
     * @param endDate
     * @return
     */
    List<TopCountDTO> topCountList(Long taskId, LocalDate startDate, LocalDate endDate);


    // -----------------------------------------------------------------------------------------------------------------


    void favoriteTask(Long taskId, Integer favoriteFlag);


    /**
     * 回测 - 异常task删除（by任务批次号）
     *
     * @param batchNo 任务批次号
     * @return
     */
    int delErrTaskByBatchNo(Integer batchNo);

    /**
     * 回测 - task删除
     *
     * @param batchNo
     * @param taskIdList taskId列表
     * @return
     */
    int deleteByTaskIds(Integer batchNo, List<Long> taskIdList);


    /**
     * 个股 - 交易记录列表
     *
     * @param taskId
     * @param stockCode
     * @return
     */
    List<BtTradeRecordDO> stockTradeRecordList(Long taskId, String stockCode);


}
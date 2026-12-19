package com.bebopze.tdx.quant.dal.service;

import com.bebopze.tdx.quant.dal.entity.BtPositionRecordDO;
import com.baomidou.mybatisplus.spring.service.IService;

import java.time.LocalDate;
import java.util.List;

/**
 * <p>
 * 回测-每日持仓记录 服务类
 * </p>
 *
 * @author bebopze
 * @since 2025-05-28
 */
public interface IBtPositionRecordService extends IService<BtPositionRecordDO> {

    /**
     * 根据 任务ID、交易日、持仓类型 查询
     *
     * @param taskId       任务ID
     * @param tradeDate    交易日
     * @param positionType 持仓类型：1-持仓中；2-已清仓；
     * @return
     */
    List<BtPositionRecordDO> listByTaskIdAndTradeDateAndPosType(Long taskId, LocalDate tradeDate, Integer positionType);

    List<BtPositionRecordDO> listByTaskIdAndTradeDateRange(Long taskId, LocalDate startDate, LocalDate endDate);

    List<BtPositionRecordDO> listByTaskId(Long taskId);

    int deleteByTaskIds(List<Long> taskIdList);

    int deleteByTaskIdAndTradeDateRange(Long taskId, LocalDate startDate, LocalDate endDate);


    boolean retryBatchSave(List<BtPositionRecordDO> entityList);
}
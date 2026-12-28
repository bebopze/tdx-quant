package com.bebopze.tdx.quant.dal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bebopze.tdx.quant.dal.entity.ObtTradeDO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsBuyAllocationDTO;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsSellReasonDTO;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * <p>
 * 期权BS回测-交易明细 Mapper 接口
 * </p>
 *
 * @author bebopze
 * @since 2026-11-26
 */
public interface ObtTradeMapper extends BaseMapper<ObtTradeDO> {


    int deleteByTaskId(@Param("taskId") Long taskId);


    int batchInsert(@Param("list") List<ObtTradeDO> list);


    long countByTaskId(@Param("taskId") Long taskId,
                       @Param("tradeType") Integer tradeType,
                       @Param("reasonCode") String reasonCode,
                       @Param("optionCode") String optionCode,
                       @Param("startDate") LocalDate startDate,
                       @Param("endDate") LocalDate endDate);


    List<ObtTradeDO> pageByTaskId(@Param("taskId") Long taskId,
                                  @Param("tradeType") Integer tradeType,
                                  @Param("reasonCode") String reasonCode,
                                  @Param("optionCode") String optionCode,
                                  @Param("startDate") LocalDate startDate,
                                  @Param("endDate") LocalDate endDate,
                                  @Param("offset") int offset,
                                  @Param("size") int size);


    List<OptionBsSellReasonDTO> listSellReasons(@Param("taskId") Long taskId,
                                                @Param("startDate") java.time.LocalDate startDate,
                                                @Param("endDate") java.time.LocalDate endDate);

    List<OptionBsBuyAllocationDTO> listBuyAllocation(@Param("taskId") Long taskId,
                                                     @Param("startDate") LocalDate startDate,
                                                     @Param("endDate") LocalDate endDate);


    List<ObtTradeDO> listAllByTaskId(@Param("taskId") Long taskId);

}

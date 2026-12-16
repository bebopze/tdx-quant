package com.bebopze.tdx.quant.service;

import com.bebopze.tdx.quant.common.domain.dto.market.MarketCycleDTO;
import com.bebopze.tdx.quant.common.domain.dto.market.MarketCyclePhaseDTO;
import com.bebopze.tdx.quant.dal.entity.QaMarketMidCycleDO;

import java.time.LocalDate;
import java.util.List;


/**
 * 大盘量化
 *
 * @author: bebopze
 * @date: 2025/7/21
 */
public interface MarketService {

    void importMarketMidCycle();

    QaMarketMidCycleDO marketInfo(LocalDate date);


    /**
     * 查询日期所属的大盘中期周期（底->顶 / 顶->底）。
     */
    MarketCycleDTO currentCycle(LocalDate date);

    /**
     * 查询区间内的大盘中期周期区间（来自 qa_market_mid_cycle）。
     */
    List<MarketCyclePhaseDTO> marketPhases(LocalDate startDate, LocalDate endDate);

}
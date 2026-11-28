package com.bebopze.tdx.quant.service;

import com.bebopze.tdx.quant.common.domain.dto.market.MarketCycleDTO;
import com.bebopze.tdx.quant.dal.entity.QaMarketMidCycleDO;

import java.time.LocalDate;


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

}
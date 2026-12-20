package com.bebopze.tdx.quant.service;

import com.bebopze.tdx.quant.common.cache.BacktestCache;

import java.time.LocalDate;
import java.util.Set;


/**
 * 个股/板块  -  全量行情 Cache
 *
 * @author: bebopze
 * @date: 2025/7/11
 */
public interface InitDataService {


    /**
     * 全量更新  ->  近10年 行情Cache
     *
     * @return
     */
    BacktestCache initData();

    /**
     * 增量更新
     *
     * @return
     */
    BacktestCache incrUpdateInitData();


    BacktestCache initData(LocalDate startDate, LocalDate endDate, Set<Integer> btStockTypeSet, boolean refresh);

    /**
     * 指定日期范围   ->   行情Cache
     *
     * @param startDate
     * @param endDate
     * @param btStockTypeSet 回测加载 股票类型列表：null-全部；1-A股；2-ETF；11-港股；12-美股；
     * @param refresh
     * @param keepOldFlag    日期变更，需要 刷新Cache 时   ->   是否保留 旧Cache 日期范围
     * @return
     */
    BacktestCache initData(LocalDate startDate,
                           LocalDate endDate,
                           Set<Integer> btStockTypeSet,
                           boolean refresh,
                           boolean keepOldFlag);


    void clearData();


    void deleteDiskCache();

    void refreshDiskCache();
}
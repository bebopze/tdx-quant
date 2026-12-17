package com.bebopze.tdx.quant.common.cache;

import com.bebopze.tdx.quant.common.config.BizException;
import com.bebopze.tdx.quant.common.constant.StockTypeEnum;
import com.bebopze.tdx.quant.common.constant.TopBlockStrategyEnum;
import com.bebopze.tdx.quant.common.domain.dto.kline.KlineDTO;
import com.bebopze.tdx.quant.common.util.DateTimeUtil;
import com.bebopze.tdx.quant.common.util.ListUtil;
import com.bebopze.tdx.quant.dal.entity.BaseBlockDO;
import com.bebopze.tdx.quant.dal.entity.BaseStockDO;
import com.bebopze.tdx.quant.dal.entity.QaMarketMidCycleDO;
import com.bebopze.tdx.quant.indicator.BlockFun;
import com.bebopze.tdx.quant.indicator.StockFun;
import com.github.benmanes.caffeine.cache.*;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.util.Assert;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;


/**
 * 回测 - 全量行情Cache
 *
 * @author: bebopze
 * @date: 2025/6/10
 */
@Slf4j
@Data
public class BacktestCache {


    /**
     * 缓存 时间段（initCache 参数，非实际 交易日-起始日期 [实际交易日 列表 -> dateList] ）
     */
    public LocalDate dataCacheStartDate;
    public LocalDate dataCacheEndDate;


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 交易日 - 基准
     */
    public Map<LocalDate, Integer> dateIndexMap = Maps.newConcurrentMap();
    public List<LocalDate> dateList = Lists.newArrayList(); // 实际交易日 列表（有序）


    /**
     * 个股
     */
    public List<BaseStockDO> allType_stockDOList;
    public List<BaseStockDO> A_stockDOList;
    public List<BaseStockDO> ETF_stockDOList;
    public List<BaseStockDO> HK_stockDOList;
    public List<BaseStockDO> US_stockDOList;
    public Map<String, BaseStockDO> codeStockMap = Maps.newConcurrentMap();
    public Map<Long, String> stock__idCodeMap = Maps.newConcurrentMap();
    public Map<String, Long> stock__codeIdMap = Maps.newConcurrentMap();
    public Map<String, String> stock__codeNameMap = Maps.newConcurrentMap();
    public Map<String, Map<LocalDate, Double>> stock__dateCloseMap = Maps.newConcurrentMap();
    public Map<String, Map<LocalDate, Double>> stock__dateOpenMap = Maps.newConcurrentMap();


    public Map<String, Double> rt_stock_zt__codePriceMap = Maps.newConcurrentMap(); // 涨停价     ->  东财API
    public Map<String, Double> rt_stock_dt__codePriceMap = Maps.newConcurrentMap(); // 跌停价     ->  东财API
    public Map<String, Double> rt_stock__codePriceMap = Maps.newConcurrentMap();    // 实时行情   ->  东财API
    public Map<String, Double> rt_stock__codePctMap = Maps.newConcurrentMap();      // 实时涨跌幅 ->  东财API


    /**
     * 板块
     */
    public List<BaseBlockDO> blockDOList;
    public Map<String, BaseBlockDO> codeBlockMap = Maps.newConcurrentMap();
    public Map<Long, String> block__idCodeMap = Maps.newConcurrentMap();
    public Map<String, Long> block__codeIdMap = Maps.newConcurrentMap();
    public Map<String, String> block__codeNameMap = Maps.newConcurrentMap();
    public Map<String, Map<LocalDate, Double>> block__dateCloseMap = Maps.newConcurrentMap();


    /**
     * 个股 - 板块
     */
    public Map<String, Set<String>> stockCode_blockCodeSet_Map = Maps.newConcurrentMap();
    // public Map<Long, List<Long>> stockId_blockIdList_Map = Maps.newHashMap();


    /**
     * 板块 - 个股
     */
    public Map<String, Set<String>> blockCode_stockCodeSet_Map = Maps.newConcurrentMap();
    // public Map<Long, List<Long>> blockId_stockIdList_Map = Maps.newHashMap();


    /**
     * 板块 - 子板块       【2-普通行业 / 12-研究行业】
     */
    public Map<String, Set<String>> bk2_level1__blockCode_stockCodeSet_Map = Maps.newConcurrentMap();
    public Map<String, Set<String>> bk12_level1__blockCode_stockCodeSet_Map = Maps.newConcurrentMap();


    // -----------------------------------------------------------------------------------------------------------------


    // ====== 优化后的缓存 Caffeine ======


    // ----------------------------- （Java 内存管理 非常"垃圾"（黑盒无感->极易失控）   =>   只要涉及大对象  ->  一律卡死）


    // 凡是系统   运行一段时间 直接卡死！   每次重启后 正常运行！     ->     一律为 GC bug！！！
    // 凡是系统   运行一段时间 直接卡死！   每次重启后 正常运行！     ->     一律为 GC bug！！！
    // 凡是系统   运行一段时间 直接卡死！   每次重启后 正常运行！     ->     一律为 GC bug！！！


    // --------- 内存托管 的代价     ->     黑箱操作！！！


    // 凡事涉及 Java大对象     ->     1、JVM启动参数 调优     8G -> 16G   ✅✅✅
    //
    //                                                   -Xms16g
    //                                                   -Xmx16g
    //                                                   -XX:+UseG1GC
    //                                                   -XX:MaxGCPauseMillis=100
    //                                                   -XX:+AlwaysPreTouch
    //                                                   -XX:InitiatingHeapOccupancyPercent=45
    //                                                   -XX:G1ReservePercent=20
    //                                                   -XX:MaxDirectMemorySize=6g
    //
    //
    //                              2、限制缓存   数量 + 时间（极速失效  ->  1-5分钟）
    //
    //                              3、一律禁用缓存！！！❌❌❌


    public static final Cache<String, StockFun> stockFunCache = Caffeine.newBuilder()
                                                                        .maximumSize(6_000)                                // 内存容量控制（可根据对象大小调整）
                                                                        // .expireAfterWrite(30, TimeUnit.MINUTES)    // 写入后 30分钟过期（TTL）
                                                                        .expireAfterAccess(5, TimeUnit.MINUTES)    // 最近访问后 5分钟过期（TTI）
                                                                        .recordStats()                                     // 开启统计（命中率等）
                                                                        .removalListener(createStatsRemovalListener("stockFunCache", () -> BacktestCache.stockFunCache)) // 可选：清理时回调
                                                                        .scheduler(Scheduler.systemScheduler())            // 使用系统调度器（更精准）
                                                                        .build();


    public static final Cache<String, BlockFun> blockFunCache = Caffeine.newBuilder()
                                                                        .maximumSize(1_000)
                                                                        // .expireAfterWrite(30, TimeUnit.MINUTES)
                                                                        .expireAfterAccess(5, TimeUnit.MINUTES)
                                                                        .recordStats()
                                                                        .removalListener(createStatsRemovalListener("blockFunCache", () -> BacktestCache.blockFunCache))
                                                                        // .removalListener((key, value, cause) -> log.info("Cache entry {} was removed due to {}     >>>     stats : {}", key, cause, BacktestCache.blockFunCache.stats()))
                                                                        .scheduler(Scheduler.systemScheduler())
                                                                        .build();


    public StockFun getFun(String code) {
        return StockTypeEnum.isBlock(code) ? getOrCreateBlockFun(code) : getOrCreateStockFun(code);
    }


    public StockFun getOrCreateStockFun(String stockCode) {
        BaseStockDO stockDO = codeStockMap.get(stockCode);
        Assert.notNull(stockDO, "StockDO is null : " + stockCode);

        return getOrCreateStockFun(stockDO);
    }

    public StockFun getOrCreateStockFun(BaseStockDO stockDO) {
        long size = stockFunCache.estimatedSize();
        if (size % 100 == 0) {
            log.warn("stockFunCache     >>>     size : {} , stats : {}", size, stockFunCache.stats());
        }
        return stockFunCache.get(stockDO.getCode(), k -> new StockFun(stockDO));
    }


    public BlockFun getOrCreateBlockFun(String blockCode) {
        BaseBlockDO blockDO = codeBlockMap.get(blockCode);
        Assert.notNull(blockDO, "BlockDO is null : " + blockCode);

        return getOrCreateBlockFun(blockDO);
    }

    public BlockFun getOrCreateBlockFun(BaseBlockDO blockDO) {
        long size = blockFunCache.estimatedSize();
        if (size % 100 == 0) {
            log.warn("blockFunCache     >>>     size : {} , stats : {}", size, blockFunCache.stats());
        }
        return blockFunCache.get(blockDO.getCode(), k -> new BlockFun(k, blockDO));
    }


    // ====== 可选：移除监听器（用于调试/监控）======
    @NotNull
    public static <K, V> RemovalListener<K, V> createStatsRemovalListener(String cacheName,
                                                                          Supplier<Cache<K, V>> cacheSupplier) {

        // 可记录日志、监控、或资源释放
        return (key, value, cause) -> log.warn("{} entry [{}] was removed due to {}     >>>     stats : {}", cacheName, key, cause, cacheSupplier.get().stats());
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 大盘量化 Cache
     *
     * date - QaMarketMidCycleDO
     */
    public static final Cache<LocalDate, QaMarketMidCycleDO> marketCache = Caffeine.newBuilder()
                                                                                   .maximumSize(2_000)
                                                                                   // .expireAfterWrite(10, TimeUnit.MINUTES)
                                                                                   .expireAfterAccess(5, TimeUnit.MINUTES)
                                                                                   .recordStats()
                                                                                   .removalListener(createStatsRemovalListener("marketCache", () -> BacktestCache.marketCache))
                                                                                   .scheduler(Scheduler.systemScheduler())
                                                                                   .build();


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 主线板块（板块-月多2）    Cache
     *
     * date     /     TopBlockStrategyEnum - topBlockCodeSet
     */
    public static final Cache<LocalDate, Map<TopBlockStrategyEnum, Set<String>>> topBlockCache = Caffeine.newBuilder()
                                                                                                         .maximumSize(1_000)
                                                                                                         // .expireAfterWrite(10, TimeUnit.MINUTES)
                                                                                                         .expireAfterAccess(5, TimeUnit.MINUTES)
                                                                                                         .recordStats()
                                                                                                         .removalListener(createStatsRemovalListener("topBlockCache", () -> BacktestCache.topBlockCache))
                                                                                                         .scheduler(Scheduler.systemScheduler())
                                                                                                         .build();


    /**
     * 真主线板块（涨停TOP1 + 百日新高TOP1）    Cache
     *
     * date     /     TopBlockStrategyEnum - topBlockCodeSet
     */
    public static final Cache<LocalDate, Map<TopBlockStrategyEnum, Set<String>>> TOP1__topBlockCache = Caffeine.newBuilder()
                                                                                                               .maximumSize(1_000)
                                                                                                               // .expireAfterWrite(10, TimeUnit.MINUTES)
                                                                                                               .expireAfterAccess(5, TimeUnit.MINUTES)
                                                                                                               .recordStats()
                                                                                                               .removalListener(createStatsRemovalListener("topBlockCache", () -> BacktestCache.topBlockCache))
                                                                                                               .scheduler(Scheduler.systemScheduler())
                                                                                                               .build();


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 个股 - 主线板块（IN主线板块） Cache       // 一般只会记录 首次买入日期 [个股 当日满足 B策略时 -> 写入Cache]（持仓阶段 -> 需要 轮询倒查）
     *
     * date     /     code - name
     */
    public static final Cache<LocalDate, Map<String, Set<String>>> stock__inTopBlockCache = Caffeine.newBuilder()
                                                                                                    .maximumSize(1_0000)
                                                                                                    // .expireAfterWrite(10, TimeUnit.MINUTES)
                                                                                                    .expireAfterAccess(5, TimeUnit.MINUTES)
                                                                                                    .recordStats()
                                                                                                    .removalListener(createStatsRemovalListener("stock__InTopBlockCache", () -> BacktestCache.stock__inTopBlockCache))
                                                                                                    .scheduler(Scheduler.systemScheduler())
                                                                                                    .build();


    // -----------------------------------------------------------------------------------------------------------------


    public List<BaseStockDO> getAllType_stockDOList(Integer btStockType) {
        if (Objects.equals(btStockType, StockTypeEnum.A_STOCK.type)) {
            return allType_stockDOList;
        } else if (Objects.equals(btStockType, StockTypeEnum.ETF.type)) {
            return ETF_stockDOList;
        }

        throw new BizException("未知的 btStockType : " + btStockType);
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Override
    public String toString() {
        // toString  ->  OOM
        return "BacktestCache{" +
                "dataCacheStartDate=" + dataCacheStartDate +
                ", dataCacheEndDate=" + dataCacheEndDate +
                ", dateIndexMap=" + dateIndexMap.size() +
                ", dateList=" + dateList.size() +
                ", stockDOList=" + ListUtil.size(allType_stockDOList) +
                ", A_stockDOList=" + ListUtil.size(A_stockDOList) +
                ", ETF_stockDOList=" + ListUtil.size(ETF_stockDOList) +
                ", HK_stockDOList=" + ListUtil.size(HK_stockDOList) +
                ", US_stockDOList=" + ListUtil.size(US_stockDOList) +
                ", codeStockMap=" + codeStockMap.size() +
                ", stock__idCodeMap=" + stock__idCodeMap.size() +
                ", stock__codeIdMap=" + stock__codeIdMap.size() +
                ", stock__codeNameMap=" + stock__codeNameMap.size() +
                ", stock__dateCloseMap=" + stock__dateCloseMap.size() +
                ", rt_stock_zt__codePriceMap=" + rt_stock_zt__codePriceMap.size() +
                ", rt_stock_dt__codePriceMap=" + rt_stock_dt__codePriceMap.size() +
                ", rt_stock__codePriceMap=" + rt_stock__codePriceMap.size() +
                ", rt_stock__codePctMap=" + rt_stock__codePctMap.size() +
                ", blockDOList=" + ListUtil.size(blockDOList) +
                ", codeBlockMap=" + codeBlockMap.size() +
                ", block__idCodeMap=" + block__idCodeMap.size() +
                ", block__codeIdMap=" + block__codeIdMap.size() +
                ", block__codeNameMap=" + block__codeNameMap.size() +
                ", block__dateCloseMap=" + block__dateCloseMap.size() +
                ", stockCode_blockCodeSet_Map=" + stockCode_blockCodeSet_Map.size() +
                ", blockCode_stockCodeSet_Map=" + blockCode_stockCodeSet_Map.size() +
                ", bk2_level1__blockCode_stockCodeSet_Map=" + bk2_level1__blockCode_stockCodeSet_Map.size() +
                ", bk12_level1__blockCode_stockCodeSet_Map=" + bk12_level1__blockCode_stockCodeSet_Map.size() +
                '}';
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 最近的 有效交易日 idx
     *
     * @param dateArr      交易日数组
     * @param dateIndexMap 交易日 - 数组idx
     * @param tradeDate    指定交易日
     * @return
     */
    public static Integer tradeDateIdx(LocalDate[] dateArr, Map<LocalDate, Integer> dateIndexMap, LocalDate tradeDate) {
        if (dateArr.length == 0) {
            return null;
        }


        LocalDate startDate = dateArr[0];
        LocalDate endDate = dateArr[dateArr.length - 1];


        tradeDate = tradeDate.isAfter(endDate) ? endDate : tradeDate;


        // --------------------------------------------------------- ---------------------------------------------------


        Integer idx = dateIndexMap.get(tradeDate);


        // 非交易日
        while (idx == null) {

            // 上一自然日   ->   直至 交易日
            tradeDate = tradeDate.minusDays(1);
            idx = dateIndexMap.get(tradeDate);


            if (!DateTimeUtil.between(tradeDate, startDate, endDate)) {
                throw new BizException(String.format("[日期：%s]非法，超出有效交易日范围", tradeDate));
            }
        }


        // 最近的 有效交易日 idx
        return idx;
    }


    public static boolean getByDate(boolean[] arr, Map<LocalDate, Integer> dateIndexMap, LocalDate tradeDate) {
        Integer idx = dateIndexMap.get(tradeDate);

        if (null == idx) {
            // 当前 交易日  ->  未上市/停牌
            return false;
        }

        return arr[idx];
    }


    public static double getByDate(double[] arr, Map<LocalDate, Integer> dateIndexMap, LocalDate tradeDate) {
        Integer idx = dateIndexMap.get(tradeDate);

        if (null == idx) {
            // 当前 交易日  ->  未上市/停牌
            return Double.NaN;
        }

        return arr[idx];
    }


    public static int getByDate(int[] arr, Map<LocalDate, Integer> dateIndexMap, LocalDate tradeDate) {
        Integer idx = dateIndexMap.get(tradeDate);

        if (null == idx) {
            // 当前 交易日  ->  未上市/停牌
            return 0;
        }

        return arr[idx];
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 1级 - 研究行业
     *
     * @param stockCode
     * @return
     */
    public String getYjhyLv1(String stockCode) {
        BaseBlockDO block = getBlock(stockCode, 12, 1);
        return null == block ? null : block.getCode() + "-" + block.getName();
    }

    /**
     * 2级 - 普通行业
     *
     * @param stockCode
     * @return
     */
    public String getPthyLv2(String stockCode) {
        BaseBlockDO block = getBlock(stockCode, 2, 2);
        return null == block ? null : block.getCode() + "-" + block.getName();
    }


    public BaseBlockDO getBlock(String stockCode, int type, int pLevel) {

        Set<String> blockCodeSet = stockCode_blockCodeSet_Map.getOrDefault(stockCode, Sets.newHashSet());

        return blockCodeSet.stream().map(blockCode -> {
                               BaseBlockDO pBlock = getPBlock(blockCode, pLevel);
                               return pBlock == null || pBlock.getType() != type ? null : pBlock;
                           })
                           .filter(Objects::nonNull)
                           .findFirst().orElse(null);
    }


    // -----------------------------------------------------------------------------------------------------------------


    public BaseBlockDO getPBlock(String blockCode, int pLevel) {
        Assert.isTrue(1 <= pLevel && pLevel <= 3, String.format("[pLevel:%s]有误", pLevel));


        BaseBlockDO blockDO = codeBlockMap.get(blockCode);
        Assert.notNull(blockDO, String.format("blockCode:[%s]有误", blockCode));


//        if (blockDO.getType() == 4) {
//            return null;
//        }


        Integer level = blockDO.getLevel();
//        Assert.isTrue(blockDO.getType() == 4 || pLevel <= level,
//                      String.format("当前[blockCode:%s] 的 [level:%s] < [pLevel:%s]，", blockCode, level, pLevel));

        if (level == pLevel) {
            return blockDO;
        }


        Long parentId = blockDO.getParentId();
        if (null != parentId && parentId != 0) {
            String pCode = block__idCodeMap.get(parentId);
            BaseBlockDO pBlockDO = codeBlockMap.get(pCode);
            assert pBlockDO != null;

            if (pBlockDO.getLevel() == pLevel) {
                return pBlockDO;
            }

            return getPBlock(pBlockDO.getCode(), pLevel);
        }

        return null;
    }

    public BaseBlockDO getPBlock(String blockCode) {
        BaseBlockDO blockDO = codeBlockMap.get(blockCode);
        Assert.notNull(blockDO, String.format("blockCode:[%s]有误", blockCode));

        Long parentId = blockDO.getParentId();
        if (null != parentId) {
            String pCode = block__idCodeMap.get(parentId);
            return codeBlockMap.get(pCode);
        }

        return null;
    }

    public String getPBlockCode(String blockCode) {
        BaseBlockDO blockDO = codeBlockMap.get(blockCode);
        Assert.notNull(blockDO, String.format("blockCode:[%s]有误", blockCode));

        Long parentId = blockDO.getParentId();
        return parentId == null ? null : block__idCodeMap.get(parentId);
    }


    // -----------------------------------------------------------------------------------------------------------------
    //                               获取 指定日期  ->  昨日 / 今日（指定日期）/ 明日   Kline
    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 今日（指定日期）  Kline
     *
     * @param stockCode
     * @param tradeDate 指定日期
     * @return
     */
    public KlineDTO getStockKlineDTO(String stockCode, LocalDate tradeDate) {
        StockFun fun = getOrCreateStockFun(stockCode);

        Integer idx = fun.getDateIndexMap().get(tradeDate);
        return fun.getKlineDTOList().get(idx);
    }


    /**
     * 昨日（指定日期-prev）  Kline
     *
     * @param stockCode
     * @param tradeDate 指定日期
     * @return
     */
    public KlineDTO getPrevStockKlineDTO(String stockCode, LocalDate tradeDate) {
        StockFun fun = getOrCreateStockFun(stockCode);

        Integer idx = fun.getDateIndexMap().get(tradeDate);
        Assert.isTrue(idx != null && idx - 1 >= 0, "[idx=" + idx + "]异常");

        return fun.getKlineDTOList().get(idx - 1);
    }

    /**
     * 明日（指定日期-next）  Kline
     *
     * @param stockCode
     * @param tradeDate 指定日期
     * @return
     */
    public KlineDTO getNextStockKlineDTO(String stockCode, LocalDate tradeDate) {
        StockFun fun = getOrCreateStockFun(stockCode);

        Map<LocalDate, Integer> dateIndexMap = fun.getDateIndexMap();
        Integer idx = dateIndexMap.get(tradeDate);
        Assert.isTrue(idx != null && idx + 1 <= dateIndexMap.size() - 1, "[idx=" + idx + "]异常");

        return fun.getKlineDTOList().get(idx + 1);
    }


    // -----------------------------------------------------------------------------------------------------------------
    //                                    大盘交易日 基准（非 Cache  ->  ❌startDate ~ endDate❌）
    // -----------------------------------------------------------------------------------------------------------------


    public LocalDate startTradeDate() {
        return CollectionUtils.isEmpty(dateList) ? null : dateList.getFirst();
    }

    public LocalDate endTradeDate() {
        return CollectionUtils.isEmpty(dateList) ? null : dateList.getLast();
    }


    public boolean between(LocalDate date) {
        return DateTimeUtil.between(date, startTradeDate(), endTradeDate());
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 手动 clear Cache     =>     Java大对象   ->   直接卡死（已优化 -> 支持 TTL）
     */
    public void clearFunCache() {
        stockFunCache.invalidateAll();
        blockFunCache.invalidateAll();

        marketCache.invalidateAll();

        topBlockCache.invalidateAll();
        TOP1__topBlockCache.invalidateAll();
        stock__inTopBlockCache.invalidateAll();
    }


    /**
     * 清理缓存（OOM）       // 内存 < 64GB     =>     手动GC
     */
    public void clear() {


        clearFunCache();


        // ---------------------------


        BacktestCache initData = new BacktestCache();
        BeanUtils.copyProperties(initData, this);
    }


}
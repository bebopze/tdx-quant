package com.bebopze.tdx.quant.service.impl;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.common.cache.BacktestCache;
import com.bebopze.tdx.quant.common.config.anno.TotalTime;
import com.bebopze.tdx.quant.common.constant.StockTypeEnum;
import com.bebopze.tdx.quant.common.constant.UpdateTypeEnum;
import com.bebopze.tdx.quant.common.convert.ConvertStockKline;
import com.bebopze.tdx.quant.common.domain.dto.kline.KlineDTO;
import com.bebopze.tdx.quant.common.tdxfun.BlockKlineLoader;
import com.bebopze.tdx.quant.common.tdxfun.StockKlineLoader;
import com.bebopze.tdx.quant.common.util.DateTimeUtil;
import com.bebopze.tdx.quant.common.util.JsonFileWriterAndReader;
import com.bebopze.tdx.quant.common.util.ListUtil;
import com.bebopze.tdx.quant.dal.entity.BaseBlockDO;
import com.bebopze.tdx.quant.dal.entity.BaseBlockRelaStockDO;
import com.bebopze.tdx.quant.dal.service.IBaseBlockRelaStockService;
import com.bebopze.tdx.quant.dal.service.IBaseBlockService;
import com.bebopze.tdx.quant.dal.service.IBaseStockService;
import com.bebopze.tdx.quant.service.InitDataService;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import lombok.Synchronized;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static com.bebopze.tdx.quant.common.constant.TdxConst.INDEX_BLOCK;


/**
 * 个股/板块  -  全量行情 Cache（ DB  ->  Cache ）
 *
 * @author: bebopze
 * @date: 2025/7/11
 */
@Slf4j
@Service
public class InitDataServiceImpl implements InitDataService {


    private static volatile boolean init = false;


    /**
     * 全局共用   全量行情Cache（全A + 全板块）      ->       回测/主线板块/RPS计算/ExtData计算/...
     */
    public static final BacktestCache data = new BacktestCache();


    // -----------------------------------------------------------------------------------------------------------------


    @Autowired
    private IBaseStockService baseStockService;

    @Autowired
    private IBaseBlockService baseBlockService;

    @Autowired
    private IBaseBlockRelaStockService baseBlockRelaStockService;


    // -----------------------------------------------------------------------------------------------------------------


    @TotalTime
    @Override
    public BacktestCache initData() {
        return initData(null, null, null, false, true);
    }


    @TotalTime
    @Override
    public BacktestCache incrUpdateInitData() {

        // 最近N条   K线数据
        int N = 10;

        LocalDate startDate = LocalDate.now().minusDays(N);
        LocalDate endDate = LocalDate.now();


        return initData(startDate, endDate, null, false);
    }


    @TotalTime
    @Override
    public BacktestCache initData(LocalDate startDate,
                                  LocalDate endDate,
                                  Set<Integer> btStockTypeSet,
                                  boolean refresh) {

        return initData(startDate, endDate, btStockTypeSet, refresh, true);
    }


    /**
     * 初始化  全量行情 Cache（全A + 全板块）
     *
     * @param startDate        内存16G以下   ->   一次截取3年
     *                         内存32G以下   ->   一次截取5年
     *                         内存64G以下   ->   一次截取10年
     *                         内存128G以下  ->   一次截取20年
     * @param endDate
     * @param btStockTypeSet   股票类型：null-全部；1-A股；2-ETF；11-港股；12-美股；
     * @param refresh          是否 强制 刷新Cache：true/false
     * @param keepOldRangeFlag 日期变更，触发 刷新Cache 时   ->   是否保留 旧Cache 日期范围（ 仅适用于：refresh = false ）
     * @return
     */
    @TotalTime
    @Synchronized
    @Override
    public BacktestCache initData(LocalDate startDate,
                                  LocalDate endDate,
                                  Set<Integer> btStockTypeSet,
                                  boolean refresh,
                                  boolean keepOldRangeFlag) {
        log.info("initData     >>>     startDate : {}, endDate : {}, btStockTypeSet : {} , refresh : {} , keepOldRangeFlag : {}", startDate, endDate, btStockTypeSet, refresh, keepOldRangeFlag);


        // -------------------------------------------------------------------------------------------------------------


        // null -> 全量行情（近10年）
        startDate = startDate == null ? LocalDate.now().minusYears(10) : startDate;
        endDate = endDate == null ? LocalDate.now() : DateTimeUtil.min(endDate, LocalDate.now());


        // -------------------------------------------------------------------------------------------------------------


        if (init && !refresh) {

            boolean inCacheDateRange = inCacheDateRange(startDate, endDate);
            if (inCacheDateRange) {
                return data;
            }
            log.warn("initData - 超出 Cache日期区间 -> Cache不可用   =>   扩展 Cache日期边界     >>>     keepOldRangeFlag : {} , cacheStartDate : {}, cacheEndDate : {}, startDate : {}, endDate : {}",
                     keepOldRangeFlag, data.dataCacheStartDate, data.dataCacheEndDate, startDate, endDate);


            // 超出 Cache日期区间   ->   Cache不可用     =>     扩展 Cache日期边界   ->   refreshCache
            if (keepOldRangeFlag) {
                startDate = DateTimeUtil.min(startDate, data.dataCacheStartDate);
                endDate = DateTimeUtil.max(endDate, data.dataCacheEndDate);
            }
        }


        // 可能为 2次加载  =>  双份数据 OOM  ->  提前释放内存
        clearData();


        // 加载   全量行情数据 - 个股+ETF
        loadAllStockKline(startDate, endDate, btStockTypeSet, refresh);


        // 加载   全量行情数据 - 板块
        loadAllBlockKline(startDate, endDate, refresh);


        // 板块-个股  /  个股-板块
        loadAllBlockRelaStock();


        data.setDataCacheStartDate(startDate);
        data.setDataCacheEndDate(endDate);
        data.clearFunCache();
        init = true;


        return data;
    }


    private boolean inCacheDateRange(LocalDate startDate, LocalDate endDate) {


//        if (startDate.isEqual(data.startDate) && endDate.isEqual(data.endDate)) {
//            return true;
//        }


        // 全量行情     ->     startDate = null,   endDate = null
        if (Objects.equals(startDate, data.dataCacheStartDate) && Objects.equals(endDate, data.dataCacheEndDate)) {
            return true;
        }


        // 如果缓存的日期范围未初始化，则无法包含任何范围
        if (data.dataCacheStartDate == null || data.dataCacheEndDate == null) {
            return false;
        }


        // IN Cache日期区间   ->   Cache可用
        return DateTimeUtil.between(startDate, data.dataCacheStartDate, data.dataCacheEndDate)
                && DateTimeUtil.between(endDate, data.dataCacheStartDate, data.dataCacheEndDate);
    }


    @Override
    public void clearData() {
        data.clear();
        init = false;
    }


    @TotalTime
    @Override
    public void deleteDiskCache() {

        // del  ->  blockCache
        JsonFileWriterAndReader.delBlockCache();

        // del  ->  stockCache
        JsonFileWriterAndReader.delStockCache();


        init = false;
    }


    @TotalTime
    @Override
    public void refreshDiskCache() {

        // refresh  ->  blockCache
        baseBlockService.listAllKline(true);

        // refresh  ->  stockCache
        baseStockService.listAllKline(UpdateTypeEnum.ALL_RANGE, null, true);


        init = false;
    }


    /**
     * 从本地DB   加载   全部个股（5500+）
     *
     * @return
     */
    private void loadAllStockKline(LocalDate startDate,
                                   LocalDate endDate,
                                   Set<Integer> btStockTypeSet,
                                   boolean refresh) {


        // -------------------------------------------------------------------------------------------------------------


        log.info("loadAllStockKline     >>>     startDate : {}, endDate : {} , btStockTypeSet : {}", startDate, endDate, btStockTypeSet);


        // -------------------------------------------------------------------------------------------------------------


        // DB 数据加载（个股+ETF）
        data.allType_stockDOList = baseStockService.listAllKline(UpdateTypeEnum.ALL_RANGE, btStockTypeSet, refresh);
        // 空数据 过滤
        // 注意：这里用 hasKlineData()（不触发全历史 DTO 转换）而不是 getKlineDTOList()，
        //       后者会把 5370 只股票的全历史对象图（约 9.6 GB）全部建出来，即使随后只截取 1 年窗口。
        data.allType_stockDOList = data.allType_stockDOList.stream().filter(e -> e.hasKlineData()
                                                                            // TODO   基金北向
                /*&& e.getAmount().doubleValue() > 0.1 * 1_0000_0000*/).collect(Collectors.toList());


        // -------------------------------------------------------------------------------------------------------------


        // startDate : 2025-01-01, endDate : 2025-12-08 , totalTime : 4min 56s
        // [2023-10-01 ~ 2025-12-08]          4min 56s（优化前）

        // [2023-10-01 ~ 2025-12-08]          1min 35s（优化后）


        // [INFO ] 2025-12-08 13:06:22.710 [http-nio-7001-exec-2] StockKlineLoader - loadAllStockKline - dateLine 截取（内存爆炸）    >>>
        // count : 5312 , [2023-10-01 ~ 2025-12-08] , stockTime : 42ms , totalTime : 1min 35s


        // 优化  ->  idx边界定位[二分查找]  +  subList （避免 全量数据 遍历）
        StockKlineLoader.loadAllStockKline(startDate, endDate, data.allType_stockDOList);


//        // -------------------------------------------------------------------------------------------------------------
//
//
//        // 行情起点（往前倒推 250个交易日 -> 1年[365个自然日]）
//        LocalDate dateLine_start = startDate.minusMonths(nMonth).minusDays(10);
//        LocalDate dateLine_end = endDate;
//
//        log.info("loadAllStockKline - dateLine 截取（内存爆炸）    >>>     startDate : {}, endDate : {}", startDate, endDate);
//
//
//        // ----------------- TODO   待优化（耗时：1~3 min）
//
//
//        long start = System.currentTimeMillis();
//        AtomicInteger count = new AtomicInteger(0);
//
//
//        // kline_his   ->   dateLine 截取   （ 内存爆炸 ）
//        data.stockDOList.parallelStream().forEach(e -> {
//            long start_2 = System.currentTimeMillis();
//
//
//            // klineHis
//            List<KlineDTO> klineDTOList = e.getKlineDTOList().stream()
//                                           // TODO   优化  ->  idx定位边界   =>   避免 全量数据 遍历（subList）
//                                           .filter(k -> !k.getDate().isBefore(dateLine_start) && !k.getDate().isAfter(dateLine_end)
//                                                   // 过滤  ->  负价格（前复权）
//                                                   && k.getClose() > 0)
//                                           // .sorted(Comparator.comparing(KlineDTO::getDate))   // 本来就是有序的
//                                           .collect(Collectors.toList());
//
//            e.setKlineDTOList(klineDTOList);
//
//
//            // -----------------------------------------------------------------------------
//
//
//            // extDataHis -> 必须同步 截取（数据对齐）
//
//
//            // klineHis   ->   过滤后的 dateSet（   HashSet  ->  set.contains，只要 O(1)   ）
//            Set<LocalDate> dateSet = klineDTOList.stream()
//                                                 .map(KlineDTO::getDate)
//                                                 .collect(Collectors.toSet());
//
//
//            // 同步对齐 dateSet   ->   扩展数据
//            List<ExtDataDTO> extDataDTOList = e.getExtDataDTOList().stream()
//                                               .filter(k -> dateSet.contains(k.getDate()))
//                                               // .sorted(Comparator.comparing(ExtDataDTO::getDate))   // 本来就是有序的
//                                               .collect(Collectors.toList());
//
//            e.setExtDataDTOList(extDataDTOList);
//
//
//            // ---------------------------------------------------------------------------------------------------------
//            log.info("loadAllStockKline - dateLine 截取（内存爆炸）    >>>     count : {} , [{}-{}] , [{} ~ {}] , stockTime : {} , totalTime : {}",
//                     count.incrementAndGet(), e.getCode(), e.getName(), dateLine_start, dateLine_end, DateTimeUtil.formatNow2Hms(start_2), DateTimeUtil.formatNow2Hms(start));
//        });
//
//
//        log.info("loadAllStockKline - dateLine 截取（内存爆炸）    >>>     startDate : {}, endDate : {} , totalTime : {}",
//                 startDate, endDate, DateTimeUtil.formatNow2Hms(start));
//
//
//        // -------------------------------------------------------------------------------------------------------------


        // 空行情 过滤（时间段内 -> 未上市）
        data.allType_stockDOList = data.allType_stockDOList.stream().filter(e -> CollectionUtils.isNotEmpty(e.getKlineDTOList())).collect(Collectors.toList());


        // -------------------------------------------------------------------------------------------------------------


        data.allType_stockDOList.parallelStream().forEach(e -> {


            String stockCode = e.getCode();
            List<KlineDTO> klineDTOList = e.getKlineDTOList();


            LocalDate[] date_arr = ConvertStockKline.dateFieldValArr(klineDTOList, "date");
            double[] close_arr = ConvertStockKline.fieldValArr(klineDTOList, "close");
            double[] open_arr = ConvertStockKline.fieldValArr(klineDTOList, "open");


            // --------------------------------------------------------


            data.codeStockMap.put(stockCode, e);
            data.stock__idCodeMap.put(e.getId(), stockCode);
            data.stock__codeIdMap.put(stockCode, e.getId());
            data.stock__codeNameMap.put(stockCode, StringUtils.defaultString(e.getName()));


            Map<LocalDate, Double> dateCloseMap = Maps.newHashMap();
            Map<LocalDate, Double> dateOpenMap = Maps.newHashMap();
            for (int i = 0; i < date_arr.length; i++) {
                dateCloseMap.put(date_arr[i], close_arr[i]);
                dateOpenMap.put(date_arr[i], open_arr[i]);
            }
            data.stock__dateCloseMap.put(stockCode, dateCloseMap);
            data.stock__dateOpenMap.put(stockCode, dateOpenMap);
        });


        // -------------------------------------------------------------------------------------------------------------


        // A股
        data.A_stockDOList = data.allType_stockDOList.parallelStream()
                                                     .filter(e -> Objects.equals(e.getType(), StockTypeEnum.A_STOCK.type))
                                                     .collect(Collectors.toList());


        // ETF
        data.ETF_stockDOList = data.allType_stockDOList.parallelStream()
                                                       .filter(e -> Objects.equals(e.getType(), StockTypeEnum.ETF.type))
                                                       .collect(Collectors.toList());


        // 港股
        data.HK_stockDOList = data.allType_stockDOList.parallelStream()
                                                      .filter(e -> Objects.equals(e.getType(), StockTypeEnum.HK_STOCK.type))
                                                      .collect(Collectors.toList());

        // 美股
        data.US_stockDOList = data.allType_stockDOList.parallelStream()
                                                      .filter(e -> Objects.equals(e.getType(), StockTypeEnum.US_STOCK.type))
                                                      .collect(Collectors.toList());


        log.info("loadAllStockKline     >>>     startDate : {}, endDate : {} , A_stockDOList size : {} , ETF_stockDOList size : {} , HK_stockDOList size : {} , US_stockDOList size : {} , allType_stockDOList size : {}",
                 startDate, endDate, data.A_stockDOList.size(), data.ETF_stockDOList.size(), data.HK_stockDOList.size(), data.US_stockDOList.size(), ListUtil.size(data.allType_stockDOList));
    }


    /**
     * 从本地DB   加载   全部板块（380+）
     *
     * @return
     */
    public void loadAllBlockKline(LocalDate startDate, LocalDate endDate, boolean refresh) {


        data.blockDOList = baseBlockService.listAllKline(refresh);


        // -------------------------------------------------------------------------------------------------------------


        // 优化  ->  idx边界定位[二分查找]  +  subList （避免 全量数据 遍历）
        BlockKlineLoader.loadAllBlockKline(startDate, endDate, data.blockDOList);


        // -------------------------------------------------------------------------------------------------------------


        data.blockDOList.parallelStream().forEach(e -> {

            String blockCode = e.getCode();
            List<KlineDTO> klineDTOList = e.getKlineDTOList();


            LocalDate[] date_arr = ConvertStockKline.dateFieldValArr(klineDTOList, "date");
            double[] close_arr = ConvertStockKline.fieldValArr(klineDTOList, "close");


            // -----------------------------------------------------------


            // 交易日 基准     ->     基准板块（代替 -> 大盘指数）
            if (Objects.equals(blockCode, INDEX_BLOCK)) {
                for (int i = 0; i < date_arr.length; i++) {
                    data.dateIndexMap.put(date_arr[i], i);
                    data.dateList.add(date_arr[i]);
                }
            }


            // -----------------------------------------------------------


            data.codeBlockMap.put(blockCode, e);
            data.block__idCodeMap.put(e.getId(), blockCode);
            data.block__codeIdMap.put(blockCode, e.getId());
            data.block__codeNameMap.put(blockCode, e.getName());


            Map<LocalDate, Double> dateCloseMap = Maps.newHashMap();
            for (int i = 0; i < date_arr.length; i++) {
                dateCloseMap.put(date_arr[i], close_arr[i]);
            }
            data.block__dateCloseMap.put(blockCode, dateCloseMap);
        });
    }


    /**
     * 从本地DB   加载全部   板块-个股
     */
    public void loadAllBlockRelaStock() {


        // 板块-个股   =>   lv3级【end_level=1】   ->     3级-行业（普通/研究） + 概念板块
        List<BaseBlockRelaStockDO> relaList = baseBlockRelaStockService.listAll(null);


        for (BaseBlockRelaStockDO rela : relaList) {

            Long blockId = rela.getBlockId();
            Long stockId = rela.getStockId();
            String blockCode = rela.getBlockCode();
            String stockCode = rela.getStockCode();


//            if ("880340".equals(blockCode)) {
//                log.debug("blockCode : {} , stockCode : {}, count : {}", blockCode, stockCode, count++);
//            }


            // 无效板块过滤
            if (null == stockCode) {
                // null   =>   基金北向 过滤
                log.debug("loadAllBlockRelaStock - null     >>>     blockCode : [{}-{}] , stockCode : [{}-{}]",
                          blockId, blockCode, stockId, stockCode);

                continue;
            }


            // LV3
            data.blockCode_stockCodeSet_Map.computeIfAbsent(blockCode, k -> Sets.newHashSet()).add(stockCode);
            data.stockCode_blockCodeSet_Map.computeIfAbsent(stockCode, k -> Sets.newHashSet()).add(blockCode);


            // ---------------------------------------------------------- lv1 / lv2   =>   根据 lv3 倒推计算


            // lv3 -> lv2 -> lv1


            BaseBlockDO blockDO = data.codeBlockMap.get(blockCode);


            // 过滤   4-概念板块（废止   概念-行业   关联   ==>   经回测 -> 板块数据 污染严重 -> 收益 严重下降↓）
            if (blockDO.getType() == 4) {
                continue;
            }


            // 880981-880305-880306          TDX 能源-电力-水力发电
            String codePath = blockDO.getCodePath();
            if (StringUtils.isNotBlank(codePath)) {

                String[] codePathArr = codePath.split("-");
                if (codePathArr.length > 1) {

                    for (int i = 0; i < codePathArr.length - 1; i++) {
                        String pCode = codePathArr[i];


                        // LV1、LV2
                        data.blockCode_stockCodeSet_Map.computeIfAbsent(pCode, k -> Sets.newHashSet()).add(stockCode);
                        data.stockCode_blockCodeSet_Map.computeIfAbsent(stockCode, k -> Sets.newHashSet()).add(pCode);
                    }
                }
            }
        }


        // 数量 不对   =>   基金北向 过滤
        log.debug("loadAllBlockRelaStock - size     >>>     blockCode_stockCodeSet_Map.size : {}", data.blockCode_stockCodeSet_Map.size());
        log.debug("loadAllBlockRelaStock - size     >>>     stockCode_blockCodeSet_Map.size : {}", data.stockCode_blockCodeSet_Map.size());


        log.debug("loadAllBlockRelaStock - map     >>>     blockCode_stockCodeSet_Map.size : {}", JSON.toJSONString(data.blockCode_stockCodeSet_Map));
        log.debug("loadAllBlockRelaStock - map     >>>     stockCode_blockCodeSet_Map.size : {}", JSON.toJSONString(data.stockCode_blockCodeSet_Map));
    }


}
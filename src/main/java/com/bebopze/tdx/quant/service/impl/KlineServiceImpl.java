package com.bebopze.tdx.quant.service.impl;

import com.alibaba.fastjson2.JSON;
import com.bebopze.tdx.quant.client.TdxTqAPI;
import com.bebopze.tdx.quant.client.TdxTqKlineAPI;
import com.bebopze.tdx.quant.common.config.anno.DistributedLock;
import com.bebopze.tdx.quant.common.config.anno.TotalTime;
import com.bebopze.tdx.quant.common.constant.*;
import com.bebopze.tdx.quant.common.config.OptionDailyUpdateProperties;
import com.bebopze.tdx.quant.common.constant.tq.DividendTypeEnum;
import com.bebopze.tdx.quant.common.convert.ConvertStockKline;
import com.bebopze.tdx.quant.common.domain.dto.kline.ExtDataDTO;
import com.bebopze.tdx.quant.common.domain.dto.kline.KlineDTO;
import com.bebopze.tdx.quant.common.domain.dto.trade.StockSnapshotKlineDTO;
import com.bebopze.tdx.quant.common.util.DateTimeUtil;
import com.bebopze.tdx.quant.common.util.ListUtil;
import com.bebopze.tdx.quant.common.util.NumUtil;
import com.bebopze.tdx.quant.dal.entity.BaseBlockDO;
import com.bebopze.tdx.quant.dal.entity.BaseOptionDO;
import com.bebopze.tdx.quant.dal.entity.BaseOptionUnderlyingDO;
import com.bebopze.tdx.quant.dal.entity.BaseStockDO;
import com.bebopze.tdx.quant.dal.service.*;
import com.bebopze.tdx.quant.parser.tdxdata.LdayParser;
import com.bebopze.tdx.quant.service.InitDataService;
import com.bebopze.tdx.quant.service.KlineService;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;


/**
 * kline 行情数据 拉取
 *
 * @author: bebopze
 * @date: 2026/11/16
 */
@Slf4j
@Service
public class KlineServiceImpl implements KlineService {


    /**
     * 期权K线写入 - 分布式锁key
     */
    public static final String OPTION_KLINE_WRITE__LOCK_KEY = "optionKlineWrite";


    @Autowired
    @Qualifier("klineExecutor")
    private ThreadPoolTaskExecutor klineExecutor;


    @Autowired
    private IBaseStockService baseStockService;

    @Autowired
    private IBaseBlockService baseBlockService;

    @Autowired
    private IBaseOptionUnderlyingService baseOptionUnderlyingService;

    @Autowired
    private IBaseOptionService baseOptionService;


    @Autowired
    private OptionDailyUpdateProperties optionDailyUpdateProperties;


    @Autowired
    private InitDataService initDataService;


    /**
     * 板块+个股 - 行情（kline_his）     一键刷新
     */
    @TotalTime
    @SneakyThrows
    @DistributedLock(value = 7200, autoRenew = true, renewInterval = 60, keyPrefix = OPTION_KLINE_WRITE__LOCK_KEY)
    @Override
    public void refreshKlineAll(UpdateTypeEnum updateTypeEnum) {


        // 检查 通达信 TQ 服务 是否正常
        checkTqServiceHealth();


        // -------------------------------------------------------------------------------------------------------------


        // 行情-板块
        Future<?> task1 = klineExecutor.submit(() -> fillBlockKlineAll(updateTypeEnum));

        // 行情-个股/ETF
        Future<?> task2 = klineExecutor.submit(() -> fillStockKlineAll(updateTypeEnum));

        // 行情-期权标的
        Future<?> task3 = klineExecutor.submit(this::fillOptionUnderlyingKlineAll);

        // 行情-期权
        Future<?> task4 = klineExecutor.submit(this::fillOptionKlineAll);


        task1.get();
        task2.get();
        task3.get();
        task4.get();
    }


    @TotalTime
    @SneakyThrows
    @DistributedLock(value = 7200, autoRenew = true, renewInterval = 60, keyPrefix = OPTION_KLINE_WRITE__LOCK_KEY)
    @Override
    public void refreshKlineAll__lastDay() {

        // 行情-板块
        Future<?> task1 = klineExecutor.submit(this::fillBlockKlineAll__lastDay);

        // 行情-个股/ETF
        Future<?> task2 = klineExecutor.submit(this::fillStockKlineAll__lastDay);

        // 行情-期权标的
        Future<?> task3 = klineExecutor.submit(this::fillOptionUnderlyingKlineAll__lastDay);

        // 行情-期权
        Future<?> task4 = klineExecutor.submit(this::fillOptionKlineAll__lastDay);


        task1.get();
        task2.get();
        task3.get();
        task4.get();
    }


    @TotalTime
    @Override
    public void fillBlockKline(String blockCode, UpdateTypeEnum updateTypeEnum) {
        fillBlockKline(blockCode, null, updateTypeEnum);
        log.info("fillBlockKline suc     >>>     blockCode : {}", blockCode);
    }

    private void fillBlockKline(String blockCode, Long blockId, UpdateTypeEnum updateTypeEnum) {


        // --------------------- ID


        blockId = blockId == null ? baseBlockService.getIdByCode(blockCode) : blockId;
        Assert.notNull(blockId, "板块信息不存在：" + blockCode);


        // ---------------------  拉取数据     ->     通达信-本地读取   /   通达信 TQ


        // 通达信   本地读取
        List<String> klines = klinesFromTdx(blockCode, updateTypeEnum);


        // -------------------------------------------------------------------------------------------------------------


        // --------------------- entity -> 实时行情

        if (CollectionUtils.isEmpty(klines)) {
            return;
        }


        // 实时行情
        BaseBlockDO entity = convertBlockDO(blockId, null, klines, updateTypeEnum);


        // --------------------- DB
        baseBlockService.updateById(entity);
    }


    @TotalTime
    @Override
    public void fillBlockKlineAll(UpdateTypeEnum updateTypeEnum) {
        long[] start = {System.currentTimeMillis()};

        AtomicInteger count = new AtomicInteger(0);
        AtomicInteger suc_count = new AtomicInteger(0);
        AtomicInteger err_count = new AtomicInteger(0);


        // -------------------------------------------------------------------------------------------------------------


        // 检查 通达信 TQ 服务 是否正常
        checkTqServiceHealth();


        // del ALL   ->   kline_ext_data（暂不需要删除 kline，kline更新 = DEL + INSERT）
        if (updateTypeEnum == UpdateTypeEnum.HIS) {
            baseBlockService.delAllKlineExtData(KlineExtDataEnum.EXT_DATA);
        }


        // -------------------------------------------------------------------------------------------------------------


        // insert ALL   ->   kline_ext_data


        Map<String, Long> codeIdMap = baseBlockService.codeIdMap();


        codeIdMap.keySet().parallelStream().forEach((blockCode) -> {
            Long blockId = codeIdMap.get(blockCode);
            int countVal = count.incrementAndGet();


            try {
                fillBlockKline(blockCode, blockId, updateTypeEnum);


                // ------------------------------------------- 计时（频率）   187ms/次   x 884     ->     总耗时：2min 45s


                long time = System.currentTimeMillis() - start[0];


                long r1 = time / countVal;
                long r2 = countVal * 1000L / time;
                String r3 = String.format("%s次 - %s", countVal, DateTimeUtil.format2Hms(time));


                // blockCode : 880367, blockId : 43 , count : 884 , suc : 881 , err : 3 , r1 : 187ms/次 , r2 : 5次/s , r3 : 884次 - 2min 45s
                log.info("fillBlockKlineAll - suc     >>>     blockCode : {}, blockId : {} , count : {} , suc : {} , err : {} , r1 : {}ms/次 , r2 : {}次/s , r3 : {}",
                         blockCode, blockId, countVal, suc_count.incrementAndGet(), err_count.get(), r1, r2, r3);


            } catch (Exception ex) {
                log.error("fillBlockKlineAll - err     >>>     blockCode : {}, blockId : {} , count : {} , suc : {} , err : {}",
                          blockCode, blockId, countVal, suc_count.get(), err_count.incrementAndGet(), ex);
            }
        });


        initDataService.deleteDiskCache();
    }


    @TotalTime
    @Override
    public void fillBlockKlineAll__lastDay() {
        long[] start = {System.currentTimeMillis()};

        AtomicInteger count = new AtomicInteger(0);
        AtomicInteger suc_count = new AtomicInteger(0);
        AtomicInteger err_count = new AtomicInteger(0);


        // -------------------------------------------------------------------------------------------------------------


        // 全部板块   codeIdMap
        Map<String, Long> codeIdMap = baseBlockService.codeIdMap();


        // 拉取全部   板块 - K线数据（实时行情）
        List<StockSnapshotKlineDTO> allBlock__snapshotKline = TdxTqKlineAPI.pullAllBlockSnapshotKline();
        Map<String, StockSnapshotKlineDTO> blockCode_snapshotKline__Map = allBlock__snapshotKline.stream()
                                                                                                 .collect(Collectors.toMap(StockSnapshotKlineDTO::getStockCode, e -> e));


        // -------------------------------------------------------------------------------------------------------------


        codeIdMap.keySet().parallelStream().forEach((blockCode) -> {
            Long blockId = codeIdMap.get(blockCode);
            int countVal = count.incrementAndGet();


            StockSnapshotKlineDTO snapshot_klineDTO = blockCode_snapshotKline__Map.get(blockCode);
            if (snapshot_klineDTO == null) {
                return;
            }


            try {
                fillBlockKline__lastDay(blockCode, blockId, snapshot_klineDTO.toKlineDTO());


                // ------------------------------------------- 计时（频率）   26ms/次   x 881     ->     总耗时：23s


                long time = System.currentTimeMillis() - start[0];


                long r1 = time / countVal;
                long r2 = countVal * 1000L / time;
                String r3 = String.format("%s次 - %s", countVal, DateTimeUtil.format2Hms(time));


                // blockCode : 880444, blockId : 94 , count : 881 , r1 : 26ms/次 , r2 : 37次/s , r3 : 881次 - 23s
                log.info("fillBlockKlineAll__lastDay - suc     >>>     blockCode : {}, blockId : {} , count : {} , suc : {} , err : {} , r1 : {}ms/次 , r2 : {}次/s , r3 : {}",
                         blockCode, blockId, countVal, suc_count.incrementAndGet(), err_count.get(), r1, r2, r3);


            } catch (Exception ex) {

                // 不要影响 其他正常板块
                log.error("fillBlockKlineAll__lastDay - err     >>>     blockCode : {}, blockId : {} , count : {} , suc : {} , err : {}",
                          blockCode, blockId, countVal, suc_count.get(), err_count.incrementAndGet(), ex);
            }
        });


        // -------------------------------------------------------------------------------------------------------------


        initDataService.deleteDiskCache();
    }


    private void fillBlockKline__lastDay(String blockCode, Long blockId, KlineDTO snapshot__klineDTO) {


        // 板块 - K线数据
        BaseBlockDO dn_entity = baseBlockService.getByCodeAndUpdateType(blockCode, UpdateTypeEnum.N_DAY.type);
        List<KlineDTO> nd_klineDTOList = dn_entity.getKlineDTOList();


        Assert.notEmpty(nd_klineDTOList, String.format("[%s] 的 nd_kline 数据为空", blockCode));


        // ----------------------------------------------------------


        KlineDTO last__nd_klineDTO = nd_klineDTOList.getLast();


        // 更新 K线数据
        if (snapshot__klineDTO.getDate().isAfter(last__nd_klineDTO.getDate())) {
            // 最新日期 不存在  ->  添加
            nd_klineDTOList.add(snapshot__klineDTO);
        } else if (snapshot__klineDTO.getDate().equals(last__nd_klineDTO.getDate())) {
            // 最新日期 已存在  ->  替换
            nd_klineDTOList.set(nd_klineDTOList.size() - 1, snapshot__klineDTO);
        }


        // ----------------------------------------------------------


        BaseBlockDO entity = new BaseBlockDO();
        entity.setCode(blockCode);


        // kline
        entity.setKlineNdStr(JSON.toJSONString(ConvertStockKline.dtoList2StrList(nd_klineDTOList)));


        // 昨日
        if (nd_klineDTOList.size() >= 2) {
            KlineDTO prev = nd_klineDTOList.get(nd_klineDTOList.size() - 2);
            entity.setPrevClose(NumUtil.double2Decimal(prev.getClose()));
        }


        // 板块 - 实时行情
        entity.setTradeDate(snapshot__klineDTO.getDate());
        entity.setOpen(NumUtil.double2Decimal(snapshot__klineDTO.getOpen()));
        entity.setHigh(NumUtil.double2Decimal(snapshot__klineDTO.getHigh()));
        entity.setLow(NumUtil.double2Decimal(snapshot__klineDTO.getLow()));
        entity.setClose(NumUtil.double2Decimal(snapshot__klineDTO.getClose()));
        entity.setVolume(snapshot__klineDTO.getVol());
        entity.setAmount(NumUtil.double2Decimal(snapshot__klineDTO.getAmo()));
        entity.setRangePct(NumUtil.double2Decimal(snapshot__klineDTO.getRangePct()));
        entity.setChangePct(NumUtil.double2Decimal(snapshot__klineDTO.getChangePct()));
        entity.setChangePrice(NumUtil.double2Decimal(snapshot__klineDTO.getChangePrice()));
        entity.setTurnoverPct(NumUtil.double2Decimal(snapshot__klineDTO.getTurnoverPct()));


        if (blockId != null) {
            entity.setId(blockId);
            baseBlockService.updateById(entity);
        } else {
            blockId = baseBlockService.getIdByCode(blockCode);
            entity.setId(blockId);

            baseBlockService.saveOrUpdate(entity);
        }


        log.info("fillBlockKline__lastDay suc     >>>     blockCode : {}", blockCode);
    }


    @TotalTime
    @Override
    public void fillStockKline(String stockCode, UpdateTypeEnum updateTypeEnum) {
        fillStockKline(stockCode, null, updateTypeEnum);
        log.info("fillStockKline suc     >>>     stockCode : {}", stockCode);
    }

    @TotalTime
    @Override
    public void fillStockKlineAll(UpdateTypeEnum updateTypeEnum) {


        // 全量股票   codeIdMap
        Map<String, Long> codeIdMap = baseStockService.codeIdMap((Integer) null);


        // kline 更新
        update__fillStockKlineAll(codeIdMap, updateTypeEnum);


        initDataService.deleteDiskCache();
    }


    /**
     * kline 更新
     */
    @TotalTime
    @Override
    public void fillStockKlineAll__lastDay() {
        long[] start = {System.currentTimeMillis()};

        AtomicInteger count = new AtomicInteger(0);
        AtomicInteger suc_count = new AtomicInteger(0);
        AtomicInteger err_count = new AtomicInteger(0);


        // -------------------------------------------------------------------------------------------------------------


        // 全量股票（全A+ETF）   codeIdMap
        Map<String, Long> codeIdMap = baseStockService.codeIdMap(StockTypeEnum.A_STOCK.type);
        codeIdMap.putAll(baseStockService.codeIdMap(StockTypeEnum.ETF.type));


        // 拉取全部   全A+ETF - K线数据（实时行情）
        List<StockSnapshotKlineDTO> stockSnapshotKlineDTOS = TdxTqKlineAPI.pullAllStockETFSnapshotKline();
        Map<String, StockSnapshotKlineDTO> stockCode_snapshotKline__Map = stockSnapshotKlineDTOS.stream()
                                                                                                .collect(Collectors.toMap(StockSnapshotKlineDTO::getStockCode, e -> e));


        // -------------------------------------------------------------------------------------------------------------


        codeIdMap.keySet().parallelStream().forEach(stockCode -> {
            Long stockId = codeIdMap.get(stockCode);
            int countVal = count.incrementAndGet();


            StockSnapshotKlineDTO snapshot__klineDTO = stockCode_snapshotKline__Map.get(stockCode);
            if (snapshot__klineDTO == null) {
                return;
            }


            try {
                fillStockKline__lastDay(stockCode, stockId, snapshot__klineDTO.toKlineDTO());


                // ------------------------------------------- 计时（频率）   29ms/次   x 5500     ->     总耗时：161s


                long time = System.currentTimeMillis() - start[0];


                long r1 = time / countVal;
                long r2 = countVal * 1000 / time;
                String r3 = String.format("%s次 - %s", countVal, DateTimeUtil.format2Hms(time));


                // stockCode : 300154, stockId : 1630 , count : 5424 , r1 : 29ms/次 , r2 : 33次/s , r3 : 5424次 - 161s
                log.info("fillStockKlineAll__lastDay - suc     >>>     stockCode : {}, stockId : {} , count : {} , suc : {} , err : {} , r1 : {}ms/次 , r2 : {}次/s , r3 : {}",
                         stockCode, stockId, countVal, suc_count.incrementAndGet(), err_count.get(), r1, r2, r3);


            } catch (Exception ex) {

                // 不要影响 其他正常个股
                log.error("fillStockKlineAll__lastDay - err     >>>     stockCode : {}, stockId : {} , count : {} , suc : {} , err : {}",
                          stockCode, stockId, countVal, suc_count.get(), err_count.incrementAndGet(), ex);
            }
        });


        // -------------------------------------------------------------------------------------------------------------


        initDataService.deleteDiskCache();
    }


    @TotalTime
    @Override
    public void fillOptionUnderlyingKline(String optionUnderlyingCode) {
        fillOptionUnderlyingKline(optionUnderlyingCode, null);
        log.info("fillOptionUnderlyingKline suc     >>>     optionUnderlyingCode : {}", optionUnderlyingCode);
    }


    @TotalTime
    @Override
    public void fillOptionUnderlyingKlineAll() {
        long[] start = {System.currentTimeMillis()};

        AtomicInteger count = new AtomicInteger(0);
        AtomicInteger suc_count = new AtomicInteger(0);
        AtomicInteger err_count = new AtomicInteger(0);


        // -------------------------------------------------------------------------------------------------------------


        // 检查 通达信 TQ 服务 是否正常
        checkTqServiceHealth();


        // del ALL   ->   kline_ext_data（暂不需要删除 kline，kline更新 = DEL + INSERT）
        baseOptionUnderlyingService.delAllKlineExtData(KlineExtDataEnum.EXT_DATA);


        // -------------------------------------------------------------------------------------------------------------


        // insert ALL   ->   kline_ext_data


        Map<String, Long> codeIdMap = baseOptionUnderlyingService.codeIdMap();


        codeIdMap.keySet().parallelStream().forEach((optionUnderlyingCode) -> {
            Long optionUnderlyingId = codeIdMap.get(optionUnderlyingCode);
            int countVal = count.incrementAndGet();


            try {
                fillOptionUnderlyingKline(optionUnderlyingCode, optionUnderlyingId);


                // ------------------------------------------- 计时（频率）   12ms/次   x 1386     ->     总耗时：17.1s


                long time = System.currentTimeMillis() - start[0];


                long r1 = time / countVal;
                long r2 = countVal * 1000L / time;
                String r3 = String.format("%s次 - %s", countVal, DateTimeUtil.format2Hms(time));


                log.info("fillOptionUnderlyingKlineAll - suc     >>>     optionUnderlyingCode : {}, optionUnderlyingId : {} , count : {} , suc : {} , err : {} , r1 : {}ms/次 , r2 : {}次/s , r3 : {}",
                         optionUnderlyingCode, optionUnderlyingId, countVal, suc_count.incrementAndGet(), err_count.get(), r1, r2, r3);


            } catch (Exception ex) {
                log.error("fillOptionUnderlyingKlineAll - err     >>>     optionUnderlyingCode : {}, optionUnderlyingId : {} , count : {} , suc : {} , err : {}",
                          optionUnderlyingCode, optionUnderlyingId, countVal, suc_count.get(), err_count.incrementAndGet(), ex);
            }
        });


        initDataService.deleteDiskCache();
    }


    @TotalTime
    @Override
    public void fillOptionUnderlyingKlineAll__lastDay() {
        long[] start = {System.currentTimeMillis()};

        AtomicInteger count = new AtomicInteger(0);
        AtomicInteger suc_count = new AtomicInteger(0);
        AtomicInteger err_count = new AtomicInteger(0);


        // -------------------------------------------------------------------------------------------------------------


        // 全量 期权标的   ->   codeIdMap
        Map<String, Long> codeIdMap = baseOptionUnderlyingService.codeIdMap();


        // 拉取全部   期权标的 - K线数据（实时行情）
        List<StockSnapshotKlineDTO> stockSnapshotKlineDTOS = TdxTqKlineAPI.pullAllOptionUnderlyingSnapshotKline();
        Map<String, StockSnapshotKlineDTO> stockCode_snapshotKline__Map = stockSnapshotKlineDTOS.stream()
                                                                                                .collect(Collectors.toMap(StockSnapshotKlineDTO::getStockCode, e -> e));


        // -------------------------------------------------------------------------------------------------------------


        codeIdMap.keySet().parallelStream().forEach(stockCode -> {
            Long stockId = codeIdMap.get(stockCode);
            int countVal = count.incrementAndGet();


            StockSnapshotKlineDTO snapshot__klineDTO = stockCode_snapshotKline__Map.get(stockCode);
            if (snapshot__klineDTO == null) {
                return;
            }


            try {
                fillOptionUnderlyingKline__lastDay(stockCode, stockId, snapshot__klineDTO.toKlineDTO());


                // ------------------------------------------- 计时（频率）   29ms/次   x 5500     ->     总耗时：161s


                long time = System.currentTimeMillis() - start[0];


                long r1 = time / countVal;
                long r2 = countVal * 1000 / time;
                String r3 = String.format("%s次 - %s", countVal, DateTimeUtil.format2Hms(time));


                // stockCode : 300154, stockId : 1630 , count : 5424 , r1 : 29ms/次 , r2 : 33次/s , r3 : 5424次 - 161s
                log.info("fillOptionUnderlyingKlineAll__lastDay - suc     >>>     stockCode : {}, stockId : {} , count : {} , suc : {} , err : {} , r1 : {}ms/次 , r2 : {}次/s , r3 : {}",
                         stockCode, stockId, countVal, suc_count.incrementAndGet(), err_count.get(), r1, r2, r3);


            } catch (Exception ex) {

                // 不要影响 其他正常个股
                log.error("fillOptionUnderlyingKlineAll__lastDay - err     >>>     stockCode : {}, stockId : {} , count : {} , suc : {} , err : {}",
                          stockCode, stockId, countVal, suc_count.get(), err_count.incrementAndGet(), ex);
            }
        });


        // -------------------------------------------------------------------------------------------------------------


        initDataService.deleteDiskCache();
    }

    /**
     * 期权标的行情 拉取 -> DB
     *
     * @param optionUnderlyingCode
     * @param optionUnderlyingId
     */
    private void fillOptionUnderlyingKline(String optionUnderlyingCode, Long optionUnderlyingId) {


        // --------------------- ID
        optionUnderlyingId = optionUnderlyingId == null ? baseOptionUnderlyingService.getIdByCode(optionUnderlyingCode) : optionUnderlyingId;


        // ---------------------  拉取数据     ->     通达信-本地读取   /   通达信 TQ


        // 通达信   本地读取   ->   不复权（期权回测 -> 必须用 不复权）
        // 首个ETF期权（2015-2-9   上证50ETF华夏）
        LocalDate ouKline__startDate = LocalDate.of(2015, 1, 1);
        List<String> klines = klinesFromTdx(optionUnderlyingCode, UpdateTypeEnum.HIS, DividendTypeEnum.NONE, ouKline__startDate);


        // -------------------------------------------------------------------------------------------------------------


        // --------------------- entity -> 实时行情

        if (CollectionUtils.isEmpty(klines)) {
            log.warn("fillOptionUnderlyingKline - 通达信 [klines] 为空     >>>     optionUnderlyingCode : {}", optionUnderlyingCode);
            return;
        }


        // 实时行情
        BaseOptionUnderlyingDO entity = convertOptionUnderlyingDO(optionUnderlyingId, optionUnderlyingCode, null, klines);


        // --------------------- DB
        baseOptionUnderlyingService.saveOrUpdate(entity);
    }


    @DistributedLock(value = 7200, autoRenew = true, renewInterval = 60, keyPrefix = OPTION_KLINE_WRITE__LOCK_KEY)
    @Override
    public void fillOptionKline(String optionCode) {
//        if (skipTdxOptionKline()) {
//            return;
//        }


        fillOptionKline(optionCode, null);
        log.info("fillOptionKline suc     >>>     optionCode : {}", optionCode);
    }


    /**
     * 期权行情已由 C237 日更接管时，跳过 TDX 覆盖写入（见 option.daily-update.disable-tdx-overwrite）
     */
    private boolean skipTdxOptionKline() {

        if (optionDailyUpdateProperties != null
                && optionDailyUpdateProperties.isEnabled()
                && optionDailyUpdateProperties.isDisableTdxOverwrite()) {

            log.warn("期权行情已由 C237 日更接管（option.daily-update.enabled=true），跳过 TDX 覆盖写入");
            return true;
        }

        return false;
    }


    /**
     * 期权行情 拉取 -> DB
     *
     * @param optionCode
     * @param optionId
     */
    private void fillOptionKline(String optionCode, Long optionId) {


        // --------------------- ID
        optionId = optionId == null ? baseOptionService.getIdByCode(optionCode) : optionId;


        // ---------------------  拉取数据     ->     通达信-本地读取   /   通达信 TQ


        // 通达信   本地读取
        List<String> klines = klinesFromTdx(optionCode, UpdateTypeEnum.HIS);


        // -------------------------------------------------------------------------------------------------------------


        // --------------------- entity -> 实时行情

        if (CollectionUtils.isEmpty(klines)) {
            log.warn("fillOptionKline - 通达信 [klines] 为空  ->  请 check 是否为 [过期合约]     >>>     optionCode : {}", optionCode);
            return;
        }


        // 实时行情
        BaseOptionDO entity = convertOptionDO(optionId, optionCode, null, klines);


        // --------------------- DB


        if (optionId != null) {
            entity.setId(optionId);
            baseOptionService.updateById(entity);
        } else {
            baseOptionService.saveOrUpdate(entity);
        }


        log.info("fillOptionKline suc     >>>     optionCode : {}", optionCode);
    }


    @TotalTime
    @DistributedLock(value = 7200, autoRenew = true, renewInterval = 60, keyPrefix = OPTION_KLINE_WRITE__LOCK_KEY)
    @Override
    public void fillOptionKlineAll() {
//        if (skipTdxOptionKline()) {
//            return;
//        }


        long[] start = {System.currentTimeMillis()};

        AtomicInteger count = new AtomicInteger(0);
        AtomicInteger suc_count = new AtomicInteger(0);
        AtomicInteger err_count = new AtomicInteger(0);


        // -------------------------------------------------------------------------------------------------------------


        // 检查 通达信 TQ 服务 是否正常
        checkTqServiceHealth();


        // del ALL   ->   ext_data（❌ 期权 -> 严禁 删除 历史kline   =>   [过期合约] -> 通达信 无历史kline数据 ）
        baseOptionService.delAllExtData();


        // -------------------------------------------------------------------------------------------------------------


        // insert ALL   ->   kline_ext_data


        Map<String, Long> codeIdMap = baseOptionService.codeIdMapNotExpired();


        codeIdMap.keySet().parallelStream().forEach((optionCode) -> {
            Long optionId = codeIdMap.get(optionCode);
            int countVal = count.incrementAndGet();


            try {
                fillOptionKline(optionCode, optionId);


                // ------------------------------------------- 计时（频率）   12ms/次   x 1386     ->     总耗时：17.1s


                long time = System.currentTimeMillis() - start[0];


                long r1 = time / countVal;
                long r2 = countVal * 1000L / time;
                String r3 = String.format("%s次 - %s", countVal, DateTimeUtil.format2Hms(time));


                // optionCode : 90007890, optionId : 894 , count : 1386 , suc : 1386 , err : 0 , r1 : 12ms/次 , r2 : 80次/s , r3 : 1386次 - 17.1s
                log.info("fillOptionKlineAll - suc     >>>     optionCode : {}, optionId : {} , count : {} , suc : {} , err : {} , r1 : {}ms/次 , r2 : {}次/s , r3 : {}",
                         optionCode, optionId, countVal, suc_count.incrementAndGet(), err_count.get(), r1, r2, r3);


            } catch (Exception ex) {
                log.error("fillOptionKlineAll - err     >>>     optionCode : {}, optionId : {} , count : {} , suc : {} , err : {}",
                          optionCode, optionId, countVal, suc_count.get(), err_count.incrementAndGet(), ex);
            }
        });


        initDataService.deleteDiskCache();
    }


    @TotalTime
    @DistributedLock(value = 7200, autoRenew = true, renewInterval = 60, keyPrefix = OPTION_KLINE_WRITE__LOCK_KEY)
    @Override
    public void fillOptionKlineAll__lastDay() {
//        if (skipTdxOptionKline()) {
//            return;
//        }


        long[] start = {System.currentTimeMillis()};

        AtomicInteger count = new AtomicInteger(0);
        AtomicInteger suc_count = new AtomicInteger(0);
        AtomicInteger err_count = new AtomicInteger(0);


        // -------------------------------------------------------------------------------------------------------------


        // 全量 期权   ->   codeIdMap
        Map<String, Long> codeIdMap = baseOptionService.codeIdMap();


        // 拉取全部   期权 - K线数据（实时行情）
        List<StockSnapshotKlineDTO> stockSnapshotKlineDTOS = TdxTqKlineAPI.pullAllOptionSnapshotKline();
        Map<String, StockSnapshotKlineDTO> stockCode_snapshotKline__Map = stockSnapshotKlineDTOS.stream()
                                                                                                .collect(Collectors.toMap(StockSnapshotKlineDTO::getStockCode, e -> e));


        // -------------------------------------------------------------------------------------------------------------


        codeIdMap.keySet().parallelStream().forEach(stockCode -> {
            Long stockId = codeIdMap.get(stockCode);
            int countVal = count.incrementAndGet();


            StockSnapshotKlineDTO snapshot__klineDTO = stockCode_snapshotKline__Map.get(stockCode);
            if (snapshot__klineDTO == null) {
                return;
            }


            try {
                fillOptionKline__lastDay(stockCode, stockId, snapshot__klineDTO.toKlineDTO());


                // ------------------------------------------- 计时（频率）   29ms/次   x 5500     ->     总耗时：161s


                long time = System.currentTimeMillis() - start[0];


                long r1 = time / countVal;
                long r2 = countVal * 1000 / time;
                String r3 = String.format("%s次 - %s", countVal, DateTimeUtil.format2Hms(time));


                // stockCode : 300154, stockId : 1630 , count : 5424 , r1 : 29ms/次 , r2 : 33次/s , r3 : 5424次 - 161s
                log.info("fillOptionKlineAll__lastDay - suc     >>>     stockCode : {}, stockId : {} , count : {} , suc : {} , err : {} , r1 : {}ms/次 , r2 : {}次/s , r3 : {}",
                         stockCode, stockId, countVal, suc_count.incrementAndGet(), err_count.get(), r1, r2, r3);


            } catch (Exception ex) {

                // 不要影响 其他正常个股
                log.error("fillOptionKlineAll__lastDay - err     >>>     stockCode : {}, stockId : {} , count : {} , suc : {} , err : {}",
                          stockCode, stockId, countVal, suc_count.get(), err_count.incrementAndGet(), ex);
            }
        });


        // -------------------------------------------------------------------------------------------------------------


        initDataService.deleteDiskCache();
    }


    @DistributedLock(value = 60, autoRenew = true, renewInterval = 10, keyPrefix = "importAll_check")
    @Override
    public Map<String, List<String>> importAll_check() {


        // 个股   ->   kline_extData 数据check
        Map<String, List<String>> stock___code_errInfoList__Map = check__Kline_ExtData___Stock();
        // 板块   ->   kline_extData 数据check
        Map<String, List<String>> block___code_errInfoList__Map = check__Kline_ExtData___Block();


        // 合并结果
        stock___code_errInfoList__Map.putAll(block___code_errInfoList__Map);
        return stock___code_errInfoList__Map;
    }


    /**
     * 个股 行情拉取 -> DB
     *
     * @param stockCode
     * @param stockId
     * @param snapshot__klineDTO
     */
    private void fillStockKline__lastDay(String stockCode, Long stockId, KlineDTO snapshot__klineDTO) {


        // 板块 - K线数据
        BaseStockDO db_entity = baseStockService.getByCodeAndUpdateType(stockCode, UpdateTypeEnum.N_DAY.type);
        List<KlineDTO> nd_klineDTOList = db_entity.getKlineDTOList();


        Assert.notEmpty(nd_klineDTOList, String.format("[%s] 的 nd_kline 数据为空", stockCode));


        // ----------------------------------------------------------


        KlineDTO last__nd_klineDTO = nd_klineDTOList.getLast();


        // 更新 K线数据
        if (snapshot__klineDTO.getDate().isAfter(last__nd_klineDTO.getDate())) {
            // 最新日期 不存在  ->  添加
            nd_klineDTOList.add(snapshot__klineDTO);
        } else if (snapshot__klineDTO.getDate().equals(last__nd_klineDTO.getDate())) {
            // 最新日期 已存在  ->  替换
            nd_klineDTOList.set(nd_klineDTOList.size() - 1, snapshot__klineDTO);
        }


        // ----------------------------------------------------------


        BaseStockDO entity = new BaseStockDO();
        entity.setCode(stockCode);


        // kline
        entity.setKlineNdStr(JSON.toJSONString(ConvertStockKline.dtoList2StrList(nd_klineDTOList)));


        // 昨日
        if (nd_klineDTOList.size() >= 2) {
            KlineDTO prev = nd_klineDTOList.get(nd_klineDTOList.size() - 2);
            entity.setPrevClose(NumUtil.double2Decimal(prev.getClose()));
        }


        // 板块 - 实时行情
        entity.setTradeDate(snapshot__klineDTO.getDate());
        entity.setOpen(NumUtil.double2Decimal(snapshot__klineDTO.getOpen()));
        entity.setHigh(NumUtil.double2Decimal(snapshot__klineDTO.getHigh()));
        entity.setLow(NumUtil.double2Decimal(snapshot__klineDTO.getLow()));
        entity.setClose(NumUtil.double2Decimal(snapshot__klineDTO.getClose()));
        entity.setVolume(snapshot__klineDTO.getVol());
        entity.setAmount(NumUtil.double2Decimal(snapshot__klineDTO.getAmo()));
        entity.setRangePct(NumUtil.double2Decimal(snapshot__klineDTO.getRangePct()));
        entity.setChangePct(NumUtil.double2Decimal(snapshot__klineDTO.getChangePct()));
        entity.setChangePrice(NumUtil.double2Decimal(snapshot__klineDTO.getChangePrice()));
        entity.setTurnoverPct(NumUtil.double2Decimal(snapshot__klineDTO.getTurnoverPct()));


        if (stockId != null) {
            entity.setId(stockId);
            baseStockService.updateById(entity);
        } else {
            stockId = baseStockService.getIdByCode(stockCode);
            entity.setId(stockId);

            baseStockService.saveOrUpdate(entity);
        }
    }

    /**
     * 期权标的 行情拉取 -> DB
     *
     * @param stockCode
     * @param stockId
     * @param snapshot__klineDTO
     */
    private void fillOptionUnderlyingKline__lastDay(String stockCode, Long stockId, KlineDTO snapshot__klineDTO) {


        // 期权标的 - K线数据
        BaseOptionUnderlyingDO db_entity = baseOptionUnderlyingService.getByCode(stockCode);
        List<KlineDTO> nd_klineDTOList = db_entity.getKlineDTOList();


        Assert.notEmpty(nd_klineDTOList, String.format("[%s] 的 nd_kline 数据为空", stockCode));


        // ----------------------------------------------------------


        KlineDTO last__nd_klineDTO = nd_klineDTOList.getLast();


        // 更新 K线数据
        if (snapshot__klineDTO.getDate().isAfter(last__nd_klineDTO.getDate())) {
            // 最新日期 不存在  ->  添加
            nd_klineDTOList.add(snapshot__klineDTO);
        } else if (snapshot__klineDTO.getDate().equals(last__nd_klineDTO.getDate())) {
            // 最新日期 已存在  ->  替换
            nd_klineDTOList.set(nd_klineDTOList.size() - 1, snapshot__klineDTO);
        }


        // ----------------------------------------------------------


        BaseOptionUnderlyingDO entity = new BaseOptionUnderlyingDO();
        entity.setCode(stockCode);


        // kline
        entity.setKlineHisStr(JSON.toJSONString(ConvertStockKline.dtoList2StrList(nd_klineDTOList)));


        // 昨日
        if (nd_klineDTOList.size() >= 2) {
            KlineDTO prev = nd_klineDTOList.get(nd_klineDTOList.size() - 2);
            entity.setPrevClose(NumUtil.double2Decimal(prev.getClose()));
        }


        // 板块 - 实时行情
        entity.setTradeDate(snapshot__klineDTO.getDate());
        entity.setOpen(NumUtil.double2Decimal(snapshot__klineDTO.getOpen()));
        entity.setHigh(NumUtil.double2Decimal(snapshot__klineDTO.getHigh()));
        entity.setLow(NumUtil.double2Decimal(snapshot__klineDTO.getLow()));
        entity.setClose(NumUtil.double2Decimal(snapshot__klineDTO.getClose()));
        entity.setVolume(snapshot__klineDTO.getVol());
        entity.setAmount(NumUtil.double2Decimal(snapshot__klineDTO.getAmo()));
        entity.setRangePct(NumUtil.double2Decimal(snapshot__klineDTO.getRangePct()));
        entity.setChangePct(NumUtil.double2Decimal(snapshot__klineDTO.getChangePct()));
        entity.setChangePrice(NumUtil.double2Decimal(snapshot__klineDTO.getChangePrice()));
        entity.setTurnoverPct(NumUtil.double2Decimal(snapshot__klineDTO.getTurnoverPct()));


        if (stockId != null) {
            entity.setId(stockId);
            baseOptionUnderlyingService.updateById(entity);
        } else {
            stockId = baseOptionUnderlyingService.getIdByCode(stockCode);
            entity.setId(stockId);

            baseOptionUnderlyingService.saveOrUpdate(entity);
        }
    }


    /**
     * 期权 行情拉取 -> DB
     *
     * @param stockCode
     * @param stockId
     * @param snapshot__klineDTO
     */
    private void fillOptionKline__lastDay(String stockCode, Long stockId, KlineDTO snapshot__klineDTO) {


        // 期权标的 - K线数据
        BaseOptionDO db_entity = baseOptionService.getByCode(stockCode);
        List<KlineDTO> nd_klineDTOList = db_entity.getKlineDTOList();


        Assert.notEmpty(nd_klineDTOList, String.format("[%s] 的 nd_kline 数据为空", stockCode));


        // ----------------------------------------------------------


        KlineDTO last__nd_klineDTO = nd_klineDTOList.getLast();


        // 更新 K线数据
        if (snapshot__klineDTO.getDate().isAfter(last__nd_klineDTO.getDate())) {
            // 最新日期 不存在  ->  添加
            nd_klineDTOList.add(snapshot__klineDTO);
        } else if (snapshot__klineDTO.getDate().equals(last__nd_klineDTO.getDate())) {
            // 最新日期 已存在  ->  替换
            nd_klineDTOList.set(nd_klineDTOList.size() - 1, snapshot__klineDTO);
        }


        // ----------------------------------------------------------


        BaseOptionDO entity = new BaseOptionDO();
        entity.setCode(stockCode);


        // kline
        entity.setKlineHisStr(JSON.toJSONString(ConvertStockKline.dtoList2StrList(nd_klineDTOList)));


        // 昨日
        if (nd_klineDTOList.size() >= 2) {
            KlineDTO prev = nd_klineDTOList.get(nd_klineDTOList.size() - 2);
            entity.setPrevClose(NumUtil.double2Decimal(prev.getClose()));
        }


        // 板块 - 实时行情
        entity.setTradeDate(snapshot__klineDTO.getDate());
        entity.setOpen(NumUtil.double2Decimal(snapshot__klineDTO.getOpen()));
        entity.setHigh(NumUtil.double2Decimal(snapshot__klineDTO.getHigh()));
        entity.setLow(NumUtil.double2Decimal(snapshot__klineDTO.getLow()));
        entity.setClose(NumUtil.double2Decimal(snapshot__klineDTO.getClose()));
        entity.setVolume(snapshot__klineDTO.getVol());
        entity.setAmount(NumUtil.double2Decimal(snapshot__klineDTO.getAmo()));
        entity.setRangePct(NumUtil.double2Decimal(snapshot__klineDTO.getRangePct()));
        entity.setChangePct(NumUtil.double2Decimal(snapshot__klineDTO.getChangePct()));
        entity.setChangePrice(NumUtil.double2Decimal(snapshot__klineDTO.getChangePrice()));
        entity.setTurnoverPct(NumUtil.double2Decimal(snapshot__klineDTO.getTurnoverPct()));


        if (stockId != null) {
            entity.setId(stockId);
            baseOptionService.updateById(entity);
        } else {
            stockId = baseOptionService.getIdByCode(stockCode);
            entity.setId(stockId);

            baseOptionService.saveOrUpdate(entity);
        }
    }


    /**
     * kline 更新
     *
     * @param codeIdMap
     * @param updateTypeEnum 历史更新 / 近N日更新
     */
    private void update__fillStockKlineAll(Map<String, Long> codeIdMap, UpdateTypeEnum updateTypeEnum) {
        long[] start = {System.currentTimeMillis()};

        AtomicInteger count = new AtomicInteger(0);
        AtomicInteger suc_count = new AtomicInteger(0);
        AtomicInteger err_count = new AtomicInteger(0);


        // -------------------------------------------------------------------------------------------------------------


        // 检查 通达信 TQ 服务 是否正常
        checkTqServiceHealth();


        // del ALL   ->   kline_ext_data（暂不需要删除 kline，kline更新 = DEL + INSERT）
        if (updateTypeEnum == UpdateTypeEnum.HIS) {
            baseStockService.delAllKlineExtData(KlineExtDataEnum.EXT_DATA);
        }


        // -------------------------------------------------------------------------------------------------------------


        // insert ALL   ->   kline_ext_data


        codeIdMap.keySet().parallelStream().forEach(stockCode -> {
            Long stockId = codeIdMap.get(stockCode);
            int countVal = count.incrementAndGet();


            try {
                fillStockKline(stockCode, stockId, updateTypeEnum);


                // ------------------------------------------- 计时（频率）   65ms/次   x 7171     ->     总耗时：7min 52s


                long time = System.currentTimeMillis() - start[0];


                long r1 = time / countVal;
                long r2 = countVal * 1000 / time;
                String r3 = String.format("%s次 - %s", countVal, DateTimeUtil.format2Hms(time));


                // stockCode : 300033, stockId : 1523 , count : 7171 , suc : 7144 , err : 27 , r1 : 65ms/次 , r2 : 15次/s , r3 : 7171次 - 7min 52s
                log.info("update__fillStockKlineAll - suc     >>>     stockCode : {}, stockId : {} , count : {} , suc : {} , err : {} , r1 : {}ms/次 , r2 : {}次/s , r3 : {}",
                         stockCode, stockId, countVal, suc_count.incrementAndGet(), err_count.get(), r1, r2, r3);


            } catch (Exception ex) {

                // 不要影响 其他正常个股
                log.error("update__fillStockKlineAll - err     >>>     stockCode : {}, stockId : {} , count : {} , suc : {} , err : {}",
                          stockCode, stockId, countVal, suc_count.get(), err_count.incrementAndGet(), ex);
            }
        });
    }


    private BaseBlockDO convertBlockDO(Long blockId,
                                       String blockName,
                                       List<String> klines,
                                       UpdateTypeEnum updateTypeEnum) {


        BaseBlockDO entity = new BaseBlockDO();
        entity.setId(blockId);
        entity.setName(blockName);


        // 实时行情   -   last kline
        KlineDTO lastKlineDTO = ConvertStockKline.kline2DTO(ListUtil.last(klines));


        // --------------------------------------------------------------------------------


        // K线数据
        entity.setKlineStr(klines, updateTypeEnum);


        // --------------------------------------------------------------------------------


        // 昨日
        if (klines.size() >= 2) {
            KlineDTO prevKlineDTO = ConvertStockKline.kline2DTO(klines.get(klines.size() - 2));
            entity.setPrevClose(of(prevKlineDTO.getClose()));
        }


        // 实时行情   -   last kline
        entity.setTradeDate(lastKlineDTO.getDate());

        entity.setOpen(of(lastKlineDTO.getOpen()));
        entity.setHigh(of(lastKlineDTO.getHigh()));
        entity.setLow(of(lastKlineDTO.getLow()));
        entity.setClose(of(lastKlineDTO.getClose()));

        entity.setVolume(lastKlineDTO.getVol());
        entity.setAmount(of(lastKlineDTO.getAmo()));

        entity.setRangePct(of(lastKlineDTO.getRangePct()));
        entity.setChangePct(of(lastKlineDTO.getChangePct()));
        entity.setChangePrice(of(lastKlineDTO.getChangePrice()));
        entity.setTurnoverPct(of(lastKlineDTO.getTurnoverPct()));


        return entity;
    }


    private BaseOptionUnderlyingDO convertOptionUnderlyingDO(Long optionUnderlyingId,
                                                             String optionUnderlyingCode,
                                                             String optionUnderlyingName,
                                                             List<String> klines) {


        BaseOptionUnderlyingDO entity = new BaseOptionUnderlyingDO();
        entity.setId(optionUnderlyingId);
        entity.setCode(optionUnderlyingCode);
        entity.setName(optionUnderlyingName);
        entity.setTdxMarketType(StockMarketEnum.getTdxMarketType(optionUnderlyingCode));


        // 期权标的类型
        StockTypeEnum stockTypeEnum = StockTypeEnum.getByStockCode(optionUnderlyingCode);
        if (stockTypeEnum != null) {
            entity.setType(stockTypeEnum.optionUnderlyingType);
        }


        // 期权合约乘数（ETF期权：10000；指数期权：100；）
        entity.setMultiplier(getMultiplier(stockTypeEnum));


        // --------------------------------------------------------------------------------


        // K线数据
        entity.setKlineHisStr(JSON.toJSONString(klines));


        // --------------------------------------------------------------------------------


        // 昨日
        if (klines.size() >= 2) {
            KlineDTO prevKlineDTO = ConvertStockKline.kline2DTO(klines.get(klines.size() - 2));
            entity.setPrevClose(of(prevKlineDTO.getClose()));
        }


        // --------------------------------------------------------------------------------


        // 实时行情   -   last kline
        KlineDTO lastKlineDTO = ConvertStockKline.kline2DTO(ListUtil.last(klines));


        // --------------------------------------------------------------------------------


        // 实时行情   -   last kline
        entity.setTradeDate(lastKlineDTO.getDate());

        entity.setOpen(of(lastKlineDTO.getOpen()));
        entity.setHigh(of(lastKlineDTO.getHigh()));
        entity.setLow(of(lastKlineDTO.getLow()));
        entity.setClose(of(lastKlineDTO.getClose()));

        entity.setVolume(lastKlineDTO.getVol());
        entity.setAmount(of(lastKlineDTO.getAmo()));

        entity.setRangePct(of(lastKlineDTO.getRangePct()));
        entity.setChangePct(of(lastKlineDTO.getChangePct()));
        entity.setChangePrice(of(lastKlineDTO.getChangePrice()));
        entity.setTurnoverPct(of(lastKlineDTO.getTurnoverPct()));


        return entity;

    }

    private BaseOptionDO convertOptionDO(Long optionId,
                                         String optionCode,
                                         String optionName,
                                         List<String> klines) {


        BaseOptionDO entity = new BaseOptionDO();
        entity.setId(optionId);
        entity.setCode(optionCode);
        entity.setName(optionName);
        entity.setTdxMarketType(StockMarketEnum.getTdxMarketType(optionCode));


        // --------------------------------------------------------------------------------


        // K线数据
        entity.setKlineHisStr(JSON.toJSONString(klines));


        // --------------------------------------------------------------------------------


        // 昨日
        if (klines.size() >= 2) {
            KlineDTO prevKlineDTO = ConvertStockKline.kline2DTO(klines.get(klines.size() - 2));
            entity.setPrevClose(of(prevKlineDTO.getClose()));
        }


        // --------------------------------------------------------------------------------


        // 实时行情   -   last kline
        KlineDTO lastKlineDTO = ConvertStockKline.kline2DTO(ListUtil.last(klines));


        // --------------------------------------------------------------------------------


        // -------------------------------------------------------------------------------------------------------------
        // ETF期权 合约信息     ->     均由 importOption（历史合约导入 init 配置文件） 一次性维护（不再变化）
        // -------------------------------------------------------------------------------------------------------------


//        // ETF 期权   ->   init 配置文件 一次性维护（不再变化）
//        // 指数期权   ->   klines 实时维护（无 init 配置文件   ->   只能 手动维护 [合约 到期日期]）   =>   新发现：get_stock_info 接口有返回 合约到期天数（J_jyl）
//        if (UnderlyingCodeConst.isIndexOption(optionCode)) {
//            entity.setStartDate(ConvertStockKline.kline2DTO(ListUtil.first(klines)).getDate());
//            entity.setEndDate(lastKlineDTO.getDate());
//        }


        // --------------------------------------------------------------------------------


        // 实时行情   -   last kline
        entity.setTradeDate(lastKlineDTO.getDate());

        entity.setOpen(of(lastKlineDTO.getOpen()));
        entity.setHigh(of(lastKlineDTO.getHigh()));
        entity.setLow(of(lastKlineDTO.getLow()));
        entity.setClose(of(lastKlineDTO.getClose()));

        entity.setVolume(lastKlineDTO.getVol());
        entity.setAmount(of(lastKlineDTO.getAmo()));

        entity.setRangePct(of(lastKlineDTO.getRangePct()));
        entity.setChangePct(of(lastKlineDTO.getChangePct()));
        entity.setChangePrice(of(lastKlineDTO.getChangePrice()));
        entity.setTurnoverPct(of(lastKlineDTO.getTurnoverPct()));


        return entity;
    }

    private BaseStockDO convertStockDO(Long stockId,
                                       String stockName,
                                       List<String> klines,
                                       UpdateTypeEnum updateTypeEnum) {


        BaseStockDO entity = new BaseStockDO();
        entity.setId(stockId);
        entity.setName(stockName);


        // 实时行情   -   last kline
        KlineDTO lastKlineDTO = ConvertStockKline.kline2DTO(ListUtil.last(klines));


        // --------------------------------------------------------------------------------


        // K线数据
        entity.setKlineStr(klines, updateTypeEnum);


        // --------------------------------------------------------------------------------


        // 昨日
        if (klines.size() >= 2) {
            KlineDTO prevKlineDTO = ConvertStockKline.kline2DTO(klines.get(klines.size() - 2));
            entity.setPrevClose(of(prevKlineDTO.getClose()));
        }


        // 实时行情   -   last kline
        entity.setTradeDate(lastKlineDTO.getDate());

        entity.setOpen(of(lastKlineDTO.getOpen()));
        entity.setHigh(of(lastKlineDTO.getHigh()));
        entity.setLow(of(lastKlineDTO.getLow()));
        entity.setClose(of(lastKlineDTO.getClose()));

        entity.setVolume(lastKlineDTO.getVol());
        entity.setAmount(of(lastKlineDTO.getAmo()));

        entity.setRangePct(of(lastKlineDTO.getRangePct()));
        entity.setChangePct(of(lastKlineDTO.getChangePct()));
        entity.setChangePrice(of(lastKlineDTO.getChangePrice()));
        entity.setTurnoverPct(of(lastKlineDTO.getTurnoverPct()));


        return entity;
    }


    /**
     * 个股行情 拉取 -> DB
     *
     * @param stockCode
     * @param stockId
     * @param updateTypeEnum
     */
    private void fillStockKline(String stockCode, Long stockId, UpdateTypeEnum updateTypeEnum) {


        // --------------------- ID


        stockId = stockId == null ? baseStockService.getIdByCode(stockCode) : stockId;
        Assert.notNull(stockId, "个股信息不存在：" + stockCode);


        // ---------------------  拉取数据     ->     通达信-本地读取   /   通达信 TQ


        // 通达信   本地读取
        List<String> klines = klinesFromTdx(stockCode, updateTypeEnum);


        // -------------------------------------------------------------------------------------------------------------


        // --------------------- entity -> 实时行情

        if (CollectionUtils.isEmpty(klines)) {
            return;
        }


        // 实时行情
        BaseStockDO entity = convertStockDO(stockId, null, klines, updateTypeEnum);


        // --------------------- DB
        baseStockService.updateById(entity);
    }


    private List<String> klinesFromTdx(String stockCode, UpdateTypeEnum updateTypeEnum) {
        // 前复权（默认）
        return klinesFromTdx(stockCode, updateTypeEnum, DividendTypeEnum.FRONT, null);
    }


    private List<String> klinesFromTdx(String stockCode,
                                       UpdateTypeEnum updateTypeEnum,
                                       DividendTypeEnum dividendTypeEnum,
                                       LocalDate startDate) {


        // 个股 - K线数据
        List<LdayParser.LdayDTO> ldayDTOList = LdayParser.parseByStockCode(stockCode, updateTypeEnum.days, dividendTypeEnum, startDate);


        // stockCode 是否   ->   期权/期权标的
        boolean is__option__optionUnderlying__flag = is__option__optionUnderlying(stockCode);
        // 期权类型
        StockTypeEnum stockTypeEnum = StockTypeEnum.getByStockCode(stockCode);


        // -------------------------------------------------------------------------------------------------------------


        List<String> klines = Lists.newArrayList();
        ldayDTOList.forEach(e -> {


            // 期权/期权标的 [TDX 无AMO]   ->   AMO 计算
            option__optionUnderlying__AMO(e, is__option__optionUnderlying__flag, stockTypeEnum);


            // -------------------------------------------------------------


            // 2025-05-13,21.06,21.97,20.89,21.45,8455131,18181107751.03,5.18,2.98,0.62,6.33
            // 日期,O,H,L,C,VOL,AMO,振幅,涨跌幅,涨跌额,换手率,流通股本,总股本

            // K线数据-JSON（[日期,O,H,L,C,VOL,AMO,振幅,涨跌幅,涨跌额,换手率,流通股本,总股本]）

            List<Object> kline = Lists.newArrayList(String.valueOf(e.getTradeDate()), e.getOpen(), e.getHigh(), e.getLow(), e.getClose(), e.getVol(), e.getAmount(),
                                                    e.getRangePct(), e.getChangePct(), e.getChangePrice(), e.getTurnoverPct(), e.getLtgb(), e.getZgb());


            String klineStr = kline.stream().map(obj -> obj != null ? obj.toString() : "").collect(Collectors.joining(","));
            klines.add(klineStr);
        });


        return klines;
    }


    /**
     * stockCode 是否   ->   期权/期权标的
     *
     * @param stockCode
     * @return
     */
    private boolean is__option__optionUnderlying(String stockCode) {
        return StockTypeEnum.isOption(stockCode) || StockTypeEnum.isOptionUnderlying(stockCode);
    }

    private void option__optionUnderlying__AMO(LdayParser.LdayDTO e,
                                               boolean is__option__optionUnderlying__flag,
                                               StockTypeEnum stockTypeEnum) {


        // 期权/期权标的 [TDX 无AMO]   ->   AMO 计算
        if (is__option__optionUnderlying__flag) {


            // 期权合约乘数（ETF期权：10000；指数期权：100；）
            int multiplier = getMultiplier(stockTypeEnum);

            // AVG_PRICE  =  (O + H + L + C) / 4
            BigDecimal avgPrice = e.getOpen().add(e.getHigh()).add(e.getLow()).add(e.getClose()).divide(BigDecimal.valueOf(4), 4, RoundingMode.HALF_UP);


            // AMO   =   AVG_PRICE x 合约乘数  x  VOL
            BigDecimal amount = avgPrice.multiply(BigDecimal.valueOf(multiplier)).multiply(BigDecimal.valueOf(e.getVol()));
            e.setAmount(amount);
        }
    }


    /**
     * 期权合约乘数（ETF期权：10000；指数期权：100；）
     *
     * @param stockTypeEnum 期权类型/期权标的类型
     * @return
     */
    public static int getMultiplier(StockTypeEnum stockTypeEnum) {
        // 期权合约乘数（ETF期权：10000；指数期权：100；）
        return stockTypeEnum == StockTypeEnum.ETF_OPTION || stockTypeEnum == StockTypeEnum.ETF ? 1_0000 :
                stockTypeEnum == StockTypeEnum.SIF_OPTION || stockTypeEnum == StockTypeEnum.SIF_OPTION_UNDERLYING ? 1_00 : 1_0000;
    }


    private BigDecimal of(Double val) {
        return NumUtil.double2Decimal(val);
    }


    // -----------------------------------------------------------------------------------------------------------------


    private Map<String, List<String>> check__Kline_ExtData___Stock() {


        Map<String, List<String>> code_errInfoList__Map = Maps.newConcurrentMap();


        // 全量股票   kline_extData 数据
        List<BaseStockDO> baseStockDOList = baseStockService.listAllKline(UpdateTypeEnum.ALL_RANGE, null, true);


        // ---------------------------------------------------------


        baseStockDOList.parallelStream()
                       .forEach(entity -> {


                           String stockCode = entity.getCode();


                           String klineNdStr = entity.getKlineNdStr();
                           String klineHisStr = entity.getKlineHisStr();

                           String extDataNdStr = entity.getExtDataNdStr();
                           String extDataHisStr = entity.getExtDataHisStr();


                           // -------------------------


                           List<String> nd_klines = JSON.parseArray(klineNdStr, String.class);
                           List<String> his_klines = JSON.parseArray(klineHisStr, String.class);

                           List<String> nd_extDatas = JSON.parseArray(extDataNdStr, String.class);
                           List<String> his_extDatas = JSON.parseArray(extDataHisStr, String.class);


                           // ------------------------------------------------------------------------------------------


                           // kline size  =  ext_data size


                           if (ListUtil.size(nd_klines) != ListUtil.size(nd_extDatas)) {
                               String errInfo = String.format("nd size - err     >>>     stockCode : %s , kline size : %s , extData size : %s",
                                                              stockCode, ListUtil.size(nd_klines), ListUtil.size(nd_extDatas));

                               log.error(errInfo);
                               errInfoList(code_errInfoList__Map, stockCode, errInfo);
                           }


                           if (ListUtil.size(his_klines) != ListUtil.size(his_extDatas)) {
                               String errInfo = String.format("his size  -  err     >>>     stockCode : %s , kline size : %s , extData size : %s",
                                                              stockCode, ListUtil.size(his_klines), ListUtil.size(his_extDatas));

                               log.error(errInfo);
                               errInfoList(code_errInfoList__Map, stockCode, errInfo);
                           }


                           // ------------------------------------------------------------------------------------------


                           // KlineDTO field size  =  kline length


                           int KlineDTO_field__length = KlineDTO.class.getDeclaredFields().length;


                           if (CollectionUtils.isNotEmpty(nd_klines)) {
                               for (String kline : nd_klines) {

                                   String[] kline_arr = kline.split(",", -1);
                                   if (kline_arr.length != KlineDTO_field__length) {

                                       String errInfo = String.format("kline_nd - err     >>>     stockCode : %s , KlineDTO 字段 length : %s , kline_arr length : %s",
                                                                      stockCode, KlineDTO_field__length, kline_arr.length);

                                       log.error(errInfo);
                                       errInfoList(code_errInfoList__Map, stockCode, errInfo);
                                   }
                               }
                           }


                           if (CollectionUtils.isNotEmpty(his_klines)) {
                               for (String kline : his_klines) {

                                   String[] kline_arr = kline.split(",", -1);
                                   if (kline_arr.length != KlineDTO_field__length) {

                                       String errInfo = String.format("kline_his - err     >>>     stockCode : %s , KlineDTO 字段 length : %s , kline_arr length : %s",
                                                                      stockCode, KlineDTO_field__length, kline_arr.length);

                                       log.error(errInfo);
                                       errInfoList(code_errInfoList__Map, stockCode, errInfo);
                                   }
                               }
                           }


                           // ------------------------------------------------------------------------------------------


                           // ExtDataDTO field size  =  ext_data length


                           int extDataDTO_field__length = ExtDataDTO.class.getDeclaredFields().length;


                           if (CollectionUtils.isNotEmpty(nd_extDatas)) {
                               for (String extData_str : nd_extDatas) {

                                   String[] extData_arr = extData_str.split(",", -1);
                                   if (extData_arr.length != extDataDTO_field__length) {

                                       String errInfo = String.format("ext_data_nd - err     >>>     stockCode : %s , ExtDataDTO 字段 length : %s , extData_arr length : %s",
                                                                      stockCode, extDataDTO_field__length, extData_arr.length);

                                       log.error(errInfo);
                                       errInfoList(code_errInfoList__Map, stockCode, errInfo);
                                   }
                               }
                           }


                           if (CollectionUtils.isNotEmpty(his_extDatas)) {
                               for (String extData_str : his_extDatas) {

                                   String[] extData_arr = extData_str.split(",", -1);
                                   if (extData_arr.length != extDataDTO_field__length) {

                                       String errInfo = String.format("ext_data_his - err     >>>     stockCode : %s , ExtDataDTO 字段 length : %s , extData_arr length : %s",
                                                                      stockCode, extDataDTO_field__length, extData_arr.length);

                                       log.error(errInfo);
                                       errInfoList(code_errInfoList__Map, stockCode, errInfo);
                                   }
                               }
                           }
                       });


        return code_errInfoList__Map;
    }


    private Map<String, List<String>> check__Kline_ExtData___Block() {


        Map<String, List<String>> code_errInfoList__Map = Maps.newConcurrentMap();


        // 全量板块   kline_extData 数据
        List<BaseBlockDO> baseBlockDOList = baseBlockService.listAllKline(true);


        // ---------------------------------------------------------


        baseBlockDOList.parallelStream()
                       .forEach(entity -> {


                           String blockCode = entity.getCode();


                           String klineNdStr = entity.getKlineNdStr();
                           String klineHisStr = entity.getKlineHisStr();

                           String extDataNdStr = entity.getExtDataNdStr();
                           String extDataHisStr = entity.getExtDataHisStr();


                           // -------------------------


                           List<String> nd_klines = JSON.parseArray(klineNdStr, String.class);
                           List<String> his_klines = JSON.parseArray(klineHisStr, String.class);

                           List<String> nd_extDatas = JSON.parseArray(extDataNdStr, String.class);
                           List<String> his_extDatas = JSON.parseArray(extDataHisStr, String.class);


                           // ------------------------------------------------------------------------------------------


                           // kline size  =  ext_data size


                           boolean isRpsBlock = BlockTypeEnum.isRpsBlock(entity.getType());


                           if (isRpsBlock && ListUtil.size(nd_klines) != ListUtil.size(nd_extDatas)) {
                               String errInfo = String.format("nd size - err     >>>     blockCode : %s , kline size : %s , extData size : %s",
                                                              blockCode, ListUtil.size(nd_klines), ListUtil.size(nd_extDatas));

                               log.error(errInfo);
                               errInfoList(code_errInfoList__Map, blockCode, errInfo);
                           }


                           if (isRpsBlock && ListUtil.size(his_klines) != ListUtil.size(his_extDatas)) {
                               String errInfo = String.format("his size  -  err     >>>     blockCode : %s , kline size : %s , extData size : %s",
                                                              blockCode, ListUtil.size(his_klines), ListUtil.size(his_extDatas));

                               log.error(errInfo);
                               errInfoList(code_errInfoList__Map, blockCode, errInfo);
                           }


                           // ------------------------------------------------------------------------------------------


                           // KlineDTO field size  =  kline length


                           int KlineDTO_field__length = KlineDTO.class.getDeclaredFields().length;


                           if (CollectionUtils.isNotEmpty(nd_klines)) {
                               for (String kline : nd_klines) {

                                   String[] kline_arr = kline.split(",", -1);
                                   if (kline_arr.length != KlineDTO_field__length) {

                                       String errInfo = String.format("kline_nd - err     >>>     blockCode : %s , KlineDTO 字段 length : %s , kline_arr length : %s",
                                                                      blockCode, KlineDTO_field__length, kline_arr.length);

                                       log.error(errInfo);
                                       errInfoList(code_errInfoList__Map, blockCode, errInfo);
                                   }
                               }
                           }


                           if (CollectionUtils.isNotEmpty(his_klines)) {
                               for (String kline : his_klines) {

                                   String[] kline_arr = kline.split(",", -1);
                                   if (kline_arr.length != KlineDTO_field__length) {

                                       String errInfo = String.format("kline_his - err     >>>     blockCode : %s , KlineDTO 字段 length : %s , kline_arr length : %s",
                                                                      blockCode, KlineDTO_field__length, kline_arr.length);

                                       log.error(errInfo);
                                       errInfoList(code_errInfoList__Map, blockCode, errInfo);
                                   }
                               }
                           }


                           // ------------------------------------------------------------------------------------------


                           // ExtDataDTO field size  =  ext_data length


                           int extDataDTO_field__length = ExtDataDTO.class.getDeclaredFields().length;


                           if (CollectionUtils.isNotEmpty(nd_extDatas)) {
                               for (String extData_str : nd_extDatas) {

                                   String[] extData_arr = extData_str.split(",", -1);
                                   if (extData_arr.length != extDataDTO_field__length) {

                                       String errInfo = String.format("ext_data_nd - err     >>>     blockCode : %s , ExtDataDTO 字段 length : %s , extData_arr length : %s",
                                                                      blockCode, extDataDTO_field__length, extData_arr.length);

                                       log.error(errInfo);
                                       errInfoList(code_errInfoList__Map, blockCode, errInfo);
                                   }
                               }
                           }


                           if (CollectionUtils.isNotEmpty(his_extDatas)) {
                               for (String extData_str : his_extDatas) {

                                   String[] extData_arr = extData_str.split(",", -1);
                                   if (extData_arr.length != extDataDTO_field__length) {

                                       String errInfo = String.format("ext_data_his - err     >>>     blockCode : %s , ExtDataDTO 字段 length : %s , extData_arr length : %s",
                                                                      blockCode, extDataDTO_field__length, extData_arr.length);

                                       log.error(errInfo);
                                       errInfoList(code_errInfoList__Map, blockCode, errInfo);
                                   }
                               }
                           }
                       });


        return code_errInfoList__Map;
    }


    private void errInfoList(Map<String, List<String>> code_errInfoList__Map, String code, String errInfo) {
        code_errInfoList__Map.computeIfAbsent(code, k -> Lists.newArrayList()).add(errInfo);
    }


    private void checkTqServiceHealth() {
        // 检查 通达信 TQ 服务 是否正常
        TdxTqAPI.checkTqServiceHealth();
    }


}
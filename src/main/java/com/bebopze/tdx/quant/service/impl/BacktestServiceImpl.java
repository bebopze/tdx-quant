package com.bebopze.tdx.quant.service.impl;

import com.bebopze.tdx.quant.common.cache.BacktestCache;
import com.bebopze.tdx.quant.common.constant.ThreadPoolType;
import com.bebopze.tdx.quant.common.constant.TopBlockStrategyEnum;
import com.bebopze.tdx.quant.common.domain.dto.analysis.TopCountDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtAnalysisDTO;
import com.alibaba.fastjson2.JSONObject;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtCompareDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtFactorStatDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtStatisticsSummaryDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtTaskStatisticsDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.MaxDrawdownPctDTO;
import com.bebopze.tdx.quant.common.util.DateTimeUtil;
import com.bebopze.tdx.quant.common.util.NumUtil;
import com.bebopze.tdx.quant.common.util.ParallelCalcUtil;
import com.bebopze.tdx.quant.dal.entity.BtDailyReturnDO;
import com.bebopze.tdx.quant.dal.entity.BtPositionRecordDO;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.dal.entity.BtTradeRecordDO;
import com.bebopze.tdx.quant.dal.service.IBtDailyReturnService;
import com.bebopze.tdx.quant.dal.service.IBtPositionRecordService;
import com.bebopze.tdx.quant.dal.service.IBtTaskService;
import com.bebopze.tdx.quant.dal.service.IBtTradeRecordService;
import com.bebopze.tdx.quant.parser.check.TdxFunCheck;
import com.bebopze.tdx.quant.service.BacktestService;
import com.bebopze.tdx.quant.service.DataAnalysisService;
import com.bebopze.tdx.quant.strategy.backtest.BacktestStrategy;
import com.bebopze.tdx.quant.strategy.buy.BuyStrategy__ConCombiner;
import com.bebopze.tdx.quant.strategy.buy.QuantConditionCombiner;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.lang.reflect.Field;
import java.math.RoundingMode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;


/**
 * 策略 - 回测
 *
 * @author: bebopze
 * @date: 2025/5/20
 */
@Slf4j
@Service
public class BacktestServiceImpl implements BacktestService {


    @Autowired
    private BacktestStrategy backTestStrategy;

    @Autowired
    private IBtTaskService btTaskService;

    @Autowired
    private IBtTradeRecordService btTradeRecordService;

    @Autowired
    private IBtPositionRecordService btPositionRecordService;

    @Autowired
    private IBtDailyReturnService btDailyReturnService;

    @Autowired
    private DataAnalysisService dataAnalysisService;


    @Override
    public void execBacktest(LocalDate startDate, LocalDate endDate, boolean resume, Integer batchNo,
                             BtCompareDTO btCompareDTO) {


        Assert.notNull(startDate, "[开始日期]不能为空");
        Assert.notNull(endDate, "[结束日期]不能为空");
        Assert.isTrue(!startDate.isAfter(endDate), String.format("开始日期[%s] 不能晚于 结束日期[%s]", startDate, endDate));


        // -------------------------------------------------------------------------------------------------------------


        List<Set<String>> buy_conCombinerSet = BuyStrategy__ConCombiner.generateCombinations(3);     // 7029
        List<Set<String>> buy_conCombinerList = QuantConditionCombiner.generateCombinationsNew(2);   // 98302
        // 涨停策略（打板）
        if (btCompareDTO.ztFlag_true()) {
//            buy_conCombinerSet = BuyStrategy__ConCombiner_ZT.generateCombinations(2);   // 1482
//            buy_conCombinerSet = QuantConditionCombiner.generateCombinationsNew(2);     // 98302
        }


//        List<List<String>> buy_conCombinerList = Lists.newArrayList();
//        buy_conCombinerList.add(Lists.newArrayList("N100日新高", "月多", "RPS红"));


//         List<List<String>> sell_conCombinerList = SellStrategy__ConCombiner.generateCombinations();


        // -------------------------------------------------------------------------------------------------------------


        // ETF B策略  ->  固定：主线ETF
        List<Set<String>> ETF_buyConList = Lists.newArrayList();
        ETF_buyConList.add(Sets.newHashSet("主线ETF"));

        buy_conCombinerSet = btCompareDTO.getBuyStrategyKey().equals("ETF") ? ETF_buyConList : buy_conCombinerSet;


        // -------------------------------------------------------------------------------------------------------------


        // Sell策略 ： 暂时固定
        // List<String> sellConList = Lists.newArrayList("月空_MA20空", "SSF空", "高位爆量上影大阴", "C_SSF_偏离率>25%");
        Set<String> sellConSet = new HashSet<>(Lists.newArrayList("个股S", "板块S", "主线S"));


        // 主线策略
        // TopBlockStrategyEnum topBlockStrategyEnum = TopBlockStrategyEnum.LV2;


        // -------------------------------------------------------------------------------------------------------------


        Set<String> finishSet = Sets.newHashSet();


        // 中断 -> 恢复执行
        BtTaskDO batchNoEntity = filterFinishTaskList(startDate, endDate, resume, batchNo, finishSet, btCompareDTO);


        // -------------------------------------------------------------------------------------------------------------


        // ----------------------------------------------


        int chunkYear = btCompareDTO.getChunkYear();
        Assert.isTrue(chunkYear > 0, String.format("chunkYear=[%s] 必须大于0", chunkYear));


        LocalDate chunkStartDate = startDate;
        LocalDate chunkEndDate = DateTimeUtil.min(chunkStartDate.plusYears(chunkYear), endDate);


        // 是否首次flag（首次 -> 创建task + exec；  非首次 -> 更新task）
        Long taskId = null;


        // ----------------------------------------------


        // 分批执行（内存爆炸   ->   Cache优化）
        while (chunkStartDate.isBefore(endDate)) {


            // ---------------------------------------------------------------------------------------------------------


            // 首次
            if (taskId == null) {


                // 将嵌套循环改为平铺的任务列表
                List<Callable<Long>> taskList = createTaskList(buy_conCombinerSet, sellConSet, batchNoEntity, finishSet, btCompareDTO, chunkStartDate, chunkEndDate);


                // 并行执行所有任务（且等待 所有任务 全部执行完毕）
                List<Long> taskIdList = ParallelCalcUtil.map(taskList,
                                                             Callable::call,  // 直接执行 Callable
                                                             ThreadPoolType.BACKTEST
                );


                // 获取任意 taskId   ->   用于 后续获取 batchNo
                taskId = taskIdList.getFirst();


            } else {


                // 后续 全部走 更新逻辑（按 批次号）
                BtTaskDO taskDO = btTaskService.getById(taskId);
                execBacktestUpdate(taskDO.getBatchNo(), null, chunkStartDate, chunkEndDate);
            }


            // ---------------------------------------------------------------------------------------------------------


            // 更新 下个批次 startDate、endDate
            chunkStartDate = chunkEndDate;
            chunkEndDate = DateTimeUtil.min(chunkStartDate.plusYears(chunkYear), endDate);
        }
    }


    @Override
    public void execBacktestUpdate(Integer batchNo, List<Long> taskIdList, LocalDate startDate, LocalDate endDate) {
        taskIdList = taskIdList == null ? Lists.newArrayList() : taskIdList;


        checkAndGetTaskIdList(batchNo, taskIdList, startDate, endDate);


        ParallelCalcUtil.forEach(taskIdList,


                                 taskId -> {
                                     // long start = System.currentTimeMillis();


                                     backTestStrategy.backtest_update(taskId, startDate, endDate);


                                     // progressLog(finalBatchNo, current.incrementAndGet(), total, start);
                                 },


                                 // ThreadPoolType.CPU_INTENSIVE);
                                 ThreadPoolType.IO_INTENSIVE);
    }


    @Override
    public void backtest2(TopBlockStrategyEnum topBlockStrategyEnum,
                          Set<String> buyConSet,
                          Set<String> sellConSet,
                          LocalDate startDate,
                          LocalDate endDate,
                          boolean resume,
                          Integer batchNo,
                          BtCompareDTO btCompareDTO) {


        Assert.notNull(startDate, "[开始日期]不能为空");
        Assert.notNull(endDate, "[结束日期]不能为空");
        Assert.isTrue(!startDate.isAfter(endDate), String.format("开始日期[%s] 不能晚于 结束日期[%s]", startDate, endDate));


        // -------------------------------------------------------------------------------------------------------------


        // Sell策略 ： 暂时固定
        // List<String> sellConList = Lists.newArrayList("月空_MA20空", "SSF空", "高位爆量上影大阴", "C_SSF_偏离率>25%");
        // sellConSet = Sets.newHashSet("个股S", "板块S", "主线S");


        // -------------------------------------------------------------------------------------------------------------


        // /exec2 的 batchNo 直接透传给 bt_task；为空时会落库为 NULL，导致 V1 批次历史不可见。（默认：0）
        batchNo = batchNo == null ? 0 : batchNo;


        // -------------------------------------------------------------------------------------------------------------


        // ----------------------------------------------


        int chunkYear = btCompareDTO.getChunkYear();
        Assert.isTrue(chunkYear > 0, String.format("chunkYear=[%s] 必须大于0", chunkYear));


        LocalDate chunkStartDate = startDate;
        LocalDate chunkEndDate = DateTimeUtil.min(chunkStartDate.plusYears(chunkYear), endDate);


        // 是否首次flag（首次 -> 创建task + exec；  非首次 -> 更新task）
        Long taskId = null;


        // ----------------------------------------------


        // 分批执行（内存爆炸   ->   Cache优化）
        while (chunkStartDate.isBefore(endDate)) {


            // ---------------------------------------------------------------------------------------------------------


            // 首次
            if (taskId == null) {


                taskId = backTestStrategy.backtest(batchNo, topBlockStrategyEnum, buyConSet, sellConSet, chunkStartDate, chunkEndDate, btCompareDTO);


            } else {


                // 后续 全部走 更新逻辑（按 taskId）
                // execBacktestUpdate(null, Lists.newArrayList(taskId), chunkStartDate, chunkEndDate);
                backTestStrategy.backtest_update(taskId, chunkStartDate, chunkEndDate);
            }


            // ---------------------------------------------------------------------------------------------------------


            // 更新 下个批次 startDate、endDate
            chunkStartDate = chunkEndDate;
            chunkEndDate = DateTimeUtil.min(chunkStartDate.plusYears(chunkYear), endDate);
        }
    }


    @Override
    public Long backtestTrade(TopBlockStrategyEnum topBlockStrategyEnum,
                              LocalDate startDate,
                              LocalDate endDate,
                              boolean resume,
                              Integer batchNo,
                              BtCompareDTO btCompareDTO) {


        // B/S策略
        Set<String> buyConSet = Sets.newHashSet("N100日新高", "月多");
        Set<String> sellConSet = Sets.newHashSet("个股S", "板块S", "主线S");


        // -------------------------------------------------------------------------------------------------------------

        resume = false;
        batchNo = 0;

        // -----------------------------------------------------------------------------


        return backTestStrategy.backtest(batchNo, topBlockStrategyEnum, buyConSet, sellConSet, startDate, endDate, btCompareDTO);
    }


    /**
     * 中断 -> 恢复执行          =>          过滤 已[finish]   ->   继续执行 未完成（del -> 未完成）/未进行 buyConList
     *
     * @param startDate
     * @param endDate
     * @param resume
     * @param batchNo
     * @param finishSet
     * @param btCompareDTO
     * @return
     */
    private BtTaskDO filterFinishTaskList(LocalDate startDate,
                                          LocalDate endDate,
                                          boolean resume,
                                          Integer batchNo,
                                          Set<String> finishSet,
                                          BtCompareDTO btCompareDTO) {


        // 任务批次号 - last
        BtTaskDO lastBatchNoEntity = btTaskService.getLastBatchNoEntity();
        if (resume && lastBatchNoEntity == null) {
            throw new IllegalStateException("暂无可恢复的期权/股票回测任务批次，请先以 resume=[false] 新建批次");
        }


        // 首次执行时 bt_task 为空，lastBatchNoEntity 为 null
        int lastBatchNo = lastBatchNoEntity == null ? 0 : lastBatchNoEntity.getBatchNo();


        if (lastBatchNoEntity != null) {
            batchNo = batchNo == null ? lastBatchNo : batchNo;
            Assert.isTrue(batchNo <= lastBatchNo, String.format(" [任务批次号=%s]非法，当前[最大任务批次号=%s]", batchNo, lastBatchNo));
        }


        // -------------------------------------------------------------------------------------------------------------


        // 中断恢复
        if (!resume) {

            // 重新开一局
            BtTaskDO new_batchNoEntity = new BtTaskDO();

            new_batchNoEntity.setBatchNo(lastBatchNo + 1);
            new_batchNoEntity.setStockType(btCompareDTO.getBtStockType());
            new_batchNoEntity.setStatus(1);
            new_batchNoEntity.setStartDate(startDate);
            new_batchNoEntity.setEndDate(endDate);

            return new_batchNoEntity;
        }


        // -------------------------------------------------------------------------------------------------------------


        BtTaskDO batchNoEntity = btTaskService.getBatchNoEntityByBatchNo(batchNo);
        Assert.notNull(batchNoEntity, String.format(" [任务批次号=%s]不存在，当前[最大任务批次号=%s]", batchNo, lastBatchNo));


        // -------------------------------------------------------------------------------------------------------------


        // finish list
        List<BtTaskDO> finishTaskList = btTaskService.listByBatchNoAndStatus(batchNo, 2);


        finishTaskList.forEach(e -> {
            String key = getKey(e.getBatchNo(), e.getTopBlockStrategy(), Sets.newHashSet(e.getBuyStrategy().split(",")), Sets.newHashSet(e.getSellStrategy().split(",")));
            finishSet.add(key);
        });


        // -------------------------------------------------------------------------------------------------------------


        // -------------------------- 3-待更新至 最新交易日；


        // finishTask     =>     endDate  <  last_tradeDate       ->     接着更新至 最新一个 交易日
        LocalDate last_tradeDate = LocalDate.now();// 直接用 now   ->   最后一个 交易日  即可（后续会 自动校正 至真实 last_tradeDate）


        finishTaskList.forEach(e -> {

            if (e.getEndDate().isBefore(last_tradeDate)) {

                // end_date + 1   ~   last_tradeDate
                e.setStartDate2(e.getEndDate().plusDays(1));
                e.setEndDate2(last_tradeDate);

                // 3-待更新至 最新交易日；
                e.setStatus(3);
            }
        });


        // TODO   支持 刷新  指定时间段内的 回测数据

        // 1、del   ->   指定时间段   回测数据
        // 2、重置   ->   date2   +   status=3


        // -------------------------------------------------------------------------------------------------------------


        // -------------------------- 1-进行中（DEL -> 新开任务）


        // DEL errTask
        // TODO   TEST
        // int count = btTaskService.delErrTaskByBatchNo(batchNo);


        return batchNoEntity;
    }


    private String getKey(Integer batchNo,
                          String topBlockStrategyEnumDesc,
                          Set<String> buyConSet,
                          Set<String> sellConSet) {

        return batchNo + "|" + topBlockStrategyEnumDesc + "|" + buyConSet + "|" + sellConSet;
    }


    private List<Callable<Long>> createTaskList(List<Set<String>> buy_conCombinerSet,
                                                Set<String> sellConSet,
                                                BtTaskDO batchNoEntity,
                                                Set<String> finishSet,
                                                BtCompareDTO btCompareDTO,
                                                LocalDate startDate,
                                                LocalDate endDate) {


        // -------------------------------------------------------------------------------------------------------------


        // 同一批次  ->  日期一致性
        LocalDate finalStartDate = startDate;
        LocalDate finalEndDate = endDate;

        Integer finalBatchNo = batchNoEntity.getBatchNo();


        // -------------------------------------------------------------------------------------------------------------


        AtomicInteger current = new AtomicInteger();
        int total = buy_conCombinerSet.size();


        List<Callable<Long>> tasks = Lists.newArrayList();


        buy_conCombinerSet.forEach(buyConSet -> {

            Arrays.stream(TopBlockStrategyEnum.values())
                  // 暂无 LV1 主线策略
                  .filter(e -> !e.equals(TopBlockStrategyEnum.LV1))
                  .filter(e -> e.equals(TopBlockStrategyEnum.LV3))
                  .filter(e -> !finishSet.contains(getKey(finalBatchNo, e.getDesc(), buyConSet, sellConSet)))
                  .forEach(topBlockStrategyEnum -> {


                      Callable<Long> task = () -> {
                          long start = System.currentTimeMillis();

                          Long taskId = backTestStrategy.backtest(finalBatchNo, topBlockStrategyEnum, buyConSet, sellConSet, finalStartDate, finalEndDate, btCompareDTO);

                          progressLog(finalBatchNo, current.incrementAndGet(), total, start);


                          return taskId;
                      };


                      tasks.add(task);
                  });
        });


        log.info("createTaskList     >>>     size : {}", tasks.size());


        return tasks;
    }


    private void progressLog(Integer batchNo, int current, int total, long start) {
        String msg = "Completed " + current + "/" + total + " chunks     耗时：" + DateTimeUtil.formatNow2Hms(start);
        log.info("📊 [批次号={}] 进度: {}/{} {}% | {}", batchNo, current, total, NumUtil.of(current * 100.0 / total), msg);
    }


    private void checkAndGetTaskIdList(Integer batchNo, List<Long> taskIdList, LocalDate startDate, LocalDate endDate) {
        Assert.isTrue(!startDate.isAfter(LocalDate.now()), String.format("开始日期=[%s]不能大于今日", startDate));
        Assert.isTrue(!startDate.isAfter(endDate), String.format("开始日期=[%s]不能大于结束日期=[%s]", startDate, endDate));


        if (null != batchNo) {

            List<Long> batchNo_taskIdList = btTaskService.listIdByBatchNoAndStatus(batchNo, null);
            Assert.notEmpty(batchNo_taskIdList, String.format("[任务批次号=%s]不存在", batchNo));

            taskIdList.clear();
            taskIdList.addAll(batchNo_taskIdList);

        } else {
            Assert.notEmpty(taskIdList, "taskIdList不能为空");
        }
    }


    @Override
    public void checkBacktest(Long taskId) {

        // task
        BtTaskDO taskDO = btTaskService.getById(taskId);
        Assert.notNull(taskDO, String.format("task不存在：%s", taskId));


        // cache
        BacktestCache data = backTestStrategy.getInitDataService().initData(taskDO.getStartDate(), taskDO.getEndDate(), null, false);


        // date
        LocalDate tradeDate = taskDO.getStartDate().minusDays(1);
        LocalDate endDate = DateTimeUtil.min(taskDO.getEndDate(), data.endTradeDate());


        // ---------------------------------------------------------


        while (tradeDate.isBefore(endDate)) {

            LocalDate prevTradeDate = tradeDate;
            tradeDate = backTestStrategy.tradeDateIncr(tradeDate);


            try {
                // 每日 - 回测（B/S）  check
                execCheckBacktestDaily(prevTradeDate, tradeDate, taskDO);
            } catch (Exception e) {
                log.error("execCheckBacktestDaily     >>>     taskId : {} , tradeDate : {} , exMsg : {}", taskDO.getId(), tradeDate, e.getMessage(), e);
            }
        }


    }

    @Override
    public List<BtTaskDO> listTask(Long taskId,
                                   List<Integer> batchNoList,
                                   Integer favoriteFlag,
                                   LocalDateTime startCreateTime,
                                   LocalDateTime endCreateTime,
                                   String sortBy,
                                   String sortDir) {

        List<BtTaskDO> rows = new ArrayList<>(btTaskService.listByTaskId(taskId, batchNoList, favoriteFlag,
                                                                         startCreateTime, endCreateTime));
        rows.sort(taskComparator(sortBy, sortDir));
        return rows;
    }


    @Override
    public BtTaskStatisticsDTO statisticsTask(Long taskId,
                                              List<Integer> batchNoList,
                                              Integer favoriteFlag,
                                              LocalDateTime startCreateTime,
                                              LocalDateTime endCreateTime,
                                              Integer topN,
                                              String sortBy,
                                              String sortDir) {

        int limit = topN == null ? 30 : Math.max(1, Math.min(500, topN));
        String actualSortBy = StringUtils.isBlank(sortBy) ? "finalNav" : sortBy.trim();
        String actualSortDir = "asc".equalsIgnoreCase(sortDir) ? "asc" : "desc";

        List<BtTaskDO> all = Lists.newArrayList(btTaskService.listByTaskId(taskId, batchNoList, favoriteFlag, startCreateTime, endCreateTime));
        all.sort(taskComparator(actualSortBy, actualSortDir));
        List<BtTaskDO> top = all.size() > limit ? Lists.newArrayList(all.subList(0, limit)) : all;

        BtTaskStatisticsDTO result = new BtTaskStatisticsDTO();
        result.setTaskId(taskId);
        result.setBatchNoList(batchNoList == null ? List.of() : Lists.newArrayList(batchNoList));
        result.setFavoriteFlag(favoriteFlag);
        result.setStartCreateTime(startCreateTime);
        result.setEndCreateTime(endCreateTime);
        result.setMatchedCount(all.size());
        result.setTopN(limit);
        result.setSampledCount(top.size());
        result.setSortBy(actualSortBy);
        result.setSortDir(actualSortDir);
        result.setSummary(summary(top));
        result.setTasks(top);
        result.setFactorStats(factorStats(top));
        return result;
    }

    private static Comparator<BtTaskDO> taskComparator(String sortBy, String sortDir) {
        String field = StringUtils.isBlank(sortBy) ? "finalNav" : sortBy.trim();
        boolean desc = !"asc".equalsIgnoreCase(sortDir);
        return (a, b) -> {
            Object va = taskSortValue(a, field);
            Object vb = taskSortValue(b, field);
            int cmp = compareValue(va, vb);
            if (cmp != 0) return desc ? -cmp : cmp;
            return Comparator.comparing(BtTaskDO::getId, Comparator.nullsLast(Long::compareTo))
                             .compare(a, b);
        };
    }

    private static Object taskSortValue(BtTaskDO task, String key) {
        String field = key;
        if (field.startsWith("extDataJson.")) {
            field = field.substring("extDataJson.".length());
        } else if (field.startsWith("extData.")) {
            field = field.substring("extData.".length());
        } else {
            try {
                Field f = BtTaskDO.class.getDeclaredField(field);
                f.setAccessible(true);
                return f.get(task);
            } catch (Exception ignore) {
                // extDataJson 内字段
            }
        }
        try {
            // 统一走轻量的扁平 extDataJson（btCompareDTO + V2/V3 legacy meta），
            // 不再解析包含完整 Backup 的巨量 ext_data。
            JSONObject ext = task.getExtDataJson();
            return ext == null ? null : ext.get(field);
        } catch (Exception e) {
            return null;
        }
    }

    private static int compareValue(Object a, Object b) {
        if (a == null && b == null) return 0;
        if (a == null) return 1;  // null 永远放最后
        if (b == null) return -1;
        if (a instanceof Number || b instanceof Number) {
            BigDecimal ba = toBigDecimal(a);
            BigDecimal bb = toBigDecimal(b);
            if (ba != null && bb != null) return ba.compareTo(bb);
        }
        if (a instanceof Comparable<?> && a.getClass().isInstance(b)) {
            @SuppressWarnings("unchecked")
            Comparable<Object> ca = (Comparable<Object>) a;
            return ca.compareTo(b);
        }
        return String.valueOf(a).compareTo(String.valueOf(b));
    }

    private static BigDecimal toBigDecimal(Object v) {
        if (v == null) return null;
        try {
            return new BigDecimal(String.valueOf(v));
        } catch (Exception e) {
            return null;
        }
    }

    private static BtStatisticsSummaryDTO summary(List<BtTaskDO> tasks) {
        BtStatisticsSummaryDTO s = new BtStatisticsSummaryDTO();
        s.setAvgFinalNav(avg(tasks, BtTaskDO::getFinalNav));
        s.setMaxFinalNav(max(tasks, BtTaskDO::getFinalNav));
        s.setMinFinalNav(min(tasks, BtTaskDO::getFinalNav));
        s.setAvgTotalReturnPct(avg(tasks, BtTaskDO::getTotalReturnPct));
        s.setAvgAnnualReturnPct(avg(tasks, BtTaskDO::getAnnualReturnPct));
        s.setAvgWinPct(avg(tasks, BtTaskDO::getWinPct));
        s.setAvgMaxDrawdownPct(avg(tasks, BtTaskDO::getMaxDrawdownPct));
        s.setAvgSharpeRatio(avg(tasks, BtTaskDO::getSharpeRatio));
        return s;
    }

    private static BigDecimal avg(List<BtTaskDO> tasks, java.util.function.Function<BtTaskDO, BigDecimal> getter) {
        BigDecimal sum = BigDecimal.ZERO;
        int n = 0;
        for (BtTaskDO t : tasks) {
            BigDecimal v = getter.apply(t);
            if (v != null) {
                sum = sum.add(v);
                n++;
            }
        }
        return n == 0 ? null : sum.divide(BigDecimal.valueOf(n), 4, RoundingMode.HALF_UP);
    }

    private static BigDecimal max(List<BtTaskDO> tasks, java.util.function.Function<BtTaskDO, BigDecimal> getter) {
        return tasks.stream().map(getter).filter(Objects::nonNull).max(BigDecimal::compareTo).orElse(null);
    }

    private static BigDecimal min(List<BtTaskDO> tasks, java.util.function.Function<BtTaskDO, BigDecimal> getter) {
        return tasks.stream().map(getter).filter(Objects::nonNull).min(BigDecimal::compareTo).orElse(null);
    }

    private static List<BtFactorStatDTO> factorStats(List<BtTaskDO> tasks) {
        List<FactorAccumulator> accs = new ArrayList<>();
        for (BtTaskDO task : tasks) {
            if (StringUtils.isBlank(task.getBuyStrategy())) continue;
            Set<String> unique = new LinkedHashSet<>();
            for (String token : task.getBuyStrategy().split(",")) {
                String factor = token.trim();
                if (StringUtils.isNotBlank(factor)) unique.add(factor);
            }
            for (String factor : unique) {
                FactorAccumulator acc = null;
                for (FactorAccumulator x : accs) {
                    if (x.factor.equals(factor)) {
                        acc = x;
                        break;
                    }
                }
                if (acc == null) {
                    acc = new FactorAccumulator(factor);
                    accs.add(acc);
                }
                acc.add(task);
            }
        }
        int total = Math.max(1, tasks.size());
        List<BtFactorStatDTO> result = new ArrayList<>(accs.size());
        for (FactorAccumulator acc : accs) {
            BtFactorStatDTO dto = new BtFactorStatDTO();
            dto.setFactor(acc.factor);
            dto.setCount(acc.count);
            dto.setFrequencyPct(BigDecimal.valueOf(acc.count * 100.0 / total)
                                          .setScale(2, RoundingMode.HALF_UP));
            dto.setAvgFinalNav(acc.avgNav());
            dto.setMaxFinalNav(acc.maxNav);
            dto.setAvgTotalReturnPct(acc.avgReturn());
            dto.setTaskIds(acc.taskIds);
            result.add(dto);
        }
        result.sort(Comparator.comparing(BtFactorStatDTO::getCount).reversed()
                              .thenComparing(BtFactorStatDTO::getAvgFinalNav,
                                             Comparator.nullsLast(BigDecimal::compareTo).reversed())
                              .thenComparing(BtFactorStatDTO::getFactor));
        return result;
    }

    private static class FactorAccumulator {
        final String factor;
        int count;
        BigDecimal sumNav = BigDecimal.ZERO;
        BigDecimal sumReturn = BigDecimal.ZERO;
        int navCount;
        int returnCount;
        BigDecimal maxNav;
        final List<Long> taskIds = new ArrayList<>();

        FactorAccumulator(String factor) {
            this.factor = factor;
        }

        void add(BtTaskDO task) {
            count++;
            if (task.getFinalNav() != null) {
                sumNav = sumNav.add(task.getFinalNav());
                navCount++;
                if (maxNav == null || task.getFinalNav().compareTo(maxNav) > 0) maxNav = task.getFinalNav();
            }
            if (task.getTotalReturnPct() != null) {
                sumReturn = sumReturn.add(task.getTotalReturnPct());
                returnCount++;
            }
            if (taskIds.size() < 50) taskIds.add(task.getId());
        }

        BigDecimal avgNav() {
            return navCount == 0 ? null : sumNav.divide(BigDecimal.valueOf(navCount), 4, RoundingMode.HALF_UP);
        }

        BigDecimal avgReturn() {
            return returnCount == 0 ? null : sumReturn.divide(BigDecimal.valueOf(returnCount), 4, RoundingMode.HALF_UP);
        }
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Override
    public BtAnalysisDTO analysis(Long taskId, LocalDate startDate, LocalDate endDate) {

        // task
        BtTaskDO taskDO = btTaskService.getById(taskId);
        Assert.notNull(taskDO, String.format("task不存在：%s", taskId));


        BtAnalysisDTO dto = new BtAnalysisDTO();
        dto.setTask(taskDO);


        // 交易记录
        List<BtTradeRecordDO> tradeRecordDOList = btTradeRecordService.listByTaskIdAndTradeDateRange(taskId, startDate, endDate);
//        dto.setTradeRecordList(tradeRecordDOList);


        // 持仓/清仓记录
        List<BtPositionRecordDO> allPositionRecordDOList = btPositionRecordService.listByTaskIdAndTradeDateRange(taskId, startDate, endDate);
        List<BtPositionRecordDO> positionRecordDOList = allPositionRecordDOList.stream().filter(e -> e.getPositionType() == 1).collect(Collectors.toList());
//        List<BtPositionRecordDO> clearPositionRecordDOList = allPositionRecordDOList.stream().filter(e -> e.getPositionType() == 2).collect(Collectors.toList());
//        dto.setPositionRecordList(positionRecordDOList);
//        dto.setClearPositionRecordList(clearPositionRecordDOList);


        // 每日收益记录（根据 startDate -> 重新等比计算 nav、capital、...）
        dto.setDailyReturnList(dataAnalysisService.calcDailyReturn(btDailyReturnService.listByTaskIdAndTradeDateRange(taskId, startDate, endDate), false));
        dto.setMarginDailyReturnList(dataAnalysisService.calcDailyReturn(btDailyReturnService.listByTaskIdAndTradeDateRange(taskId, startDate, endDate), true));


        // 汇总结果（胜率/盈亏比、最大回撤、夏普比率、年化收益率、...）
        dto.setSumReturnDTO(dataAnalysisService.sumReturn(dto.getDailyReturnList(), tradeRecordDOList, positionRecordDOList, false));
        dto.setMarginSumReturnDTO(dataAnalysisService.sumReturn(dto.getDailyReturnList(), tradeRecordDOList, positionRecordDOList, true));


        // 上榜 次数/涨幅 统计
//        dto.setCountDTOList(dataAnalysisService.countDTOList(tradeRecordDOList, allPositionRecordDOList));


        // 每日对应 -> 最大回撤
        dto.setDailyDrawdownPctList(dailyDrawdownPctList(dto.getDailyReturnList()));   // DEL


        return dto;
    }


    @Override
    public List<BtTradeRecordDO> tradeRecordList(Long taskId, LocalDate date) {
        return btTradeRecordService.listByTaskIdAndTradeDate(taskId, date);
    }

    @Override
    public List<BtPositionRecordDO> positionRecordList(Long taskId, LocalDate date) {
        return btPositionRecordService.listByTaskIdAndTradeDateAndPosType(taskId, date, 1);
    }

    @Override
    public List<BtPositionRecordDO> clearPositionRecordList(Long taskId, LocalDate date) {
        return btPositionRecordService.listByTaskIdAndTradeDateAndPosType(taskId, date, 2);
    }

    @Override
    public List<TopCountDTO> topCountList(Long taskId, LocalDate startDate, LocalDate endDate) {

        List<BtTradeRecordDO> tradeRecordDOList = btTradeRecordService.listByTaskIdAndTradeDateRange(taskId, startDate, endDate);
        List<BtPositionRecordDO> allPositionRecordDOList = btPositionRecordService.listByTaskIdAndTradeDateRange(taskId, startDate, endDate);

        List<TopCountDTO> list = dataAnalysisService.countDTOList(tradeRecordDOList, allPositionRecordDOList);


        // 回测详情页上榜统计只使用下列字段；这几列是其他 top 分析使用的明细，详情页不展示。
        // 置空后再序列化，减少接口响应体积（历史响应中 dateList/pctList/topBlockList 等约占 5MB）。
        for (TopCountDTO item : list) {
            item.setDateList(null);
            item.setPctList(null);
            item.setBlockCodeSet(null);
            item.setTopBlockList(null);
            item.setTopStockList(null);
        }


        return list;
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Override
    public void favoriteTask(Long taskId, Integer favoriteFlag) {

        BtTaskDO entity = new BtTaskDO();
        entity.setId(taskId);
        entity.setFavoriteFlag(favoriteFlag);


        btTaskService.updateById(entity);
    }


    @Override
    public int delErrTaskByBatchNo(Integer batchNo) {
        return btTaskService.delErrTaskByBatchNo(batchNo);
    }

    @Override
    public int deleteByTaskIds(Integer batchNo, List<Long> taskIdList) {
        if (null != batchNo) {
            taskIdList = btTaskService.listIdByBatchNoAndStatus(batchNo, null);
        }

        return btTaskService.delErrTaskByTaskIds(taskIdList);
    }

    @Override
    public List<BtTradeRecordDO> stockTradeRecordList(Long taskId, String stockCode) {
        return btTradeRecordService.listByTaskIdAndStockCode(taskId, stockCode);
    }


    private void execCheckBacktestDaily(LocalDate prevTradeDate, LocalDate tradeDate, BtTaskDO taskDO) {

        // 首日
        if (prevTradeDate.isBefore(taskDO.getStartDate())) {
            return;
        }


        Long taskId = taskDO.getId();


        // --------------------------------------------


        // 交易记录
        List<BtTradeRecordDO> tradeRecordDOList = btTradeRecordService.listByTaskIdAndTradeDate(taskId, tradeDate);


        double buyCapital_check = 0.0;
        double sellCapital_check = 0.0;

        for (BtTradeRecordDO tradeRecordDO : tradeRecordDOList) {

            // 交易类型：1-买入；2-卖出；
            Integer tradeType = tradeRecordDO.getTradeType();


            double amount = tradeRecordDO.getAmount().doubleValue();

            double price = tradeRecordDO.getPrice().doubleValue();
            int quantity = tradeRecordDO.getQuantity();

            // double amount_check = price * quantity;
            int quantity_check = (int) (amount / price);


            Assert.isTrue(intEquals(quantity_check, quantity),
                          String.format("amount_check err     >>>     %s / %s = quantity_check : %s , amount : %s", amount, price, quantity_check, quantity));


            if (tradeType == 1) {
                buyCapital_check += amount;
            } else if (tradeType == 2) {
                sellCapital_check += amount;
            }
        }


        // 持仓记录
        List<BtPositionRecordDO> positionRecordDOList = btPositionRecordService.listByTaskIdAndTradeDateAndPosType(taskId, tradeDate, 1);


        double totalMarketValue_check = 0.0;
        for (BtPositionRecordDO positionRecordDO : positionRecordDOList) {

            double avgCostPrice = positionRecordDO.getAvgCostPrice().doubleValue();
            double closePrice = positionRecordDO.getClosePrice().doubleValue();

            int quantity = positionRecordDO.getQuantity();
            int avlQuantity = positionRecordDO.getAvlQuantity();
            double marketValue = positionRecordDO.getMarketValue().doubleValue();


            double capTotalPnl = positionRecordDO.getCapTotalPnl().doubleValue();
            double capTotalPnlPct = positionRecordDO.getCapTotalPnlPct().doubleValue();

            LocalDate buyDate = positionRecordDO.getBuyDate();
            int holdingDays = positionRecordDO.getHoldingDays();
            BigDecimal buyPrice = positionRecordDO.getBuyPrice();


            // ---------------------------------- 汇总
            totalMarketValue_check += marketValue;
        }


        // 每日收益
        BtDailyReturnDO dailyReturnDO = btDailyReturnService.getByTaskIdAndTradeDate(taskId, tradeDate);


        double marketValue = dailyReturnDO.getMarketValue().doubleValue();
        double capital = dailyReturnDO.getCapital().doubleValue();

        double avlCapital = dailyReturnDO.getAvlCapital().doubleValue();

        double buyCapital = dailyReturnDO.getBuyCapital().doubleValue();
        double sellCapital = dailyReturnDO.getSellCapital().doubleValue();


        double profitLossAmount = dailyReturnDO.getProfitLossAmount().doubleValue();
        double dailyReturn = dailyReturnDO.getDailyReturn().doubleValue();
        double nav = dailyReturnDO.getNav().doubleValue();


        // ---------------------------------- prev


        BtDailyReturnDO prev_dailyReturnDO = btDailyReturnService.getByTaskIdAndTradeDate(taskId, prevTradeDate);


        double prev_marketValue = prev_dailyReturnDO.getMarketValue().doubleValue();
        double prev_capital = prev_dailyReturnDO.getCapital().doubleValue();

        double prev_avlCapital = prev_dailyReturnDO.getAvlCapital().doubleValue();

        double prev_buyCapital = prev_dailyReturnDO.getBuyCapital().doubleValue();
        double prev_sellCapital = prev_dailyReturnDO.getSellCapital().doubleValue();


        double prev_profitLossAmount = prev_dailyReturnDO.getProfitLossAmount().doubleValue();
        double prev_dailyReturn = prev_dailyReturnDO.getDailyReturn().doubleValue();
        double prev_nav = prev_dailyReturnDO.getNav().doubleValue();


        // ---------------------------------- 汇总


        // 今日可用  =  昨日可用 + 今日卖出 - 今日买入
        double avlCapital_check = prev_avlCapital + sellCapital_check - buyCapital_check;


        // 今日总资金  =  总市值 + 今日可用
        double capital_check = totalMarketValue_check + avlCapital_check;


        // 当日盈亏额 = 当日总资金 - 昨日总资金
        double profitLossAmount_check = capital_check - prev_capital;
        // 当日收益率 = 当日盈亏额 / 昨日总资金
        double dailyReturn_check = profitLossAmount_check / prev_capital;
        // 当日净值 = 今日总资金 / 本金
        double nav_check = capital_check / taskDO.getInitialCapital().doubleValue();


        // --------------------------------------------------------------------


        Assert.isTrue(amountEquals(buyCapital_check, buyCapital),
                      String.format("check DailyReturn err     >>>     buyCapital_check : %s , buyCapital : %s", buyCapital_check, buyCapital));

        Assert.isTrue(amountEquals(sellCapital_check, sellCapital),
                      String.format("check DailyReturn err     >>>     sellCapital_check : %s , sellCapital : %s", sellCapital_check, sellCapital));

        // --------------

        Assert.isTrue(amountEquals(totalMarketValue_check, marketValue),
                      String.format("check DailyReturn err     >>>     totalMarketValue : %s , marketValue : %s", totalMarketValue_check, marketValue));


        Assert.isTrue(amountEquals(avlCapital_check, avlCapital),
                      String.format("check DailyReturn err     >>>     avlCapital_check : %s , avlCapital : %s", avlCapital_check, avlCapital));


        Assert.isTrue(amountEquals(capital_check, capital),
                      String.format("check DailyReturn err     >>>     capital_check : %s , capital : %s", capital_check, capital));


        // --------------

        Assert.isTrue(amountEquals(profitLossAmount_check, profitLossAmount),
                      String.format("check DailyReturn err     >>>     profitLossAmount_check : %s , profitLossAmount : %s", profitLossAmount_check, profitLossAmount));

        Assert.isTrue(equals(dailyReturn_check, dailyReturn),
                      String.format("check DailyReturn err     >>>     dailyReturn_check : %s , dailyReturn : %s", dailyReturn_check, dailyReturn));

        Assert.isTrue(equals(nav_check, nav),
                      String.format("check DailyReturn err     >>>     nav_check : %s , nav : %s", nav_check, nav));
    }


    // -----------------------------------------------------------------------------------------------------------------


    private List<MaxDrawdownPctDTO> dailyDrawdownPctList(List<BtDailyReturnDO> dailyReturnList) {


        double maxNav = 0;
        LocalDate maxDate = null;

        double maxDrawdownPct = 0;
        LocalDate minDate = null;
        double minNav = 0;


        List<MaxDrawdownPctDTO> dtoList = Lists.newArrayList();


        for (BtDailyReturnDO e : dailyReturnList) {


            LocalDate tradeDate = e.getTradeDate();
            double nav = e.getNav().doubleValue();


            // 最大净值
            if (maxNav < nav) {
                maxNav = nav;
                maxDate = tradeDate;
            }


            // 当日回撤（负数）
            double drawdownPct = (nav / maxNav - 1) * 100;


            // 最大回撤
            if (maxDrawdownPct > drawdownPct) {
                maxDrawdownPct = drawdownPct;
                minDate = tradeDate;
                minNav = nav;
            }


            // -----------------------------------------------------------------


            MaxDrawdownPctDTO dto = new MaxDrawdownPctDTO();

            dto.setTradeDate(tradeDate);
            dto.setDrawdownPct(NumUtil.double2Decimal(drawdownPct));


            dto.setMaxNav(NumUtil.double2Decimal(maxNav, 4));
            dto.setMaxNavDate(maxDate);


            dto.setMaxDrawdownPct(NumUtil.double2Decimal(maxDrawdownPct));
            dto.setMaxDrawdownDate(minDate);
            dto.setMaxDrawdownNav(NumUtil.double2Decimal(minNav, 4));


            dtoList.add(dto);
        }


        return dtoList;
    }


    // -----------------------------------------------------------------------------------------------------------------


    private static boolean equals(Number a, Number b) {
        // ±1% 误差
        return TdxFunCheck.equals(a, b, 0.02, 0.01);
    }

    private static boolean amountEquals(double a, double b) {
        return Math.abs(a - b) <= 1 || TdxFunCheck.equals(a, b, 500, 0.01);
    }

    private static boolean intEquals(double a, double b) {
        return Math.abs(a - b) <= 1 || equals(a, b);
    }


    // -----------------------------------------------------------------------------------------------------------------


    public static void main(String[] args) {
        boolean equals = amountEquals(-1.4799999999813735, -1.5);
        System.out.println(equals);
    }


}
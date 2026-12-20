package com.bebopze.tdx.quant.web;

import com.bebopze.tdx.quant.backtest.compat.BtCompatExecService;

import com.bebopze.tdx.quant.backtest.v1.BtV1BatchDTO;
import com.bebopze.tdx.quant.backtest.v1.BtV1TaskQueryService;
import com.bebopze.tdx.quant.client.KlineAPI;
import com.bebopze.tdx.quant.common.constant.TopBlockStrategyEnum;
import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.common.domain.dto.obt.OptionBsPageDTO;
import com.bebopze.tdx.quant.common.domain.dto.analysis.TopCountDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtAnalysisDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtCompareDTO;
import com.bebopze.tdx.quant.common.domain.dto.backtest.BtTaskStatisticsDTO;
import com.bebopze.tdx.quant.common.util.ConvertUtil;
import com.bebopze.tdx.quant.dal.entity.BtPositionRecordDO;
import com.bebopze.tdx.quant.dal.entity.BtTaskDO;
import com.bebopze.tdx.quant.dal.entity.BtTradeRecordDO;
import com.bebopze.tdx.quant.service.BacktestService;
import com.bebopze.tdx.quant.service.DataService;
import com.google.common.collect.Lists;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;


/**
 * 策略 - 回测
 *
 * @author: bebopze
 * @date: 2025/5/20
 */
@RestController
@RequestMapping("/api/backtest")
@Tag(name = "回测", description = "交易策略 -> 回测")
public class BacktestController {


    @Autowired
    private BacktestService backTestService;

    @Autowired
    private DataService dataService;

    @Autowired
    private BtV1TaskQueryService v1TaskQueryService;

    @Autowired
    private BtCompatExecService btCompatExecService;


    @Operation(summary = "创建 -> 执行回测", description = "创建 -> 执行   回测task")
    @PostMapping("/exec")
    public Result<Void> execBacktest(@Schema(description = "回测-开始时间", example = "2025-01-01")
                                     @RequestParam(defaultValue = "2025-01-01") LocalDate startDate,

                                     @Schema(description = "回测-结束时间", example = "2100-12-31")
                                     @RequestParam(defaultValue = "2100-12-31") LocalDate endDate,

                                     @Schema(description = "回测-是否支持 中断恢复（true：接着上次处理进度，继续执行； false：重开一局【batchNo+1】 ）", example = "false")
                                     @RequestParam(defaultValue = "false") boolean resume,

                                     @Schema(description = "任务批次号（resume=true 生效）", example = "1")
                                     @RequestParam(required = false) Integer batchNo,


                                     @Schema(description = "回测-对照组 可变参数", example = "{\"btStockType\":\"1\",\"buyStrategyKey\":\"Random\",\"sellStrategyKey\":\"A\",\"scoreSortN\":100,\"singleStockMaxPosPct\":20,\"singleStockMinBuyPosPct\":0,\"singleStockMaxBuyAvlPct\":100,\"ztFlag\":null,\"marketPosLimitFlag\":true,\"failFastFlag\":true,\"checkTradeFlag\":false,\"top1TopBlockFlag\":false,\"taskListFlag\":false}")
                                     @RequestBody BtCompareDTO btCompareDTO) {


        backTestService.execBacktest(startDate, endDate(endDate), resume, batchNo, btCompareDTO);
        return Result.SUC();
    }


    @Operation(summary = "回测task  ->  批量更新   指定时间段  回测数据", description = "回测task  ->  批量（by batchNo/taskIdList）更新   指定时间段  回测数据")
    @GetMapping("/update")
    public Result<Void> execBacktestUpdate(@Schema(description = "任务批次号（更新整个批次，[batchNo]和[taskIdList] 只能2选1），batchNo优先级 高于 taskIdList", example = "null")
                                           @RequestParam(required = false) Integer batchNo,

                                           @Schema(description = "任务ID列表（更新指定任务，[batchNo]和[taskIdList] 只能2选1），batchNo优先级 高于 taskIdList", example = "1,2,3")
                                           @RequestParam(required = false, defaultValue = "-1") String taskIdList,

                                           @Schema(description = "更新-开始时间", example = "2025-01-01")
                                           @RequestParam(defaultValue = "2025-01-01") LocalDate startDate,

                                           @Schema(description = "更新-结束时间", example = "2100-12-31")
                                           @RequestParam(defaultValue = "2100-12-31") LocalDate endDate) {


        List<Long> _taskIdList = ConvertUtil.str2LongList(taskIdList);

        backTestService.execBacktestUpdate(batchNo, _taskIdList, startDate, endDate);
        return Result.SUC();
    }


    @Operation(summary = "回测", description = "回测task")
    @PostMapping("/exec2")
    public Result<Long> backtest2(@Schema(description = "主线策略", example = "LV3")
                                  @RequestParam(defaultValue = "LV3") TopBlockStrategyEnum topBlockStrategyEnum,

                                  @Schema(description = "回测-B策略", example = "SSF多,月多")
                                  @RequestParam(defaultValue = "SSF多,月多") String buyConList,

                                  @Schema(description = "回测-S策略", example = "个股S,板块S,主线S")
                                  @RequestParam(defaultValue = "个股S,板块S,主线S") String sellConList,

                                  @Schema(description = "回测-开始时间", example = "2025-01-01")
                                  @RequestParam(defaultValue = "2025-01-01") LocalDate startDate,

                                  @Schema(description = "回测-结束时间", example = "2100-12-31")
                                  @RequestParam(defaultValue = "2025-07-01") LocalDate endDate,

                                  @Schema(description = "回测-是否支持 中断恢复（true：接着上次处理进度，继续执行； false：不支持，每次重头开始 ）", example = "true")
                                  @RequestParam(defaultValue = "true") boolean resume,

                                  @Schema(description = "任务批次号（resume=true 生效）", example = "0")
                                  @RequestParam(required = false, defaultValue = "0") Integer batchNo,


                                  @Schema(description = "回测-对照组 可变参数", example = "{\"btStockType\":\"1\",\"buyStrategyKey\":\"Random\",\"sellStrategyKey\":\"A\",\"scoreSortN\":100,\"singleStockMaxPosPct\":20,\"singleStockMinBuyPosPct\":0,\"singleStockMaxBuyAvlPct\":100,\"ztFlag\":null,\"marketPosLimitFlag\":true,\"failFastFlag\":true,\"checkTradeFlag\":false,\"top1TopBlockFlag\":false,\"taskListFlag\":false}")
                                  @RequestBody BtCompareDTO btCompareDTO) {


        Set<String> _buyConSet = ConvertUtil.str2Set(buyConList);
        Set<String> _sellConSet = ConvertUtil.str2Set(sellConList);


        if (btCompareDTO.isTaskListFlag()) {

            Lists.newArrayList(null, true, false).forEach(ztFlag -> {
                Lists.newArrayList(true, false).forEach(marketPosLimitFlag -> {
                    Lists.newArrayList(5, 10, 15, 20, 25, 30).forEach(posPct -> {


                        if (btCompareDTO.getBuyStrategyKey().equals("ETF")) {
                            // ETF 不考虑 涨停板
                            if (ztFlag != null) {
                                return;
                            }

                            // ETF 持仓上限 翻倍
                            posPct *= 2;
                        }


                        btCompareDTO.setZtFlag(ztFlag);
                        btCompareDTO.setMarketPosLimitFlag(marketPosLimitFlag);
                        btCompareDTO.setSingleStockMaxPosPct(posPct);


                        backTestService.backtest2(topBlockStrategyEnum, _buyConSet, _sellConSet, startDate, endDate(endDate), resume, batchNo, btCompareDTO);
                    });
                });
            });


        } else {
            backTestService.backtest2(topBlockStrategyEnum, _buyConSet, _sellConSet, startDate, endDate(endDate), resume, batchNo, btCompareDTO);
        }


        // return Result.SUC(backTestService.backtest2(topBlockStrategyEnum, _buyConList, startDate, endDate(endDate), resume, batchNo, btCompareDTO));
        return Result.SUC();
    }


    @Operation(summary = "回测 - 实战交易", description = "回测task - 实战交易")
    @GetMapping("/exec/trade")
    public Result<Long> backtestTrade(@Schema(description = "主线策略", example = "LV3")
                                      @RequestParam(defaultValue = "LV3") TopBlockStrategyEnum topBlockStrategyEnum,

                                      @Schema(description = "回测-开始时间", example = "2022-01-01")
                                      @RequestParam(defaultValue = "2022-01-01") LocalDate startDate,

                                      @Schema(description = "回测-结束时间", example = "2100-12-31")
                                      @RequestParam(defaultValue = "2025-07-01") LocalDate endDate,


                                      @Schema(description = "回测-对照组 可变参数", example = "{\"btStockType\":\"1\",\"buyStrategyKey\":\"Random\",\"sellStrategyKey\":\"A\",\"scoreSortN\":100,\"singleStockMaxPosPct\":20,\"singleStockMinBuyPosPct\":0,\"singleStockMaxBuyAvlPct\":100,\"ztFlag\":null,\"marketPosLimitFlag\":true,\"failFastFlag\":false,\"checkTradeFlag\":false,\"top1TopBlockFlag\":false,\"taskListFlag\":false}")
                                      @RequestBody BtCompareDTO btCompareDTO) {


        return Result.SUC(backTestService.backtestTrade(topBlockStrategyEnum, startDate, endDate(endDate), false, 0, btCompareDTO));
    }


    @Operation(summary = "check - 回测数据", description = "逐日 交叉check - 回测数据")
    @GetMapping("/check")
    public Result<Void> checkBacktest(@RequestParam(defaultValue = "1") Long taskId) {
        backTestService.checkBacktest(taskId);
        return Result.SUC();
    }


    @Operation(summary = "回测 - task列表", description = "回测 - task列表")
    @GetMapping("/task/list")
    public Result<List<BtTaskDO>> listTask(@RequestParam(required = false) Long taskId,
                                           @RequestParam(required = false, defaultValue = "") String batchNoList,
                                           @RequestParam(required = false) Integer favoriteFlag,
                                           @RequestParam(required = false) LocalDateTime startCreateTime,
                                           @RequestParam(required = false) LocalDateTime endCreateTime,
                                           @RequestParam(defaultValue = "finalNav") String sortBy,
                                           @RequestParam(defaultValue = "desc") String sortDir) {


        List<Integer> _batchNoList = ConvertUtil.str2IntList(batchNoList);

        return Result.SUC(backTestService.listTask(taskId, _batchNoList, favoriteFlag, startCreateTime, endCreateTime,
                                                   sortBy, sortDir));
    }


    @Operation(summary = "回测 - 批次 TOP-N 因子统计", description = "对批次/任务集合按指定字段排序，取 TOP-N，统计 buyStrategy 中每个 ext_data 因子的出现频率")
    @GetMapping("/task/statistics")
    public Result<BtTaskStatisticsDTO> statisticsTask(@RequestParam(required = false) Long taskId,
                                                      @RequestParam(required = false, defaultValue = "") String batchNoList,
                                                      @RequestParam(required = false) Integer favoriteFlag,
                                                      @RequestParam(required = false) LocalDateTime startCreateTime,
                                                      @RequestParam(required = false) LocalDateTime endCreateTime,
                                                      @RequestParam(defaultValue = "30") Integer topN,
                                                      @RequestParam(defaultValue = "finalNav") String sortBy,
                                                      @RequestParam(defaultValue = "desc") String sortDir) {

        List<Integer> _batchNoList = ConvertUtil.str2IntList(batchNoList);
        return Result.SUC(backTestService.statisticsTask(taskId, _batchNoList, favoriteFlag, startCreateTime, endCreateTime, topN, sortBy, sortDir));
    }


    // -----------------------------------------------------------------------------------------------------------------
    //                                    V1 新版本页面：分页结果 + 执行历史 / 监控
    // -----------------------------------------------------------------------------------------------------------------


    @Operation(summary = "V1回测 - 结果列表（服务端分页/筛选/排序）", description = "V1 个股回测结果分页查询")
    @GetMapping("/v1/task/page")
    public Result<OptionBsPageDTO<BtTaskDO>> v1TaskPage(@RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(defaultValue = "50") int size,
                                                        @RequestParam(required = false) Long taskId,
                                                        @RequestParam(required = false) Integer batchNo,
                                                        @RequestParam(required = false) String keyword,
                                                        @RequestParam(required = false) Integer status,
                                                        @RequestParam(required = false) Integer favoriteFlag,
                                                        @RequestParam(required = false) Integer failFastFlag,
                                                        @RequestParam(required = false) LocalDate startDate,
                                                        @RequestParam(required = false) LocalDate endDate,
                                                        @RequestParam(defaultValue = "totalReturnPct") String sortBy,
                                                        @RequestParam(defaultValue = "desc") String sortDir) {

        return Result.SUC(v1TaskQueryService.taskPage(page, size, taskId, batchNo, keyword, status, favoriteFlag, failFastFlag, startDate, endDate, sortBy, sortDir));
    }

    @Operation(summary = "V1回测 - 执行历史（batchNo 批次分页）", description = "按 bt_task.batch_no 聚合的 V1 执行历史")
    @GetMapping("/v1/execution/page")
    public Result<OptionBsPageDTO<BtV1BatchDTO>> v1ExecutionPage(@RequestParam(defaultValue = "1") int page,
                                                                 @RequestParam(defaultValue = "20") int size,
                                                                 @RequestParam(required = false) String status,
                                                                 @RequestParam(required = false) String keyword) {

        return Result.SUC(v1TaskQueryService.batchPage(page, size, status, keyword));
    }

    @Operation(summary = "V1回测 - 执行监控（单个 batchNo 详情）", description = "V1 批次执行进度与任务状态统计")
    @GetMapping("/v1/execution/detail")
    public Result<BtV1BatchDTO> v1ExecutionDetail(@RequestParam Integer batchNo) {
        return Result.SUC(v1TaskQueryService.batchDetail(batchNo));
    }

    @Operation(summary = "V1回测 - 最新执行批次", description = "返回 batchNo 最大的 V1 批次")
    @GetMapping("/v1/execution/latest")
    public Result<BtV1BatchDTO> v1ExecutionLatest() {
        return Result.SUC(v1TaskQueryService.batchList().stream()
                                            .max(Comparator.comparing(BtV1BatchDTO::getBatchNo,
                                                                      Comparator.nullsLast(Comparator.naturalOrder())))
                                            .orElse(null));
    }


    @Operation(summary = "V1回测 - 下一个可用 batchNo", description = "全库 MAX(batch_no)+1；用于 /exec2 普通新建时显式传递 batchNo")
    @GetMapping("/v1/execution/next-batch-no")
    public Result<Integer> v1ExecutionNextBatchNo() {
        return Result.SUC(v1TaskQueryService.nextBatchNo());
    }


    @Operation(summary = "V1回测 - 创建页选项", description = "运行时策略 key / 主线策略 / 股票类型枚举")
    @GetMapping("/v1/meta/options")
    public Result<Map<String, Object>> v1MetaOptions() {
        return Result.SUC(v1TaskQueryService.options());
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Operation(summary = "回测 - 结果分析", description = "回测 - 结果分析")
    @GetMapping("/analysis")
    public Result<BtAnalysisDTO> analysis(@RequestParam(defaultValue = "1") Long taskId,

                                          @Schema(description = "交易日", example = "2017-01-01")
                                          @RequestParam(defaultValue = "2017-01-01") LocalDate startDate,

                                          @Schema(description = "交易日", example = "2025-10-31")
                                          @RequestParam(required = false) LocalDate endDate) {


        endDate = endDate == null ? LocalDate.now() : endDate;
        return Result.SUC(backTestService.analysis(taskId, startDate, endDate));
    }


    @Operation(summary = "回测task - 指定日期 交易记录列表", description = "回测task - 指定日期 交易记录列表")
    @GetMapping("/analysis/tradeRecordList")
    public Result<List<BtTradeRecordDO>> tradeRecordList(@RequestParam(defaultValue = "1") Long taskId,

                                                         @Schema(description = "交易日", example = "2017-01-01")
                                                         @RequestParam(defaultValue = "2017-01-01") LocalDate date) {

        return Result.SUC(backTestService.tradeRecordList(taskId, date));
    }


    @Operation(summary = "回测task - 指定日期 持仓记录列表", description = "回测task - 指定日期 持仓记录列表")
    @GetMapping("/analysis/positionRecordList")
    public Result<List<BtPositionRecordDO>> positionRecordList(@RequestParam(defaultValue = "1") Long taskId,

                                                               @Schema(description = "交易日", example = "2017-01-01")
                                                               @RequestParam(defaultValue = "2017-01-01") LocalDate date) {

        return Result.SUC(backTestService.positionRecordList(taskId, date));
    }


    @Operation(summary = "回测task - 指定日期 清仓记录列表", description = "回测task - 指定日期 清仓记录列表")
    @GetMapping("/analysis/clearPositionRecordList")
    public Result<List<BtPositionRecordDO>> clearPositionRecordList(@RequestParam(defaultValue = "1") Long taskId,

                                                                    @Schema(description = "交易日", example = "2017-01-01")
                                                                    @RequestParam(defaultValue = "2017-01-01") LocalDate date) {

        return Result.SUC(backTestService.clearPositionRecordList(taskId, date));
    }


    @Operation(summary = "回测task - 上榜 次数/涨幅 统计", description = "回测task - 上榜 次数/涨幅 统计")
    @GetMapping("/analysis/topCountList")
    public Result<List<TopCountDTO>> topCountList(@RequestParam(defaultValue = "1") Long taskId,

                                                  @Schema(description = "交易日", example = "2017-01-01")
                                                  @RequestParam(defaultValue = "2017-01-01") LocalDate startDate,

                                                  @Schema(description = "交易日", example = "2025-10-31")
                                                  @RequestParam(required = false) LocalDate endDate) {

        return Result.SUC(backTestService.topCountList(taskId, startDate, endDate));
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Operation(summary = "回测 - 收藏", description = "回测 - 收藏")
    @GetMapping("/task/favorite")
    public Result<BtAnalysisDTO> favoriteTask(@RequestParam(defaultValue = "1") Long taskId,

                                              @Schema(description = "是否收藏：0-否；1-是", example = "1")
                                              @RequestParam(defaultValue = "1") Integer favoriteFlag) {


        backTestService.favoriteTask(taskId, favoriteFlag);
        return Result.SUC();
    }


    @Operation(summary = "回测 - 异常task删除（by任务批次号）", description = "回测 - 异常task删除（by任务批次号）")
    @GetMapping("/task/delErrTaskByBatchNo")
    public Result<Integer> delErrTaskByBatchNo(@Schema(description = "任务批次号", example = "12")
                                               @RequestParam Integer batchNo) {

        return Result.SUC(backTestService.delErrTaskByBatchNo(batchNo));
    }


    @Operation(summary = "回测 - 批量删除", description = "回测 - 批量删除 异常task")
    @GetMapping("/task/delete")
    public Result<Integer> deleteByTaskIds(@Schema(description = "任务批次号（[batchNo]和[taskIdList] 2选1，有batchNo时，taskIdList无效）", example = "12")
                                           @RequestParam(required = false) Integer batchNo,

                                           @Schema(description = "taskId列表（逗号分隔）", example = "1,2,3")
                                           @RequestParam(required = false) String taskIdList) {


        List<Long> taskIds = ConvertUtil.str2LongList(taskIdList);

        return Result.SUC(backTestService.deleteByTaskIds(batchNo, taskIds));
    }


    @Operation(summary = "回测 - 个股交易记录", description = "回测 - 个股交易记录")
    @GetMapping("/tradeRecord/stock")
    public Result<List<BtTradeRecordDO>> stockTradeRecordList(@RequestParam(defaultValue = "1") Long taskId,
                                                              @RequestParam(defaultValue = "300587") String stockCode) {

        return Result.SUC(backTestService.stockTradeRecordList(taskId, stockCode));
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Operation(summary = "V2 兼容回测", description = "与 /exec2 同参数/同响应；内部使用 V2 二进制数据集 + V3 条件槽位（<5 阈值）")
    @PostMapping("/v2/exec2")
    public Result<Long> backtest2V2Compat(@RequestParam(defaultValue = "LV3") TopBlockStrategyEnum topBlockStrategyEnum,
                                          @RequestParam(defaultValue = "SSF多,月多") String buyConList,
                                          @RequestParam(defaultValue = "个股S,板块S,主线S") String sellConList,
                                          @RequestParam(defaultValue = "2025-01-01") LocalDate startDate,
                                          @RequestParam(defaultValue = "2025-07-01") LocalDate endDate,
                                          @RequestParam(defaultValue = "true") boolean resume,
                                          @RequestParam(required = false) Integer batchNo,

                                          @Schema(description = "回测-对照组 可变参数", example = "{\"btStockType\":\"1\",\"buyStrategyKey\":\"Random\",\"sellStrategyKey\":\"A\",\"scoreSortN\":100,\"singleStockMaxPosPct\":20,\"singleStockMinBuyPosPct\":0,\"singleStockMaxBuyAvlPct\":100,\"ztFlag\":null,\"marketPosLimitFlag\":true,\"failFastFlag\":false,\"checkTradeFlag\":false,\"top1TopBlockFlag\":false,\"taskListFlag\":false}")
                                          @RequestBody BtCompareDTO btCompareDTO) {

        execCompat(BtCompatExecService.API_VERSION_2, topBlockStrategyEnum, buyConList, sellConList,
                   startDate, endDate, resume, batchNo, btCompareDTO);
        return Result.SUC();
    }

    @Operation(summary = "V3 兼容回测", description = "与 /exec2 同参数/同响应；内部使用 V3 二进制数据集 + V3 条件引擎（<3 阈值）")
    @PostMapping("/v3/exec2")
    public Result<Long> backtest2V3Compat(@RequestParam(defaultValue = "LV3") TopBlockStrategyEnum topBlockStrategyEnum,
                                          @RequestParam(defaultValue = "SSF多,月多") String buyConList,
                                          @RequestParam(defaultValue = "个股S,板块S,主线S") String sellConList,
                                          @RequestParam(defaultValue = "2025-01-01") LocalDate startDate,
                                          @RequestParam(defaultValue = "2025-07-01") LocalDate endDate,
                                          @RequestParam(defaultValue = "true") boolean resume,
                                          @RequestParam(required = false) Integer batchNo,

                                          @Schema(description = "回测-对照组 可变参数", example = "{\"btStockType\":\"1\",\"buyStrategyKey\":\"Random\",\"sellStrategyKey\":\"A\",\"scoreSortN\":100,\"singleStockMaxPosPct\":20,\"singleStockMinBuyPosPct\":0,\"singleStockMaxBuyAvlPct\":100,\"ztFlag\":null,\"marketPosLimitFlag\":true,\"failFastFlag\":false,\"checkTradeFlag\":false,\"top1TopBlockFlag\":false,\"taskListFlag\":false}")
                                          @RequestBody BtCompareDTO btCompareDTO) {

        execCompat(BtCompatExecService.API_VERSION_3, topBlockStrategyEnum, buyConList, sellConList,
                   startDate, endDate, resume, batchNo, btCompareDTO);
        return Result.SUC();
    }


    // -----------------------------------------------------------------------------------------------------------------


    private void execCompat(int apiVersion,
                            TopBlockStrategyEnum topBlockStrategyEnum,
                            String buyConList,
                            String sellConList,
                            LocalDate startDate,
                            LocalDate endDate,
                            boolean resume,
                            Integer batchNo,
                            BtCompareDTO btCompareDTO) {


        Set<String> _buyConSet = ConvertUtil.str2Set(buyConList);
        Set<String> _sellConSet = ConvertUtil.str2Set(sellConList);


        if (btCompareDTO.isTaskListFlag()) {
            Lists.newArrayList(null, true, false).forEach(ztFlag -> {
                Lists.newArrayList(true, false).forEach(marketPosLimitFlag -> {
                    Lists.newArrayList(5, 10, 15, 20, 25, 30).forEach(posPct -> {

                        if (btCompareDTO.getBuyStrategyKey().equals("ETF")) {
                            if (ztFlag != null) {
                                return;
                            }
                            posPct *= 2;
                        }


                        btCompareDTO.setZtFlag(ztFlag);
                        btCompareDTO.setMarketPosLimitFlag(marketPosLimitFlag);
                        btCompareDTO.setSingleStockMaxPosPct(posPct);


                        btCompatExecService.exec2(apiVersion, topBlockStrategyEnum, _buyConSet, _sellConSet, startDate, endDate(endDate), resume, batchNo, btCompareDTO);
                    });
                });
            });


        } else {


            btCompatExecService.exec2(apiVersion, topBlockStrategyEnum, _buyConSet, _sellConSet, startDate, endDate(endDate), resume, batchNo, btCompareDTO);
        }
    }


    private LocalDate endDate(LocalDate endDate) {
        try {
            LocalDate dataDate = dataService.dataInfo().getBlock_extDataDTO().getDate();
            return dataDate.isBefore(endDate) ? dataDate : endDate;
        } catch (Exception e) {
            LocalDate lastTradeDate = KlineAPI.lastTradeDate();
            return endDate.isAfter(lastTradeDate) ? lastTradeDate : endDate;
        }
    }


}

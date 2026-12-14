package com.bebopze.tdx.quant.backtest.v2.analysis;

import com.bebopze.tdx.quant.common.domain.Result;
import com.bebopze.tdx.quant.common.domain.dto.analysis.TopCountDTO;
import com.bebopze.tdx.quant.dal.entity.BtTradeRecordDO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;


/**
 * v2 回测分析（按需取数：汇总 / 列式序列 / 单日明细 / 分页成交 / 榜单）。
 *
 * <p>
 * 与 v1 {@code /api/backtest/analysis} 并存，不修改 v1 任何代码；老页面继续可用。
 *
 * @author: bebopze
 * @date: 2026/11/25
 */
@RestController
@RequestMapping("/api/backtest/v2/analysis")
@Tag(name = "回测V2-分析", description = "按需取数：汇总/序列/单日/成交分页")
public class BtV2AnalysisController {


    @Autowired
    private BtV2AnalysisService analysisService;


    @Operation(summary = "汇总", description = "只返回 task 与标量指标（不含明细）")
    @GetMapping("/summary")
    public Result<BtV2AnalysisDTO.Summary> summary(@Schema(description = "任务ID", example = "1L")
                                                   @RequestParam Long taskId) {

        return Result.SUC(analysisService.summary(taskId));
    }


    @Operation(summary = "净值序列", description = "列数组，一次请求返回全区间，约 200KB")
    @GetMapping("/series")
    public Result<BtV2AnalysisDTO.Series> series(@Schema(description = "任务ID", example = "1L")
                                                 @RequestParam Long taskId,

                                                 @Schema(description = "开始日期", example = "2017-01-01")
                                                 @RequestParam(required = false) LocalDate startDate,

                                                 @Schema(description = "结束日期", example = "2026-11-25")
                                                 @RequestParam(required = false) LocalDate endDate) {

        return Result.SUC(analysisService.series(taskId, startDate, endDate));
    }


    @Operation(summary = "单日明细", description = "按 trade_date 精确取：当日收益/持仓/清仓/成交，约 100KB")
    @GetMapping("/day")
    public Result<BtV2AnalysisDTO.DayDetail> day(@Schema(description = "任务ID", example = "1L")
                                                 @RequestParam Long taskId,

                                                 @Schema(description = "交易日", example = "2024-06-03")
                                                 @RequestParam LocalDate tradeDate) {

        return Result.SUC(analysisService.day(taskId, tradeDate));
    }


    @Operation(summary = "月度收益", description = "按日期窗口聚合月度复合收益")
    @GetMapping("/monthly-returns")
    public Result<java.util.List<BtV2AnalysisDTO.MonthlyReturn>> monthlyReturns(
            @RequestParam Long taskId,
            @RequestParam(required = false) java.time.LocalDate startDate,
            @RequestParam(required = false) java.time.LocalDate endDate,
            @RequestParam(defaultValue = "normal") String accountType) {
        return Result.SUC(analysisService.monthlyReturns(taskId, startDate, endDate, accountType));
    }

    @Operation(summary = "卖出原因分布", description = "按日期窗口聚合卖出信号")
    @GetMapping("/sell-reasons")
    public Result<java.util.List<BtV2AnalysisDTO.SellReason>> sellReasons(
            @RequestParam Long taskId,
            @RequestParam(required = false) java.time.LocalDate startDate,
            @RequestParam(required = false) java.time.LocalDate endDate,
            @RequestParam(defaultValue = "normal") String accountType) {
        return Result.SUC(analysisService.sellReasons(taskId, startDate, endDate, accountType));
    }

    @Operation(summary = "标的收益贡献", description = "按日期窗口聚合已清仓标的盈亏")
    @GetMapping("/contribution")
    public Result<BtV2AnalysisDTO.ContributionReport> contribution(
            @RequestParam Long taskId,
            @RequestParam(required = false) java.time.LocalDate startDate,
            @RequestParam(required = false) java.time.LocalDate endDate,
            @RequestParam(defaultValue = "normal") String accountType) {
        return Result.SUC(analysisService.contribution(taskId, startDate, endDate, accountType));
    }

    @Operation(summary = "持仓分页", description = "按交易日或日期窗口独立查询持仓，不返回全量")
    @GetMapping("/positions")
    public Result<BtV2AnalysisDTO.Page<com.bebopze.tdx.quant.dal.entity.BtPositionRecordDO>> positions(
            @RequestParam Long taskId,
            @RequestParam(required = false) java.time.LocalDate tradeDate,
            @RequestParam(required = false) java.time.LocalDate startDate,
            @RequestParam(required = false) java.time.LocalDate endDate,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(defaultValue = "positionPct") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir) {
        return Result.SUC(analysisService.positions(taskId, 1, tradeDate, startDate, endDate, page, size, sortBy, sortDir));
    }

    @Operation(summary = "清仓分页", description = "按交易日或日期窗口独立查询清仓，不返回全量")
    @GetMapping("/clears")
    public Result<BtV2AnalysisDTO.Page<com.bebopze.tdx.quant.dal.entity.BtPositionRecordDO>> clears(
            @RequestParam Long taskId,
            @RequestParam(required = false) java.time.LocalDate tradeDate,
            @RequestParam(required = false) java.time.LocalDate startDate,
            @RequestParam(required = false) java.time.LocalDate endDate,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(defaultValue = "positionPct") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir) {
        return Result.SUC(analysisService.positions(taskId, 2, tradeDate, startDate, endDate, page, size, sortBy, sortDir));
    }

    @Operation(summary = "成交分页", description = "按日期窗口 + 可选个股过滤 + 分页")
    @GetMapping("/trades")
    public Result<BtV2AnalysisDTO.Page<BtTradeRecordDO>> trades(@Schema(description = "任务ID", example = "1L")
                                                                @RequestParam Long taskId,

                                                                @RequestParam(required = false) LocalDate startDate,
                                                                @RequestParam(required = false) LocalDate endDate,
                                                                @RequestParam(required = false) String stockCode,
                                                                @RequestParam(defaultValue = "1") int page,
                                                                @RequestParam(defaultValue = "200") int size,
                                                                @RequestParam(defaultValue = "positionPct") String sortBy,
                                                                @RequestParam(defaultValue = "desc") String sortDir) {

        return Result.SUC(analysisService.trades(taskId, startDate, endDate, stockCode, page, size, sortBy, sortDir));
    }


    @Operation(summary = "榜单统计", description = "有界区间（<=800 天）聚合后分页")
    @GetMapping("/top-count")
    public Result<BtV2AnalysisDTO.Page<TopCountDTO>> topCount(@Schema(description = "任务ID", example = "1L")
                                                              @RequestParam Long taskId,

                                                              @RequestParam(required = false) LocalDate startDate,
                                                              @RequestParam(required = false) LocalDate endDate,
                                                              @RequestParam(defaultValue = "1") int page,
                                                              @RequestParam(defaultValue = "100") int size) {

        return Result.SUC(analysisService.topCount(taskId, startDate, endDate, page, size));
    }


}
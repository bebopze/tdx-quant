package com.bebopze.tdx.quant.backtest.v4;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;


/**
 * v4 动量妖股回测任务创建参数。
 *
 * @author: bebopze
 * @date: 2026/12/30
 */
@Data
@Schema(name = "BtV4CreateTaskRequest", description = "动量妖股 v4 回测任务创建参数")
public class BtV4CreateTaskRequest {

    @Schema(description = "任务名称", example = "动量妖股 · v4")
    private String taskName = "动量妖股 · v4";

    @Schema(description = "开始日期", example = "2017-01-01")
    private LocalDate startDate;

    @Schema(description = "结束日期", example = "2026-12-29")
    private LocalDate endDate;

    @Schema(description = "初始本金", example = "1000000")
    private double initialCapital = 1_000_000;

    /**
     * INITIAL：始终使用初始本金；DAILY_CLOSE：每日收盘后按总权益刷新（默认）。
     */
    @Schema(description = "本金基准模式：INITIAL / DAILY_CLOSE（默认）", example = "DAILY_CLOSE")
    private String capitalBaseMode = "DAILY_CLOSE";

    @Schema(description = "单只个股买入仓位（占本金基准的%，默认 10）", example = "10")
    private double singleStockBuyPct = 10;

    @Schema(description = "总仓位上限（占本金基准的%，默认 100）", example = "100")
    private double totalPositionPct = 100;

    @Schema(description = "创建人", example = "system")
    private String creator = "system";

}
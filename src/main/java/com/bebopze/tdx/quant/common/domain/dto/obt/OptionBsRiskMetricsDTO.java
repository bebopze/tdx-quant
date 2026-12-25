package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;


/**
 * 期权 BS 回测 - 风险指标。
 */
@Data
@Schema(name = "OptionBsRiskMetricsDTO", description = "期权BS回测-风险指标")
public class OptionBsRiskMetricsDTO {


    @Schema(description = "年化波动率（%）")
    private double volatilityPct;

    @Schema(description = "夏普比率")
    private double sharpe;

    @Schema(description = "索提诺比率")
    private double sortino;

    @Schema(description = "区间最大回撤（%，负数）：区间内任一前高到其后低点的最大跌幅；前高不一定是区间起点")
    private double maxDrawdownPct;

    @Schema(description = "区间最大回撤的前高日期（峰值日）")
    private LocalDate maxDrawdownPeakDate;

    @Schema(description = "区间最大回撤的后续低点日期（谷值日）")
    private LocalDate maxDrawdownTroughDate;

    @Schema(description = "区间起点最大回撤（%，负数）：区间最低净值 / 区间起点净值 - 1，仅以区间起点为基准")
    private double startDrawdownPct;

    @Schema(description = "区间起点最大回撤：区间起点日期")
    private LocalDate startDrawdownStartDate;

    @Schema(description = "区间起点最大回撤：区间最低净值日期")
    private LocalDate startDrawdownLowDate;

    @Schema(description = "最大收益（%）：起点之后的区间最高净值 / 区间起点净值 - 1；最高点不含起点，单日区间为空")
    private Double startMaxReturnPct;

    @Schema(description = "最大收益（起点→最高点）：区间起点日期")
    private LocalDate startMaxReturnStartDate;

    @Schema(description = "最大收益（起点→最高点）：起点之后区间最高净值日期，不含起点；单日区间为空")
    private LocalDate startMaxReturnHighDate;

    @Schema(description = "95% VaR（%）")
    private double var95Pct;

    @Schema(description = "胜率（%）")
    private double winRatePct;

    @Schema(description = "平均仓位（%）")
    private double avgPositionPct;

    @Schema(description = "盈亏比")
    private double profitFactor;

    @Schema(description = "总费用")
    private double totalFee;

    @Schema(description = "平均持有天数")
    private double avgHoldDays;

    @Schema(description = "月度胜率（%）")
    private double monthlyWinRate;

    @Schema(description = "信号数量")
    private int signals;
}
package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;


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

    @Schema(description = "最大回撤（%）")
    private double maxDrawdownPct;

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
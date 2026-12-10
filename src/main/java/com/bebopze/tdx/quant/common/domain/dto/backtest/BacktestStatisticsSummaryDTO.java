package com.bebopze.tdx.quant.common.domain.dto.backtest;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;


/**
 * 回测 TOP-N 汇总指标
 *
 * @author bebopze
 * @since 2026/12/8
 */
@Data
@Schema(name = "BacktestStatisticsSummaryDTO", description = "回测TOP-N汇总指标")
public class BacktestStatisticsSummaryDTO {

    @Schema(description = "平均结束净值")
    private BigDecimal avgFinalNav;

    @Schema(description = "最高结束净值")
    private BigDecimal maxFinalNav;

    @Schema(description = "最低结束净值")
    private BigDecimal minFinalNav;

    @Schema(description = "平均总收益率（%）")
    private BigDecimal avgTotalReturnPct;

    @Schema(description = "平均年化收益率（%）")
    private BigDecimal avgAnnualReturnPct;

    @Schema(description = "平均胜率（%）")
    private BigDecimal avgWinPct;

    @Schema(description = "平均最大回撤（%）")
    private BigDecimal avgMaxDrawdownPct;

    @Schema(description = "平均夏普比率")
    private BigDecimal avgSharpeRatio;

}
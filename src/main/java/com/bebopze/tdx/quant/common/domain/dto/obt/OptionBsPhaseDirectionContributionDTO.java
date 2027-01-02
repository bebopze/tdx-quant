package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;


/**
 * 期权 BS 回测 - 阶段方向盈亏拆分。
 *
 * <p>阶段起始信号决定本轮方向：中期底→认购，中期顶→认沽；另一方向为期初已持有的上轮结转仓位。</p>
 */
@Data
@Schema(name = "OptionBsPhaseDirectionContributionDTO", description = "期权BS回测-阶段方向盈亏拆分（本轮方向 vs 上轮结转方向）")
public class OptionBsPhaseDirectionContributionDTO {


    @Schema(description = "本阶段起始信号方向：CALL（认购）/PUT（认沽）")
    private String currentDirection;

    @Schema(description = "本轮方向中文名：认购/认沽")
    private String currentDirectionLabel;

    @Schema(description = "本轮方向阶段盈亏（元）= 已实现 + 未实现变动 - 买入费用")
    private BigDecimal currentDirectionPnl;

    @Schema(description = "本轮方向阶段盈亏占阶段总盈亏比例（%）")
    private BigDecimal currentDirectionContributionPct;

    @Schema(description = "本轮买入总金额（元）：阶段内本轮方向买入成交额，含起始日、不含换月建仓 ROLL_BUY")
    private BigDecimal currentDirectionBuyAmount;

    @Schema(description = "本轮买入盈亏率（%）：本轮方向阶段盈亏 / 本轮买入总金额 * 100")
    private BigDecimal currentDirectionPnlRatePct;

    @Schema(description = "阶段期初总权益（元）：阶段首个净值日收盘总权益（现金 + 持仓市值），作为仓位占比分母")
    private BigDecimal phaseStartEquity;

    @Schema(description = "阶段期末总权益（元）：阶段最后一个净值日收盘总权益（现金 + 持仓市值）")
    private BigDecimal phaseEndEquity;

    @Schema(description = "本轮买入仓位占比（%）：本轮买入总金额 / 阶段期初总权益 * 100")
    private BigDecimal currentDirectionBuyPositionPct;

    @Schema(description = "本轮方向区间卖出已实现盈亏（元）")
    private BigDecimal currentDirectionRealizedPnl;

    @Schema(description = "本轮方向未实现盈亏变动（期末 - 期初，元）")
    private BigDecimal currentDirectionUnrealizedChangePnl;

    @Schema(description = "本轮方向区间买入费用（元）")
    private BigDecimal currentDirectionBuyFee;

    @Schema(description = "期初已持有的上轮结转方向：CALL（认购）/PUT（认沽）")
    private String carryInDirection;

    @Schema(description = "上轮结转方向中文名：认购/认沽")
    private String carryInDirectionLabel;

    @Schema(description = "上轮结转方向阶段盈亏（元）= 已实现 + 未实现变动 - 买入费用")
    private BigDecimal carryInPnl;

    @Schema(description = "上轮结转方向阶段盈亏占阶段总盈亏比例（%）")
    private BigDecimal carryInContributionPct;

    @Schema(description = "上轮结转总金额（元）：阶段起始日该结转方向持仓市值，不是历史原始成本")
    private BigDecimal carryInStartMarketValue;

    @Schema(description = "上轮结转盈亏率（%）：上轮结转方向阶段盈亏 / 阶段期初该方向持仓市值 * 100")
    private BigDecimal carryInPnlRatePct;

    @Schema(description = "上轮结转仓位占比（%）：上轮结转总金额 / 阶段期初总权益 * 100")
    private BigDecimal carryInPositionPct;

    @Schema(description = "上轮结转方向区间卖出已实现盈亏（元）")
    private BigDecimal carryInRealizedPnl;

    @Schema(description = "上轮结转方向未实现盈亏变动（期末 - 期初，元）")
    private BigDecimal carryInUnrealizedChangePnl;

    @Schema(description = "上轮结转方向区间买入费用（元）")
    private BigDecimal carryInBuyFee;

    @Schema(description = "阶段总盈亏（元）= 本轮方向阶段盈亏 + 上轮结转方向阶段盈亏 = 阶段期末总权益 - 阶段期初总权益")
    private BigDecimal phaseTotalPnl;

}
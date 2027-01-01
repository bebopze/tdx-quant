package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;


/**
 * 期权 BS 回测 - 标的买入金额占比统计
 */
@Data
@Schema(name = "OptionBsBuyAllocationDTO", description = "期权BS回测-标的买入金额及占比（不含换月建仓）")
public class OptionBsBuyAllocationDTO {


    @Schema(description = "标的代码")
    private String underlyingCode;

    @Schema(description = "买入总金额（元，不含交易费用）：仅新开仓/加仓，不含换月建仓 ROLL_BUY")
    private BigDecimal buyAmount;

    @Schema(description = "买入金额占比（%）：标的买入金额 / 全部标的买入金额合计 * 100；不含换月建仓")
    private BigDecimal buyAmountPct;
}
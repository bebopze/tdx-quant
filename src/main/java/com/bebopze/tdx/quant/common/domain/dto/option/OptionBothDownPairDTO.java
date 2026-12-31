package com.bebopze.tdx.quant.common.domain.dto.option;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;


/**
 * 期权认购/认沽同向变动 - 同一标的、同一到期月份、同一行权价、同一合约乘数的认购/认沽配对
 *
 * @author: bebopze
 * @date: 2026/12/29
 */
@Data
public class OptionBothDownPairDTO implements Serializable {

    private static final long serialVersionUID = 1L;


    @Schema(description = "合约月份（yyyyMM）")
    private Integer contractMonth;

    @Schema(description = "合约月份（yyyy-MM）")
    private String monthLabel;

    @Schema(description = "行权价格")
    private BigDecimal strikePrice;

    @Schema(description = "认购期权行情")
    private OptionBothDownLegDTO call;

    @Schema(description = "认沽期权行情")
    private OptionBothDownLegDTO put;
}
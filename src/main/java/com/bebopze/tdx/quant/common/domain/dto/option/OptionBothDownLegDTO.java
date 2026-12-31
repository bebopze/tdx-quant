package com.bebopze.tdx.quant.common.domain.dto.option;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;


/**
 * 期权认购/认沽同向变动 - 单个合约的当日基础行情。
 *
 * @author: bebopze
 * @date: 2026/12/29
 */
@Data
public class OptionBothDownLegDTO implements Serializable {

    private static final long serialVersionUID = 1L;


    @Schema(description = "期权合约编码")
    private String code;

    @Schema(description = "期权合约代码（含合约系列标识）")
    private String symbol;

    @Schema(description = "期权合约名称")
    private String name;

    @Schema(description = "合约类型：C-认购；P-认沽")
    private String callPutType;

    @Schema(description = "合约乘数（ETF期权通常为10000/调整后乘数；指数期权通常为100）")
    private Integer multiplier;

    @Schema(description = "开盘价")
    private BigDecimal open;
    @Schema(description = "最高价")
    private BigDecimal high;
    @Schema(description = "最低价")
    private BigDecimal low;
    @Schema(description = "收盘价")
    private BigDecimal close;

    @Schema(description = "前收盘价（上一根日K收盘价）")
    private BigDecimal prevClose;

    @Schema(description = "涨跌额")
    private BigDecimal changePrice;

    @Schema(description = "涨跌幅（%）= (close / prevClose - 1) × 100")
    private BigDecimal changePct;

    @Schema(description = "成交量（张）")
    private Long volume;

    @Schema(description = "成交额（元）")
    private BigDecimal amount;

}
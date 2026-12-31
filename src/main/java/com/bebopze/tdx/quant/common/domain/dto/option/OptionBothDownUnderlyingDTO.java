package com.bebopze.tdx.quant.common.domain.dto.option;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;


/**
 * 期权认购/认沽双跌、双涨 - 单个标的在某个交易日的统计与命中配对明细
 *
 * @author: bebopze
 * @date: 2026/12/29
 */
@Data
public class OptionBothDownUnderlyingDTO implements Serializable {

    private static final long serialVersionUID = 1L;


    @Schema(description = "标的证券code")
    private String underlyingCode;

    @Schema(description = "标的证券name")
    private String underlyingName;

    @Schema(description = "标的当日涨跌方向：UP-上涨；DOWN-下跌；平盘不命中")
    private String underlyingDirection;

    @Schema(description = "标的收盘价")
    private BigDecimal underlyingClose;

    @Schema(description = "标的前收盘价")
    private BigDecimal underlyingPrevClose;

    @Schema(description = "标的涨跌幅（%）= (underlyingClose / underlyingPrevClose - 1) × 100")
    private BigDecimal underlyingChangePct;

    @Schema(description = "参与统计的有效期权合约数（仅含同日有行情的完整认购/认沽配对）")
    private Integer contractCount;

    @Schema(description = "参与统计的有效认购/认沽配对数")
    private Integer pairCount;

    @Schema(description = "本次统计纳入的合约月份（近N期，按到期月份升序）")
    private List<Integer> nearMonthList;

    @Schema(description = "认购与认沽同时下跌的配对所含合约数")
    private Integer bothDownContractCount;

    @Schema(description = "认购与认沽同时下跌的配对数")
    private Integer bothDownPairCount;

    @Schema(description = "双跌配对数占比（%）= bothDownPairCount / pairCount × 100")
    private BigDecimal bothDownPct;

    @Schema(description = "认购与认沽同时上涨的配对所含合约数")
    private Integer bothUpContractCount;

    @Schema(description = "认购与认沽同时上涨的配对数")
    private Integer bothUpPairCount;

    @Schema(description = "双涨配对数占比（%）= bothUpPairCount / pairCount × 100")
    private BigDecimal bothUpPct;

    @Schema(description = "命中类型：BOTH_DOWN-标的上涨且期权双跌；BOTH_UP-标的下跌且期权双涨")
    private String matchType;

    @Schema(description = "当前命中类型对应的期权配对明细（按到期月份、行权价升序）")
    private List<OptionBothDownPairDTO> matchedPairList;
}
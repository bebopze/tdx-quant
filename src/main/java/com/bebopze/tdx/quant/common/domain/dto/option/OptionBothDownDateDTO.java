package com.bebopze.tdx.quant.common.domain.dto.option;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.List;


/**
 * 期权认购/认沽双跌、双涨 - 按交易日期聚合。
 *
 * @author: bebopze
 * @date: 2026/12/29
 */
@Data
public class OptionBothDownDateDTO implements Serializable {

    private static final long serialVersionUID = 1L;


    @Schema(description = "交易日期")
    private LocalDate tradeDate;

    @Schema(description = "当日满足双跌占比阈值的标的数量")
    private Integer underlyingCount;

    @Schema(description = "当日满足双跌占比阈值的标的列表")
    private List<OptionBothDownUnderlyingDTO> underlyingList;

}
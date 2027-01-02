package com.bebopze.tdx.quant.common.domain.dto.obt;

import lombok.Data;

import java.math.BigDecimal;


/**
 * 期权 BS 回测 - 某日按认购/认沽汇总的未实现盈亏（内部聚合用）
 */
@Data
public class OptionBsUnrealizedByDirectionDTO {


    private String callPutType;

    private BigDecimal unrealizedPnl;

    private BigDecimal marketValue;

}
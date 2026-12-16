package com.bebopze.tdx.quant.common.domain.dto.option;

import lombok.Data;


/**
 * 期权 - 可获取合约（/v1/universe 的一行，6 列）
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Data
public class OptionUniverseItemDTO {


    /**
     * 交易所（上交所 / 深交所 / 中金所 / 上期所 ...）
     */
    private String exchange;

    /**
     * 数据商原始代码（不能直接取数）
     */
    private String contractCode;

    /**
     * 交易所公布简称
     */
    private String shortName;

    /**
     * 取数代码（原样传给 code=）
     */
    private String code;

    /**
     * 数据状态：在市 / 已退市 / 主连
     */
    private String status;


    public boolean inMarket() {
        return "在市".equals(status);
    }
}

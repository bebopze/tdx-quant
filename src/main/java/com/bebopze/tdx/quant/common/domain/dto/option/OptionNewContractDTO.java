package com.bebopze.tdx.quant.common.domain.dto.option;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;


/**
 * 期权 - 每日新上市合约（/v1/newlist 的一行）
 *
 * <p>
 * 用作 base_option 缺失合约的元数据来源：标的代码/名称、到期日、行权价、合约单位。
 * 新上市名单只含「当日首次挂牌」，不含存量合约。
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Data
public class OptionNewContractDTO {


    /**
     * 交易所（已归一：上交所 / 深交所 / 中金所）
     */
    private String exchange;

    /**
     * 数据商原始代码（带交易所后缀，不能直接取数）
     */
    private String contractCode;

    /**
     * 取数代码
     */
    private String code;

    /**
     * 合约简称
     */
    private String shortName;

    /**
     * 首个可交易日
     */
    private LocalDate listDate;

    /**
     * 最后交易日（期权行通常为空）
     */
    private LocalDate lastTradingDay;

    /**
     * 标的代码（期权标的合约代码）
     */
    private String underlyingCode;

    /**
     * 标的名称
     */
    private String underlyingName;

    /**
     * 到期日
     */
    private LocalDate expiryDate;

    /**
     * 认购认沽（原始值：认购 / 认沽）
     */
    private String callPut;

    /**
     * 行权方式（美式 / 欧式）
     */
    private String exerciseStyle;

    /**
     * 行权价
     */
    private BigDecimal strike;

    /**
     * 合约单位（合约乘数）
     */
    private Integer contractUnit;


    /**
     * C / P（无法识别返回 null）
     */
    public String callPutType() {
        if ("认购".equals(callPut)) {
            return "C";
        }
        if ("认沽".equals(callPut)) {
            return "P";
        }
        return null;
    }
}

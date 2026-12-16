package com.bebopze.tdx.quant.common.domain.dto.option;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;


/**
 * 期权 - 日线行情（客户 C237 行情 API，19 列 CSV 的一行）
 *
 * <p>
 * 空值统一为 null（CSV 里是空字符串，不是 0）。零成交日：开/高/低为空，收盘价 = 结算价，
 * 取有效收盘价请用 {@link #resolvedClose()}。
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Data
public class OptionDailyBarDTO {


    /**
     * 日期
     */
    private LocalDate date;

    /**
     * 交易代码（= 取数代码）
     */
    private String tradeCode;

    /**
     * 行权价（ETF 期权可能为空）
     */
    private BigDecimal strike;

    /**
     * 期权简称（ETF 期权如「300ETF购3月5500」；中金所可能为空）
     */
    private String name;

    /**
     * 成交额（元；源端为推算值，仅作量能参考）
     */
    private BigDecimal amount;

    /**
     * 前结算价
     */
    private BigDecimal prevSettlement;

    private BigDecimal open;
    private BigDecimal high;
    private BigDecimal low;

    /**
     * 收盘价（零成交日为空）
     */
    private BigDecimal close;

    /**
     * 结算价
     */
    private BigDecimal settlement;

    /**
     * 成交量（ETF：张；中金所：手）
     */
    private Long volume;

    /**
     * 持仓量
     */
    private Long openInterest;

    private BigDecimal delta;
    private BigDecimal gamma;
    private BigDecimal vega;
    private BigDecimal theta;
    private BigDecimal rho;

    /**
     * 隐含波动率（交易所发布值，零成交日为空）
     */
    private BigDecimal impliedVolatility;


    /**
     * 是否有成交
     */
    public boolean hasVolume() {
        return volume != null && volume > 0;
    }

    /**
     * 有效收盘价：收盘价 -> 结算价 -> 前结算价
     *
     * <p>零成交日源端会给出「收盘价 = 0」而不是空字符串（实测 90007393 / 2026-11-23），
     * 因此 0 必须视为缺失，改用交易所结算价；否则会把整根K线写成 0 并算出 -100% 涨跌幅。
     * 结算价为显式 0 时按 0 处理（不臆造价格），仅当结算价为空才回退到前结算价。</p>
     */
    public BigDecimal resolvedClose() {
        if (close != null && close.signum() > 0) {
            return close;
        }
        if (settlement != null) {
            return settlement;
        }
        if (prevSettlement != null) {
            return prevSettlement;
        }
        return close;
    }
}

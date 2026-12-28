package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;


/**
 * 期权 BS 回测 - 标的元数据。
 */
@Data
@Schema(name = "OptionBsUnderlyingMetaDTO", description = "期权BS回测-标的元数据")
public class OptionBsUnderlyingMetaDTO {


    @Schema(description = "标的代码", example = "510300")
    private String underlyingCode;

    @Schema(description = "标的名称", example = "沪深300ETF华泰柏瑞")
    private String underlyingName;

    @Schema(description = "标的类型：1-ETF，2-指数")
    private Integer underlyingType;

    @Schema(description = "交易所类型：0-深交所，1-上交所，47-中金所")
    private Integer tdxMarketType;

    @Schema(description = "期权合约数")
    private Integer contractCount;

    @Schema(description = "合约最早上市日")
    private LocalDate startDate;

    @Schema(description = "合约最晚到期日")
    private LocalDate endDate;

    @Schema(description = "期权K线最新交易日")
    private LocalDate optionEndDate;

    @Schema(description = "标的K线最新交易日")
    private LocalDate underlyingEndDate;

    @Schema(description = "回测可用结束日 = min(optionEndDate, underlyingEndDate)")
    private LocalDate dataEndDate;


    public void setOptionEndDate(LocalDate optionEndDate) {
        this.optionEndDate = optionEndDate;
        this.dataEndDate = min(optionEndDate, this.underlyingEndDate);
    }

    public void setUnderlyingEndDate(LocalDate underlyingEndDate) {
        this.underlyingEndDate = underlyingEndDate;
        this.dataEndDate = min(this.optionEndDate, underlyingEndDate);
    }


    private static LocalDate min(LocalDate a, LocalDate b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isBefore(b) ? a : b;
    }


}
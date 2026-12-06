package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;


/**
 * 期权 BS 回测 - 月度收益。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "OptionBsMonthlyReturnDTO", description = "期权BS回测-月度收益")
public class OptionBsMonthlyReturnDTO {


    @Schema(description = "月份，yyyy-MM")
    private String month;

    @Schema(description = "月度收益率（%）")
    private double returnPct;

}
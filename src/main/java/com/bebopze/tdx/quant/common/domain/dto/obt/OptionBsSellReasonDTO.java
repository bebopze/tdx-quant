package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;


/**
 * 期权 BS 回测 - 卖出原因统计。
 */
@Data
@Schema(name = "OptionBsSellReasonDTO", description = "期权BS回测-卖出原因统计")
public class OptionBsSellReasonDTO {


    @Schema(description = "卖出原因代码")
    private String reasonCode;

    @Schema(description = "卖出原因描述")
    private String reasonDesc;

    @Schema(description = "触发次数")
    private Long cnt;


}
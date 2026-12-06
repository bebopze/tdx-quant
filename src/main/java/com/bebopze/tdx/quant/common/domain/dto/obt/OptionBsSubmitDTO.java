package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;


/**
 * 期权 BS 回测 - 创建结果。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "OptionBsSubmitDTO", description = "期权BS回测-创建结果")
public class OptionBsSubmitDTO {


    @Schema(description = "任务ID")
    private Long taskId;

    @Schema(description = "任务号")
    private String taskNo;

    @Schema(description = "状态：0排队")
    private Integer status;
}
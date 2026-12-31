package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;


/**
 * 期权 BS 回测 - 批量删除请求。
 */
@Data
@Schema(name = "OptionBsBatchDeleteDTO", description = "期权BS回测-批量逻辑删除")
public class OptionBsBatchDeleteDTO {


    @Schema(description = "待删除任务 ID 列表，单次最多 500 个")
    private List<Long> ids;
}
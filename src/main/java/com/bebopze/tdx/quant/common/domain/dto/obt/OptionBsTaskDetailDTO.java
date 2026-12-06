package com.bebopze.tdx.quant.common.domain.dto.obt;

import com.bebopze.tdx.quant.dal.entity.ObtTaskDO;
import com.bebopze.tdx.quant.optionbs.OptionBtParams;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.ArrayList;
import java.util.List;


/**
 * 期权 BS 回测 - 任务详情。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Schema(name = "OptionBsTaskDetailDTO", description = "期权BS回测-任务详情")
public class OptionBsTaskDetailDTO extends ObtTaskDO {


    @Schema(description = "任务参数快照")
    private OptionBtParams params;

    @Schema(description = "净值记录数")
    private Integer equityCount;

    @Schema(description = "持仓日期列表")
    private List<String> positionDates = new ArrayList<>();
}
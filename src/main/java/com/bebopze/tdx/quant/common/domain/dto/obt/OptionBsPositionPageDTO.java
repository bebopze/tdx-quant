package com.bebopze.tdx.quant.common.domain.dto.obt;

import com.bebopze.tdx.quant.dal.entity.ObtDailyPositionDO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;


/**
 * 期权 BS 回测 - 每日持仓分页响应。
 */
@Data
@Schema(name = "OptionBsPositionPageDTO", description = "期权BS回测-每日持仓分页")
public class OptionBsPositionPageDTO {


    @Schema(description = "持仓列表")
    private List<ObtDailyPositionDO> list = new ArrayList<>();

    @Schema(description = "总记录数")
    private long total;

    @Schema(description = "查询交易日")
    private String date;

    @Schema(description = "当前页码")
    private int page;

    @Schema(description = "每页大小")
    private int size;

}
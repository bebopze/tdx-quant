package com.bebopze.tdx.quant.common.domain.dto.market;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;

/**
 * 大盘中期顶底区间（来源 qa_market_mid_cycle）。
 * market_mid_status: 1-底部；2-底->顶；3-顶部；4-顶->底。
 */
@Data
public class MarketCyclePhaseDTO implements Serializable {

    @Schema(description = "底部/顶部枢轴日")
    private LocalDate startDate;

    @Schema(description = "下一个枢轴日；进行中周期为查询结束日")
    private LocalDate endDate;

    @Schema(description = "方向：UP-底到顶；DOWN-顶到底")
    private String type;

    @Schema(description = "开始标签：底/顶")
    private String startLabel;

    @Schema(description = "结束标签：顶/底/当前")
    private String endLabel;

    @Schema(description = "起始枢轴状态：1-底；3-顶")
    private Integer startStatus;

    @Schema(description = "结束枢轴状态：1-底；3-顶；进行中为空")
    private Integer endStatus;

    @Schema(description = "是否进行中")
    private Boolean open;
}
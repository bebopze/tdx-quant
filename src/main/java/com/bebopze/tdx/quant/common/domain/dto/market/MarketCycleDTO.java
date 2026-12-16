package com.bebopze.tdx.quant.common.domain.dto.market;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;


/**
 * 大盘中期顶底 - 当前日期所属周期。
 *
 * <p>来源 qa_market_mid_cycle：
 * market_mid_status 1-底部；2-底->顶；3-顶部；4-顶->底。</p>
 *
 * <p>返回的是“底/顶”两个枢轴日期，不返回具体指数点位；
 * 具体标的/ETF/期权的高低点由前端在对应 K 线区间内二次计算。</p>
 *
 * @author: bebopze
 * @date: 2026/11/29
 */
@Data
public class MarketCycleDTO implements Serializable {

    private static final long serialVersionUID = 1L;


    @Schema(description = "查询日期")
    private LocalDate date;

    @Schema(description = "查询日期对应的 qa_market_mid_cycle 状态：1-底部；2-底->顶；3-顶部；4-顶->底")
    private Integer status;

    @Schema(description = "周期方向：UP-底到顶；DOWN-顶到底")
    private String type;

    @Schema(description = "周期开始日期（底/顶枢轴）")
    private LocalDate startDate;

    @Schema(description = "周期结束日期（顶/底枢轴；进行中周期为查询日期）")
    private LocalDate endDate;

    @Schema(description = "开始枢轴标签：底/顶")
    private String startLabel;

    @Schema(description = "结束枢轴标签：顶/底/当前")
    private String endLabel;

    @Schema(description = "是否为尚未出现下一个枢轴的进行中周期")
    private Boolean open;

    @Schema(description = "查询日期的 底_DAY")
    private Integer lowDay;

    @Schema(description = "查询日期的 顶_DAY")
    private Integer highDay;
}
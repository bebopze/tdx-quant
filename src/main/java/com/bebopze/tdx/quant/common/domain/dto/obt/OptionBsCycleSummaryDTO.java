package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;


/**
 * 顶/底信号区间（phase）的收益摘要。周期边界与现有详情页 phase 保持一致：
 * 本期 start=sigDate，end=下一信号日（最后一段到任务最后交易日）；边界信号日被相邻两段共用。
 *
 * 字段口径与 /api/option/backtest/{id}/stats?from&to 的阶段统计一致。
 */
@Data
@Schema(name = "OptionBsCycleSummaryDTO", description = "顶底周期收益摘要")
public class OptionBsCycleSummaryDTO {

    @Schema(description = "唯一键：start|end（cycleId 可能因顶底交替重复，不作为UI选择键）")
    private String key;

    @Schema(description = "按时间顺序的区间序号（1开始）")
    private int seq;

    @Schema(description = "信号周期号（仅展示；不保证全局唯一）")
    private Integer cycleId;

    @Schema(description = "信号类型：1=底→顶(认购周期)，3=顶→底(认沽周期)")
    private int signalType;

    private LocalDate startDate;
    private LocalDate endDate;

    @Schema(description = "自然日跨度")
    private int calendarDays;
    @Schema(description = "净值日数")
    private int tradingDays;

    private BigDecimal startEquity;
    private BigDecimal finalEquity;

    private double periodReturnPct;
    private double annualReturnPct;

    private double maxDrawdownPct;
    private double startDrawdownPct;
    @Schema(description = "起点→最高：最高点排除起点；单日区间为空")
    private Double startMaxReturnPct;
    private double sharpe;
    @Schema(description = "卡玛比率 = 阶段年化收益率 / |最大回撤（峰→谷）|，标准口径")
    private double calmar;
    private double winRatePct;
    private long tradeCount;

    private LocalDate maxDrawdownPeakDate;
    private LocalDate maxDrawdownTroughDate;
    private LocalDate startDrawdownLowDate;
    private LocalDate startMaxReturnHighDate;

}
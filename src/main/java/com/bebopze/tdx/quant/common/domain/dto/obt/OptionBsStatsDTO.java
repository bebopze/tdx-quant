package com.bebopze.tdx.quant.common.domain.dto.obt;

import com.bebopze.tdx.quant.dal.entity.ObtDailyEquityDO;
import com.bebopze.tdx.quant.dal.entity.ObtSignalEventDO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;


/**
 * 期权 BS 回测 - 统计、风险、月度收益与归因。
 */
@Data
@Schema(name = "OptionBsStatsDTO", description = "期权BS回测-统计结果")
public class OptionBsStatsDTO {


    @Schema(description = "任务详情")
    private OptionBsTaskDetailDTO task;

    @Schema(description = "净值曲线")
    private List<ObtDailyEquityDO> equity = new ArrayList<>();

    @Schema(description = "风险指标")
    private OptionBsRiskMetricsDTO riskMetrics;

    @Schema(description = "月度收益")
    private List<OptionBsMonthlyReturnDTO> monthlyReturns = new ArrayList<>();

    @Schema(description = "卖出原因统计")
    private List<OptionBsSellReasonDTO> sellReasons = new ArrayList<>();

    @Schema(description = "卖出原因收益贡献：按每笔卖出实际原因归属已实现盈亏")
    private List<OptionBsSellReasonContributionDTO> sellReasonContribution = new ArrayList<>();

    @Schema(description = "标的收益贡献")
    private List<OptionBsContributionDTO> contribution = new ArrayList<>();

    @Schema(description = "标的盈亏贡献（全区间累计或 from/to 阶段；已实现+未实现变动-买入费用）")
    private List<OptionBsPeriodContributionDTO> periodContribution = new ArrayList<>();

    @Schema(description = "阶段方向盈亏拆分：本轮买入方向 vs 上轮结转方向（仅阶段请求返回）")
    private OptionBsPhaseDirectionContributionDTO phaseDirectionContribution;

    @Schema(description = "标的买入金额及占比（仅新开仓/加仓，不含换月建仓）")
    private List<OptionBsBuyAllocationDTO> buyAllocation = new ArrayList<>();

    @Schema(description = "信号事件")
    private List<ObtSignalEventDO> signals = new ArrayList<>();

    @Schema(description = "交易笔数")
    private long tradeCount;

    @Schema(description = "顶底周期收益摘要（仅全区间stats返回；按信号日切分）")
    private List<OptionBsCycleSummaryDTO> cycleSummaries = new ArrayList<>();
}

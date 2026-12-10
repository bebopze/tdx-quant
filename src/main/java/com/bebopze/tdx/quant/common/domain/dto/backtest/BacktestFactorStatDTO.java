package com.bebopze.tdx.quant.common.domain.dto.backtest;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;


/**
 * 回测 TOP-N 结果中的 B 策略因子出现频率
 *
 * @author bebopze
 * @since 2026/12/8
 */
@Data
@Schema(name = "BacktestFactorStatDTO", description = "回测TOP-N-B策略因子统计")
public class BacktestFactorStatDTO {


    @Schema(description = "ext_data 因子名", example = "XZZB")
    private String factor;

    @Schema(description = "出现任务数")
    private int count;

    @Schema(description = "出现频率（%）")
    private BigDecimal frequencyPct;

    @Schema(description = "平均结束净值")
    private BigDecimal avgFinalNav;

    @Schema(description = "最高结束净值")
    private BigDecimal maxFinalNav;

    @Schema(description = "平均总收益率（%）")
    private BigDecimal avgTotalReturnPct;

    @Schema(description = "示例任务ID（最多50个）")
    private List<Long> taskIds = new ArrayList<>();

}
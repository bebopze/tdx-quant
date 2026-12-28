package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;


/**
 * 期权 BS 回测 - 标的收益贡献统计。
 */
@Data
@Schema(name = "OptionBsContributionDTO", description = "期权BS回测-标的收益贡献")
public class OptionBsContributionDTO {


    @Schema(description = "标的代码")
    private String underlyingCode;

    @Schema(description = "已实现盈亏合计")
    private BigDecimal pnl;

    @Schema(description = "收益贡献占比（%）：标的已实现盈亏 / 全部标的已实现盈亏合计 * 100；带符号，合计为0时为空")
    private BigDecimal contributionPct;

    @Schema(description = "平仓笔数")
    private Long cnt;
}

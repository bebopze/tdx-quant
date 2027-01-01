package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;


/**
 * 期权 BS 回测 - 卖出原因收益贡献统计。
 */
@Data
@Schema(name = "OptionBsSellReasonContributionDTO", description = "期权BS回测-卖出原因收益贡献")
public class OptionBsSellReasonContributionDTO {


    @Schema(description = "卖出原因代码")
    private String reasonCode;

    @Schema(description = "卖出原因描述")
    private String reasonDesc;

    @Schema(description = "已实现盈亏合计：按逐笔卖出成交价、移动加权平均成本、合约乘数和卖出费用计算")
    private BigDecimal pnl;

    @Schema(description = "收益贡献占比（%）：该原因已实现盈亏 / 全部原因已实现盈亏合计 * 100；带符号，合计为0时为空")
    private BigDecimal contributionPct;

    @Schema(description = "卖出成交笔数")
    private Long cnt;

}
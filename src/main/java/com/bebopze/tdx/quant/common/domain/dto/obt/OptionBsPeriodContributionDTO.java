package com.bebopze.tdx.quant.common.domain.dto.obt;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;


/**
 * 期权 BS 回测 - 阶段区间标的盈亏贡献。
 *
 * <p>用于阶段视图，与阶段权益收益口径一致：</p>
 * <p>阶段盈亏 = 区间卖出已实现盈亏（>起始日且 <=结束日，已扣卖出费用）
 * + 期末未实现盈亏 - 期初未实现盈亏 - 区间买入费用。</p>
 */
@Data
@Schema(name = "OptionBsPeriodContributionDTO", description = "期权BS回测-阶段区间标的盈亏贡献（含浮盈变动和买入费用）")
public class OptionBsPeriodContributionDTO {


    @Schema(description = "标的代码")
    private String underlyingCode;

    @Schema(description = "阶段盈亏合计（元）= 区间卖出已实现盈亏 + 期末未实现 - 期初未实现 - 区间买入费用")
    private BigDecimal pnl;

    @Schema(description = "阶段盈亏贡献占比（%）：标的阶段盈亏 / 全部标的阶段盈亏合计 * 100；合计为0时为空")
    private BigDecimal contributionPct;

    @Schema(description = "区间卖出已实现盈亏（>起始日且<=结束日，已扣卖出费用）")
    private BigDecimal realizedPnl;

    @Schema(description = "未实现盈亏变动（期末 - 期初）")
    private BigDecimal unrealizedChangePnl;

    @Schema(description = "区间买入费用（>起始日且<=结束日）")
    private BigDecimal buyFee;

}
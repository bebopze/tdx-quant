package com.bebopze.tdx.quant.dal.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * <p>
 * 期权BS回测-平仓记录
 * </p>
 *
 * @author bebopze
 * @since 2026-11-26
 */
@Getter
@Setter
@ToString
@TableName("obt_close_record")
@Schema(name = "ObtCloseRecordDO", description = "期权BS回测-平仓记录")
public class ObtCloseRecordDO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    @Schema(description = "主键ID")
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 回测任务ID（obt_task.id）
     */
    @Schema(description = "回测任务ID（obt_task.id）")
    @TableField("task_id")
    private Long taskId;

    /**
     * 信号周期ID
     */
    @Schema(description = "信号周期ID")
    @TableField("cycle_id")
    private Integer cycleId;

    /**
     * 标的代码
     */
    @Schema(description = "标的代码")
    @TableField("underlying_code")
    private String underlyingCode;

    /**
     * 期权合约代码
     */
    @Schema(description = "期权合约代码")
    @TableField("option_code")
    private String optionCode;

    /**
     * 期权合约名称
     */
    @Schema(description = "期权合约名称")
    @TableField("option_name")
    private String optionName;

    /**
     * 合约类型：C-认购；P-认沽
     */
    @Schema(description = "合约类型：C-认购；P-认沽")
    @TableField("call_put_type")
    private String callPutType;

    /**
     * 开仓日期
     */
    @Schema(description = "开仓日期")
    @TableField("open_date")
    private LocalDate openDate;

    /**
     * 平仓日期
     */
    @Schema(description = "平仓日期")
    @TableField("close_date")
    private LocalDate closeDate;

    /**
     * 平仓数量（张）
     */
    @Schema(description = "平仓数量（张）")
    @TableField("qty")
    private Integer qty;

    /**
     * 开仓均价
     */
    @Schema(description = "开仓均价")
    @TableField("avg_cost")
    private BigDecimal avgCost;

    /**
     * 平仓均价
     */
    @Schema(description = "平仓均价")
    @TableField("avg_sell_price")
    private BigDecimal avgSellPrice;

    /**
     * 已实现盈亏（元）
     */
    @Schema(description = "已实现盈亏（元）")
    @TableField("realized_pnl")
    private BigDecimal realizedPnl;

    /**
     * 平仓收益率（%）
     */
    @Schema(description = "平仓收益率（%）")
    @TableField("pnl_pct")
    private BigDecimal pnlPct;

    /**
     * 持有交易日数
     */
    @Schema(description = "持有交易日数")
    @TableField("hold_days")
    private Integer holdDays;

    /**
     * 持仓期间最大浮盈（%）
     */
    @Schema(description = "持仓期间最大浮盈（%）")
    @TableField("max_pnl_pct")
    private BigDecimal maxPnlPct;

    /**
     * 持仓期间最大浮亏（%）
     */
    @Schema(description = "持仓期间最大浮亏（%）")
    @TableField("min_pnl_pct")
    private BigDecimal minPnlPct;

    /**
     * 平仓原因编码
     */
    @Schema(description = "平仓原因编码")
    @TableField("close_reason")
    private String closeReason;

    /**
     * 平仓原因描述
     */
    @Schema(description = "平仓原因描述")
    @TableField("close_reason_desc")
    private String closeReasonDesc;

}

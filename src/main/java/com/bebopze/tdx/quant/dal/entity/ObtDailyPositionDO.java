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
 * 期权BS回测-每日持仓
 * </p>
 *
 * @author bebopze
 * @since 2026-11-26
 */
@Getter
@Setter
@ToString
@TableName("obt_daily_position")
@Schema(name = "ObtDailyPositionDO", description = "期权BS回测-每日持仓")
public class ObtDailyPositionDO implements Serializable {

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
     * 持仓日期
     */
    @Schema(description = "持仓日期")
    @TableField("trade_date")
    private LocalDate tradeDate;

    /**
     * 标的代码
     */
    @Schema(description = "标的代码")
    @TableField("underlying_code")
    private String underlyingCode;

    /**
     * 标的名称
     */
    @Schema(description = "标的名称")
    @TableField("underlying_name")
    private String underlyingName;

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
     * 行权价
     */
    @Schema(description = "行权价")
    @TableField("strike_price")
    private BigDecimal strikePrice;

    /**
     * 合约月份（yyyyMM）
     */
    @Schema(description = "合约月份（yyyyMM）")
    @TableField("contract_month")
    private Integer contractMonth;

    /**
     * 合约到期日
     */
    @Schema(description = "合约到期日")
    @TableField("expiry_date")
    private LocalDate expiryDate;

    /**
     * 合约乘数
     */
    @Schema(description = "合约乘数")
    @TableField("multiplier")
    private Integer multiplier;

    /**
     * 持仓数量（张）
     */
    @Schema(description = "持仓数量（张）")
    @TableField("qty")
    private Integer qty;

    /**
     * 持仓均价
     */
    @Schema(description = "持仓均价")
    @TableField("avg_cost")
    private BigDecimal avgCost;

    /**
     * 当日收盘价
     */
    @Schema(description = "当日收盘价")
    @TableField("close_price")
    private BigDecimal closePrice;

    /**
     * 持仓成本金额（元）
     */
    @Schema(description = "持仓成本金额（元）")
    @TableField("cost_amount")
    private BigDecimal costAmount;

    /**
     * 持仓市值（元）
     */
    @Schema(description = "持仓市值（元）")
    @TableField("market_value")
    private BigDecimal marketValue;

    /**
     * 浮动盈亏（元）
     */
    @Schema(description = "浮动盈亏（元）")
    @TableField("unrealized_pnl")
    private BigDecimal unrealizedPnl;

    /**
     * 持仓收益率（%）
     */
    @Schema(description = "持仓收益率（%）")
    @TableField("pnl_pct")
    private BigDecimal pnlPct;

    /**
     * 组合权重（%）
     */
    @Schema(description = "组合权重（%）")
    @TableField("weight_pct")
    private BigDecimal weightPct;

    /**
     * 持有交易日数
     */
    @Schema(description = "持有交易日数")
    @TableField("hold_days")
    private Integer holdDays;

    /**
     * 建仓原因
     */
    @Schema(description = "建仓原因")
    @TableField("open_reason")
    private String openReason;

    /**
     * 虚实值：ITM-实值；ATM-平值；OTM-虚值
     */
    @Schema(description = "虚实值：ITM-实值；ATM-平值；OTM-虚值")
    @TableField("moneyness")
    private String moneyness;

    /**
     * 是否使用缺失行情：0-否；1-是
     */
    @Schema(description = "是否使用缺失行情：0-否；1-是")
    @TableField("stale_flag")
    private Integer staleFlag;

}
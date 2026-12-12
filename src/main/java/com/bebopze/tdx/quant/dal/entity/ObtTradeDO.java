package com.bebopze.tdx.quant.dal.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * <p>
 * 期权BS回测-交易明细
 * </p>
 *
 * @author bebopze
 * @since 2026-11-26
 */
@Getter
@Setter
@ToString
@TableName("obt_trade")
@Schema(name = "ObtTradeDO", description = "期权BS回测-交易明细")
public class ObtTradeDO implements Serializable {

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
     * 交易日
     */
    @Schema(description = "交易日")
    @TableField("trade_date")
    private LocalDate tradeDate;

    /**
     * 成交时间
     */
    @Schema(description = "成交时间")
    @TableField("trade_time")
    @JsonFormat(pattern = "HH:mm:ss")
    private LocalTime tradeTime;

    /**
     * 当日成交序号
     */
    @Schema(description = "当日成交序号")
    @TableField("seq")
    private Integer seq;

    /**
     * 交易方向：1-买入；2-卖出
     */
    @Schema(description = "交易方向：1-买入；2-卖出")
    @TableField("trade_type")
    private Integer tradeType;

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
     * 成交价
     */
    @Schema(description = "成交价")
    @TableField("price")
    private BigDecimal price;

    /**
     * 成交数量（张）
     */
    @Schema(description = "成交数量（张）")
    @TableField("qty")
    private Integer qty;

    /**
     * 合约乘数
     */
    @Schema(description = "合约乘数")
    @TableField("multiplier")
    private Integer multiplier;

    /**
     * 成交金额（元）
     */
    @Schema(description = "成交金额（元）")
    @TableField("amount")
    private BigDecimal amount;

    /**
     * 交易费用（元）
     */
    @Schema(description = "交易费用（元）")
    @TableField("fee")
    private BigDecimal fee;

    /**
     * 触发规则编码
     */
    @Schema(description = "触发规则编码")
    @TableField("reason_code")
    private String reasonCode;

    /**
     * 触发规则描述
     */
    @Schema(description = "触发规则描述")
    @TableField("reason_desc")
    private String reasonDesc;

    /**
     * 触发值
     */
    @Schema(description = "触发值")
    @TableField("trigger_value")
    private BigDecimal triggerValue;

    /**
     * 成交后现金（元）
     */
    @Schema(description = "成交后现金（元）")
    @TableField("cash_after")
    private BigDecimal cashAfter;

    /**
     * 成交后持仓数量（张）
     */
    @Schema(description = "成交后持仓数量（张）")
    @TableField("qty_after")
    private Integer qtyAfter;

    /**
     * 信号周期ID
     */
    @Schema(description = "信号周期ID")
    @TableField("cycle_id")
    private Integer cycleId;

    /**
     * 信号日期
     */
    @Schema(description = "信号日期")
    @TableField("signal_date")
    private LocalDate signalDate;

    /**
     * 是否顺延成交：0-否；1-是
     */
    @Schema(description = "是否顺延成交：0-否；1-是")
    @TableField("deferred_flag")
    private Integer deferredFlag;


}
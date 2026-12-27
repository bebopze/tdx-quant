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
 * 期权BS回测-每日净值
 * </p>
 *
 * @author bebopze
 * @since 2026-11-26
 */
@Getter
@Setter
@ToString
@TableName("obt_daily_equity")
@Schema(name = "ObtDailyEquityDO", description = "期权BS回测-每日净值")
public class ObtDailyEquityDO implements Serializable {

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
     * 单位净值
     */
    @Schema(description = "单位净值")
    @TableField("nav")
    private BigDecimal nav;

    /**
     * 总权益（元）
     */
    @Schema(description = "总权益（元）")
    @TableField("equity")
    private BigDecimal equity;

    /**
     * 现金（元）
     */
    @Schema(description = "现金（元）")
    @TableField("cash")
    private BigDecimal cash;

    /**
     * 持仓市值（元）
     */
    @Schema(description = "持仓市值（元）")
    @TableField("market_value")
    private BigDecimal marketValue;

    /**
     * 仓位占比（%）
     */
    @Schema(description = "仓位占比（%）")
    @TableField("position_pct")
    private BigDecimal positionPct;

    /**
     * 当日收益率（%）
     */
    @Schema(description = "当日收益率（%）")
    @TableField("daily_return_pct")
    private BigDecimal dailyReturnPct;

    /**
     * 累计收益率（%）
     */
    @Schema(description = "累计收益率（%）")
    @TableField("cum_return_pct")
    private BigDecimal cumReturnPct;

    /**
     * 当前回撤（%）
     */
    @Schema(description = "当前回撤（%）")
    @TableField("drawdown_pct")
    private BigDecimal drawdownPct;

    /**
     * 所属周期起点回撤（%）：min(0, 当日nav / 所属周期起点nav - 1) * 100。
     * 周期起点取信号日nav；结束信号日归上一周期，下一周期从次一净值日起仍以该信号日nav为起点；
     * 首个信号日前以回测首个净值日为前缀起点。仅用于详情页“回撤（距起点）”逐日曲线。
     */
    @Schema(description = "所属顶/底周期起点回撤（%）：min(0,当日nav/所属周期起点nav-1)*100；结束信号日归上一周期，首个信号日前以回测首日nav为前缀起点")
    @TableField("cycle_start_drawdown_pct")
    private BigDecimal cycleStartDrawdownPct;

    /**
     * 基准收盘价
     */
    @Schema(description = "基准收盘价")
    @TableField("benchmark_close")
    private BigDecimal benchmarkClose;

    /**
     * 基准净值
     */
    @Schema(description = "基准净值")
    @TableField("benchmark_nav")
    private BigDecimal benchmarkNav;

    /**
     * 基准收益率（%）
     */
    @Schema(description = "基准收益率（%）")
    @TableField("benchmark_return_pct")
    private BigDecimal benchmarkReturnPct;

    /**
     * 信号类型：1-底部；3-顶部
     */
    @Schema(description = "信号类型：1-底部；3-顶部")
    @TableField("signal_type")
    private Integer signalType;

    /**
     * 信号状态
     */
    @Schema(description = "信号状态")
    @TableField("signal_status")
    private String signalStatus;

    /**
     * 持仓合约数
     */
    @Schema(description = "持仓合约数")
    @TableField("position_count")
    private Integer positionCount;

    /**
     * 当日交易费用（元）
     */
    @Schema(description = "当日交易费用（元）")
    @TableField("fee")
    private BigDecimal fee;

    /**
     * 是否使用缺失行情：0-否；1-是
     */
    @Schema(description = "是否使用缺失行情：0-否；1-是")
    @TableField("stale_flag")
    private Integer staleFlag;

    /**
     * 当日买入金额（查询聚合，非表字段）
     */
    @Schema(description = "当日买入金额")
    @TableField(exist = false)
    private BigDecimal buyAmount;

    /**
     * 当日卖出金额（查询聚合，非表字段）
     */
    @Schema(description = "当日卖出金额")
    @TableField(exist = false)
    private BigDecimal sellAmount;

    /**
     * 当日认购持仓市值（查询聚合，非表字段）
     */
    @Schema(description = "当日认购持仓市值")
    @TableField(exist = false)
    private BigDecimal callMarketValue;

    /**
     * 当日认沽持仓市值（查询聚合，非表字段）
     */
    @Schema(description = "当日认沽持仓市值")
    @TableField(exist = false)
    private BigDecimal putMarketValue;


}

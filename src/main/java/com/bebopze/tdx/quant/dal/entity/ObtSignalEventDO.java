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
 * 期权BS回测-信号事件
 * </p>
 *
 * @author bebopze
 * @since 2026-11-26
 */
@Getter
@Setter
@ToString
@TableName("obt_signal_event")
@Schema(name = "ObtSignalEventDO", description = "期权BS回测-信号事件")
public class ObtSignalEventDO implements Serializable {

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
     * 信号日期
     */
    @Schema(description = "信号日期")
    @TableField("signal_date")
    private LocalDate signalDate;

    /**
     * 原始规范化信号日期（未偏移前）
     */
    @Schema(description = "原始规范化信号日期（未偏移前）")
    @TableField("source_signal_date")
    private LocalDate sourceSignalDate;

    /**
     * 冲突降级后实际生效的交易日偏移
     */
    @Schema(description = "实际生效的交易日偏移（冲突降级后）")
    @TableField("applied_offset_days")
    private Integer appliedOffsetDays;

    /**
     * 信号执行日期
     */
    @Schema(description = "信号执行日期")
    @TableField("exec_date")
    private LocalDate execDate;

    /**
     * 信号前状态
     */
    @Schema(description = "信号前状态")
    @TableField("prev_status")
    private Integer prevStatus;

    /**
     * 信号类型：1-底部；3-顶部
     */
    @Schema(description = "信号类型：1-底部；3-顶部")
    @TableField("signal_type")
    private Integer signalType;

    /**
     * 信号周期ID
     */
    @Schema(description = "信号周期ID")
    @TableField("cycle_id")
    private Integer cycleId;

    /**
     * 参考标的代码
     */
    @Schema(description = "参考标的代码")
    @TableField("ref_underlying")
    private String refUnderlying;

    /**
     * 参考标收盘价
     */
    @Schema(description = "参考标收盘价")
    @TableField("ref_close")
    private BigDecimal refClose;

    /**
     * 大盘底部距今天数
     */
    @Schema(description = "大盘底部距今天数")
    @TableField("market_low_day")
    private Integer marketLowDay;

    /**
     * 大盘顶部距今天数
     */
    @Schema(description = "大盘顶部距今天数")
    @TableField("market_high_day")
    private Integer marketHighDay;

    /**
     * MA50占比（%）
     */
    @Schema(description = "MA50占比（%）")
    @TableField("ma50_pct")
    private BigDecimal ma50Pct;

    /**
     * 建议仓位占比（%）
     */
    @Schema(description = "建议仓位占比（%）")
    @TableField("position_pct")
    private BigDecimal positionPct;

    /**
     * 是否已处理：0-否；1-是
     */
    @Schema(description = "是否已处理：0-否；1-是")
    @TableField("processed_flag")
    private Integer processedFlag;

}
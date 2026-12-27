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
import java.time.LocalDateTime;

/**
 * <p>
 * 期权BS回测-任务
 * </p>
 *
 * @author bebopze
 * @since 2026-11-26
 */
@Getter
@Setter
@ToString
@TableName("obt_task")
@Schema(name = "ObtTaskDO", description = "期权BS回测-任务")
public class ObtTaskDO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    @Schema(description = "主键ID")
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 任务号（OBTyyyyMMdd-0001）
     */
    @Schema(description = "任务号（OBTyyyyMMdd-0001）")
    @TableField("task_no")
    private String taskNo;

    /**
     * 任务名称
     */
    @Schema(description = "任务名称")
    @TableField("task_name")
    private String taskName;

    /**
     * 任务状态：0-排队；1-运行；2-成功；3-失败；4-取消
     */
    @Schema(description = "任务状态：0-排队；1-运行；2-成功；3-失败；4-取消")
    @TableField("status")
    private Integer status;

    /**
     * 执行进度（0-100）
     */
    @Schema(description = "执行进度（0-100）")
    @TableField("progress")
    private Integer progress;

    /**
     * 回测起始日期
     */
    @Schema(description = "回测起始日期")
    @TableField("start_date")
    private LocalDate startDate;

    /**
     * 回测结束日期
     */
    @Schema(description = "回测结束日期")
    @TableField("end_date")
    private LocalDate endDate;

    /**
     * 实际首个有信号/有合约的交易日
     */
    @Schema(description = "实际首个有信号/有合约的交易日")
    @TableField("actual_start_date")
    private LocalDate actualStartDate;

    /**
     * 初始本金（元）
     */
    @Schema(description = "初始本金（元）")
    @TableField("initial_capital")
    private BigDecimal initialCapital;

    /**
     * 期权标的代码（逗号分隔）
     */
    @Schema(description = "期权标的代码（逗号分隔）")
    @TableField("underlying_codes")
    private String underlyingCodes;

    /**
     * 信号模式：BOTTOM-底部；TOP-顶部；BOTH-底部+顶部
     */
    @Schema(description = "信号模式：BOTTOM-底部；TOP-顶部；BOTH-底部+顶部")
    @TableField("signal_mode")
    private String signalMode;

    /**
     * 合约月份选择：逗号分隔的挂牌层级（1=当期、2=次级、3=次2级、4=次3级），如 "1,2,3"；
     * 兼容旧任务 NEAREST / QUARTER / NEXT2
     */
    @Schema(description = "合约月份选择：逗号分隔的挂牌层级（1当期/2次级/3次2级/4次3级），如 1,2,3；兼容旧 NEAREST/QUARTER/NEXT2")
    @TableField("month_mode")
    private String monthMode;

    /**
     * 行权价选择模式：逗号分隔的档位代码（ITM1..ITM5、ATM、OTM1..OTM5）
     */
    @Schema(description = "行权价选择模式：逗号分隔的档位代码（ITM1..ITM5、ATM、OTM1..OTM5）")
    @TableField("strike_mode")
    private String strikeMode;

    /**
     * 全部回测参数快照（JSON）
     */
    @Schema(description = "全部回测参数快照（JSON）")
    @TableField("params_json")
    private String paramsJson;

    /**
     * 回测引擎版本
     */
    @Schema(description = "回测引擎版本")
    @TableField("engine_version")
    private String engineVersion;

    /**
     * 数据快照日期/批次
     */
    @Schema(description = "数据快照日期/批次")
    @TableField("data_version")
    private String dataVersion;

    /**
     * 期末总权益（元）
     */
    @Schema(description = "期末总权益（元）")
    @TableField("final_equity")
    private BigDecimal finalEquity;

    /**
     * 总收益率（%）
     */
    @Schema(description = "总收益率（%）")
    @TableField("total_return_pct")
    private BigDecimal totalReturnPct;

    /**
     * 年化收益率（%）
     */
    @Schema(description = "年化收益率（%）")
    @TableField("annual_return_pct")
    private BigDecimal annualReturnPct;

    /**
     * 最大回撤（峰→谷，%）
     */
    @Schema(description = "最大回撤（峰→谷，%）：任一前高到其后低点的最大跌幅")
    @TableField("max_drawdown_pct")
    private BigDecimal maxDrawdownPct;

    /**
     * 最大回撤（起点→谷，%）：全时间段“回撤（距起点）”逐日曲线的最大回撤（取最深负值）。
     * 回测完成时由引擎计算并持久化，列表直接读取/排序。
     */
    @Schema(description = "最大回撤（起点→谷，%）：全时间段“回撤（距起点）”逐日曲线的最大回撤（最深负值）")
    @TableField("start_drawdown_pct")
    private BigDecimal startDrawdownPct;

    /**
     * 最大回撤的前高日期
     */
    @Schema(description = "最大回撤的前高日期（峰值日）")
    @TableField("max_drawdown_start")
    private LocalDate maxDrawdownStart;

    /**
     * 最大回撤的后续低点日期
     */
    @Schema(description = "最大回撤的后续低点日期（谷值日）")
    @TableField("max_drawdown_end")
    private LocalDate maxDrawdownEnd;

    /**
     * 最大回撤持续天数
     */
    @Schema(description = "最大回撤持续天数")
    @TableField("max_drawdown_days")
    private Integer maxDrawdownDays;

    /**
     * 夏普比率
     */
    @Schema(description = "夏普比率")
    @TableField("sharpe_ratio")
    private BigDecimal sharpeRatio;

    /**
     * 索提诺比率
     */
    @Schema(description = "索提诺比率")
    @TableField("sortino_ratio")
    private BigDecimal sortinoRatio;

    /**
     * 卡玛比率
     */
    @Schema(description = "卡玛比率")
    @TableField("calmar_ratio")
    private BigDecimal calmarRatio;

    /**
     * 年化波动率（%）
     */
    @Schema(description = "年化波动率（%）")
    @TableField("volatility_pct")
    private BigDecimal volatilityPct;

    /**
     * 胜率（%）
     */
    @Schema(description = "胜率（%）")
    @TableField("win_rate_pct")
    private BigDecimal winRatePct;

    /**
     * 盈亏比
     */
    @Schema(description = "盈亏比")
    @TableField("profit_factor")
    private BigDecimal profitFactor;

    /**
     * 总成交笔数
     */
    @Schema(description = "总成交笔数")
    @TableField("total_trades")
    private Integer totalTrades;

    /**
     * 买入成交笔数
     */
    @Schema(description = "买入成交笔数")
    @TableField("buy_trades")
    private Integer buyTrades;

    /**
     * 卖出成交笔数
     */
    @Schema(description = "卖出成交笔数")
    @TableField("sell_trades")
    private Integer sellTrades;

    /**
     * 回测交易日数
     */
    @Schema(description = "回测交易日数")
    @TableField("total_days")
    private Integer totalDays;

    /**
     * 平均仓位（%）
     */
    @Schema(description = "平均仓位（%）")
    @TableField("avg_position_pct")
    private BigDecimal avgPositionPct;

    /**
     * 总交易费用（元）
     */
    @Schema(description = "总交易费用（元）")
    @TableField("total_fee")
    private BigDecimal totalFee;

    /**
     * 信号次数
     */
    @Schema(description = "信号次数")
    @TableField("signal_count")
    private Integer signalCount;

    /**
     * 任务开始时间
     */
    @Schema(description = "任务开始时间")
    @TableField("started_at")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime startedAt;

    /**
     * 任务结束时间
     */
    @Schema(description = "任务结束时间")
    @TableField("finished_at")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime finishedAt;

    /**
     * 任务耗时（毫秒）
     */
    @Schema(description = "任务耗时（毫秒）")
    @TableField("duration_ms")
    private Long durationMs;

    /**
     * 失败错误信息
     */
    @Schema(description = "失败错误信息")
    @TableField("error_msg")
    private String errorMsg;

    /**
     * 创建人
     */
    @Schema(description = "创建人")
    @TableField("creator")
    private String creator;

    /**
     * 是否收藏：0-否；1-是
     */
    @Schema(description = "是否收藏：0-否；1-是")
    @TableField("favorite_flag")
    private Integer favoriteFlag;

    /**
     * 是否逻辑删除：0-否；1-是
     */
    @Schema(description = "是否逻辑删除：0-否；1-是")
    @TableField("deleted_flag")
    private Integer deletedFlag;

    /**
     * 创建时间
     */
    @Schema(description = "创建时间")
    @TableField("gmt_create")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime gmtCreate;

    /**
     * 更新时间
     */
    @Schema(description = "更新时间")
    @TableField("gmt_modify")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime gmtModify;

}

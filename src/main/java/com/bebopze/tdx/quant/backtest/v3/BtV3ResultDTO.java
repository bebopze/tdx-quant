package com.bebopze.tdx.quant.backtest.v3;

import com.alibaba.fastjson2.JSONObject;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * V3 结果行。
 *
 * <p>字段以 V2 结果列表 BtTaskDO 为准（少的补齐、V3 特有的保留）。</p>
 */
@Data
public class BtV3ResultDTO {

    // ---------------------------------------------------------------- V3 特有
    private long comboId;
    private long comboMask;
    /**
     * TOP N 明细任务ID；非 TOP N 为空。
     */
    private Long taskId;
    private String conditions;
    private int holdingDays;
    private int days;
    private double sharpe;
    private int trades;


    // ---------------------------------------------------------------- V2 列表字段
    private Integer batchNo;
    private Integer status;
    private Integer stockType;
    private Integer favoriteFlag;
    private Integer failFastFlag;
    private String buyStrategy;
    private String sellStrategy;
    private String topBlockStrategy;
    private LocalDate startDate;
    private LocalDate endDate;
    private Double initialCapital;
    private Double finalCapital;
    private Integer totalTrades;
    private Double totalTradeAmount;
    private Double initialNav;
    private double finalNav;
    private Integer totalDays;
    private double totalReturnPct;
    private double annualReturnPct;
    private double winPct;
    private double profitFactor;
    private double maxDrawdownPct;
    private Double profitDaysPct;
    private Double drawDaysPct;
    private Double lossDaysPct;
    private Double holdPosDaysPct;
    private Double clearPosDaysPct;
    private Double avgPosWhenHoldPct;
    private Double avgPosPct;
    private Double sharpeRatio;
    private String tradeStatResult;
    private String drawdownResult;
    @Schema(hidden = true)
    private JSONObject extDataJson;
    private LocalDateTime gmtCreate;
    private LocalDateTime gmtModify;
}
package com.bebopze.tdx.quant.backtest.v3;

import lombok.Data;

@Data
public class BtV3ResultDTO {
    private long comboId;
    private long comboMask;
    /** TOP N 明细任务ID；非 TOP N 为空。 */
    private Long taskId;
    private String conditions;
    private double totalReturnPct;
    private double annualReturnPct;
    private double maxDrawdownPct;
    private double sharpe;
    private double winPct;
    private double profitFactor;
    private int trades;
    private int holdingDays;
    private double finalNav;
    private int days;
}

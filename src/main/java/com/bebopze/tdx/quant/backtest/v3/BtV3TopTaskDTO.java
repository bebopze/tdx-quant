package com.bebopze.tdx.quant.backtest.v3;

import lombok.Data;

@Data
public class BtV3TopTaskDTO {
    private long taskId;
    private long comboId;
    private long comboMask;
    private String status;
    private double totalReturnPct;
    private double annualReturnPct;
    private double maxDrawdownPct;
    private int trades;
    private String conditions;
}

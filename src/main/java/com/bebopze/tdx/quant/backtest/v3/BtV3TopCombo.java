package com.bebopze.tdx.quant.backtest.v3;

import lombok.Data;

@Data
public class BtV3TopCombo {
    private long comboId;
    private long comboMask;
    private double totalReturnPct;
    private double annualReturnPct;
    private double maxDrawdownPct;
    private double sharpe;
    private double winPct;
    private double profitFactor;
    private int trades;
    private int holdingDays;
    private double finalNav;
    private double totalTradeAmount;
    private int days;
    private boolean failFast;
    private int lastDayIdx;
    private int signalCount;
    private int candidateCount;
    private double avgPositionPct;
    private double profitDaysPct;
    private double drawDaysPct;
    private double lossDaysPct;
    private double holdPosDaysPct;
    private double avgPosWhenHoldPct;
}

package com.bebopze.tdx.quant.backtest.v3;

import lombok.Data;

import java.time.LocalDate;

/**
 * V3 全量组合回测创建参数。
 */
@Data
public class BtV3CreateRequest {

    private String taskName = "V3 全量组合回测 · 近3年";
    private LocalDate startDate;
    private LocalDate endDate;

    private double initialCapital = 1_000_000;
    private int btStockType = 1;
    private int scoreSortN = 100;
    private double singleStockMaxPosPct = 5;
    private double singleStockMinBuyPosPct = 0.5;
    private double singleStockMaxBuyAvlPct = 100;
    private Boolean ztFlag = null;
    private boolean marketPosLimitFlag = true;
    private boolean failFastFlag = false;

    private int chunkSize = 50_000;
    private int threads = 8;
    private int topN = 1_000;

    /** 1: abs(dev) < abs(pllPct); 2: 0 <= dev < pllPct */
    private int pllMode = 1;
    private double pllPct = 3.0;

    private String creator = "system";

    /** 仅用于本地小规模验证；0 表示全量 14,695,199 组合。 */
    private long limitCombos = 0L;
}

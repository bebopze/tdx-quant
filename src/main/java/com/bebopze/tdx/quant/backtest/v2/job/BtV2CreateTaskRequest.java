package com.bebopze.tdx.quant.backtest.v2.job;

import com.fasterxml.jackson.annotation.JsonAlias;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 回测 V2 - 任务创建参数。
 *
 * <p>字段与 V1 {@code BacktestCompareDTO} 对齐，并补充 V2 数据集、TOP N、任务元信息。</p>
 */
@Data
@Schema(name = "BtV2CreateTaskRequest", description = "回测V2-任务创建参数")
public class BtV2CreateTaskRequest {

    @Schema(description = "任务名称", example = "个股回测 · 867组合")
    private String taskName = "个股回测 · 867组合";
    @Schema(description = "标签")
    private List<String> tags = new ArrayList<>();
    @Schema(description = "备注")
    private String remark;
    @Schema(description = "开始日期", example = "2017-01-01")
    private LocalDate startDate;
    @Schema(description = "结束日期", example = "2026-12-13")
    private LocalDate endDate;
    @Schema(description = "初始资金", example = "1000000")
    private double initialCapital = 1000000;
    @Schema(description = "股票类型：1-A股；2-ETF；3-板块", example = "1")
    private int btStockType = 1;
    @Schema(description = "B 策略 Key", example = "D")
    private String buyStrategyKey = "D";
    @Schema(description = "S 策略 Key", example = "A")
    private String sellStrategyKey = "A";
    @Schema(description = "主线策略", example = "LV3")
    private String topBlockStrategy = "LV3";
    @Schema(description = "自定义 B 条件集合；为空则使用 867 组合")
    private List<String> buyConSet = new ArrayList<>();
    @Schema(description = "自定义 S 条件集合")
    private List<String> sellConSet = new ArrayList<>();
    @Schema(description = "买入前 N 支")
    private int scoreSortN = 100;
    @Schema(description = "单一个股总持仓上限（占账户总资金比例，%）", example = "20")
    private double singleStockMaxPosPct = 5;
    @Schema(description = "单一个股单次买入下限（占账户总资金比例，%）", example = "0.5")
    private double singleStockMinBuyPosPct = 0.5;
    @Schema(description = "单一个股单次买入上限（占剩余资金比例，%）", example = "100")
    private double singleStockMaxBuyAvlPct = 100;
    @Schema(description = "涨停口径：null-不限；true-只买涨停；false-只买非涨停")
    private Boolean ztFlag = null;
    @Schema(description = "大盘仓位限制")
    private boolean marketPosLimitFlag = true;
    @Schema(description = "TOP1 主线板块")
    private boolean top1TopBlockFlag = false;
    @JsonAlias("strategyPosRatio")
    @Schema(description = "B 策略持仓占比（占账户总资金比例，0~100%）", example = "100")
    private double strategyPosPct = 100;
    @JsonAlias("C_SSF_偏离率")
    @Schema(description = "C_SSF 偏离率%", example = "5.0")
    private double cSsfDeviationPct = 5.0;
    @Schema(description = "快速失败")
    private boolean failFastFlag = false;
    @Schema(description = "逐日交易检查")
    private boolean checkTradeFlag = false;
    @Schema(description = "参数扫描模式")
    private boolean taskListFlag = false;
    @Schema(description = "TOP N 明细")
    private int topN = 10;
    @Schema(description = "批次号；为空时自动生成")
    private Integer batchNo;
    @Schema(description = "创建人")
    private String creator = "system";
}

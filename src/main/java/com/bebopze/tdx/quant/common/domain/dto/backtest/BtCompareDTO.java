package com.bebopze.tdx.quant.common.domain.dto.backtest;

import com.alibaba.fastjson2.annotation.JSONField;
import com.bebopze.tdx.quant.common.constant.TopBlockStrategyEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Set;


/**
 * 回测对照（可变参数）
 *
 * @author: bebopze
 * @date: 2025/9/7
 */
@Data
public class BtCompareDTO implements Serializable {


    /**
     * 回测股票类型：1-A股；2-ETF；3-板块；11-港股；12-美股；
     */
    @Schema(description = "回测股票类型：1-A股；2-ETF；3-板块；11-港股；12-美股；", example = "1")
    private Integer btStockType = 1;


    /**
     * 买入前N支
     */
    @Schema(description = "买入前N支", example = "100")
    private int scoreSortN = 100;


    /**
     * 单一个股 总持仓上限  <=  账户总资金 x 5%
     */
    @Schema(description = "单一个股 总持仓上限（占账户总资金比例）", example = "5")
    private double singleStockMaxPosPct = 5;


    /**
     * 单一个股 单次买入下限  >=  账户总资金 x 0.5%
     */
    @Schema(description = "单一个股 单次买入下限（占账户总资金比例）", example = "0.5")
    private double singleStockMinBuyPosPct = 0.5;


    /**
     * 单一个股 单次买入上限  <=  剩余资金 x 10%
     */
    @Schema(description = "单一个股 单次买入上限（占剩余资金比例）", example = "10")
    private double singleStockMaxBuyAvlPct = 10;


    /**
     * 是否涨停：true-涨停（涨停个股Close 根本买不进去）；false-未涨停（Close 可正常买入）；null-不限；
     */
    @Schema(description = "是否涨停：true-涨停（涨停个股Close 根本买不进去）；false-未涨停（Close 可正常买入）；null-不限；", example = "false")
    private Boolean ztFlag = false;

    public boolean ztFlag_true() {
        // 涨停
        return ztFlag != null && ztFlag;
    }


    /**
     * 是否开启 大盘持仓限制：true/false
     */
    @Schema(description = "是否开启 大盘持仓限制", example = "true")
    private boolean marketPosLimitFlag = true;


    /**
     * 是否开启 TOP1主线板块（板块-月多2 + 涨停TOP1 + 百日新高TOP1）：true/false
     */
    @Schema(description = "是否开启 TOP1主线板块（板块-月多2 + 涨停TOP1 + 百日新高TOP1）", example = "true")
    private boolean top1TopBlockFlag = true;


    /**
     * B策略 持仓占比（占账户总资金比例：0~1）
     */
    @Schema(description = "B策略 持仓占比（占账户总资金比例：0~1）", example = "1.00")
    private double strategyPosRatio = 1.00;  // 后续最好 统一为 pct


    /**
     * C_SSF_偏离率（%）
     */
    @Schema(description = "C_SSF_偏离率（%）", example = "5.0")
    private double C_SSF_偏离率 = 5.0;


    // -------------------------------------- 全局参数 上下文传递（不参与序列化）---------------------------------------------


    @Schema(description = "回测 任务批次号", example = "0")
    private Integer batchNo;

    @Schema(description = "主线策略", example = "LV3", implementation = TopBlockStrategyEnum.class)
    private TopBlockStrategyEnum topBlockStrategyEnum;

    @Schema(description = "B策略", example = "SSF多,月多")
    private Set<String> buyConSet;

    @Schema(description = "S策略", example = "个股S,板块S,主线S")
    private Set<String> sellConSet;

    @Schema(description = "回测 开始日期", example = "2019-01-01")
    private LocalDate startDate;

    @Schema(description = "回测 结束日期", example = "2021-12-31")
    private LocalDate endDate;


    @Schema(description = "分批执行 每次加载N年数据（如果不想分批，设置为 100 年）", example = "3")
    private int chunkYear = 3;


    // -------------------------------------- 控制参数 ------------------------------------------------------------------


    /**
     * 是否开启 快速失败：true-是；false-否；
     */
    @Schema(description = "是否开启 快速失败：true-开启；false-关闭", example = "true")
    private boolean failFastFlag = true;


    /**
     * 是否检查 交易记录：true-检查；false-不检查；
     */
    @Schema(description = "是否检查 交易记录：true-检查；false-不检查；", example = "false")
    private boolean checkTradeFlag = false;


    /**
     * B策略：A/B/C/D/E/F/Random
     */
    @Schema(description = "B策略：A/B/C/D/E/F/Random", example = "Random")
    private String buyStrategyKey = "Random";

    /**
     * S策略：A/B/C/D/E/F
     */
    @Schema(description = "S策略：A/B/C/D/E/F", example = "A")
    private String sellStrategyKey = "A";


    /**
     * 是否开启 taskList：true-是；false-否；
     */
    @Schema(description = "是否开启 taskList：true-开启；false-关闭", example = "false")
    private boolean taskListFlag = false;


    // -------------------------------------- temp（TEST） --------------------------------------------------------------


    /**
     * 检查 当日待买入个股列表 的 extData__conMap  是否 完全匹配（buyStrategy__conMap__list 中的）  任一 B策略组合
     */
    private boolean anyMatch__topStock_buyStrategy = false;


    @JSONField(serialize = false)
    private transient int con2_num_1 = 1;

    @JSONField(serialize = false)
    private transient int con2_num_2 = 1;

}
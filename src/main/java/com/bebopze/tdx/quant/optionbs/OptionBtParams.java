package com.bebopze.tdx.quant.optionbs;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;


/**
 * 期权 BS 回测 - 参数（与创建页字段一一对应，写入 obt_task.params_json）
 *
 * @author bebopze
 * @date 2026/11/26
 */
@Data
public class OptionBtParams {

    // ---------------- 基础 ----------------
    private String taskName = "中期信号 · 全标的 · 自选月份";
    private List<String> tags = new ArrayList<>();
    private String remark = "";

    private LocalDate startDate = LocalDate.of(2017, 1, 1);
    private LocalDate endDate = LocalDate.now();
    private double initialCapital = 1_000_000D;

    /**
     * 仓位/买入预算基数：EQUITY=当前总资金（动态复利）；INITIAL=初始本金；
     * CYCLE_START=本周期第一个建仓日、当日卖出后且首次买入前的当前总资金；本周期内固定不变，后续 daily/add/max 都用该值。
     * 旧任务缺省仍按 EQUITY 兼容。
     */
    private String capitalBase = "EQUITY";

    // ---------------- 标的 ----------------
    private List<String> underlyingCodes = new ArrayList<>(List.of("159915", "588000", "510500", "510300", "IM1000"));

    // ---------------- 信号 / 合约 ----------------
    /**
     * BOTH / BOTTOM / TOP
     */
    private String signalMode = "BOTH";
    /**
     * 信号日期平移交易日数（-20 ~ +20）。负值=提前，正值=延后，0=不偏移。
     * 只作用于规范化顶/底事件的生效日期，不改写原始信号表。
     */
    private int signalDateShiftDays = 0;
    /**
     * 信号日期偏移作用域：ALL=顶+底，TOP=仅顶，BOTTOM=仅底。
     */
    private String signalDateShiftScope = "ALL";
    /**
     * 合约月份选择：逗号分隔的挂牌层级（1=当期、2=次级、3=次2级、4=次3级），可任意勾选组合。
     * 兼容旧任务值 NEAREST / QUARTER / NEXT2；新任务由创建页提交如 "1,2,3"。
     */
    private String monthMode = "NEAREST";
    /**
     * 可选：ITM5,ITM4,ITM3,ITM2,ITM1,ATM,OTM1,OTM2,OTM3,OTM4,OTM5
     * 默认勾选：ITM1,ATM,OTM1,OTM2,OTM3
     */
    private List<String> strikes = new ArrayList<>(List.of("ITM1", "ATM", "OTM1", "OTM2", "OTM3"));
    /**
     * 平值并列：NEAREST / LOWER / HIGHER
     */
    private String atmMode = "NEAREST";
    /**
     * 合约集合：固定 / 每日重选
     */
    private boolean fixedContracts = true;
    /**
     * 到期：INTRINSIC / CLOSE
     */
    private String expiryMode = "INTRINSIC";

    /**
     * 严禁买入：距到期 < N 个自然日的合约（默认 30）
     */
    private int minBuyDteDays = 30;

    /**
     * 严禁持有到期：距到期 < N 个自然日时自动换月（默认 15）
     */
    private int rollDteDays = 15;
    /**
     * 移仓换月方式：1-等额（EQUAL_AMOUNT，按卖出成交金额买入，默认）；2-等量（EQUAL_QTY，按卖出数量买入）
     */
    private String rollMode = "EQUAL_AMOUNT";

    // ---------------- 建仓 ----------------
    /**
     * 资金分配方式：
     * DAILY_EQUAL=每日标的等权（余额留现金）；CUMULATIVE_EQUAL=累计标的等权（预算结转，推荐）；
     * CUMULATIVE_EQUAL_ADVANCE=累计标的等权（允许预支一手）；MAX_UTILIZATION=资金利用率优先（公共剩余池，不保证等权）。
     * 旧任务未保存该字段时按 DAILY_EQUAL 兼容。
     */
    private String allocationMode = "DAILY_EQUAL";

    /**
     * 建仓规则：COMMON=牛熊通用；SEPARATE=牛市/熊市分开
     */
    private String marketRegimeMode = "COMMON";

    /**
     * 多空配置：COMMON=多空通用；SEPARATE=做多/做空分开
     */
    private String directionMode = "COMMON";

    private double dailyBuyPct = 0.05D;
    private double addBuyPct = 0.10D;
    private double addStepPct = 0.05D;
    private double maxPositionPct = 1.00D;
    private double cashReservePct = 0D;
    /**
     * ALL / TRIGGERED
     */
    private String addScope = "ALL";
    /**
     * 买满后止盈卖出，是否允许下一轮底/顶信号重新建仓
     */
    private boolean reenterOnNewCycle = true;

    // ---------------- 牛市/熊市分开配置 ----------------
    private double bullDailyBuyPct = 0.05D;
    private double bullAddBuyPct = 0.10D;
    private double bullAddStepPct = 0.05D;
    private double bullMaxPositionPct = 1.00D;
    private double bullCashReservePct = 0D;
    private String bullAddScope = "TRIGGERED";
    private boolean bullReenterOnNewCycle = false;

    private double bearDailyBuyPct = 0.05D;
    private double bearAddBuyPct = 0.10D;
    private double bearAddStepPct = 0.05D;
    private double bearMaxPositionPct = 1.00D;
    private double bearCashReservePct = 0D;
    private String bearAddScope = "TRIGGERED";
    private boolean bearReenterOnNewCycle = false;

    // ---------------- 做多 / 做空分开（牛熊通用时） ----------------
    private double longDailyBuyPct = 0.05D;
    private double longAddBuyPct = 0.10D;
    private double longAddStepPct = 0.05D;
    private double longMaxPositionPct = 1.00D;
    private double longCashReservePct = 0D;
    private String longAddScope = "TRIGGERED";
    private boolean longReenterOnNewCycle = false;

    private double shortDailyBuyPct = 0.05D;
    private double shortAddBuyPct = 0.10D;
    private double shortAddStepPct = 0.05D;
    private double shortMaxPositionPct = 1.00D;
    private double shortCashReservePct = 0D;
    private String shortAddScope = "TRIGGERED";
    private boolean shortReenterOnNewCycle = false;

    // ---------------- 牛熊 × 多空矩阵（两者都分开时） ----------------
    private double bullLongDailyBuyPct = 0.05D;
    private double bullLongAddBuyPct = 0.10D;
    private double bullLongAddStepPct = 0.05D;
    private double bullLongMaxPositionPct = 1.00D;
    private double bullLongCashReservePct = 0D;
    private String bullLongAddScope = "TRIGGERED";
    private boolean bullLongReenterOnNewCycle = false;

    private double bullShortDailyBuyPct = 0.02D;
    private double bullShortAddBuyPct = 0.05D;
    private double bullShortAddStepPct = 0.05D;
    private double bullShortMaxPositionPct = 0.30D;
    private double bullShortCashReservePct = 0D;
    private String bullShortAddScope = "TRIGGERED";
    private boolean bullShortReenterOnNewCycle = false;

    private double bearLongDailyBuyPct = 0.02D;
    private double bearLongAddBuyPct = 0.05D;
    private double bearLongAddStepPct = 0.05D;
    private double bearLongMaxPositionPct = 0.30D;
    private double bearLongCashReservePct = 0D;
    private String bearLongAddScope = "TRIGGERED";
    private boolean bearLongReenterOnNewCycle = false;

    private double bearShortDailyBuyPct = 0.05D;
    private double bearShortAddBuyPct = 0.10D;
    private double bearShortAddStepPct = 0.05D;
    private double bearShortMaxPositionPct = 1.00D;
    private double bearShortCashReservePct = 0D;
    private String bearShortAddScope = "TRIGGERED";
    private boolean bearShortReenterOnNewCycle = false;

    // ---------------- 卖出 ----------------
    private boolean enableRight = true;
    private boolean enableLeft2 = true;
    private boolean enableLeft1 = true;
    private boolean enableStrong = true;
    private boolean enableSignalSell = true;
    private boolean enableAccountTp = true;
    private boolean enableSingleTp = true;

    private double singleTpStepPct = 1.00D;   // +100%
    private double singleTpReducePct = 0.10D;
    private double accountTpStepPct = 0.50D;  // +50%
    private double accountTpReducePct = 0.10D;
    private double signalSellDailyPct = 0.10D;
    private double strongSellPct = 0.20D;
    private double left1SellPct = 0.30D;
    private double left2SellPct = 0.30D;

    // ---------------- 执行 ----------------
    private double commissionPerContract = 2.5D;
    private double slippageBps = 0D;
    private String benchmarkCode = "510300";
    private double rf = 0.02D;
    private boolean annualize365 = true;

    private String engineVersion = "v1.0.0";
    private String dataVersion = "";
    private String creator = "bebopze";


    public boolean isBoth() {
        return "BOTH".equalsIgnoreCase(signalMode);
    }

    public boolean allowCalls() {
        return !"TOP".equalsIgnoreCase(signalMode);
    }

    public boolean allowPuts() {
        return !"BOTTOM".equalsIgnoreCase(signalMode);
    }
}

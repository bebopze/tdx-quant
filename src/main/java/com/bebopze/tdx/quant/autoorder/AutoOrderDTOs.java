package com.bebopze.tdx.quant.autoorder;

import com.bebopze.tdx.quant.autoorder.AutoOrderEnums.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 自动下单 typed DTO。业务接口不使用 Map。
 */
public final class AutoOrderDTOs {

    private AutoOrderDTOs() {
    }

    @Data
    public static class Plan {
        private Long id;
        private String name;
        private AssetType assetType;
        private Side side;
        private OrderMethod orderMethod;
        private Mode mode;
        private String accountType;
        private BuyMode buyMode;
        private boolean enabled;
        private PlanStatus status;
        private ScheduleType scheduleType;
        private String scheduleExpr;
        private String timezone;
        private String triggerTime;
        private ExecutionPolicy executionPolicy;
        private String executionTime;
        private LocalDate effectiveFrom;
        private LocalDate effectiveTo;
        private LocalDateTime nextRunAt;
        private LocalDateTime lastRunAt;
        private Integer consecutiveFailures;
        private String errorMessage;
        private PlanConfig config = new PlanConfig();
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Data
    public static class PlanConfig {
        private BigDecimal fixedPrice;
        private List<Target> targets = new ArrayList<>();
        private SellConfig sell = new SellConfig();
        private QuickTierConfig quick = new QuickTierConfig();
        private GridConfig grid = new GridConfig();
        private RiskConfig risk = new RiskConfig();
    }

    @Data
    public static class Target {
        private String code;
        private String name;
        /** 期权标的 ETF 代码/名称 */
        private String etfCode;
        private String etfName;
        private Integer qty;
        private BigDecimal amount;
        private BigDecimal price;
    }

    @Data
    public static class SellConfig {
        private boolean sellAll = true;
        private BigDecimal sellRatioPct = BigDecimal.valueOf(100);
    }

    @Data
    public static class QuickTierConfig {
        private String hybh;
        private String etfCode;
        private String etfName;
        private Integer basePriceType = 1;
        private BigDecimal priceRangePct;
        private Integer rangeTotal;
        private BigDecimal amount;
        private boolean includeFirstLevel = false;
        private OptionTradeTypeName optionTradeType = OptionTradeTypeName.SELL_CLOSE;
    }

    public enum OptionTradeTypeName {BUY_OPEN, SELL_CLOSE, SELL_OPEN, BUY_CLOSE}

    @Data
    public static class GridConfig {
        private String code;
        private String name;
        /** 期权合约编码；股票为空 */
        private String hybh;
        private String etfCode;
        private String etfName;
        private BigDecimal initialBaseline;
        private BigDecimal upPct;
        private BigDecimal downPct;
        private Integer sellQty;
        private Integer buyQty;
        private String sellPriceMode = "BID5";
        private String buyPriceMode = "ASK5";
        private BigDecimal priceMin;
        private BigDecimal priceMax;
        private Integer positionMin;
        private Integer positionMax;
        private boolean multiplierEnabled = true;
        private boolean qtyOptimize = true;
        private LocalDate validFrom;
        private LocalDate validTo;
        private String monitorStart = "09:30";
        private String monitorEnd = "15:00";
        private List<Integer> monitorDays = new ArrayList<>(List.of(1, 2, 3, 4, 5));
        private Integer maxGridsPerTrigger = 10;
    }

    @Data
    public static class RiskConfig {
        private BigDecimal maxBuyAmount;
        private BigDecimal maxSingleOrderAmount;
        private Integer maxOrdersPerDay;
        private Integer maxOrdersPerJob;
        private BigDecimal maxPriceDeviationPct = BigDecimal.valueOf(10);
        private Integer maxConsecutiveFailures = 3;
        private Long minQuoteAgeMs = 60000L;
        private boolean qtyOptimize = true;
    }

    @Data
    public static class Job {
        private Long id;
        private Long planId;
        private String planName;
        private JobStatus status;
        private Mode mode;
        private AssetType assetType;
        private Side side;
        private OrderMethod orderMethod;
        private TriggerType triggerType;
        private String occurrenceKey;
        private LocalDateTime scheduledAt;
        private LocalDateTime executeAt;
        private LocalDateTime startedAt;
        private LocalDateTime finishedAt;
        private BigDecimal baselineBefore;
        private BigDecimal baselineAfter;
        private BigDecimal triggerPrice;
        private Integer gridsCrossed;
        private Integer targetQty;
        private Integer submittedQty;
        private String errorMessage;
        private List<JobItem> items = new ArrayList<>();
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Data
    public static class JobItem {
        private Long id;
        private Long jobId;
        private Long planId;
        private Integer itemIndex;
        private String role;
        private FinanceType financeType;
        private AssetType assetType;
        private Side side;
        private OrderMethod orderMethod;
        private String code;
        private String name;
        private String contractCode;
        private String etfCode;
        private String etfName;
        private String tradeType;
        private String priceType;
        private BigDecimal price;
        private Integer qty;
        private BigDecimal availableQty;
        private String orderId;
        private ItemStatus status;
        private Integer filledQty;
        private BigDecimal avgFillPrice;
        private String errorMessage;
        private LocalDateTime submittedAt;
        private LocalDateTime verifiedAt;
        private String rawRequest;
        private String rawResponse;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Data
    public static class Event {
        private Long id;
        private Long planId;
        private Long jobId;
        private String eventType;
        private LocalDateTime eventTime;
        private String message;
        private String detail;
    }

    @Data
    public static class Preview {
        private List<PlannedOrder> orders = new ArrayList<>();
        private List<String> messages = new ArrayList<>();
        private Integer gridsCrossed;
        private BigDecimal baselineBefore;
        private BigDecimal baselineAfter;
        private BigDecimal triggerPrice;
    }

    @Data
    public static class PlannedOrder {
        private String role;
        private FinanceType financeType;
        private Side side;
        private String code;
        private String name;
        private String contractCode;
        private String etfCode;
        private String etfName;
        private String priceType;
        private BigDecimal price;
        private Integer qty;
        private BigDecimal availableQty;
        private String tradeType;
        private Integer tierIndex;
    }

    @Data
    public static class Control {
        private boolean killSwitch;
        private boolean liveEnabled;
        private LocalDateTime updatedAt;
    }

    @Data
    public static class KillSwitchRequest {
        private boolean killSwitch;
    }

    @Data
    public static class CalendarRequest {
        private LocalDate date;
        private boolean trading;
        private String note;
    }

    @Data
    public static class Quote {
        private String code;
        private String name;
        private BigDecimal last;
        private BigDecimal bid1;
        private BigDecimal ask1;
        private BigDecimal bid5;
        private BigDecimal ask5;
        private BigDecimal prevClose;
        private LocalDateTime time;
    }

    @Data
    public static class Position {
        private AssetType assetType;
        private String code;
        private String name;
        private String contractCode;
        private String etfCode;
        private String etfName;
        private Integer holdingQty;
        private Integer availableQty;
        private String positionSide;
        private BigDecimal lastPrice;
    }

    @Data
    public static class OptionMeta {
        private String hybh;
        private String name;
        private String etfCode;
        private String etfName;
        private Integer contractUnit = 10000;
    }

    @Data
    public static class OptionPosition {
        private String hybh;
        private String name;
        private String contractCode;
        private String etfCode;
        private String etfName;
        private Integer holdingQty;
        private Integer availableQty;
        private String positionSide;
    }

    @Data
    public static class Account {
        private AssetType assetType;
        private BigDecimal marginAvailable;
        private BigDecimal guaranteeAvailable;
        private BigDecimal optionCash;
        private BigDecimal netAsset;
    }

    @Data
    public static class BrokerOrder {
        private String orderId;
        private String wtbh;
        private String htxh;
        private String wtph;
        private String contractCode;
        private String code;
        private String name;
        private String side;
        private BigDecimal price;
        private Integer qty;
        private Integer filledQty;
        private String status;
        private String orderTime;
        private String tradeType;
        private String etfCode;
    }

    @Data
    public static class GridState {
        private Long planId;
        private BigDecimal baseline;
        private boolean sleepPriceHigh;
        private boolean sleepPriceLow;
        private boolean sleepPositionMax;
        private boolean sleepPositionMin;
        private Integer pendingBuyQty;
        private Integer pendingSellQty;
        private BigDecimal lastPrice;
        private LocalDateTime lastQuoteAt;
        private LocalDateTime lastTriggerAt;
        private Long version;
    }

    @Data
    public static class JobPage {
        private List<Job> list = new ArrayList<>();
    }

    @Data
    public static class NextRuns {
        private List<LocalDateTime> runs = new ArrayList<>();
    }
}

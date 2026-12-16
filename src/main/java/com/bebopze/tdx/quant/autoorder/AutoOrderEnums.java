package com.bebopze.tdx.quant.autoorder;

/**
 * 自动下单领域枚举。API 使用枚举名，避免前端魔法字符串。
 */
public final class AutoOrderEnums {

    private AutoOrderEnums() {
    }

    public enum AssetType {STOCK, OPTION}

    public enum Side {BUY, SELL, BOTH}

    public enum OrderMethod {FIXED, QUICK_TIER, GRID}

    public enum Mode {DRY_RUN, LIVE}

    public enum BuyMode {
        RZ_ZY_PRIORITY, ZY_RZ_PRIORITY, RZ_ONLY, ZY_ONLY
    }

    public enum PlanStatus {DRAFT, ENABLED, PAUSED, DISABLED}

    public enum ScheduleType {DAILY, CRON, NONE}

    public enum ExecutionPolicy {
        PREPARE_THEN_SUBMIT, SUBMIT_AT_TRIGGER, CALL_AUCTION_SUBMIT
    }

    public enum JobStatus {
        PLANNED, WAITING_SESSION, PREPARING, SNAPSHOTTING, VALIDATING,
        SUBMITTING, RECONCILING, COMPLETED, PARTIAL_FAILED, FAILED,
        SKIPPED, MISSED, CANCELED
    }

    public enum ItemStatus {
        PENDING, SUBMITTING, SUBMITTED_UNVERIFIED, VERIFIED,
        REJECTED, UNKNOWN, FAILED, SKIPPED
    }

    public enum TriggerType {SCHEDULED, MANUAL, GRID, RETRY}

    public enum FinanceType {RZ, ZY, NONE}

    public static boolean isGrid(OrderMethod method) {
        return method == OrderMethod.GRID;
    }

    public static boolean isOption(AssetType type) {
        return type == AssetType.OPTION;
    }
}

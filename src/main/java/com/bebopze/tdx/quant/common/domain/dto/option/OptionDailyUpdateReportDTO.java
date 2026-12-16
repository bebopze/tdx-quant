package com.bebopze.tdx.quant.common.domain.dto.option;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


/**
 * 期权数据日更 - 运行报告
 *
 * <p>
 * 每跑一次产出一份，落盘到 {@code logs/option-daily-update/}，同时通过
 * {@code /api/option/daily-update/status} 暴露。
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Data
public class OptionDailyUpdateReportDTO {


    /**
     * 运行ID：yyyyMMdd_HHmmss_随机串
     */
    private String runId;

    /**
     * 触发方式：DAILY / REPAIR / MANUAL / CLI
     */
    private String mode;

    /**
     * SUCCESS / PARTIAL / FAILED / SKIPPED / RUNNING
     */
    private String status;

    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private long costMs;

    /**
     * 试跑（只读不写）
     */
    private boolean dryRun;

    /**
     * 数据窗口（交易日）
     */
    private int days;

    /**
     * TDX 优先：C237 不覆盖已有 base_option K线，仅归档 CSV/插入新合约
     */
    private boolean tdxPriority;

    /**
     * 是否使用 /v1/pack 标准 ZIP 包
     */
    private boolean packUsed;

    /**
     * 原始 ZIP 字节数
     */
    private long packZipBytes;

    /**
     * 包内文件总数（含日线/分钟/清单）
     */
    private int packFiles;

    /**
     * 包内 opt_day 文件数
     */
    private int packDayFiles;

    /**
     * 包内 opt_min 文件数
     */
    private int packMinuteFiles;

    /**
     * 包数据起始日
     */
    private LocalDate packFrom;

    /**
     * 包数据结束日
     */
    private LocalDate packTo;

    /**
     * 包就绪日
     */
    private LocalDate packReadyDate;

    /**
     * 原始包解压目录
     */
    private String packExtractDir;


    // ------------------------------------------------------------------ 数量


    private int universeCount;
    private int targetCount;

    /**
     * 本次发起取数的合约数
     */
    private int fetchedCount;

    /**
     * 取到行情的合约数
     */
    private int withDataCount;

    /**
     * 写库（更新 + 新增）的合约数
     */
    private int updatedCount;

    /**
     * 新增合约数
     */
    private int insertedCount;

    /**
     * 跳过（零成交/停更/未上市/无数据等，非故障）
     */
    private int skippedCount;

    /**
     * 失败（可重跑修复）
     */
    private int failedCount;

    /**
     * 无行情（0 行/停更/零成交占位）
     */
    private int noDataCount;

    /**
     * 新合约要素推导失败（等 newlist / 次日再补）
     */
    private int unresolvedCount;

    /**
     * 同参数当日取数次数超限（REPEAT_LIMIT）
     */
    private int repeatLimitCount;

    /**
     * 命中 REPEAT_LIMIT 后自动换窗口成功的合约数
     */
    private int daysFallbackCount;


    // ------------------------------------------------------------------ CSV 归档


    /**
     * CSV 增量归档：写入（含新建）
     */
    private int csvArchiveWritten;

    /**
     * CSV 增量归档：无变化
     */
    private int csvArchiveUnchanged;

    /**
     * CSV 增量归档：跳过（未收录品种/格式不合法）
     */
    private int csvArchiveSkipped;

    /**
     * CSV 增量归档：失败
     */
    private int csvArchiveFailed;


    // ------------------------------------------------------------------ 行情覆盖


    /**
     * 交易所 -> 本次更新的最新行情日期
     */
    private Map<String, LocalDate> marketLastBar = new LinkedHashMap<>();

    /**
     * 交易所 -> 本次写库的合约数
     */
    private Map<String, Integer> marketUpdated = new LinkedHashMap<>();

    /**
     * 交易所 -> 今日（now）行情是否已取到
     */
    private Map<String, Boolean> marketTodayReady = new LinkedHashMap<>();

    /**
     * 今日行情缺失的交易所
     */
    private List<String> missingTodayMarkets = new ArrayList<>();

    /**
     * 是否需要稍后补跑（今日行情未发布/未同步）
     */
    private boolean needRetry;


    // ------------------------------------------------------------------ 额度 / 数据源


    /**
     * 今日剩余额度
     */
    private String quotaLeft;

    /**
     * 数据来源（cloud / tdx）
     */
    private String dataSource;

    /**
     * 服务端标准版本
     */
    private String standardVersion;


    // ------------------------------------------------------------------ 异常


    /**
     * 终止级错误（BAD_KEY / NOT_SUBSCRIBED / RATE_LIMIT / REPEAT_LIMIT）
     */
    private String fatalErr;

    /**
     * 失败明细（最多保留 100 条）
     */
    private List<FailItem> failures = new ArrayList<>();

    private String message;


    @Data
    public static class FailItem {

        private String code;

        private String err;

        private Boolean retry;

        private String msg;


        public FailItem() {
        }

        public FailItem(String code, String err, Boolean retry, String msg) {
            this.code = code;
            this.err = err;
            this.retry = retry;
            this.msg = msg == null ? null : (msg.length() > 200 ? msg.substring(0, 200) : msg);
        }
    }


    public void addFailure(String code, String err, Boolean retry, String msg) {
        if (failures.size() < 100) {
            failures.add(new FailItem(code, err, retry, msg));
        }
    }

    public Map<String, Object> summary() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("runId", runId);
        m.put("mode", mode);
        m.put("status", status);
        m.put("targetCount", targetCount);
        m.put("updatedCount", updatedCount);
        m.put("insertedCount", insertedCount);
        m.put("skippedCount", skippedCount);
        m.put("failedCount", failedCount);
        m.put("noDataCount", noDataCount);
        m.put("unresolvedCount", unresolvedCount);
        m.put("repeatLimitCount", repeatLimitCount);
        m.put("daysFallbackCount", daysFallbackCount);
        m.put("csvArchiveWritten", csvArchiveWritten);
        m.put("csvArchiveUnchanged", csvArchiveUnchanged);
        m.put("csvArchiveSkipped", csvArchiveSkipped);
        m.put("csvArchiveFailed", csvArchiveFailed);
        m.put("marketLastBar", marketLastBar);
        m.put("missingTodayMarkets", missingTodayMarkets);
        m.put("needRetry", needRetry);
        m.put("quotaLeft", quotaLeft);
        m.put("fatalErr", fatalErr);
        m.put("costMs", costMs);
        m.put("message", message);
        return m;
    }
}

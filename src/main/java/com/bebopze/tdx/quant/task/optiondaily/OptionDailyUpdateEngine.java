package com.bebopze.tdx.quant.task.optiondaily;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONWriter;
import com.bebopze.tdx.quant.client.option.OptionApiException;
import com.bebopze.tdx.quant.client.option.OptionMarketDataAPI;
import com.bebopze.tdx.quant.common.config.OptionDailyUpdateProperties;
import com.bebopze.tdx.quant.common.convert.ConvertOptionContract;
import com.bebopze.tdx.quant.common.convert.ConvertOptionDailyCsv;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionDailyBarDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionDailyUpdateReportDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionNewContractDTO;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionUniverseItemDTO;
import com.bebopze.tdx.quant.dal.entity.BaseOptionDO;
import com.bebopze.tdx.quant.dal.mapper.BaseOptionMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;


/**
 * 期权数据日更 - 执行引擎（不依赖 Spring，CLI 可直接调用）
 *
 * <p>
 * 流程：
 * <ol>
 *     <li>{@code /v1/universe} 拉取可获取合约，确定本次目标（在市 + base_option 近期存续/到期 + 缺失合约）；</li>
 *     <li>缺失合约用 {@code /v1/newlist}（近 N 日）补元数据；</li>
 *     <li>{@code /v1/bars?freq=1d&days=20} 并发取日线（固定取满窗口，可自愈缺口；日线 20 根仍只扣 1 包）；</li>
 *     <li>与 {@code base_option.kline_his} 合并（同日覆盖、新日追加），并刷新快照字段；</li>
 *     <li>缺失合约按「newlist -> 代码 -> 简称」推导要素后补录；</li>
 *     <li>分批写库，产出运行报告。</li>
 * </ol>
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Slf4j
public class OptionDailyUpdateEngine {


    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter RUN_ID_FMT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final int DB_BATCH_SIZE = 100;


    private final OptionMarketDataAPI api;
    private final BaseOptionMapper mapper;
    private final OptionDailyUpdateProperties props;

    /**
     * CSV 增量归档（可选）
     */
    private final OptionCsvArchive csvArchive;

    /**
     * 标准 ZIP 包（推荐批量方式）
     */
    private final OptionPackService packService;


    public OptionDailyUpdateEngine(OptionMarketDataAPI api,
                                   BaseOptionMapper mapper,
                                   OptionDailyUpdateProperties props) {
        this.api = api;
        this.mapper = mapper;
        this.props = props;

        OptionDailyUpdateProperties.CsvArchive cfg = props.getCsvArchive();
        this.csvArchive = cfg != null && cfg.isEnabled() ? new OptionCsvArchive(cfg) : null;

        OptionDailyUpdateProperties.Pack pack = props.getPack();
        this.packService = pack != null && pack.isEnabled() ? new OptionPackService(api, props) : null;
    }


    // -----------------------------------------------------------------------------------------------------------------


    @Data
    public static class RunOptions {

        /**
         * DAILY / REPAIR / MANUAL / CLI
         */
        private String mode = "DAILY";

        /**
         * 跳过完整性前置检查（REPAIR 模式默认会先判断今日是否已完整）
         */
        private boolean force = false;

        /**
         * 试跑：只取数/合并，不写库、不归档 CSV
         */
        private boolean dryRun = false;

        /**
         * 只跑指定合约（排障/试跑）
         */
        private Set<String> onlyCodes;

        /**
         * 最多跑多少个合约（试跑）
         */
        private int limit = 0;

        /**
         * 显式指定回溯窗口（null = 按「日期+槽位」轮换，见 rotationDays）
         */
        private Integer daysOverride;
    }


    public OptionDailyUpdateReportDTO run(RunOptions options) {

        RunOptions opt = options == null ? new RunOptions() : options;

        OptionDailyUpdateReportDTO report = new OptionDailyUpdateReportDTO();
        report.setRunId(LocalDateTime.now(ZONE).format(RUN_ID_FMT) + "_" + StringUtils.defaultString(opt.getMode()).toLowerCase());
        report.setMode(opt.getMode());
        report.setDryRun(opt.isDryRun());
        report.setTdxPriority(props.isTdxPriority());
        report.setStartTime(LocalDateTime.now(ZONE));
        report.setStatus("RUNNING");

        long start = System.currentTimeMillis();


        try {

            doRun(opt, report);

        } catch (OptionApiException e) {

            report.setStatus("FAILED");
            report.setFatalErr(e.getErr());
            report.setMessage(e.getMessage());
            log.error("期权数据日更 - 终止     >>>     err : {} , msg : {}", e.getErr(), e.getMessage());

        } catch (Exception e) {

            report.setStatus("FAILED");
            report.setFatalErr("INTERNAL");
            report.setMessage(e.getMessage());
            log.error("期权数据日更 - 异常终止", e);

        } finally {

            report.setEndTime(LocalDateTime.now(ZONE));
            report.setCostMs(System.currentTimeMillis() - start);

            if ("RUNNING".equals(report.getStatus())) {
                report.setStatus(report.getFailedCount() > 0
                                         ? (report.getUpdatedCount() + report.getInsertedCount() > 0 ? "PARTIAL" : "FAILED")
                                         : "SUCCESS");
            }
            if (report.getMessage() == null) {
                report.setMessage(buildMessage(report));
            }

            writeReport(report);
            log.info("期权数据日更 - 结束     >>>     {}", report.getMessage());
        }


        return report;
    }


    // -----------------------------------------------------------------------------------------------------------------


    private void doRun(RunOptions opt, OptionDailyUpdateReportDTO report) {

        if (StringUtils.isBlank(props.getKey())) {
            throw new OptionApiException(0, "BAD_KEY", false, "期权行情 API 识别码未配置（option.daily-update.key）", null);
        }


        Set<String> exchanges = new LinkedHashSet<>(props.getExchanges());
        LocalDate today = LocalDate.now(ZONE);

        // 取数窗口：按「日期 + 槽位」轮换（服务端同参数 7 天最多成功 3 次，固定 20 日窗口会自锁）
        int days = resolveDays(opt, today);
        report.setDays(days);
        log.info("期权数据日更 - 取数窗口     >>>     days : {} , mode : {} , maxDays : {}", days, opt.getMode(), props.getDays());

        // 补跑：今日已完整 -> 跳过（避免无意义请求）
        if (!opt.isForce() && "REPAIR".equals(opt.getMode()) && isTodayComplete(today, exchanges)) {
            report.setStatus("SKIPPED");
            report.setMessage("今日（" + today + "）期权行情已完整，跳过补跑");
            return;
        }


        // ============================================================ 1、可获取合约


        // 防御：客户端 mock / 其他实现可能返回不可变 List，排序前先拷贝
        List<OptionUniverseItemDTO> universe = new ArrayList<>(api.fetchUniverse("期权"));
        universe.sort(Comparator.comparing(OptionUniverseItemDTO::getCode));

        Map<String, OptionUniverseItemDTO> universeByCode = new LinkedHashMap<>();
        for (OptionUniverseItemDTO item : universe) {
            if (exchanges.contains(item.getExchange())) {
                universeByCode.putIfAbsent(item.getCode(), item);
            }
        }
        report.setUniverseCount(universeByCode.size());
        log.info("期权数据日更 - 可获取合约     >>>     total : {} , selected : {} , exchanges : {}",
                 universe.size(), universeByCode.size(), exchanges);


        // ============================================================ 2、base_option 现状


        List<BaseOptionDO> dbAll = mapper.listAllSimple();
        Map<String, BaseOptionDO> dbByCode = new HashMap<>(Math.max(16, dbAll.size() * 2));
        Map<String, String> nameToCode = new HashMap<>();
        for (BaseOptionDO db : dbAll) {
            dbByCode.putIfAbsent(db.getCode(), db);
            if (StringUtils.isNotBlank(db.getUnderlyingName()) && StringUtils.isNotBlank(db.getUnderlyingCode())) {
                nameToCode.putIfAbsent(db.getUnderlyingName().trim(), db.getUnderlyingCode());
            }
        }
        log.info("期权数据日更 - base_option     >>>     rows : {} , underlyingName : {}", dbByCode.size(), nameToCode.size());


        // ============================================================ 3、目标合约


        LocalDate recentExpired = today.minusDays(Math.max(0, props.getRecentExpiredDays()));

        Map<String, Target> targets = new LinkedHashMap<>();


        // 3.1 universe 在市
        for (OptionUniverseItemDTO item : universeByCode.values()) {
            if (item.inMarket()) {
                targets.put(item.getCode(), new Target(item.getCode(), item.getExchange(), item, dbByCode.get(item.getCode())));
            }
        }

        // 3.2 base_option 中 存续 / 近期到期（补最后几根）
        for (BaseOptionDO db : dbAll) {
            if (db.getEndDate() == null || db.getEndDate().isBefore(recentExpired)) {
                continue;
            }
            String exchange = marketOf(db.getTdxMarketType());
            if (exchange == null || !exchanges.contains(exchange)) {
                continue;
            }
            targets.computeIfAbsent(db.getCode(), code -> new Target(code, exchange, universeByCode.get(code), db));
        }

        // 3.3 universe 中 base_option 缺失（新上市 / 导入缺口 / 近 20 交易日退市）
        for (OptionUniverseItemDTO item : universeByCode.values()) {
            if (!dbByCode.containsKey(item.getCode())) {
                targets.putIfAbsent(item.getCode(), new Target(item.getCode(), item.getExchange(), item, null));
            }
        }

        // 3.4 只跑指定合约 / 限制数量（试跑）
        if (CollectionUtils.isNotEmpty(opt.getOnlyCodes())) {
            targets.keySet().retainAll(opt.getOnlyCodes());
        }
        List<Target> targetList = new ArrayList<>(targets.values());
        if (opt.getLimit() > 0 && targetList.size() > opt.getLimit()) {
            targetList = new ArrayList<>(targetList.subList(0, opt.getLimit()));
        }
        report.setTargetCount(targetList.size());

        if (targetList.isEmpty()) {
            report.setMessage("本次无目标合约（universe/db 过滤后为空）");
            return;
        }


        int newTargetCount = (int) targetList.stream().filter(t -> t.db == null).count();
        log.info("期权数据日更 - 目标合约     >>>     total : {} , 缺失(待补录) : {}", targetList.size(), newTargetCount);


        // ============================================================ 4、新合约元数据（newlist）

        Map<String, OptionNewContractDTO> newMeta = Map.of();
        if (newTargetCount > 0 && props.isInsertNewContracts()) {
            Set<String> missing = targetList.stream()
                                            .filter(t -> t.db == null)
                                            .map(t -> t.code)
                                            .collect(Collectors.toCollection(LinkedHashSet::new));
            newMeta = loadNewListMeta(missing, exchanges, today);
            log.info("期权数据日更 - newlist 元数据     >>>     need : {} , found : {}", missing.size(), newMeta.size());
        }


        // ============================================================ 5、取日线：优先标准 ZIP 包，失败降级 /v1/bars


        List<FetchResult> fetchResults = fetchFromPackOrBars(targetList, report, days);


        // ============================================================ 6、合并 + 写库


        process(targetList, fetchResults, newMeta, nameToCode, today, opt, report);
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 优先使用 /v1/pack 标准 ZIP；失败或缺失合约时按配置降级 /v1/bars。
     */
    private List<FetchResult> fetchFromPackOrBars(List<Target> targets,
                                                  OptionDailyUpdateReportDTO report,
                                                  int days) {
        if (packService == null) {
            return fetchAll(targets, report, days);
        }

        Set<String> targetCodes = targets.stream().map(t -> t.code).collect(Collectors.toCollection(LinkedHashSet::new));
        OptionPackService.PackResult packResult = null;
        try {
            packResult = packService.fetch(report.getRunId(), targetCodes, report);
        } catch (OptionPackService.PackException e) {
            log.warn("期权标准包 - 不可用，按配置决定是否降级     >>>     err : {} , msg : {} , fallback : {}",
                     e.getErr(), e.getMessage(), props.getPack().isFallbackToBars());
            report.addFailure("PACK", e.getErr(), e.isRetryable(), e.getMessage());
            if (!props.getPack().isFallbackToBars()) {
                report.setFailedCount(report.getFailedCount() + 1);
                report.setMessage("标准包不可用且未开启 /v1/bars 降级：" + e.getMessage());
                return List.of();
            }
            report.setPackUsed(false);
            return fetchAll(targets, report, days);
        }

        Map<String, Target> targetByCode = targets.stream()
                                                  .collect(Collectors.toMap(t -> t.code, t -> t, (a, b) -> a, LinkedHashMap::new));
        List<FetchResult> results = new ArrayList<>();
        Set<String> got = new HashSet<>();
        for (Map.Entry<String, OptionPackService.PackEntry> e : packResult.getDayEntries().entrySet()) {
            Target target = targetByCode.get(e.getKey());
            if (target == null) continue;
            OptionPackService.PackEntry pe = e.getValue();
            FetchResult fr = new FetchResult();
            fr.setTarget(target);
            fr.setCsv(pe.getCsv());
            fr.setBars(pe.getBars());
            fr.setSuccess(true);
            fr.setUsedDays(packResult.getDays());
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("X-Data-Source", "pack");
            headers.put("X-Last-Bar", pe.getLastDate() == null ? "" : pe.getLastDate().toString());
            headers.put("X-Standard-Version", "pack");
            fr.setHeaders(headers);
            results.add(fr);
            got.add(e.getKey());
        }

        report.setFetchedCount(results.size());
        report.setWithDataCount(results.size());

        List<Target> missing = targets.stream()
                                      .filter(t -> !got.contains(t.code))
                                      .collect(Collectors.toList());
        if (!missing.isEmpty()) {
            if (props.getPack().isFallbackToBars()) {
                log.warn("期权标准包 - 目标缺失，降级 /v1/bars     >>>     missing : {}", missing.size());
                results.addAll(fetchAll(missing, report, days));
            } else {
                report.setSkippedCount(report.getSkippedCount() + missing.size());
                report.setNoDataCount(report.getNoDataCount() + missing.size());
                log.warn("期权标准包 - 目标缺失且未开启降级     >>>     missing : {}", missing.size());
            }
        }
        return results;
    }


    /**
     * 并发取日线（单码失败不拖垮整批；fatal 立即中止后续请求）
     */
    private List<FetchResult> fetchAll(List<Target> targets, OptionDailyUpdateReportDTO report, int days) {

        int concurrency = Math.max(1, Math.min(32, props.getConcurrency()));

        AtomicBoolean abort = new AtomicBoolean(false);
        AtomicReference<String> fatalErr = new AtomicReference<>();

        List<Callable<FetchResult>> tasks = new ArrayList<>(targets.size());
        for (Target target : targets) {
            tasks.add(() -> abort.get() ? null : fetchOne(target, days, abort, fatalErr));
        }

        List<FetchResult> results = new ArrayList<>(targets.size());

        ExecutorService pool = Executors.newFixedThreadPool(concurrency, r -> {
            Thread t = new Thread(r, "option-daily-fetch");
            t.setDaemon(true);
            return t;
        });

        try {
            List<Future<FetchResult>> futures = pool.invokeAll(tasks);
            for (Future<FetchResult> f : futures) {
                try {
                    FetchResult fr = f.get();
                    if (fr != null) {
                        results.add(fr);
                    }
                } catch (Exception e) {
                    log.debug("期权数据日更 - 取数任务异常: {}", e.getMessage());
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("期权数据日更 - 取数被中断");
        } finally {
            pool.shutdown();
            try {
                if (!pool.awaitTermination(10, TimeUnit.SECONDS)) {
                    pool.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                pool.shutdownNow();
            }
        }

        // pack 模式下可能先有 pack 结果，再对缺失合约降级 bars；这里必须累加。
        report.setFetchedCount(report.getFetchedCount() + results.size());
        report.setFatalErr(fatalErr.get());
        if (fatalErr.get() != null) {
            log.error("期权数据日更 - 触发终止级错误     >>>     err : {}", fatalErr.get());
        }

        log.info("期权数据日更 - 取数完成     >>>     requests : {} / {}", results.size(), targets.size());
        return results;
    }


    private FetchResult fetchOne(Target target, int days,
                                 AtomicBoolean abort, AtomicReference<String> fatalErr) {

        FetchResult result = new FetchResult();
        result.setTarget(target);

        int maxRetry = Math.max(0, props.getMaxRetry());
        long baseSleep = Math.max(0, props.getRetrySleepMs());

        // REPEAT_LIMIT：同参数（code+freq+days）7 天内最多成功 3 次。
        // 先试轮换窗口，再降级到其它窗口（2~20），保证某一天/某窗口被锁时仍能更新最新K线。
        List<Integer> candidates = fallbackDays(days);

        for (Integer candidate : candidates) {
            for (int attempt = 0; attempt <= maxRetry; attempt++) {
                if (abort.get()) {
                    result.setSkipped(true);
                    result.setErr("ABORTED");
                    return result;
                }

                try {
                    OptionMarketDataAPI.BarsResponse resp = api.fetchDailyBars(target.code, candidate);
                    result.setCsv(resp.getCsv());
                    result.setBars(ConvertOptionDailyCsv.parse(resp.getCsv()));
                    result.setHeaders(resp.getHeaders());
                    result.setSuccess(true);
                    result.setUsedDays(candidate);
                    result.setDaysFallback(!candidate.equals(days));
                    return result;
                } catch (OptionApiException e) {
                    result.setErr(e.getErr());
                    result.setRetry(e.getRetry());
                    result.setMsg(e.getMessage());

                    if (e.fatal()) {
                        result.setFatal(true);
                        abort.set(true);
                        fatalErr.compareAndSet(null, e.getErr());
                        return result;
                    }

                    if ("REPEAT_LIMIT".equals(e.getErr())) {
                        // 换下一个窗口重试（不 sleep、不算失败）
                        break;
                    }

                    if (e.skippable() || !e.retryable()) {
                        result.setSkipped(true);
                        return result;
                    }

                    if (attempt >= maxRetry) {
                        result.setFailed(true);
                        return result;
                    }

                    if (!sleepQuietly(baseSleep * (attempt + 1))) {
                        result.setFailed(true);
                        return result;
                    }
                } catch (Exception e) {
                    result.setErr("INTERNAL");
                    result.setMsg(e.getMessage());
                    if (attempt >= maxRetry) {
                        result.setFailed(true);
                        return result;
                    }
                    if (!sleepQuietly(baseSleep * (attempt + 1))) {
                        result.setFailed(true);
                        return result;
                    }
                }
            }
        }

        // 所有窗口都被 REPEAT_LIMIT 拒绝 -> 当日跳过（数据本身没有问题）
        result.setSkipped(true);
        result.setErr("REPEAT_LIMIT");
        return result;
    }


    /**
     * 候选窗口：首选轮换窗口，其后按 20 -> 2 降级（最多 6 个，避免异常情况下请求过多）
     */
    private static List<Integer> fallbackDays(int days) {
        List<Integer> list = new ArrayList<>(6);
        list.add(days);
        for (int d = 20; d >= 2 && list.size() < 6; d--) {
            if (d != days) {
                list.add(d);
            }
        }
        return list;
    }


    /**
     * 取数窗口轮换（关键：规避「同参数 7 天最多成功 3 次」的 REPEAT_LIMIT）
     *
     * <p>公式：days = 2 + ((epochDay * 2 + slot) mod (maxDays-1))，slot: DAILY=0 / REPAIR=1 / 其它=2。
     * 每日 2 次运行 => 19 个窗口值（2~20）轮换，同一窗口约 9.5 天才复用一次（> 7 天），
     * 不会触达「7 天 3 次」限制；即使手工重复运行撞上，也会由 {@link #fallbackDays(int)} 自动换窗口。</p>
     */
    public static int rotationDays(LocalDate date, int slot, int maxDays) {
        int hi = Math.max(3, Math.min(20, maxDays));
        int size = hi - 2 + 1;
        long base = date.toEpochDay() * 2 + slot;
        return 2 + (int) Math.floorMod(base, size);
    }


    private boolean skipC237Update() {
        return props.isTdxPriority() || !props.isDbWriteEnabled();
    }

    private int resolveDays(RunOptions opt, LocalDate today) {
        if (opt.getDaysOverride() != null) {
            return clampDays(opt.getDaysOverride());
        }
        int slot = switch (StringUtils.defaultString(opt.getMode())) {
            case "DAILY" -> 0;
            case "REPAIR" -> 1;
            default -> 2;
        };
        return rotationDays(today, slot, props.getDays());
    }

    private static boolean sleepQuietly(long millis) {
        if (millis <= 0) {
            return true;
        }
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * 合并 + 分批写库
     */
    private void process(List<Target> targets,
                         List<FetchResult> fetchResults,
                         Map<String, OptionNewContractDTO> newMeta,
                         Map<String, String> nameToCode,
                         LocalDate today,
                         RunOptions opt,
                         OptionDailyUpdateReportDTO report) {

        Map<String, FetchResult> resultByCode = new HashMap<>();
        for (FetchResult fr : fetchResults) {
            resultByCode.put(fr.getTarget().code, fr);
        }

        // ------------------------------ 归类

        List<FetchResult> pending = new ArrayList<>();
        for (Target target : targets) {
            FetchResult fr = resultByCode.get(target.code);

            if (fr == null) {
                report.setSkippedCount(report.getSkippedCount() + 1);
                continue;
            }
            if (fr.isFatal() || fr.isFailed()) {
                report.setFailedCount(report.getFailedCount() + 1);
                report.addFailure(target.code, fr.getErr(), fr.getRetry(), fr.getMsg());
                continue;
            }
            if (fr.isSkipped() || CollectionUtils.isEmpty(fr.getBars())) {
                report.setSkippedCount(report.getSkippedCount() + 1);
                if ("REPEAT_LIMIT".equals(fr.getErr())) {
                    report.setRepeatLimitCount(report.getRepeatLimitCount() + 1);
                } else {
                    report.setNoDataCount(report.getNoDataCount() + 1);
                }
                if (StringUtils.isNotBlank(fr.getErr())) {
                    report.addFailure(target.code, fr.getErr(), fr.getRetry(), fr.getMsg());
                }
                continue;
            }

            pending.add(fr);
        }

        report.setWithDataCount(pending.size());

        for (FetchResult fr : pending) {
            if (fr.isDaysFallback()) {
                report.setDaysFallbackCount(report.getDaysFallbackCount() + 1);
                log.warn("期权数据日更 - REPEAT_LIMIT 换窗口成功     >>>     code : {} , base : {} , used : {}",
                         fr.getTarget().code, report.getDays(), fr.getUsedDays());
            }
        }

        // ------------------------------ 额度 / 数据源

        for (FetchResult fr : pending) {
            Map<String, String> h = fr.getHeaders();
            if (h == null) {
                continue;
            }
            if (report.getQuotaLeft() == null) {
                report.setQuotaLeft(header(h, "X-Quota-Left"));
            }
            if (report.getDataSource() == null) {
                report.setDataSource(header(h, "X-Data-Source"));
            }
            if (report.getStandardVersion() == null) {
                report.setStandardVersion(header(h, "X-Standard-Version"));
            }
            if (report.getQuotaLeft() != null && report.getDataSource() != null) {
                break;
            }
        }

        // ------------------------------ 行情日期 / 今日就绪（按取数结果，不按库内旧数据）

        Map<String, Set<LocalDate>> missingTodayByMarket = new HashMap<>();

        // 今日就绪度：以「在市合约中末根 = 今日」的比例判断，避免个别新上市合约把整个交易所误判为已就绪
        Map<String, Integer> inMarketTotal = new HashMap<>();
        Map<String, Integer> todayReadyCount = new HashMap<>();

        for (FetchResult fr : pending) {
            List<OptionDailyBarDTO> bars = fr.getBars();
            LocalDate last = bars.get(bars.size() - 1).getDate();
            Target target = fr.getTarget();
            String exchange = target.exchange;

            report.getMarketLastBar().merge(exchange, last, (a, b) -> a.isAfter(b) ? a : b);

            boolean inMarket = (target.item != null && target.item.inMarket())
                    || (target.db != null && target.db.getEndDate() != null && !target.db.getEndDate().isBefore(today));

            if (inMarket) {
                inMarketTotal.merge(exchange, 1, Integer::sum);
                if (last.equals(today)) {
                    todayReadyCount.merge(exchange, 1, Integer::sum);
                }
            }

            String missingList = header(fr.getHeaders(), "X-Missing-List");
            if (inMarket && missingList != null && missingList.contains(today.toString())
                    && !last.equals(today)) {
                missingTodayByMarket.computeIfAbsent(exchange, k -> new HashSet<>()).add(today);
            }
        }

        // ------------------------------ 分批：读 kline_his -> 合并 -> upsert

        for (int i = 0; i < pending.size(); i += DB_BATCH_SIZE) {
            List<FetchResult> batch = pending.subList(i, Math.min(i + DB_BATCH_SIZE, pending.size()));

            List<String> existCodes = batch.stream()
                                           .filter(fr -> fr.getTarget().db != null)
                                           .map(fr -> fr.getTarget().code)
                                           .collect(Collectors.toList());

            Map<String, BaseOptionDO> klineByCode = loadKlineHis(existCodes);

            List<BaseOptionDO> entities = new ArrayList<>(batch.size());
            List<BaseOptionDO> insertEntities = new ArrayList<>(batch.size());
            List<ArchiveItem> archiveItems = new ArrayList<>(batch.size());

            for (FetchResult fr : batch) {
                Target target = fr.getTarget();
                BaseOptionDO db = target.db;

                List<String> oldKlines;
                if (db == null) {
                    oldKlines = List.of();
                } else {
                    BaseOptionDO klineRow = klineByCode.get(target.code);
                    // 保护：库内已有该合约但 kline 读取异常时，绝不用「20 日窗口」覆盖全历史
                    if (klineRow == null) {
                        report.setSkippedCount(report.getSkippedCount() + 1);
                        report.addFailure(target.code, "KLINE_LOAD_FAILED", false, "已有合约 kline_his 读取失败，跳过写入");
                        continue;
                    }
                    oldKlines = parseKlineHis(klineRow);
                    if (oldKlines == null) {
                        report.setSkippedCount(report.getSkippedCount() + 1);
                        report.addFailure(target.code, "KLINE_PARSE_FAILED", false, "已有合约 kline_his 解析失败，跳过写入");
                        continue;
                    }
                }

                ConvertOptionDailyCsv.MergedKline merged = ConvertOptionDailyCsv.merge(oldKlines, fr.getBars());
                if (merged.getUpdatedCount() <= 0 || merged.getSnapshot() == null) {
                    log.info("期权数据日更 - 跳过写入     >>>     code : {} , rows : {} , updated : {} , snapshotEmpty : {}",
                             target.code, fr.getBars().size(), merged.getUpdatedCount(), merged.getSnapshot() == null);
                    report.setSkippedCount(report.getSkippedCount() + 1);
                    report.setNoDataCount(report.getNoDataCount() + 1);
                    continue;
                }

                if (db != null) {
                    entities.add(buildUpdateEntity(target.code, db, merged));
                    // TDX 优先时已有合约不会写库，updatedCount 不应虚增为 2188。
                    if (!skipC237Update()) {
                        report.setUpdatedCount(report.getUpdatedCount() + 1);
                    }
                    archiveItems.add(new ArchiveItem(target.exchange, db.getUnderlyingCode(), target.code, fr.getCsv()));
                } else {
                    if (!props.isInsertNewContracts()) {
                        report.setSkippedCount(report.getSkippedCount() + 1);
                        continue;
                    }

                    ConvertOptionContract.ResolvedContract resolved = ConvertOptionContract.resolve(
                            target.code, target.exchange, newMeta.get(target.code), fr.getBars(), nameToCode);

                    if (resolved == null) {
                        report.setSkippedCount(report.getSkippedCount() + 1);
                        report.setUnresolvedCount(report.getUnresolvedCount() + 1);
                        report.addFailure(target.code, "META_UNRESOLVED", false, "新合约要素推导失败，未入库");
                        continue;
                    }

                    insertEntities.add(buildInsertEntity(resolved, merged));
                    report.setInsertedCount(report.getInsertedCount() + 1);
                    archiveItems.add(new ArchiveItem(target.exchange, resolved.getUnderlyingCode(), target.code, fr.getCsv()));
                }

                report.getMarketUpdated().merge(target.exchange, 1, Integer::sum);
            }

            if (entities.isEmpty() && insertEntities.isEmpty()) {
                continue;
            }

            if (opt.isDryRun()) {
                log.info("期权数据日更 - 试跑     >>>     batch : {} , would_update : {} , would_insert : {}",
                         (i / DB_BATCH_SIZE + 1), entities.size(), insertEntities.size());
            } else {
                if (skipC237Update()) {
                    // TDX 优先：已有合约的 kline_his/快照由 TDX 负责，C237 不覆盖。
                    // 仅插入新合约，避免新上市合约永远无法进入 base_option。
                    if (!insertEntities.isEmpty()) {
                        int inserted = mapper.batchInsert(insertEntities);
                        log.info("期权数据日更 - TDX优先，仅插入新合约     >>>     batch : {} , rows : {} , affected : {}",
                                 (i / DB_BATCH_SIZE + 1), insertEntities.size(), inserted);
                    }
                    if (!entities.isEmpty()) {
                        log.info("期权数据日更 - TDX优先，跳过已有合约更新     >>>     batch : {} , rows : {}",
                                 (i / DB_BATCH_SIZE + 1), entities.size());
                    }
                } else {
                    if (!entities.isEmpty()) {
                        int n = mapper.batchInsertOrUpdate(entities);
                        log.info("期权数据日更 - 写库     >>>     batch : {} , rows : {} , affected : {}",
                                 (i / DB_BATCH_SIZE + 1), entities.size(), n);
                    }
                    if (!insertEntities.isEmpty()) {
                        int n = mapper.batchInsert(insertEntities);
                        log.info("期权数据日更 - 插入新合约     >>>     batch : {} , rows : {} , affected : {}",
                                 (i / DB_BATCH_SIZE + 1), insertEntities.size(), n);
                    }
                }

                // DB 处理后再归档 CSV，保证「库内已更新/已跳过」与「文件已更新」一致
                archiveCsv(archiveItems, report);
            }
        }

        // ------------------------------ 缺行汇总

        Set<String> selected = new LinkedHashSet<>(props.getExchanges());
        for (String exchange : selected) {
            int total = inMarketTotal.getOrDefault(exchange, 0);
            int ready = todayReadyCount.getOrDefault(exchange, 0);
            boolean readyEnough = total > 0 && ready >= Math.max(1, (int) Math.ceil(total * 0.9));

            report.getMarketTodayReady().put(exchange, readyEnough);

            if (!readyEnough && missingTodayByMarket.containsKey(exchange)) {
                report.getMissingTodayMarkets().add(exchange);
            }
        }
        report.setNeedRetry(!report.getMissingTodayMarkets().isEmpty());

        if (csvArchive != null) {
            log.info("期权数据日更 - CSV 归档汇总     >>>     written : {} , unchanged : {} , skipped : {} , failed : {}",
                     report.getCsvArchiveWritten(), report.getCsvArchiveUnchanged(),
                     report.getCsvArchiveSkipped(), report.getCsvArchiveFailed());
        }

        if (report.isNeedRetry()) {
            log.warn("期权数据日更 - 今日行情未就绪     >>>     markets : {} , 稍后补跑", report.getMissingTodayMarkets());
        }
    }


    // -----------------------------------------------------------------------------------------------------------------


    private BaseOptionDO buildUpdateEntity(String code, BaseOptionDO db, ConvertOptionDailyCsv.MergedKline merged) {

        BaseOptionDO entity = new BaseOptionDO();
        entity.setCode(code);

        // INSERT ... ON DUPLICATE KEY UPDATE 的 VALUES 列表会先做 NOT NULL 校验，
        // 因此已有的 NOT NULL 列必须回填（否则更新既有合约会报 call_put_type cannot be null）
        entity.setCallPutType(db.getCallPutType());
        entity.setStrikePrice(db.getStrikePrice());
        entity.setMultiplier(db.getMultiplier());
        entity.setStartDate(db.getStartDate());
        entity.setEndDate(db.getEndDate());
        entity.setTdxMarketType(db.getTdxMarketType());

        entity.setKlineHisStr(JSON.toJSONString(merged.getKlines()));

        fillSnapshot(entity, merged.getSnapshot());
        return entity;
    }


    private BaseOptionDO buildInsertEntity(ConvertOptionContract.ResolvedContract r,
                                           ConvertOptionDailyCsv.MergedKline merged) {

        BaseOptionDO entity = new BaseOptionDO();
        entity.setCode(r.getCode());
        entity.setSymbol(r.getSymbol());
        entity.setName(r.getName());
        entity.setCallPutType(r.getCallPutType());
        entity.setStrikePrice(r.getStrikePrice());
        entity.setMultiplier(r.getMultiplier());
        entity.setUnderlyingType(r.getUnderlyingType());
        entity.setUnderlyingCode(r.getUnderlyingCode());
        entity.setUnderlyingName(r.getUnderlyingName());
        entity.setContractMonth(r.getContractMonth());
        entity.setStartDate(r.getStartDate());
        entity.setEndDate(r.getEndDate());
        entity.setTdxMarketType(r.getTdxMarketType());

        entity.setKlineHisStr(JSON.toJSONString(merged.getKlines()));

        fillSnapshot(entity, merged.getSnapshot());
        return entity;
    }


    /**
     * CSV 增量归档（失败不影响 DB 更新，只记入报告）
     */
    private void archiveCsv(List<ArchiveItem> items, OptionDailyUpdateReportDTO report) {

        if (csvArchive == null || items == null || items.isEmpty()) {
            return;
        }

        for (ArchiveItem item : items) {
            if (StringUtils.isAnyBlank(item.exchange, item.underlyingCode, item.csv)) {
                report.setCsvArchiveSkipped(report.getCsvArchiveSkipped() + 1);
                continue;
            }

            OptionCsvArchive.Result result = csvArchive.write(item.exchange, item.underlyingCode, item.code, item.csv);
            switch (result) {
                case WRITTEN -> report.setCsvArchiveWritten(report.getCsvArchiveWritten() + 1);
                case UNCHANGED -> report.setCsvArchiveUnchanged(report.getCsvArchiveUnchanged() + 1);
                case FAILED -> report.setCsvArchiveFailed(report.getCsvArchiveFailed() + 1);
                default -> report.setCsvArchiveSkipped(report.getCsvArchiveSkipped() + 1);
            }
        }
    }


    private static void fillSnapshot(BaseOptionDO entity, ConvertOptionDailyCsv.KlineSnapshot s) {
        entity.setTradeDate(s.getDate());
        entity.setOpen(price4(s.getOpen()));
        entity.setHigh(price4(s.getHigh()));
        entity.setLow(price4(s.getLow()));
        entity.setClose(price4(s.getClose()));
        entity.setPrevClose(price4(s.getPrevClose()));
        entity.setVolume(s.getVolume());
        entity.setAmount(amount2(s.getAmount()));
        entity.setRangePct(pct2(s.getRangePct()));
        entity.setChangePct(pct2(s.getChangePct()));
        entity.setChangePrice(price4(s.getChangePrice()));
        entity.setTurnoverPct(pct2(s.getTurnoverPct()));
    }


    // -----------------------------------------------------------------------------------------------------------------


    /**
     * newlist 元数据（近 N 日；找齐即早停）
     */
    private Map<String, OptionNewContractDTO> loadNewListMeta(Set<String> needCodes,
                                                              Set<String> exchanges,
                                                              LocalDate today) {

        Map<String, OptionNewContractDTO> meta = new HashMap<>();
        if (CollectionUtils.isEmpty(needCodes)) {
            return meta;
        }

        int lookback = Math.max(1, props.getNewListLookbackDays());
        Set<String> remain = new HashSet<>(needCodes);

        for (int i = 0; i <= lookback && !remain.isEmpty(); i++) {
            LocalDate date = today.minusDays(i);
            if (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
                continue;
            }

            try {
                List<OptionNewContractDTO> list = api.fetchNewList(date);
                for (OptionNewContractDTO dto : list) {
                    if (dto.getCode() == null || !exchanges.contains(dto.getExchange())) {
                        continue;
                    }
                    if (remain.remove(dto.getCode())) {
                        meta.put(dto.getCode(), dto);
                    }
                }
            } catch (OptionApiException e) {
                if (e.fatal()) {
                    throw e;
                }
                log.debug("期权数据日更 - newlist {} 不可用: {} {}", date, e.getErr(), e.getMessage());
            } catch (Exception e) {
                log.warn("期权数据日更 - newlist {} 解析失败: {}", date, e.getMessage());
            }
        }

        return meta;
    }


    /**
     * 今日行情是否已完整（补跑前置判断）
     */
    private boolean isTodayComplete(LocalDate today, Set<String> exchanges) {

        List<Integer> marketTypes = new ArrayList<>();
        for (String exchange : exchanges) {
            Integer type = switch (exchange) {
                case "上交所" -> 8;
                case "深交所" -> 9;
                case "中金所" -> 7;
                default -> null;
            };
            if (type != null) {
                marketTypes.add(type);
            }
        }
        if (marketTypes.isEmpty()) {
            return false;
        }

        try {
            Long total = mapper.selectCount(new LambdaQueryWrapper<BaseOptionDO>()
                                                    .ge(BaseOptionDO::getEndDate, today)
                                                    .in(BaseOptionDO::getTdxMarketType, marketTypes));
            if (total == null || total == 0) {
                return false;
            }
            Long done = mapper.selectCount(new LambdaQueryWrapper<BaseOptionDO>()
                                                   .ge(BaseOptionDO::getEndDate, today)
                                                   .eq(BaseOptionDO::getTradeDate, today)
                                                   .in(BaseOptionDO::getTdxMarketType, marketTypes));
            return done != null && done >= Math.floor(total * 0.90);
        } catch (Exception e) {
            log.warn("期权数据日更 - 完整性检查失败（继续执行）: {}", e.getMessage());
            return false;
        }
    }


    private Map<String, BaseOptionDO> loadKlineHis(List<String> codes) {

        Map<String, BaseOptionDO> map = new HashMap<>();
        if (CollectionUtils.isEmpty(codes)) {
            return map;
        }

        List<String> distinct = codes.stream().distinct().collect(Collectors.toList());
        for (int i = 0; i < distinct.size(); i += 500) {
            List<String> sub = distinct.subList(i, Math.min(i + 500, distinct.size()));
            List<BaseOptionDO> rows = mapper.listKlineHisByCodes(sub);
            if (rows == null) {
                continue;
            }
            for (BaseOptionDO row : rows) {
                map.put(row.getCode(), row);
            }
        }
        return map;
    }

    /**
     * @return kline 行；解析失败返回 null（调用方必须跳过写入，避免截断历史）
     */
    private static List<String> parseKlineHis(BaseOptionDO entity) {
        if (entity == null || entity.getKlineHis() == null) {
            return List.of();
        }
        try {
            String json = entity.getKlineHisStr();
            List<String> list = JSON.parseArray(json, String.class);
            return list == null ? List.of() : list;
        } catch (Exception e) {
            log.warn("期权数据日更 - kline_his 解析失败 code={} : {}", entity.getCode(), e.getMessage());
            return null;
        }
    }


    // -----------------------------------------------------------------------------------------------------------------


    private void writeReport(OptionDailyUpdateReportDTO report) {

        String dir = props.getReportDir();
        if (StringUtils.isBlank(dir)) {
            return;
        }

        try {
            Path path = Path.of(dir);
            Files.createDirectories(path);

            Path file = path.resolve(report.getRunId() + ".json");
            Files.writeString(file, JSON.toJSONString(report, JSONWriter.Feature.PrettyFormat), StandardCharsets.UTF_8);

            Path latest = path.resolve("latest.json");
            Files.writeString(latest, JSON.toJSONString(report, JSONWriter.Feature.PrettyFormat), StandardCharsets.UTF_8);

            cleanReports(path);
        } catch (Exception e) {
            log.warn("期权数据日更 - 报告落盘失败: {}", e.getMessage());
        }
    }

    private void cleanReports(Path dir) {

        int keep = Math.max(1, props.getReportKeepDays());
        LocalDateTime deadline = LocalDateTime.now(ZONE).minusDays(keep);

        try (var stream = Files.list(dir)) {
            stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                  .filter(p -> !"latest.json".equals(p.getFileName().toString()))
                  .filter(p -> {
                      try {
                          return Files.getLastModifiedTime(p).toInstant().atZone(ZONE).toLocalDateTime().isBefore(deadline);
                      } catch (Exception e) {
                          return false;
                      }
                  })
                  .forEach(p -> {
                      try {
                          Files.deleteIfExists(p);
                      } catch (Exception ignore) {
                      }
                  });

        } catch (Exception e) {
            log.debug("期权数据日更 - 清理报告失败: {}", e.getMessage());
        }
    }


    private static String buildMessage(OptionDailyUpdateReportDTO r) {
        return String.format("status=%s targets=%d data=%d updated=%d inserted=%d skipped=%d failed=%d lastBar=%s quotaLeft=%s cost=%dms",
                             r.getStatus(), r.getTargetCount(), r.getWithDataCount(), r.getUpdatedCount(),
                             r.getInsertedCount(), r.getSkippedCount(), r.getFailedCount(),
                             r.getMarketLastBar(), r.getQuotaLeft(), r.getCostMs());
    }


    private static int clampDays(int days) {
        return Math.max(1, Math.min(20, days));
    }

    private static String header(Map<String, String> headers, String name) {
        if (headers == null) {
            return null;
        }
        String val = headers.get(name);
        if (val != null) {
            return val;
        }
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) {
                return e.getValue();
            }
        }
        return null;
    }

    private static String marketOf(Integer tdxMarketType) {
        if (tdxMarketType == null) {
            return null;
        }
        return switch (tdxMarketType) {
            case 7 -> "中金所";
            case 8 -> "上交所";
            case 9 -> "深交所";
            default -> null;
        };
    }

    private static BigDecimal price4(BigDecimal val) {
        return val == null ? null : val.setScale(4, RoundingMode.HALF_UP);
    }

    private static BigDecimal amount2(BigDecimal val) {
        return val == null ? null : val.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal pct2(BigDecimal val) {
        return val == null ? null : val.setScale(2, RoundingMode.HALF_UP);
    }


    // -----------------------------------------------------------------------------------------------------------------


    private static final class ArchiveItem {

        private final String exchange;
        private final String underlyingCode;
        private final String code;
        private final String csv;

        private ArchiveItem(String exchange, String underlyingCode, String code, String csv) {
            this.exchange = exchange;
            this.underlyingCode = underlyingCode;
            this.code = code;
            this.csv = csv;
        }
    }


    private static final class Target {

        private final String code;
        private final String exchange;
        private final OptionUniverseItemDTO item;
        private final BaseOptionDO db;

        private Target(String code, String exchange, OptionUniverseItemDTO item, BaseOptionDO db) {
            this.code = code;
            this.exchange = exchange;
            this.item = item;
            this.db = db;
        }
    }


    @Data
    private static class FetchResult {
        private Target target;
        private String csv;
        private int usedDays;
        private boolean daysFallback;
        private boolean success;
        private boolean failed;
        private boolean skipped;
        private boolean fatal;
        private List<OptionDailyBarDTO> bars;
        private Map<String, String> headers;
        private String err;
        private Boolean retry;
        private String msg;
    }


}
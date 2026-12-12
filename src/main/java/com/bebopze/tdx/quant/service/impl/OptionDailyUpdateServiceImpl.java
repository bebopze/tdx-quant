package com.bebopze.tdx.quant.service.impl;

import com.bebopze.tdx.quant.client.option.OptionMarketDataAPI;
import com.bebopze.tdx.quant.common.config.OptionDailyUpdateProperties;
import com.bebopze.tdx.quant.common.config.anno.DistributedLock;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionDailyUpdateReportDTO;
import com.bebopze.tdx.quant.dal.mapper.BaseOptionMapper;
import com.bebopze.tdx.quant.task.optiondaily.OptionDailyUpdateEngine;
import com.bebopze.tdx.quant.service.OptionDailyUpdateService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.bebopze.tdx.quant.service.impl.KlineServiceImpl.OPTION_KLINE_WRITE__LOCK_KEY;


/**
 * 期权数据日更 - 服务实现
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Slf4j
@Service
public class OptionDailyUpdateServiceImpl implements OptionDailyUpdateService {


    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");


    @Autowired
    private OptionMarketDataAPI optionMarketDataAPI;

    @Autowired
    private BaseOptionMapper baseOptionMapper;

    @Autowired
    private OptionDailyUpdateProperties props;


    /**
     * 自注入：异步任务通过代理调用，@DistributedLock 才生效
     */
    @Lazy
    @Autowired
    private OptionDailyUpdateService self;


    private final AtomicBoolean running = new AtomicBoolean(false);

    private volatile OptionDailyUpdateReportDTO lastReport;

    private final ExecutorService manualExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "option-daily-manual");
        t.setDaemon(true);
        return t;
    });


    // -----------------------------------------------------------------------------------------------------------------


    @DistributedLock(value = 7200, autoRenew = true, renewInterval = 60, keyPrefix = OPTION_KLINE_WRITE__LOCK_KEY)
    @Override
    public OptionDailyUpdateReportDTO runDailyUpdate() {
        return execute("DAILY", false, false);
    }


    @DistributedLock(value = 7200, autoRenew = true, renewInterval = 60, keyPrefix = OPTION_KLINE_WRITE__LOCK_KEY)
    @Override
    public OptionDailyUpdateReportDTO runRepairUpdate() {
        return execute("REPAIR", false, false);
    }


    @DistributedLock(value = 7200, autoRenew = true, renewInterval = 60, keyPrefix = OPTION_KLINE_WRITE__LOCK_KEY)
    @Override
    public OptionDailyUpdateReportDTO runManual(boolean force, boolean dryRun) {
        return execute("MANUAL", force, dryRun);
    }


    @Override
    public boolean startManualAsync(boolean force, boolean dryRun) {
        if (running.get()) {
            return false;
        }


        try {
            manualExecutor.submit(() -> {
                try {
                    self.runManual(force, dryRun);
                } catch (Exception e) {
                    log.error("期权数据日更 - 手动任务执行失败", e);
                }
            });

            return true;

        } catch (RejectedExecutionException e) {
            log.warn("期权数据日更 - 手动任务提交失败: {}", e.getMessage());
            return false;
        }
    }


    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public OptionDailyUpdateReportDTO lastReport() {
        return lastReport;
    }

    @Override
    public Map<String, Object> status() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("running", running.get());
        map.put("enabled", props.isEnabled());
        map.put("days", props.getDays());
        map.put("concurrency", props.getConcurrency());
        map.put("exchanges", props.getExchanges());
        map.put("insertNewContracts", props.isInsertNewContracts());
        map.put("tdxPriority", props.isTdxPriority());
        map.put("dbWriteEnabled", props.isDbWriteEnabled());
        map.put("disableTdxOverwrite", props.isDisableTdxOverwrite());
        map.put("packEnabled", props.getPack() != null && props.getPack().isEnabled());
        map.put("packArchiveDir", props.getPack() == null ? null : props.getPack().getArchiveDir());
        map.put("reportDir", props.getReportDir());
        OptionDailyUpdateProperties.CsvArchive csv = props.getCsvArchive();
        map.put("csvArchiveEnabled", csv != null && csv.isEnabled());
        map.put("csvArchiveDir", csv == null ? null : csv.getBaseDir());
        map.put("lastReport", lastReport);
        return map;
    }


    // -----------------------------------------------------------------------------------------------------------------


    private OptionDailyUpdateReportDTO execute(String mode, boolean force, boolean dryRun) {

        if (!running.compareAndSet(false, true)) {
            OptionDailyUpdateReportDTO busy = new OptionDailyUpdateReportDTO();
            busy.setRunId("busy_" + LocalDateTime.now(ZONE));
            busy.setMode(mode);
            busy.setStatus("SKIPPED");
            busy.setMessage("已有期权日更任务在执行，本次跳过");
            log.warn("期权数据日更 - 已有任务在执行，跳过本次（mode={}）", mode);
            return busy;
        }


        try {
            OptionDailyUpdateEngine.RunOptions options = new OptionDailyUpdateEngine.RunOptions();
            options.setMode(mode);
            options.setForce(force);
            options.setDryRun(dryRun);

            OptionDailyUpdateEngine engine = new OptionDailyUpdateEngine(optionMarketDataAPI, baseOptionMapper, props);
            OptionDailyUpdateReportDTO report = engine.run(options);

            lastReport = report;
            return report;

        } finally {
            running.set(false);
        }
    }


}
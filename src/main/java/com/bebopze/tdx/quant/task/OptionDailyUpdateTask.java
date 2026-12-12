package com.bebopze.tdx.quant.task;

import com.bebopze.tdx.quant.common.config.OptionDailyUpdateProperties;
import com.bebopze.tdx.quant.common.config.anno.TotalTime;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionDailyUpdateReportDTO;
import com.bebopze.tdx.quant.service.OptionDailyUpdateService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;


/**
 * 期权数据日更 - 定时任务
 *
 * <p>
 * 数据发布时点：日盘 15:30 之后、夜盘次日 03:15 之后（账号为历史分档，全天可连）。
 * 主线 16:10 跑一次；23:10 补跑一次（若今日行情已完整则自动跳过）。
 * 期货/期权行情与交易日历由服务端处理，节假日触发也只是空跑，不会报错。
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Slf4j
@Component
public class OptionDailyUpdateTask {


    @Autowired
    private OptionDailyUpdateProperties props;

    @Autowired
    private OptionDailyUpdateService optionDailyUpdateService;


    /**
     * 日更（收盘后 16:10）
     */
    @Async
    @TotalTime
    @Scheduled(cron = "${option.daily-update.cron:0 40 16 * * 1-5}", zone = "Asia/Shanghai")
    public void dailyUpdate() {

        if (!props.isEnabled()) {
            log.info("---------------------------- 任务 [期权数据日更] 已关闭（option.daily-update.enabled=false），跳过");
            return;
        }


        log.info("---------------------------- 任务 [期权数据日更 - 收盘后]   执行 start");
        try {

            OptionDailyUpdateReportDTO report = optionDailyUpdateService.runDailyUpdate();
            log.info("---------------------------- 任务 [期权数据日更 - 收盘后]   执行 end     >>>     status : {} , updated : {} , inserted : {} , skipped : {} , failed : {}",
                     report.getStatus(), report.getUpdatedCount(), report.getInsertedCount(), report.getSkippedCount(), report.getFailedCount());


        } catch (Exception e) {
            log.error("---------------------------- 任务 [期权数据日更 - 收盘后]   执行异常", e);
        }
    }


    /**
     * 补跑（夜间 23:10；今日行情未就绪时再取一次，已完整则跳过）
     */
    @Async
    @TotalTime
    @Scheduled(cron = "${option.daily-update.repair-cron:0 10 23 * * 1-5}", zone = "Asia/Shanghai")
    public void repairUpdate() {

        if (!props.isEnabled()) {
            return;
        }


        log.info("---------------------------- 任务 [期权数据日更 - 夜间补跑]   执行 start");
        try {

            OptionDailyUpdateReportDTO report = optionDailyUpdateService.runRepairUpdate();
            log.info("---------------------------- 任务 [期权数据日更 - 夜间补跑]   执行 end     >>>     status : {} , updated : {} , needRetry : {} , msg : {}",
                     report.getStatus(), report.getUpdatedCount(), report.isNeedRetry(), report.getMessage());


        } catch (Exception e) {
            log.error("---------------------------- 任务 [期权数据日更 - 夜间补跑]   执行异常", e);
        }
    }


}
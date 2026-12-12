package com.bebopze.tdx.quant.service;

import com.bebopze.tdx.quant.common.domain.dto.option.OptionDailyUpdateReportDTO;

import java.util.Map;


/**
 * 期权数据日更
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
public interface OptionDailyUpdateService {


    /**
     * 定时日更（每日收盘后）
     */
    OptionDailyUpdateReportDTO runDailyUpdate();


    /**
     * 补跑（夜间，今日行情未就绪时再跑一次；已完整则跳过）
     */
    OptionDailyUpdateReportDTO runRepairUpdate();


    /**
     * 手动触发（同步执行，CLI/排障用）
     *
     * @param force  跳过补跑的完整性检查
     * @param dryRun 只取数/合并，不写库
     */
    OptionDailyUpdateReportDTO runManual(boolean force, boolean dryRun);


    /**
     * 手动触发（异步，接口用）
     *
     * @return false = 已有任务在跑
     */
    boolean startManualAsync(boolean force, boolean dryRun);


    /**
     * 是否有任务在执行
     */
    boolean isRunning();


    /**
     * 最近一次运行报告（可能为 null）
     */
    OptionDailyUpdateReportDTO lastReport();


    /**
     * 运行状态 + 配置摘要（不含识别码）
     */
    Map<String, Object> status();

}
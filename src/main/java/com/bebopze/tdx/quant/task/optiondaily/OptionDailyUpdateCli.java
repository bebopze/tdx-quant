package com.bebopze.tdx.quant.task.optiondaily;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONWriter;
import com.bebopze.tdx.quant.client.option.OptionMarketDataAPI;
import com.bebopze.tdx.quant.common.config.OptionDailyUpdateProperties;
import com.bebopze.tdx.quant.common.domain.dto.option.OptionDailyUpdateReportDTO;
import com.bebopze.tdx.quant.common.util.MybatisPlusUtil;
import com.bebopze.tdx.quant.common.util.PropsUtil;
import com.bebopze.tdx.quant.dal.mapper.BaseOptionMapper;
import org.apache.commons.lang3.StringUtils;
import org.apache.ibatis.session.SqlSession;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;


/**
 * 期权数据日更 - 命令行入口（不启动 Spring，不触发任何交易任务）
 *
 * <pre>
 * # 试跑（只取数/合并，不写库）
 * java -cp ... com.bebopze.tdx.quant.optiondaily.OptionDailyUpdateCli --dry-run --limit=20
 *
 * # 正式全量
 * java -cp ... com.bebopze.tdx.quant.optiondaily.OptionDailyUpdateCli
 *
 * # 只跑指定合约
 * java -cp ... com.bebopze.tdx.quant.optiondaily.OptionDailyUpdateCli --codes=10011425,IO2612-C-3500
 * </pre>
 *
 * <p>识别码优先级：环境变量 OPTION_DATA_KEY > application.yml 的 option.daily-update.key</p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
public class OptionDailyUpdateCli {


    public static void main(String[] args) throws Exception {

        OptionDailyUpdateProperties props = loadProps();

        boolean dryRun = false;
        boolean force = false;
        Set<String> codes = null;
        int limit = 0;
        Integer daysOverride = null;


        for (String arg : args) {
            if ("--dry-run".equals(arg)) {
                dryRun = true;
            } else if ("--force".equals(arg)) {
                force = true;
            } else if (arg.startsWith("--days=")) {
                daysOverride = Integer.parseInt(arg.substring("--days=".length()));
            } else if (arg.startsWith("--concurrency=")) {
                props.setConcurrency(Integer.parseInt(arg.substring("--concurrency=".length())));
            } else if (arg.startsWith("--limit=")) {
                limit = Integer.parseInt(arg.substring("--limit=".length()));
            } else if (arg.startsWith("--report-dir=")) {
                props.setReportDir(arg.substring("--report-dir=".length()));
            } else if (arg.startsWith("--codes=")) {
                codes = new LinkedHashSet<>(Arrays.asList(arg.substring("--codes=".length()).split(",")));
            } else if ("--help".equals(arg) || "-h".equals(arg)) {
                System.out.println("用法: OptionDailyUpdateCli [--dry-run] [--force] [--days=20] [--concurrency=6] [--limit=N] [--codes=a,b] [--report-dir=dir]");
                return;
            } else {
                System.err.println("未知参数: " + arg);
                System.exit(2);
            }
        }


        if (StringUtils.isBlank(props.getKey())) {
            System.err.println("未配置识别码：请设置环境变量 OPTION_DATA_KEY 或 application.yml 的 option.daily-update.key");
            System.exit(2);
        }

        System.out.println("期权数据日更 - start     >>>     baseUrl : " + props.getBaseUrl()
                                   + " , exchanges : " + props.getExchanges()
                                   + " , days : " + props.getDays()
                                   + " , concurrency : " + props.getConcurrency()
                                   + " , dryRun : " + dryRun
                                   + (limit > 0 ? " , limit : " + limit : "")
                                   + (codes != null ? " , codes : " + codes.size() : ""));


        OptionDailyUpdateReportDTO report;
        try (SqlSession session = MybatisPlusUtil.getSqlSessionFactory().openSession(true)) {
            BaseOptionMapper mapper = session.getMapper(BaseOptionMapper.class);

            OptionMarketDataAPI api = new OptionMarketDataAPI(props);
            OptionDailyUpdateEngine engine = new OptionDailyUpdateEngine(api, mapper, props);

            OptionDailyUpdateEngine.RunOptions options = new OptionDailyUpdateEngine.RunOptions();
            options.setMode("CLI");
            options.setDryRun(dryRun);
            options.setForce(force);
            options.setOnlyCodes(codes);
            options.setLimit(limit);
            options.setDaysOverride(daysOverride);

            long start = System.currentTimeMillis();
            report = engine.run(options);

            System.out.println("期权数据日更 - use : " + (System.currentTimeMillis() - start) + "ms");
        }


        System.out.println(JSON.toJSONString(report, JSONWriter.Feature.PrettyFormat));

        System.exit("FAILED".equals(report.getStatus()) ? 1 : 0);
    }


    // -----------------------------------------------------------------------------------------------------------------


    private static OptionDailyUpdateProperties loadProps() {

        OptionDailyUpdateProperties props = new OptionDailyUpdateProperties();

        String baseUrl = System.getenv("OPTION_DATA_BASE_URL");
        if (StringUtils.isBlank(baseUrl)) {
            baseUrl = PropsUtil.getProperty("option.daily-update.base-url");
        }
        if (StringUtils.isNotBlank(baseUrl)) {
            props.setBaseUrl(baseUrl);
        }

        String key = System.getenv("OPTION_DATA_KEY");
        if (StringUtils.isBlank(key)) {
            key = resolvePlaceholder(PropsUtil.getProperty("option.daily-update.key"));
        }
        props.setKey(key);

        String days = PropsUtil.getProperty("option.daily-update.days");
        if (StringUtils.isNumeric(days)) {
            props.setDays(Integer.parseInt(days));
        }

        String concurrency = PropsUtil.getProperty("option.daily-update.concurrency");
        if (StringUtils.isNumeric(concurrency)) {
            props.setConcurrency(Integer.parseInt(concurrency));
        }

        String reportDir = PropsUtil.getProperty("option.daily-update.report-dir");
        if (StringUtils.isNotBlank(reportDir)) {
            props.setReportDir(reportDir);
        }

        return props;
    }


    /**
     * 解析 ${ENV:default} 形式的占位符（CLI 不经过 Spring 的 Environment）
     */
    private static String resolvePlaceholder(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        if (v.startsWith("${") && v.endsWith("}")) {
            String inner = v.substring(2, v.length() - 1);
            int idx = inner.indexOf(':');
            if (idx >= 0) {
                String envName = inner.substring(0, idx);
                String def = inner.substring(idx + 1);
                String env = System.getenv(envName);
                return StringUtils.isNotBlank(env) ? env : def;
            }
            return System.getenv(inner);
        }
        return v;
    }


}
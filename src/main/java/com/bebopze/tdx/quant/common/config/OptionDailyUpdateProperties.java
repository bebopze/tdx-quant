package com.bebopze.tdx.quant.common.config;

import com.google.common.collect.Lists;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;


/**
 * 期权数据日更 - 配置
 *
 * <p>
 * 数据源：客户 C237 行情 API（小枢数据）。识别码支持环境变量 {@code OPTION_DATA_KEY} 覆盖，
 * 禁止把识别码写进前端/日志。
 * </p>
 *
 * @author: bebopze
 * @date: 2026/11/26
 */
@Data
@Component
@ConfigurationProperties(prefix = "option.daily-update")
public class OptionDailyUpdateProperties {


    /**
     * 日更开关（false = 定时任务直接跳过；手动接口不受影响）
     */
    private boolean enabled = true;

    /**
     * 行情 API 根地址
     */
    private String baseUrl = "http://110.40.210.249:8088";

    /**
     * 识别码（建议用环境变量 OPTION_DATA_KEY 注入）
     */
    private String key;

    /**
     * 更新的交易所（期权合约范围）
     */
    private List<String> exchanges = Lists.newArrayList("上交所", "深交所", "中金所");

    /**
     * 回溯交易日数（上限 20；日线 20 根也只扣 1 包，固定取满窗口可自愈缺口）
     */
    private int days = 20;

    /**
     * 取数并发
     */
    private int concurrency = 6;

    /**
     * 单码超时（秒）
     */
    private int timeoutSeconds = 10;

    /**
     * 可重试错误的最大重试次数（不含首次）
     */
    private int maxRetry = 2;

    /**
     * 重试基础退避（毫秒）
     */
    private long retrySleepMs = 3000;

    /**
     * 是否自动补录 base_option 中不存在的在市合约
     */
    private boolean insertNewContracts = true;

    /**
     * 日更 CSV 增量归档
     *
     * <p>把每日取到的 19 列 CSV 按「交易所/品种(代码)/更新/合约.csv」增量写入本地目录，
     * 与 docs/期权数据/期权日线 的交付格式保持一致（BOM、列、换行按目录既有风格）。</p>
     */
    private CsvArchive csvArchive = new CsvArchive();


    /**
     * 标准 ZIP 包（推荐批量方式）
     */
    private Pack pack = new Pack();


    @Data
    public static class Pack {

        /**
         * 是否优先使用 /v1/pack 标准包
         */
        private boolean enabled = true;

        /**
         * 品类
         */
        private String cat = "期权";

        /**
         * 频率：1d
         */
        private String freq = "1d";

        /**
         * 包窗口交易日数；建议 2，覆盖 ETF T+1 + 中金所当日
         */
        private int lookbackTradingDays = 2;

        /**
         * 下载超时（秒），标准包首字节可能 45~65 秒
         */
        private int timeoutSeconds = 600;

        /**
         * ZIP 最大大小（MB）
         */
        private int maxZipMb = 200;

        /**
         * 原始 ZIP 与解压快照目录
         */
        private String archiveDir = "docs/期权数据/期权数据包";

        /**
         * 包失败时是否降级 /v1/bars
         */
        private boolean fallbackToBars = true;

        /**
         * 是否要求 00_清单.json
         */
        private boolean requireManifest = true;
    }


    @Data
    public static class CsvArchive {

        /**
         * 归档开关
         */
        private boolean enabled = true;

        /**
         * 归档根目录（相对工作目录）
         */
        private String baseDir = "docs/期权数据/期权日线";

        /**
         * 归档的交易所
         */
        private List<String> exchanges = new ArrayList<>(List.of("上交所", "深交所", "中金所"));
    }


    /**
     * 是否允许 C237 日更回写已有 base_option.kline_his。
     * 默认 true；与 TDX 默认允许相互覆盖。设为 false 可屏蔽 C237 的 DB 覆盖。
     */
    private boolean dbWriteEnabled = true;

    /**
     * 禁止「通达信全量刷新」覆盖期权 kline_his。
     * 默认 false：C237 与 TDX 可相互覆盖；设为 true 才屏蔽 TDX。
     */
    private boolean disableTdxOverwrite = false;

    /**
     * TDX 优先：C237 日更只取数/归档 CSV，不覆盖已有 base_option.kline_his。
     * 新股/新合约仍允许插入，避免新合约永远无法进入库。
     */
    private boolean tdxPriority = false;

    /**
     * 新合约元数据（/v1/newlist）回溯天数；超出窗口的靠代码/简称推导
     */
    private int newListLookbackDays = 30;

    /**
     * base_option 中「近期已到期」合约仍参与更新（补最后几根K线）
     */
    private int recentExpiredDays = 7;

    /**
     * 运行报告落盘目录（相对工作目录；留空 = 不落盘）
     */
    private String reportDir = "logs/option-daily-update";

    /**
     * 运行报告保留天数
     */
    private int reportKeepDays = 60;

}
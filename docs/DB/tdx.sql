SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;



-- ----------------------------
-- Table structure for base_block
-- ----------------------------
DROP TABLE IF EXISTS `base_block`;
CREATE TABLE `base_block`
(
    `id`                   bigint unsigned                                              NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `code`                 varchar(6) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci  NOT NULL COMMENT '板块代码',
    `name`                 varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '板块名称',
    `code_path`            varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '板块code-路径',
    `name_path`            varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '板块name-路径',
    `parent_id`            bigint unsigned                                              NOT NULL DEFAULT '0' COMMENT '父-ID（行业板块）',
    `type`                 tinyint unsigned                                             NOT NULL COMMENT 'tdx板块类型：1-暂无（保留）；2-普通行业-二级分类/细分行业；3-地区板块；4-概念板块；5-风格板块；12-研究行业-一级/二级/三级分类；',
    `level`                tinyint unsigned                                             NOT NULL DEFAULT '0' COMMENT '行业级别：1-1级行业；2-2级行业；3-3级行业（细分行业）；',
    `end_level`            tinyint unsigned                                             NOT NULL DEFAULT '0' COMMENT '是否最后一级：0-否；1-是；（行业板块）',
    `trade_date`           date                                                                  DEFAULT NULL COMMENT '交易日期',
    `open`                 decimal(10, 3)                                                        DEFAULT NULL COMMENT '开盘价',
    `high`                 decimal(10, 3)                                                        DEFAULT NULL COMMENT '最高价',
    `low`                  decimal(10, 3)                                                        DEFAULT NULL COMMENT '最低价',
    `close`                decimal(10, 3)                                                        DEFAULT NULL COMMENT '收盘价',
    `prev_close`           decimal(10, 3)                                                        DEFAULT NULL COMMENT '昨日收盘价',
    `volume`               bigint unsigned                                                       DEFAULT NULL COMMENT '成交量',
    `amount`               decimal(20, 2) unsigned                                               DEFAULT NULL COMMENT '成交额',
    `range_pct`            decimal(10, 2)                                                        DEFAULT NULL COMMENT '振幅（%）',
    `change_pct`           decimal(10, 2)                                                        DEFAULT NULL COMMENT '涨跌幅（%）',
    `change_price`         decimal(10, 3)                                                        DEFAULT NULL COMMENT '涨跌额',
    `turnover_pct`         decimal(10, 2)                                                        DEFAULT NULL COMMENT '换手率（%）',
    `kline_nd`             mediumblob COMMENT '近N日K线数据-JSON（[日期,O,H,L,C,VOL,AMO,振幅,涨跌幅,涨跌额,换手率]）',
    `kline_nd_raw_len`     int unsigned                                                          DEFAULT NULL COMMENT '近N日K线数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `ext_data_nd`          mediumblob COMMENT '近N日扩展数据-JSON（[日期,RPS5,RPS10,RPS15,RPS20,RPS50]）',
    `ext_data_nd_raw_len`  int unsigned                                                          DEFAULT NULL COMMENT '近N日扩展数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `kline_his`            mediumblob COMMENT '历史K线数据-JSON（[日期,O,H,L,C,VOL,AMO,振幅,涨跌幅,涨跌额,换手率]）',
    `kline_his_raw_len`    int unsigned                                                          DEFAULT NULL COMMENT '历史K线数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `ext_data_his`         mediumblob COMMENT '历史扩展数据-JSON（[日期,RPS5,RPS10,RPS15,RPS20,RPS50]）',
    `ext_data_his_raw_len` int unsigned                                                          DEFAULT NULL COMMENT '历史扩展数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `gmt_create`           datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`           datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE,
    UNIQUE KEY `uk_code` (`code`) USING BTREE COMMENT '板块code',
    KEY `idx__type__id` (`type`, `id`) USING BTREE COMMENT '板块类型_ID'
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='板块/指数-实时行情（以 tdx 为准）';

-- ----------------------------
-- Table structure for base_block_new
-- ----------------------------
DROP TABLE IF EXISTS `base_block_new`;
CREATE TABLE `base_block_new`
(
    `id`         bigint unsigned                                              NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `code`       varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '自定义板块-代码',
    `name`       varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '自定义板块-名称',
    `gmt_create` datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify` datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE,
    UNIQUE KEY `uk_code` (`code`) USING BTREE COMMENT '自定义板块code'
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='tdx - 自定义板块';

-- ----------------------------
-- Table structure for base_block_new_rela_stock
-- ----------------------------
DROP TABLE IF EXISTS `base_block_new_rela_stock`;
CREATE TABLE `base_block_new_rela_stock`
(
    `id`           bigint unsigned  NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `block_new_id` bigint unsigned  NOT NULL COMMENT '自定义板块ID',
    `stock_id`     bigint unsigned  NOT NULL COMMENT '关联ID：股票ID/板块ID/指数ID',
    `type`         tinyint unsigned NOT NULL COMMENT '关联ID类型：1-个股；2-板块；3-指数；',
    `gmt_create`   datetime         NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`   datetime         NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE,
    KEY `idx__block_new_id__type` (`block_new_id`, `type`) USING BTREE COMMENT '自定义板块ID',
    KEY `idx__stock_id__type` (`stock_id`, `type`) USING BTREE COMMENT '关联ID'
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='自定义板块 - 股票/板块/指数 关联';

-- ----------------------------
-- Table structure for base_block_rela_stock
-- ----------------------------
DROP TABLE IF EXISTS `base_block_rela_stock`;
CREATE TABLE `base_block_rela_stock`
(
    `id`         bigint unsigned  NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `block_id`   bigint unsigned  NOT NULL COMMENT '板块ID（3级行业 + 概念板块 => end_level=1）',
    `stock_id`   bigint unsigned  NOT NULL COMMENT '股票ID',
    `stock_type` tinyint unsigned NOT NULL COMMENT '股票类型：1-A股；2-ETF；',
    `gmt_create` datetime         NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify` datetime         NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE,
    KEY `idx_block_id` (`block_id`) USING BTREE COMMENT '板块ID',
    KEY `idx_stock_id` (`stock_id`) USING BTREE COMMENT '股票ID',
    KEY `idx_type` (`stock_type`) USING BTREE COMMENT '股票type'
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='板块-股票 关联';

-- ----------------------------
-- Table structure for base_option
-- ----------------------------
DROP TABLE IF EXISTS `base_option`;
CREATE TABLE `base_option`
(
    `id`                   bigint unsigned                                              NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `code`                 varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '期权合约编码',
    `symbol`               varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '期权合约代码',
    `name`                 varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '期权合约名称',
    `call_put_type`        varchar(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci  NOT NULL COMMENT '合约类型：C-认购；P-认沽；',
    `strike_price`         decimal(10, 4) unsigned                                      NOT NULL COMMENT '行权价格',
    `multiplier`           int unsigned                                                 NOT NULL COMMENT '合约乘数（ETF期权：10000）',
    `underlying_type`      tinyint unsigned                                                      DEFAULT NULL COMMENT '期权标的类型：1-ETF；2-指数；3-商品；4-期货；',
    `underlying_code`      varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '标的证券code',
    `underlying_name`      varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '标的证券name',
    `contract_month`       int                                                                   DEFAULT NULL COMMENT '合约月份（yyyyMM）',
    `start_date`           date                                                         NOT NULL COMMENT '合约开始日期',
    `end_date`             date                                                         NOT NULL COMMENT '合约结束日期',
    `tdx_market_type`      tinyint unsigned                                             NOT NULL COMMENT '通达信-市场类型：0-深交所；1-上交所；2-北交所；12-美股指数；27-香港指数；31-香港主板；47-中金所期货；48-香港创业板；74-美股；',
    `trade_date`           date                                                                  DEFAULT NULL COMMENT '交易日期',
    `open`                 decimal(10, 4)                                                        DEFAULT NULL COMMENT '开盘价',
    `high`                 decimal(10, 4)                                                        DEFAULT NULL COMMENT '最高价',
    `low`                  decimal(10, 4)                                                        DEFAULT NULL COMMENT '最低价',
    `close`                decimal(10, 4)                                                        DEFAULT NULL COMMENT '收盘价',
    `prev_close`           decimal(10, 4)                                                        DEFAULT NULL COMMENT '昨日收盘价',
    `volume`               bigint unsigned                                                       DEFAULT NULL COMMENT '成交量',
    `amount`               decimal(20, 2) unsigned                                               DEFAULT NULL COMMENT '成交额',
    `range_pct`            decimal(10, 2)                                                        DEFAULT NULL COMMENT '振幅（%）',
    `change_pct`           decimal(10, 2)                                                        DEFAULT NULL COMMENT '涨跌幅（%）',
    `change_price`         decimal(10, 4)                                                        DEFAULT NULL COMMENT '涨跌额',
    `turnover_pct`         decimal(10, 2)                                                        DEFAULT NULL COMMENT '换手率（%）',
    `kline_his`            mediumblob COMMENT '历史K线数据-JSON（[日期,O,H,L,C,VOL,AMO,振幅,涨跌幅,涨跌额,换手率]）',
    `kline_his_raw_len`    int unsigned                                                          DEFAULT NULL COMMENT '历史K线数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `ext_data_his`         mediumblob COMMENT '历史扩展数据-JSON（[日期,RPS10,RPS20,RPS50,RPS120,RPS250]）',
    `ext_data_his_raw_len` int unsigned                                                          DEFAULT NULL COMMENT '历史扩展数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `gmt_create`           datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`           datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE,
    UNIQUE KEY `uk_code` (`code`) USING BTREE COMMENT '期权code',
    KEY `idx__type__id` (`underlying_type`, `id`) USING BTREE COMMENT '期权类型_ID',
    KEY `idx__contract_month` (`contract_month`) USING BTREE COMMENT '合约月份',
    KEY `idx__underlying_code` (`underlying_code`) USING BTREE COMMENT '期权标的code'
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='期权-实时行情';

-- ----------------------------
-- Table structure for base_option_underlying
-- ----------------------------
DROP TABLE IF EXISTS `base_option_underlying`;
CREATE TABLE `base_option_underlying`
(
    `id`                   bigint unsigned                                              NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `code`                 varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '期权标的代码',
    `name`                 varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '期权标的名称',
    `multiplier`           int unsigned                                                 NOT NULL COMMENT '期权合约乘数（ETF期权：10000；指数期权：100）',
    `type`                 tinyint unsigned                                                      DEFAULT NULL COMMENT '期权标的类型：1-ETF；2-指数；3-商品；4-期货；',
    `tdx_market_type`      tinyint unsigned                                             NOT NULL COMMENT '通达信-市场类型：0-深交所；1-上交所；2-北交所；12-美股指数；27-香港指数；31-香港主板；47-中金所期货；48-香港创业板；74-美股；',
    `trade_date`           date                                                                  DEFAULT NULL COMMENT '交易日期',
    `open`                 decimal(10, 4)                                                        DEFAULT NULL COMMENT '开盘价',
    `high`                 decimal(10, 4)                                                        DEFAULT NULL COMMENT '最高价',
    `low`                  decimal(10, 4)                                                        DEFAULT NULL COMMENT '最低价',
    `close`                decimal(10, 4)                                                        DEFAULT NULL COMMENT '收盘价',
    `prev_close`           decimal(10, 4)                                                        DEFAULT NULL COMMENT '昨日收盘价',
    `volume`               bigint unsigned                                                       DEFAULT NULL COMMENT '成交量',
    `amount`               decimal(20, 2) unsigned                                               DEFAULT NULL COMMENT '成交额',
    `range_pct`            decimal(10, 2)                                                        DEFAULT NULL COMMENT '振幅（%）',
    `change_pct`           decimal(10, 2)                                                        DEFAULT NULL COMMENT '涨跌幅（%）',
    `change_price`         decimal(10, 4)                                                        DEFAULT NULL COMMENT '涨跌额',
    `turnover_pct`         decimal(10, 2)                                                        DEFAULT NULL COMMENT '换手率（%）',
    `kline_his`            mediumblob COMMENT '历史K线数据-JSON（[日期,O,H,L,C,VOL,AMO,振幅,涨跌幅,涨跌额,换手率]）',
    `kline_his_raw_len`    int unsigned                                                          DEFAULT NULL COMMENT '历史K线数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `ext_data_his`         mediumblob COMMENT '历史扩展数据-JSON（[日期,RPS10,RPS20,RPS50,RPS120,RPS250]）',
    `ext_data_his_raw_len` int unsigned                                                          DEFAULT NULL COMMENT '历史扩展数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `gmt_create`           datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`           datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE,
    UNIQUE KEY `uk_code` (`code`) USING BTREE COMMENT '期权标的code'
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='期权标的-实时行情';

-- ----------------------------
-- Table structure for base_stock
-- ----------------------------
DROP TABLE IF EXISTS `base_stock`;
CREATE TABLE `base_stock`
(
    `id`                   bigint unsigned                                             NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `code`                 varchar(6) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '股票代码',
    `name`                 varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci         DEFAULT NULL COMMENT '股票名称',
    `type`                 tinyint unsigned                                            NOT NULL COMMENT '股票类型：1-A股；2-ETF；11-港股；12-美股；',
    `tdx_market_type`      tinyint unsigned                                            NOT NULL COMMENT '通达信-市场类型：0-深交所；1-上交所；2-北交所；12-美股指数；27-香港指数；31-香港主板；47-中金所期货；48-香港创业板；74-美股；',
    `block_name`           varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci         DEFAULT NULL COMMENT '细分行业（仅ETF导入后 关联概念板块 用）',
    `trade_date`           date                                                                 DEFAULT NULL COMMENT '交易日期',
    `open`                 decimal(10, 3)                                                       DEFAULT NULL COMMENT '开盘价',
    `high`                 decimal(10, 3)                                                       DEFAULT NULL COMMENT '最高价',
    `low`                  decimal(10, 3)                                                       DEFAULT NULL COMMENT '最低价',
    `close`                decimal(10, 3)                                                       DEFAULT NULL COMMENT '收盘价',
    `prev_close`           decimal(10, 3)                                                       DEFAULT NULL COMMENT '昨日收盘价',
    `volume`               bigint unsigned                                                      DEFAULT NULL COMMENT '成交量',
    `amount`               decimal(20, 2) unsigned                                              DEFAULT NULL COMMENT '成交额',
    `range_pct`            decimal(10, 2)                                                       DEFAULT NULL COMMENT '振幅（%）',
    `change_pct`           decimal(10, 2)                                                       DEFAULT NULL COMMENT '涨跌幅（%）',
    `change_price`         decimal(10, 3)                                                       DEFAULT NULL COMMENT '涨跌额',
    `turnover_pct`         decimal(10, 2)                                                       DEFAULT NULL COMMENT '换手率（%）',
    `kline_nd`             mediumblob COMMENT '近N日K线数据-JSON（[日期,O,H,L,C,VOL,AMO,振幅,涨跌幅,涨跌额,换手率]）',
    `kline_nd_raw_len`     int unsigned                                                         DEFAULT NULL COMMENT '近N日K线数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `ext_data_nd`          mediumblob COMMENT '近N日扩展数据-JSON（[日期,RPS10,RPS20,RPS50,RPS120,RPS250]）',
    `ext_data_nd_raw_len`  int unsigned                                                         DEFAULT NULL COMMENT '近N日扩展数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `kline_his`            mediumblob COMMENT '历史K线数据-JSON（[日期,O,H,L,C,VOL,AMO,振幅,涨跌幅,涨跌额,换手率]）',
    `kline_his_raw_len`    int unsigned                                                         DEFAULT NULL COMMENT '历史K线数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `ext_data_his`         mediumblob COMMENT '历史扩展数据-JSON（[日期,RPS10,RPS20,RPS50,RPS120,RPS250]）',
    `ext_data_his_raw_len` int unsigned                                                         DEFAULT NULL COMMENT '历史扩展数据-JSON（byte[]） 压缩前长度（解压算法参数）',
    `pos_flag`             tinyint unsigned                                                     DEFAULT '0' COMMENT '是否持仓：0-否；1-是；',
    `in_top_block_flag`    tinyint unsigned                                                     DEFAULT '0' COMMENT '是否IN主线板块：0-否；1-是；',
    `top_stock_flag`       tinyint unsigned                                                     DEFAULT '0' COMMENT '是否主线个股（IN主线+最强TOP）：0-否；1-是；',
    `ext_data`             varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci        DEFAULT NULL COMMENT '实时扩展数据（当日）',
    `buy_signal`           varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci         DEFAULT NULL COMMENT '实时买入信号',
    `sell_signal`          varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci         DEFAULT NULL COMMENT '实时卖出信号',
    `gmt_create`           datetime                                                    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`           datetime                                                    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE,
    UNIQUE KEY `uk_code` (`code`) USING BTREE COMMENT '股票code',
    KEY `idx__type__id` (`type`, `id`) USING BTREE COMMENT '股票类型_ID'
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='股票-实时行情';

-- ----------------------------
-- Table structure for bt_task
-- ----------------------------
DROP TABLE IF EXISTS `bt_task`;
CREATE TABLE `bt_task`
(
    `id`                      bigint unsigned                                               NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `batch_no`                tinyint unsigned                                                       DEFAULT NULL COMMENT '任务批次（用于中断恢复）',
    `stock_type`              tinyint unsigned                                                       DEFAULT NULL COMMENT '回测股票类型：1-A股；2-ETF；3-板块；',
    `status`                  tinyint unsigned                                                       DEFAULT NULL COMMENT '任务状态（用于每日 更新至最新交易日）：1-进行中（新开任务）；2-已完成（已更新至 最新交易日）；3-待更新至 最新交易日（之前已完成过）；',
    `favorite_flag`           tinyint unsigned                                                       DEFAULT '0' COMMENT '是否收藏（B/S策略）：0-否；1-是；',
    `fail_fast_flag`          tinyint unsigned                                                       DEFAULT '0' COMMENT '是否提前淘汰：0-否；1-是；',
    `buy_strategy`            varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'B策略',
    `sell_strategy`           varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'S策略',
    `top_block_strategy`      varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '主线策略',
    `start_date`              date                                                          NOT NULL COMMENT '回测-起始日期',
    `end_date`                date                                                          NOT NULL COMMENT '回测-结束日期',
    `initial_capital`         decimal(20, 2) unsigned                                       NOT NULL COMMENT '初始资金',
    `final_capital`           decimal(20, 2) unsigned                                                DEFAULT NULL COMMENT '结束资金',
    `total_trades`            int unsigned                                                           DEFAULT NULL COMMENT '交易总笔数',
    `total_trade_amount`      decimal(20, 2) unsigned                                                DEFAULT NULL COMMENT '交易总金额',
    `initial_nav`             decimal(10, 4) unsigned                                       NOT NULL DEFAULT '1.0000' COMMENT '初始净值',
    `final_nav`               decimal(10, 4) unsigned                                                DEFAULT NULL COMMENT '结束净值',
    `total_days`              smallint unsigned                                                      DEFAULT NULL COMMENT '总天数',
    `total_return_pct`        decimal(10, 2)                                                         DEFAULT NULL COMMENT '总收益率（%）',
    `annual_return_pct`       decimal(10, 2)                                                         DEFAULT NULL COMMENT '年化收益率（%）',
    `win_pct`                 decimal(10, 2)                                                         DEFAULT NULL COMMENT '胜率（%）',
    `profit_factor`           decimal(10, 4)                                                         DEFAULT NULL COMMENT '盈亏比',
    `max_drawdown_pct`        decimal(10, 2)                                                         DEFAULT NULL COMMENT '最大回撤（%）',
    `profit_days_pct`         decimal(10, 2) unsigned                                                DEFAULT NULL COMMENT '盈利天数-占比（%）',
    `draw_days_pct`           decimal(10, 2) unsigned                                                DEFAULT NULL COMMENT '平局天数-占比（%）',
    `loss_days_pct`           decimal(10, 2) unsigned                                                DEFAULT NULL COMMENT '亏损天数-占比（%）',
    `hold_pos_days_pct`       decimal(10, 2) unsigned                                                DEFAULT NULL COMMENT '持仓天数-占比（%）',
    `clear_pos_days_pct`      decimal(10, 2) unsigned                                                DEFAULT NULL COMMENT '空仓天数-占比（%）',
    `avg_pos_when_hold_pct`   decimal(10, 2) unsigned                                                DEFAULT NULL COMMENT '持仓平均仓位（%）',
    `avg_pos_pct`             decimal(10, 2) unsigned                                                DEFAULT NULL COMMENT '总平均仓位（%） ->  资金利用率',
    `avg_pos_when_hold_count` decimal(6, 2) unsigned                                                 DEFAULT NULL COMMENT '持仓日均持股数量',
    `avg_pos_count`           decimal(6, 2) unsigned                                                 DEFAULT NULL COMMENT '总日均持股数量',
    `sharpe_ratio`            decimal(10, 4)                                                         DEFAULT NULL COMMENT '夏普比率',
    `trade_stat_result`       longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '胜率-JSON详情',
    `drawdown_result`         longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '最大回撤-JSON详情',
    `ext_data`                longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '扩展字段-JSON',
    `gmt_create`              datetime                                                      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`              datetime                                                      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='回测-任务';

-- ----------------------------
-- Table structure for conf_account
-- ----------------------------
DROP TABLE IF EXISTS `conf_account`;
CREATE TABLE `conf_account`
(
    `id`                  bigint unsigned        NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `rz_account`          tinyint unsigned       NOT NULL COMMENT '是否可融资（0-否；1-是；）',
    `max_rz_pct`          decimal(5, 2) unsigned NOT NULL COMMENT '最大融资比例（1~2.5）',
    `pos_limit_pct`       decimal(5, 2) unsigned NOT NULL COMMENT '账户-持仓上限（%）',
    `stock_pos_limit_pct` decimal(5, 2) unsigned NOT NULL COMMENT '单只个股-持仓上限（%）',
    `validatekey`         varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci   DEFAULT NULL COMMENT '登录SID',
    `cookie`              varchar(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '登录cookie',
    `gmt_create`          datetime               NOT NULL                                DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`          datetime               NOT NULL                                DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='配置-持仓账户';

-- ----------------------------
-- Table structure for conf_distributed_lock
-- ----------------------------
DROP TABLE IF EXISTS `conf_distributed_lock`;
CREATE TABLE `conf_distributed_lock`
(
    `id`                bigint unsigned                                               NOT NULL AUTO_INCREMENT,
    `lock_key`          varchar(150) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '锁唯一key',
    `lock_value`        varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci  NOT NULL COMMENT '锁value',
    `expire`            bigint                                                        NOT NULL COMMENT '锁过期时间（s）',
    `expire_timestamp`  bigint                                                        NOT NULL COMMENT '锁过期时间戳',
    `machine_unique_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '本机唯一标识',
    `gmt_create`        datetime                                                      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `gmt_modify`        datetime                                                      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`) USING BTREE,
    UNIQUE KEY `uk_lock_key` (`lock_key`) USING BTREE COMMENT '保证锁唯一性',
    KEY `idx_expire_timestamp` (`expire_timestamp`) USING BTREE COMMENT '清理过期锁'
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='分布式锁';

-- ----------------------------
-- Table structure for obt_close_record
-- ----------------------------
DROP TABLE IF EXISTS `obt_close_record`;
CREATE TABLE `obt_close_record`
(
    `id`                bigint                                                       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `task_id`           bigint                                                       NOT NULL COMMENT '回测任务ID（obt_task.id）',
    `cycle_id`          int                                                           DEFAULT NULL COMMENT '信号周期ID',
    `underlying_code`   varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '标的代码',
    `option_code`       varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '期权合约代码',
    `option_name`       varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci  DEFAULT NULL COMMENT '期权合约名称',
    `call_put_type`     char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci     NOT NULL COMMENT '合约类型：C-认购；P-认沽',
    `open_date`         date                                                         NOT NULL COMMENT '开仓日期',
    `close_date`        date                                                         NOT NULL COMMENT '平仓日期',
    `qty`               int                                                          NOT NULL COMMENT '平仓数量（张）',
    `avg_cost`          decimal(12, 4)                                               NOT NULL COMMENT '开仓均价',
    `avg_sell_price`    decimal(12, 4)                                               NOT NULL COMMENT '平仓均价',
    `realized_pnl`      decimal(30, 2)                                               NOT NULL COMMENT '已实现盈亏（元）',
    `pnl_pct`           decimal(24, 4)                                               NOT NULL COMMENT '平仓收益率（%）',
    `hold_days`         int                                                          NOT NULL COMMENT '持有交易日数',
    `max_pnl_pct`       decimal(24, 4)                                                DEFAULT NULL COMMENT '持仓期间最大浮盈（%）',
    `min_pnl_pct`       decimal(24, 4)                                                DEFAULT NULL COMMENT '持仓期间最大浮亏（%）',
    `close_reason`      varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '平仓原因编码',
    `close_reason_desc` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '平仓原因描述',
    PRIMARY KEY (`id`),
    KEY `idx_task_close` (`task_id`, `close_date`),
    KEY `idx_task_code` (`task_id`, `option_code`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='期权BS回测-平仓记录';

-- ----------------------------
-- Table structure for obt_daily_equity
-- ----------------------------
DROP TABLE IF EXISTS `obt_daily_equity`;
CREATE TABLE `obt_daily_equity`
(
    `id`                   bigint         NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `task_id`              bigint         NOT NULL COMMENT '回测任务ID（obt_task.id）',
    `trade_date`           date           NOT NULL COMMENT '交易日',
    `nav`                  decimal(30, 6) NOT NULL COMMENT '单位净值',
    `equity`               decimal(30, 2) NOT NULL COMMENT '总权益（元）',
    `cash`                 decimal(30, 2) NOT NULL COMMENT '现金（元）',
    `market_value`         decimal(30, 2) NOT NULL COMMENT '持仓市值（元）',
    `position_pct`         decimal(24, 4) NOT NULL COMMENT '仓位占比（%）',
    `daily_return_pct`     decimal(24, 4) NOT NULL COMMENT '当日收益率（%）',
    `cum_return_pct`       decimal(24, 4) NOT NULL COMMENT '累计收益率（%）',
    `drawdown_pct`         decimal(24, 4) NOT NULL COMMENT '当前回撤（%）',
    `benchmark_close`      decimal(24, 4)                                               DEFAULT NULL COMMENT '基准收盘价',
    `benchmark_nav`        decimal(24, 6)                                               DEFAULT NULL COMMENT '基准净值',
    `benchmark_return_pct` decimal(24, 4)                                               DEFAULT NULL COMMENT '基准收益率（%）',
    `signal_type`          tinyint                                                      DEFAULT NULL COMMENT '信号类型：1-底部；3-顶部',
    `signal_status`        varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '信号状态',
    `position_count`       int            NOT NULL                                      DEFAULT '0' COMMENT '持仓合约数',
    `fee`                  decimal(30, 2) NOT NULL                                      DEFAULT '0.00' COMMENT '当日交易费用（元）',
    `stale_flag`           tinyint        NOT NULL                                      DEFAULT '0' COMMENT '是否使用缺失行情：0-否；1-是',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_task_date` (`task_id`, `trade_date`),
    KEY `idx_task` (`task_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='期权BS回测-每日净值';

-- ----------------------------
-- Table structure for obt_daily_position
-- ----------------------------
DROP TABLE IF EXISTS `obt_daily_position`;
CREATE TABLE `obt_daily_position`
(
    `id`              bigint                                                       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `task_id`         bigint                                                       NOT NULL COMMENT '回测任务ID（obt_task.id）',
    `trade_date`      date                                                         NOT NULL COMMENT '持仓日期',
    `underlying_code` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '标的代码',
    `underlying_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci          DEFAULT NULL COMMENT '标的名称',
    `option_code`     varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '期权合约代码',
    `option_name`     varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci          DEFAULT NULL COMMENT '期权合约名称',
    `call_put_type`   char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci     NOT NULL COMMENT '合约类型：C-认购；P-认沽',
    `strike_price`    decimal(12, 4)                                               NOT NULL COMMENT '行权价',
    `contract_month`  int                                                          NOT NULL COMMENT '合约月份（yyyyMM）',
    `expiry_date`     date                                                                  DEFAULT NULL COMMENT '合约到期日',
    `multiplier`      int                                                          NOT NULL COMMENT '合约乘数',
    `qty`             int                                                          NOT NULL COMMENT '持仓数量（张）',
    `avg_cost`        decimal(12, 4)                                               NOT NULL COMMENT '持仓均价',
    `close_price`     decimal(12, 4)                                               NOT NULL COMMENT '当日收盘价',
    `cost_amount`     decimal(30, 2)                                               NOT NULL COMMENT '持仓成本金额（元）',
    `market_value`    decimal(30, 2)                                               NOT NULL COMMENT '持仓市值（元）',
    `unrealized_pnl`  decimal(30, 2)                                               NOT NULL COMMENT '浮动盈亏（元）',
    `pnl_pct`         decimal(24, 4)                                               NOT NULL COMMENT '持仓收益率（%）',
    `weight_pct`      decimal(24, 4)                                               NOT NULL COMMENT '组合权重（%）',
    `hold_days`       int                                                          NOT NULL COMMENT '持有交易日数',
    `open_reason`     varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci          DEFAULT NULL COMMENT '建仓原因',
    `moneyness`       varchar(8) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci           DEFAULT NULL COMMENT '虚实值：ITM-实值；ATM-平值；OTM-虚值',
    `stale_flag`      tinyint                                                      NOT NULL DEFAULT '0' COMMENT '是否使用缺失行情：0-否；1-是',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_task_date_code` (`task_id`, `trade_date`, `option_code`),
    KEY `idx_task_date` (`task_id`, `trade_date`),
    KEY `idx_task_code` (`task_id`, `option_code`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='期权BS回测-每日持仓';

-- ----------------------------
-- Table structure for obt_signal_event
-- ----------------------------
DROP TABLE IF EXISTS `obt_signal_event`;
CREATE TABLE `obt_signal_event`
(
    `id`              bigint  NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `task_id`         bigint  NOT NULL COMMENT '回测任务ID（obt_task.id）',
    `signal_date`     date    NOT NULL COMMENT '信号日期',
    `exec_date`       date                                                         DEFAULT NULL COMMENT '信号执行日期',
    `prev_status`     tinyint                                                      DEFAULT NULL COMMENT '信号前状态',
    `signal_type`     tinyint NOT NULL COMMENT '信号类型：1-底部；3-顶部',
    `cycle_id`        int     NOT NULL COMMENT '信号周期ID',
    `ref_underlying`  varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '参考标的代码',
    `ref_close`       decimal(16, 4)                                               DEFAULT NULL COMMENT '参考标收盘价',
    `market_low_day`  int                                                          DEFAULT NULL COMMENT '大盘底部距今天数',
    `market_high_day` int                                                          DEFAULT NULL COMMENT '大盘顶部距今天数',
    `ma50_pct`        decimal(10, 2)                                               DEFAULT NULL COMMENT 'MA50占比（%）',
    `position_pct`    decimal(10, 2)                                               DEFAULT NULL COMMENT '建议仓位占比（%）',
    `processed_flag`  tinyint NOT NULL                                             DEFAULT '0' COMMENT '是否已处理：0-否；1-是',
    PRIMARY KEY (`id`),
    KEY `idx_task_date` (`task_id`, `signal_date`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='期权BS回测-信号事件';

-- ----------------------------
-- Table structure for obt_task
-- ----------------------------
DROP TABLE IF EXISTS `obt_task`;
CREATE TABLE `obt_task`
(
    `id`                 bigint                                                        NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `task_no`            varchar(40) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci  NOT NULL COMMENT '任务号（OBTyyyyMMdd-0001）',
    `task_name`          varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '任务名称',
    `status`             tinyint                                                       NOT NULL DEFAULT '0' COMMENT '任务状态：0-排队；1-运行；2-成功；3-失败；4-取消',
    `progress`           tinyint                                                       NOT NULL DEFAULT '0' COMMENT '执行进度（0-100）',
    `start_date`         date                                                          NOT NULL COMMENT '回测起始日期',
    `end_date`           date                                                          NOT NULL COMMENT '回测结束日期',
    `actual_start_date`  date                                                                   DEFAULT NULL COMMENT '实际首个有信号/有合约的交易日',
    `initial_capital`    decimal(18, 2)                                                NOT NULL COMMENT '初始本金（元）',
    `underlying_codes`   varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '期权标的代码（逗号分隔）',
    `signal_mode`        varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci  NOT NULL DEFAULT 'BOTH' COMMENT '信号模式：BOTTOM-底部；TOP-顶部；BOTH-底部+顶部',
    `month_mode`         varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci  NOT NULL DEFAULT 'NEAREST' COMMENT '合约月份选择模式：NEAREST-最近月；QUARTER-季月；NEXT2-次月及次季月',
    `strike_mode`        varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT 'ITM1,ATM,OTM1,OTM2,OTM3' COMMENT '行权价选择模式：逗号分隔的档位代码（ITM1..ITM5、ATM、OTM1..OTM5）',
    `params_json`        json                                                                   DEFAULT NULL COMMENT '全部回测参数快照（JSON）',
    `engine_version`     varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci  NOT NULL COMMENT '回测引擎版本',
    `data_version`       varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci           DEFAULT NULL COMMENT '数据快照日期/批次',
    `final_equity`       decimal(30, 2)                                                         DEFAULT NULL COMMENT '期末总权益（元）',
    `total_return_pct`   decimal(24, 4)                                                         DEFAULT NULL COMMENT '总收益率（%）',
    `annual_return_pct`  decimal(24, 4)                                                         DEFAULT NULL COMMENT '年化收益率（%）',
    `max_drawdown_pct`   decimal(24, 4)                                                         DEFAULT NULL COMMENT '最大回撤（%）',
    `max_drawdown_start` date                                                                   DEFAULT NULL COMMENT '最大回撤开始日期',
    `max_drawdown_end`   date                                                                   DEFAULT NULL COMMENT '最大回撤结束日期',
    `max_drawdown_days`  int                                                                    DEFAULT NULL COMMENT '最大回撤持续天数',
    `sharpe_ratio`       decimal(24, 4)                                                         DEFAULT NULL COMMENT '夏普比率',
    `sortino_ratio`      decimal(24, 4)                                                         DEFAULT NULL COMMENT '索提诺比率',
    `calmar_ratio`       decimal(24, 4)                                                         DEFAULT NULL COMMENT '卡玛比率',
    `volatility_pct`     decimal(24, 4)                                                         DEFAULT NULL COMMENT '年化波动率（%）',
    `win_rate_pct`       decimal(24, 4)                                                         DEFAULT NULL COMMENT '胜率（%）',
    `profit_factor`      decimal(24, 4)                                                         DEFAULT NULL COMMENT '盈亏比',
    `total_trades`       int                                                                    DEFAULT NULL COMMENT '总成交笔数',
    `buy_trades`         int                                                                    DEFAULT NULL COMMENT '买入成交笔数',
    `sell_trades`        int                                                                    DEFAULT NULL COMMENT '卖出成交笔数',
    `total_days`         int                                                                    DEFAULT NULL COMMENT '回测交易日数',
    `avg_position_pct`   decimal(24, 4)                                                         DEFAULT NULL COMMENT '平均仓位（%）',
    `total_fee`          decimal(30, 2)                                                         DEFAULT NULL COMMENT '总交易费用（元）',
    `signal_count`       int                                                                    DEFAULT NULL COMMENT '信号次数',
    `started_at`         datetime                                                               DEFAULT NULL COMMENT '任务开始时间',
    `finished_at`        datetime                                                               DEFAULT NULL COMMENT '任务结束时间',
    `duration_ms`        bigint                                                                 DEFAULT NULL COMMENT '任务耗时（毫秒）',
    `error_msg`          varchar(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci         DEFAULT NULL COMMENT '失败错误信息',
    `creator`            varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci  NOT NULL DEFAULT 'system' COMMENT '创建人',
    `favorite_flag`      tinyint                                                       NOT NULL DEFAULT '0' COMMENT '是否收藏：0-否；1-是',
    `deleted_flag`       tinyint                                                       NOT NULL DEFAULT '0' COMMENT '是否逻辑删除：0-否；1-是',
    `gmt_create`         datetime                                                      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`         datetime                                                      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_task_no` (`task_no`),
    KEY `idx_status_create` (`status`, `gmt_create`),
    KEY `idx_creator` (`creator`),
    KEY `idx_favorite` (`favorite_flag`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='期权BS回测-任务';

-- ----------------------------
-- Table structure for obt_task_log
-- ----------------------------
DROP TABLE IF EXISTS `obt_task_log`;
CREATE TABLE `obt_task_log`
(
    `id`       bigint                                                         NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `task_id`  bigint                                                         NOT NULL COMMENT '回测任务ID（obt_task.id）',
    `log_time` datetime(3)                                                    NOT NULL COMMENT '日志时间',
    `level`    varchar(8) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci    NOT NULL COMMENT '日志级别',
    `logger`   varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '日志记录器',
    `message`  varchar(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '日志内容',
    PRIMARY KEY (`id`),
    KEY `idx_task_time` (`task_id`, `log_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='期权BS回测-运行日志';

-- ----------------------------
-- Table structure for obt_template
-- ----------------------------
DROP TABLE IF EXISTS `obt_template`;
CREATE TABLE `obt_template`
(
    `id`           bigint                                                       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `template_no`  varchar(40) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '模板号',
    `name`         varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '模板名称',
    `description`  varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci         DEFAULT NULL COMMENT '模板描述',
    `params_json`  json                                                         NOT NULL COMMENT '参数快照（JSON）',
    `creator`      varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '创建人',
    `public_flag`  tinyint                                                      NOT NULL DEFAULT '0' COMMENT '是否公开：0-否；1-是',
    `use_count`    int                                                          NOT NULL DEFAULT '0' COMMENT '使用次数',
    `deleted_flag` tinyint                                                      NOT NULL DEFAULT '0' COMMENT '是否逻辑删除：0-否；1-是',
    `gmt_create`   datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`   datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_template_no` (`template_no`),
    KEY `idx_creator` (`creator`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='期权BS回测-参数模板';

-- ----------------------------
-- Table structure for obt_trade
-- ----------------------------
DROP TABLE IF EXISTS `obt_trade`;
CREATE TABLE `obt_trade`
(
    `id`              bigint                                                       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `task_id`         bigint                                                       NOT NULL COMMENT '回测任务ID（obt_task.id）',
    `trade_date`      date                                                         NOT NULL COMMENT '交易日',
    `trade_time`      time                                                                  DEFAULT NULL COMMENT '成交时间',
    `seq`             int                                                          NOT NULL COMMENT '当日成交序号',
    `trade_type`      tinyint                                                      NOT NULL COMMENT '交易方向：1-买入；2-卖出',
    `underlying_code` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '标的代码',
    `underlying_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci          DEFAULT NULL COMMENT '标的名称',
    `option_code`     varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '期权合约代码',
    `option_name`     varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci          DEFAULT NULL COMMENT '期权合约名称',
    `call_put_type`   char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci     NOT NULL COMMENT '合约类型：C-认购；P-认沽',
    `strike_price`    decimal(12, 4)                                               NOT NULL COMMENT '行权价',
    `contract_month`  int                                                          NOT NULL COMMENT '合约月份（yyyyMM）',
    `price`           decimal(12, 4)                                               NOT NULL COMMENT '成交价',
    `qty`             int                                                          NOT NULL COMMENT '成交数量（张）',
    `multiplier`      int                                                          NOT NULL COMMENT '合约乘数',
    `amount`          decimal(30, 2)                                               NOT NULL COMMENT '成交金额（元）',
    `fee`             decimal(30, 2)                                               NOT NULL COMMENT '交易费用（元）',
    `reason_code`     varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '触发规则编码',
    `reason_desc`     varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci         DEFAULT NULL COMMENT '触发规则描述',
    `trigger_value`   decimal(24, 4)                                                        DEFAULT NULL COMMENT '触发值',
    `cash_after`      decimal(30, 2)                                                        DEFAULT NULL COMMENT '成交后现金（元）',
    `qty_after`       int                                                                   DEFAULT NULL COMMENT '成交后持仓数量（张）',
    `cycle_id`        int                                                                   DEFAULT NULL COMMENT '信号周期ID',
    `signal_date`     date                                                                  DEFAULT NULL COMMENT '信号日期',
    `deferred_flag`   tinyint                                                      NOT NULL DEFAULT '0' COMMENT '是否顺延成交：0-否；1-是',
    PRIMARY KEY (`id`),
    KEY `idx_task_date` (`task_id`, `trade_date`),
    KEY `idx_task_code` (`task_id`, `option_code`),
    KEY `idx_reason` (`task_id`, `reason_code`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='期权BS回测-交易明细';

-- ----------------------------
-- Table structure for qa_block_new_rela_stock_his
-- ----------------------------
DROP TABLE IF EXISTS `qa_block_new_rela_stock_his`;
CREATE TABLE `qa_block_new_rela_stock_his`
(
    `id`              bigint unsigned  NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `block_new_id`    tinyint unsigned NOT NULL COMMENT '自定义板块ID：1-百日新高；2-涨幅榜；3-均线极多头；4-均线大多头；11-RPS红（一线95/双线90/三线85）；12-大均线多头；13-二阶段；21-板块AMO-TOP1；',
    `date`            date             NOT NULL COMMENT '日期',
    `stock_id_list`   text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '关联ID列表：股票ID/板块ID/指数ID（逗号分隔）',
    `result`          longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '汇总-分析结果JSON（二级普通行业 + 概念板块）',
    `gn_result`       longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '概念板块-分析结果JSON',
    `pthy_lv1_result` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '一级普通行业-分析结果JSON',
    `pthy_lv2_result` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '二级普通行业-分析结果JSON',
    `pthy_lv3_result` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '三级普通行业-分析结果JSON',
    `yjhy_lv1_result` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '一级研究行业-分析结果JSON',
    `yjhy_lv2_result` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '二级研究行业-分析结果JSON',
    `yjhy_lv3_result` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '三级研究行业-分析结果JSON',
    `gmt_create`      datetime         NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`      datetime         NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE,
    KEY `idx_date` (`date`) USING BTREE,
    KEY `idx__block_new_id__date` (`block_new_id`, `date` DESC) USING BTREE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='量化分析 - LV2主线板块';

-- ----------------------------
-- Table structure for qa_combo_equity
-- ----------------------------
DROP TABLE IF EXISTS `qa_combo_equity`;
CREATE TABLE `qa_combo_equity`
(
    `id`           bigint unsigned                        NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `run_no`       varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '批次号',
    `sample`       varchar(16) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ALL' COMMENT '样本：ALL/TRAIN/TEST',
    `pair_no`      int unsigned                                    DEFAULT '0' COMMENT '最终配对序号',
    `trade_date`   date                                   NOT NULL COMMENT '交易日',
    `day_idx`      int unsigned                                    DEFAULT '0' COMMENT '全局交易日下标',
    `equity`       decimal(20, 2)                                  DEFAULT '0.00' COMMENT '总权益（元）',
    `cash`         decimal(20, 2)                                  DEFAULT '0.00' COMMENT '现金',
    `market_value` decimal(20, 2)                                  DEFAULT '0.00' COMMENT '持仓市值',
    `position_num` int unsigned                                    DEFAULT '0' COMMENT '持仓只数',
    `nav`          decimal(16, 6)                                  DEFAULT '1.000000' COMMENT '净值',
    `drawdown_pct` decimal(10, 4)                                  DEFAULT '0.0000' COMMENT '当前回撤 %（负数）',
    `daily_return` decimal(12, 6)                                  DEFAULT '0.000000' COMMENT '当日收益率（小数，非 %）',
    `gmt_create`   datetime                               NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `gmt_modify`   datetime                               NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx__run__pair__date` (`run_no`, `sample`, `pair_no`, `trade_date`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='B/S 因子组合挖掘 - 最终组合资金曲线';

-- ----------------------------
-- Table structure for qa_combo_eval
-- ----------------------------
DROP TABLE IF EXISTS `qa_combo_eval`;
CREATE TABLE `qa_combo_eval`
(
    `id`                 bigint unsigned                        NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `run_no`             varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '批次号',
    `stage`              varchar(24) COLLATE utf8mb4_general_ci NOT NULL COMMENT '阶段：B_SINGLE/S_SINGLE/B_COMBO/S_COMBO/PAIR',
    `sample`             varchar(16) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ALL' COMMENT '样本：ALL/TRAIN/TEST/CHUNK_n',
    `combo_no`           int unsigned                                    DEFAULT '0' COMMENT '组合序号（单因子 = 0）',
    `order_no`           int unsigned                                    DEFAULT '1' COMMENT '组合阶数（AND 条件数）',
    `condition_set`      varchar(512) COLLATE utf8mb4_general_ci         DEFAULT NULL COMMENT '本轮搜索主体条件（" & " 拼接，展示用）',
    `condition_json`     varchar(1024) COLLATE utf8mb4_general_ci        DEFAULT NULL COMMENT '本轮搜索主体条件（JSON 数组，可回解析）',
    `base_condition_set` varchar(512) COLLATE utf8mb4_general_ci         DEFAULT NULL COMMENT '固定基线条件（B 搜索时=基线 S；S 搜索时=基线 B）',
    `signal_num`         bigint unsigned                                 DEFAULT '0' COMMENT '信号数（股票日）',
    `signal_pct`         decimal(10, 4)                                  DEFAULT '0.0000' COMMENT '信号占比 %',
    `signal_day_pct`     decimal(10, 4)                                  DEFAULT '0.0000' COMMENT '有信号交易日占比 %',
    `fwd1_pct`           decimal(10, 4)                                  DEFAULT NULL COMMENT '信号后 1 日平均收益 %',
    `fwd5_pct`           decimal(10, 4)                                  DEFAULT NULL COMMENT '信号后 5 日平均收益 %',
    `fwd10_pct`          decimal(10, 4)                                  DEFAULT NULL COMMENT '信号后 10 日平均收益 %',
    `fwd20_pct`          decimal(10, 4)                                  DEFAULT NULL COMMENT '信号后 20 日平均收益 %',
    `fwd5_win_pct`       decimal(10, 4)                                  DEFAULT NULL COMMENT '信号后 5 日胜率 %',
    `fwd5_pf`            decimal(10, 4)                                  DEFAULT NULL COMMENT '信号后 5 日盈亏比（Σ盈/Σ亏）',
    `t_stat`             decimal(10, 4)                                  DEFAULT NULL COMMENT '信号后 5 日收益 t 值',
    `total_trades`       int unsigned                                    DEFAULT '0' COMMENT '平仓交易笔数',
    `win_trades`         int unsigned                                    DEFAULT '0' COMMENT '盈利笔数',
    `loss_trades`        int unsigned                                    DEFAULT '0' COMMENT '亏损笔数',
    `win_pct`            decimal(10, 4)                                  DEFAULT NULL COMMENT '胜率 %',
    `profit_loss_ratio`  decimal(10, 4)                                  DEFAULT NULL COMMENT '盈亏比 = Σ盈利额 / Σ亏损额',
    `avg_win_pct`        decimal(10, 4)                                  DEFAULT NULL COMMENT '平均盈利 %',
    `avg_loss_pct`       decimal(10, 4)                                  DEFAULT NULL COMMENT '平均亏损 %',
    `total_return_pct`   decimal(12, 4)                                  DEFAULT NULL COMMENT '总收益率 %',
    `annual_return_pct`  decimal(12, 4)                                  DEFAULT NULL COMMENT '年化收益率 %',
    `max_drawdown_pct`   decimal(10, 4)                                  DEFAULT NULL COMMENT '最大回撤 %（负数）',
    `sharpe_ratio`       decimal(10, 4)                                  DEFAULT NULL COMMENT '夏普（日频 ×√252）',
    `calmar_ratio`       decimal(10, 4)                                  DEFAULT NULL COMMENT 'Calmar = 年化 / |最大回撤|',
    `smoothness_r2`      decimal(10, 6)                                  DEFAULT NULL COMMENT '收益曲线平滑度：ln(净值) 对时间线性回归 R²',
    `daily_std_pct`      decimal(10, 4)                                  DEFAULT NULL COMMENT '日收益标准差 %',
    `avg_hold_days`      decimal(10, 2)                                  DEFAULT NULL COMMENT '平均持仓交易日',
    `turnover_pct`       decimal(12, 2)                                  DEFAULT NULL COMMENT '年化换手率 %（双边成交额/平均权益）',
    `avg_pos_pct`        decimal(10, 4)                                  DEFAULT NULL COMMENT '平均仓位 %',
    `final_equity`       decimal(20, 2)                                  DEFAULT NULL COMMENT '期末权益（元）',
    `open_position_num`  int unsigned                                    DEFAULT '0' COMMENT '期末未平仓只数',
    `realized_pnl`       decimal(20, 2)                                  DEFAULT '0.00' COMMENT '已平仓净盈亏（元）',
    `unrealized_pnl`     decimal(20, 2)                                  DEFAULT '0.00' COMMENT '期末未平仓浮动盈亏（元）',
    `objective`          decimal(14, 4)                                  DEFAULT NULL COMMENT '打分目标（越高越好）',
    `valid_flag`         tinyint unsigned                                DEFAULT '0' COMMENT '是否达标：胜率≥阈值 且 盈亏比≥阈值 且 笔数≥阈值',
    `rank_no`            int unsigned                                    DEFAULT '0' COMMENT '排名',
    `remark`             varchar(500) COLLATE utf8mb4_general_ci         DEFAULT NULL COMMENT '备注',
    `gmt_create`         datetime                               NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `gmt_modify`         datetime                               NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx__run__stage__sample` (`run_no`, `stage`, `sample`),
    KEY `idx__run__objective` (`run_no`, `objective`),
    KEY `idx__run__valid` (`run_no`, `valid_flag`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='B/S 因子组合挖掘 - 评估明细';

-- ----------------------------
-- Table structure for qa_combo_run
-- ----------------------------
DROP TABLE IF EXISTS `qa_combo_run`;
CREATE TABLE `qa_combo_run`
(
    `id`                bigint unsigned                        NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `run_no`            varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '批次号',
    `start_date`        date                                   NOT NULL COMMENT '回测窗口起',
    `end_date`          date                                   NOT NULL COMMENT '回测窗口止',
    `train_end_date`    date                                            DEFAULT NULL COMMENT '样本内截止日（样本外起点 = 次日）',
    `chunk_size`        int unsigned                                    DEFAULT '250' COMMENT '切割样本大小（交易日）',
    `chunk_num`         int unsigned                                    DEFAULT '0' COMMENT '切割样本数',
    `stock_num`         int unsigned                                    DEFAULT '0' COMMENT '参与股票数',
    `day_num`           int unsigned                                    DEFAULT '0' COMMENT '交易日数',
    `bin_num`           int unsigned                                    DEFAULT '0' COMMENT '候选条件数（含布尔因子）',
    `eval_num`          int unsigned                                    DEFAULT '0' COMMENT '组合评估次数',
    `best_b_condition`  varchar(1024) COLLATE utf8mb4_general_ci        DEFAULT NULL COMMENT '最优 B 组合条件（" & " 拼接）',
    `best_s_condition`  varchar(1024) COLLATE utf8mb4_general_ci        DEFAULT NULL COMMENT '最优 S 组合条件（" & " 拼接）',
    `status`            tinyint unsigned                                DEFAULT '1' COMMENT '状态：1-进行中；2-完成；3-失败',
    `stage`             varchar(32) COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '当前阶段',
    `params_json`       longtext COLLATE utf8mb4_general_ci COMMENT '运行参数 JSON',
    `report_json`       longtext COLLATE utf8mb4_general_ci COMMENT '报告摘要 JSON',
    `data_quality_json` longtext COLLATE utf8mb4_general_ci COMMENT '数据质量 JSON',
    `cost_time_ms`      bigint unsigned                                 DEFAULT '0' COMMENT '总耗时 ms',
    `gmt_create`        datetime                               NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `gmt_modify`        datetime                               NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk__run_no` (`run_no`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='B/S 因子组合挖掘 - 批次';

-- ----------------------------
-- Table structure for qa_combo_trade
-- ----------------------------
DROP TABLE IF EXISTS `qa_combo_trade`;
CREATE TABLE `qa_combo_trade`
(
    `id`          bigint unsigned                        NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `run_no`      varchar(64) COLLATE utf8mb4_general_ci NOT NULL COMMENT '批次号',
    `sample`      varchar(16) COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'ALL' COMMENT '样本：ALL/TRAIN/TEST',
    `pair_no`     int unsigned                                    DEFAULT '0' COMMENT '最终配对序号',
    `trade_no`    int unsigned                                    DEFAULT '0' COMMENT '交易序号',
    `stock_code`  varchar(6) COLLATE utf8mb4_general_ci  NOT NULL COMMENT '股票代码',
    `stock_name`  varchar(32) COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '股票名称',
    `buy_date`    date                                   NOT NULL COMMENT '买入日',
    `buy_price`   decimal(10, 3)                                  DEFAULT NULL COMMENT '买入价',
    `sell_date`   date                                            DEFAULT NULL COMMENT '卖出日（NULL=期末未平仓）',
    `sell_price`  decimal(10, 3)                                  DEFAULT NULL COMMENT '卖出价',
    `quantity`    decimal(16, 2)                                  DEFAULT '0.00' COMMENT '股数',
    `buy_amount`  decimal(20, 2)                                  DEFAULT '0.00' COMMENT '买入金额（含费）',
    `sell_amount` decimal(20, 2)                                  DEFAULT '0.00' COMMENT '卖出金额（扣费）',
    `hold_days`   int unsigned                                    DEFAULT '0' COMMENT '持仓交易日数',
    `pnl_amount`  decimal(20, 2)                                  DEFAULT '0.00' COMMENT '盈亏金额',
    `pnl_pct`     decimal(10, 4)                                  DEFAULT '0.0000' COMMENT '盈亏 %',
    `sell_reason` varchar(120) COLLATE utf8mb4_general_ci         DEFAULT NULL COMMENT '卖出原因（命中的 S 条件）',
    `gmt_create`  datetime                               NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `gmt_modify`  datetime                               NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx__run__pair` (`run_no`, `sample`, `pair_no`),
    KEY `idx__run__code` (`run_no`, `stock_code`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='B/S 因子组合挖掘 - 最终组合逐笔交易';

-- ----------------------------
-- Table structure for qa_factor_run
-- ----------------------------
DROP TABLE IF EXISTS `qa_factor_run`;
CREATE TABLE `qa_factor_run`
(
    `id`                bigint unsigned                                              NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `run_no`            varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '批次号（因子挖掘任务 唯一标识）',
    `start_date`        date                                                         NOT NULL COMMENT '统计+验证 总窗口-开始日期',
    `end_date`          date                                                         NOT NULL COMMENT '统计+验证 总窗口-结束日期',
    `chunk_size`        int unsigned                                                 NOT NULL DEFAULT '100' COMMENT '切割样本大小（交易日）',
    `chunk_num`         int unsigned                                                 NOT NULL DEFAULT '0' COMMENT '切割样本数量',
    `stock_num`         int unsigned                                                 NOT NULL DEFAULT '0' COMMENT '参与统计的股票数',
    `sample_num`        bigint unsigned                                              NOT NULL DEFAULT '0' COMMENT '样本数（1D涨幅>1% 的 股票-交易日）',
    `factor_num`        int unsigned                                                 NOT NULL DEFAULT '0' COMMENT '候选因子数（ext_data 字段数）',
    `candidate_num`     int unsigned                                                 NOT NULL DEFAULT '0' COMMENT '候选条件数（布尔 + 数值x双尾）',
    `valid_num`         int unsigned                                                 NOT NULL DEFAULT '0' COMMENT '有效因子数（去重后）',
    `status`            tinyint unsigned                                             NOT NULL DEFAULT '1' COMMENT '状态：1-进行中；2-完成；3-失败；',
    `stage`             varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '当前阶段：sweep1/sweep2/stat/validate/report',
    `params_json`       longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '运行参数-JSON',
    `report_json`       longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '分析报告-JSON',
    `data_quality_json` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '数据质量-统计-JSON（列宽异常/复权跳变/停牌等）',
    `cost_time_ms`      bigint unsigned                                                       DEFAULT NULL COMMENT '总耗时（毫秒）',
    `gmt_create`        datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`        datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk__run_no` (`run_no`) USING BTREE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='因子挖掘 - 任务/轮次元信息';

-- ----------------------------
-- Table structure for qa_factor_sample
-- ----------------------------
DROP TABLE IF EXISTS `qa_factor_sample`;
CREATE TABLE `qa_factor_sample`
(
    `id`               bigint unsigned                                              NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `run_no`           varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '批次号',
    `chunk_no`         int unsigned                                                 NOT NULL COMMENT '切割样本序号（从1开始）',
    `trade_date`       date                                                         NOT NULL COMMENT '交易日期',
    `stock_code`       varchar(6) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci  NOT NULL COMMENT '股票代码',
    `stock_name`       varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '股票名称',
    `open`             decimal(10, 3)                                                        DEFAULT NULL COMMENT '开盘价',
    `high`             decimal(10, 3)                                                        DEFAULT NULL COMMENT '最高价',
    `low`              decimal(10, 3)                                                        DEFAULT NULL COMMENT '最低价',
    `close`            decimal(10, 3)                                                        DEFAULT NULL COMMENT '收盘价',
    `prev_close`       decimal(10, 3)                                                        DEFAULT NULL COMMENT '前收盘价',
    `pct_1d`           decimal(10, 2)                                                        DEFAULT NULL COMMENT '1D涨幅（%）',
    `label_up1`        tinyint unsigned                                             NOT NULL DEFAULT '0' COMMENT '标签：1-1D涨幅>1%；0-否；',
    `next_1d_pct`      decimal(10, 2)                                                        DEFAULT NULL COMMENT '次日收盘收益（%）',
    `next_high_pct`    decimal(10, 2)                                                        DEFAULT NULL COMMENT '次日最高价相对T日收盘（%）',
    `win_flag`         tinyint unsigned                                                      DEFAULT NULL COMMENT '次日是否盈利：1-是；0-否；null-无次日数据；',
    `ext_data`         mediumblob COMMENT '扩展指标快照（113列CSV，zstd压缩）',
    `ext_data_raw_len` int unsigned                                                          DEFAULT NULL COMMENT '扩展指标-压缩前长度（解压参数）',
    `gmt_create`       datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`       datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk__run__chunk__date__code` (`run_no`, `chunk_no`, `trade_date`, `stock_code`) USING BTREE,
    KEY `idx__run__date` (`run_no`, `trade_date`) USING BTREE,
    KEY `idx__run__code` (`run_no`, `stock_code`) USING BTREE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='因子挖掘 - 1D涨幅>1% 样本 + 扩展指标快照';

-- ----------------------------
-- Table structure for qa_factor_stat
-- ----------------------------
DROP TABLE IF EXISTS `qa_factor_stat`;
CREATE TABLE `qa_factor_stat`
(
    `id`                 bigint unsigned                                               NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `run_no`             varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci  NOT NULL COMMENT '批次号',
    `chunk_no`           int unsigned                                                  NOT NULL DEFAULT '0' COMMENT '切割样本序号（0-全窗口聚合）',
    `stat_type`          tinyint unsigned                                              NOT NULL DEFAULT '2' COMMENT '统计类型：1-同期（当日因子 vs 当日涨幅>1%）；2-预测（T日因子 vs T+1日收益）；3-逐日明细（chunk_no=全局交易日历下标）；',
    `factor_name`        varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci  NOT NULL COMMENT '因子名（ext_data 字段名）',
    `factor_type`        tinyint unsigned                                              NOT NULL DEFAULT '1' COMMENT '因子类型：1-布尔；2-数值；',
    `condition_str`      varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '条件字符串（如 SSF多 / rps50>=90）',
    `op`                 varchar(8) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci            DEFAULT NULL COMMENT '操作符：true/>/>=/</<=/=',
    `threshold`          decimal(20, 6)                                                         DEFAULT NULL COMMENT '阈值（布尔型为null）',
    `data_num`           bigint unsigned                                               NOT NULL DEFAULT '0' COMMENT '参与统计的 股票-交易日 总数（分母基准）',
    `signal_num`         bigint unsigned                                               NOT NULL DEFAULT '0' COMMENT '信号数（因子命中）',
    `signal_pct`         decimal(10, 2)                                                         DEFAULT NULL COMMENT '信号占比（%）',
    `up1_num`            bigint unsigned                                               NOT NULL DEFAULT '0' COMMENT '同期：信号中 当日涨幅>1% 的数量',
    `up1_pct`            decimal(10, 2)                                                         DEFAULT NULL COMMENT '同期：P(当日涨幅>1% | 信号)（%）',
    `base_up1_pct`       decimal(10, 2)                                                         DEFAULT NULL COMMENT '同期：基准 P(当日涨幅>1%)（%）',
    `lift`               decimal(10, 4)                                                         DEFAULT NULL COMMENT '同期提升度 = up1_pct / base_up1_pct',
    `next_num`           bigint unsigned                                               NOT NULL DEFAULT '0' COMMENT '预测：有次日数据的信号数',
    `next_win_num`       bigint unsigned                                               NOT NULL DEFAULT '0' COMMENT '预测：次日盈利（收益>0）数量',
    `next_win_pct`       decimal(10, 2)                                                         DEFAULT NULL COMMENT '预测：胜率 P(次日收益>0 | 信号)（%）',
    `next_win_gt1_num`   bigint unsigned                                               NOT NULL DEFAULT '0' COMMENT '预测：次日收益>1% 数量',
    `next_win_gt1_pct`   decimal(10, 2)                                                         DEFAULT NULL COMMENT '预测：P(次日收益>1% | 信号)（%）',
    `next_touch1_num`    bigint unsigned                                               NOT NULL DEFAULT '0' COMMENT '预测：次日最高价触及+1% 数量',
    `next_touch1_pct`    decimal(10, 2)                                                         DEFAULT NULL COMMENT '预测：P(次日最高价触及+1% | 信号)（%）',
    `next_avg_pct`       decimal(10, 4)                                                         DEFAULT NULL COMMENT '预测：次日平均收益（%）',
    `next_median_pct`    decimal(10, 4)                                                         DEFAULT NULL COMMENT '预测：次日收益中位数（%）',
    `base_win_pct`       decimal(10, 2)                                                         DEFAULT NULL COMMENT '预测：基准胜率 P(次日收益>0)（%）',
    `excess_win_pct`     decimal(10, 2)                                                         DEFAULT NULL COMMENT '预测：超额胜率 = next_win_pct - base_win_pct',
    `t_stat`             decimal(10, 4)                                                         DEFAULT NULL COMMENT '预测：次日收益 t 值',
    `daily_win_mean_pct` decimal(10, 2)                                                         DEFAULT NULL COMMENT '逐日胜率-均值（%）',
    `daily_win_std_pct`  decimal(10, 2)                                                         DEFAULT NULL COMMENT '逐日胜率-标准差（%）',
    `win_day_pct`        decimal(10, 2)                                                         DEFAULT NULL COMMENT '胜率>50% 的交易日占比（%）',
    `score`              decimal(10, 4)                                                         DEFAULT NULL COMMENT '因子综合得分',
    `gmt_create`         datetime                                                      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`         datetime                                                      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk__run__chunk__type__cond` (`run_no`, `chunk_no`, `stat_type`, `condition_str`) USING BTREE,
    KEY `idx__run__score` (`run_no`, `stat_type`, `score`) USING BTREE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='因子挖掘 - 因子条件统计（同期+预测）';

-- ----------------------------
-- Table structure for qa_factor_valid
-- ----------------------------
DROP TABLE IF EXISTS `qa_factor_valid`;
CREATE TABLE `qa_factor_valid`
(
    `id`                  bigint unsigned                                               NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `run_no`              varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci  NOT NULL COMMENT '批次号',
    `round_no`            int unsigned                                                  NOT NULL DEFAULT '1' COMMENT '轮次（1..K 单轮样本外；0-跨轮汇总权重行）',
    `stat_chunk_no`       int unsigned                                                  NOT NULL DEFAULT '0' COMMENT '统计切割样本序号（round_no=0 时为0）',
    `factor_name`         varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci  NOT NULL COMMENT '因子名',
    `condition_str`       varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '条件字符串',
    `stat_sample_num`     bigint unsigned                                               NOT NULL DEFAULT '0' COMMENT '样本内 信号数',
    `stat_win_pct`        decimal(10, 2)                                                         DEFAULT NULL COMMENT '样本内 胜率（%）',
    `stat_excess_win_pct` decimal(10, 2)                                                         DEFAULT NULL COMMENT '样本内 超额胜率',
    `oos_chunk_nos`       varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci           DEFAULT NULL COMMENT '样本外 切割样本序号列表（CSV，与统计样本无交集）',
    `oos_sample_num`      bigint unsigned                                               NOT NULL DEFAULT '0' COMMENT '样本外 信号数',
    `oos_win_pct`         decimal(10, 2)                                                         DEFAULT NULL COMMENT '样本外 胜率（快速口径：全信号等权，T收盘买->T+1收盘卖）（%）',
    `oos_win_gt1_pct`     decimal(10, 2)                                                         DEFAULT NULL COMMENT '样本外 P(次日收益>1%)（%）',
    `oos_touch1_pct`      decimal(10, 2)                                                         DEFAULT NULL COMMENT '样本外 P(次日最高价触及+1%)（%）',
    `oos_avg_pct`         decimal(10, 4)                                                         DEFAULT NULL COMMENT '样本外 次日平均收益（%）',
    `oos_base_win_pct`    decimal(10, 2)                                                         DEFAULT NULL COMMENT '样本外 基准胜率（%）',
    `oos_excess_win_pct`  decimal(10, 2)                                                         DEFAULT NULL COMMENT '样本外 超额胜率',
    `bt_task_id`          bigint unsigned                                                        DEFAULT NULL COMMENT '真回测引擎 bt_task.id',
    `bt_win_pct`          decimal(10, 2)                                                         DEFAULT NULL COMMENT '真回测引擎 胜率（%，TradePairStat 口径：卖出/买入-1>0）',
    `bt_win_gt1_pct`      decimal(10, 2)                                                         DEFAULT NULL COMMENT '真回测引擎 单笔收益>1% 占比（%，由交易记录复核计算）',
    `bt_total_trades`     int unsigned                                                           DEFAULT NULL COMMENT '真回测引擎 成交笔数',
    `bt_total_return_pct` decimal(10, 2)                                                         DEFAULT NULL COMMENT '真回测引擎 总收益率（%）',
    `bt_max_drawdown_pct` decimal(10, 2)                                                         DEFAULT NULL COMMENT '真回测引擎 最大回撤（%）',
    `valid_flag`          tinyint unsigned                                              NOT NULL DEFAULT '0' COMMENT '是否有效因子：1-是；0-否；',
    `weight`              decimal(10, 6)                                                         DEFAULT NULL COMMENT '因子权重（轮内归一化 / 汇总归一化）',
    `rank_no`             int unsigned                                                           DEFAULT NULL COMMENT '排名（按权重/得分）',
    `remark`              varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci          DEFAULT NULL COMMENT '备注（判定依据/跳过原因）',
    `gmt_create`          datetime                                                      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`          datetime                                                      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk__run__round__cond` (`run_no`, `round_no`, `condition_str`) USING BTREE,
    KEY `idx__run__valid` (`run_no`, `valid_flag`) USING BTREE,
    KEY `idx__run__weight` (`run_no`, `weight`) USING BTREE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='因子挖掘 - 有效因子 + 样本外验证 + 权重';

-- ----------------------------
-- Table structure for qa_market_mid_cycle
-- ----------------------------
DROP TABLE IF EXISTS `qa_market_mid_cycle`;
CREATE TABLE `qa_market_mid_cycle`
(
    `id`                      bigint unsigned        NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `date`                    date                   NOT NULL COMMENT '日期',
    `market_bull_bear_status` tinyint unsigned       NOT NULL DEFAULT '0' COMMENT '大盘-牛熊：1-牛市；2-熊市；',
    `market_mid_status`       tinyint unsigned       NOT NULL DEFAULT '0' COMMENT '大盘-中期顶底：1-底部；2- 底->顶；3-顶部；4- 顶->底；',
    `market_low_day`          int unsigned           NOT NULL DEFAULT '0' COMMENT '大盘底-距今天数',
    `market_high_day`         int unsigned           NOT NULL DEFAULT '0' COMMENT '大盘顶-距今天数',
    `ma50_pct`                decimal(5, 2) unsigned NOT NULL COMMENT 'MA50占比（%）',
    `position_pct`            decimal(5, 2) unsigned NOT NULL COMMENT '仓位占比（%）',
    `stock_month_bull_pct`    decimal(5, 2) unsigned NOT NULL COMMENT '个股月多-占比（%）',
    `block_month_bull_pct`    decimal(5, 2) unsigned NOT NULL COMMENT '板块月多-占比（%）',
    `high_num`                int unsigned           NOT NULL COMMENT '新高数量',
    `low_num`                 int unsigned           NOT NULL COMMENT '新低数量',
    `all_stock_num`           int unsigned           NOT NULL COMMENT '全A数量',
    `high_low_diff`           int                    NOT NULL COMMENT '差值',
    `bs1_pct`                 decimal(5, 2) unsigned NOT NULL COMMENT '左侧试仓-占比（%）',
    `bs2_pct`                 decimal(5, 2) unsigned NOT NULL COMMENT '左侧买-占比（%）',
    `bs3_pct`                 decimal(5, 2) unsigned NOT NULL COMMENT '右侧买-占比（%）',
    `bs4_pct`                 decimal(5, 2) unsigned NOT NULL COMMENT '强势卖出-占比（%）',
    `bs5_pct`                 decimal(5, 2) unsigned NOT NULL COMMENT '左侧卖-占比（%）',
    `bs6_pct`                 decimal(5, 2) unsigned NOT NULL COMMENT '右侧卖-占比（%）',
    `right_buy_pct`           decimal(5, 2) unsigned NOT NULL COMMENT '右侧B-占比（%）',
    `right_sell_pct`          decimal(5, 2) unsigned NOT NULL COMMENT '右侧S-占比（%）',
    `gmt_create`              datetime               NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`              datetime               NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE,
    UNIQUE KEY `uk_date` (`date`) USING BTREE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='量化分析 - 大盘中期顶底';

-- ----------------------------
-- Table structure for qa_top_block
-- ----------------------------
DROP TABLE IF EXISTS `qa_top_block`;
CREATE TABLE `qa_top_block`
(
    `id`                 bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `date`               date            NOT NULL COMMENT '日期',
    `top_block_code_set` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '主线板块（板块-月多2：月多 + RPS红 + SSF多）',
    `top_etf_code_set`   longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '主线ETF（板块-月多2）',
    `top_stock_code_set` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '主线个股（月多 + N100日新高 + IN主线）',
    `block_avg_pct`      longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '板块池-平均涨跌幅（%）',
    `etf_avg_pct`        longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT 'ETF池-平均涨跌幅（%）',
    `stock_avg_pct`      longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '股票池-平均涨跌幅（%）',
    `gmt_create`         datetime        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `gmt_modify`         datetime        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE,
    UNIQUE KEY `uk_date` (`date` DESC) USING BTREE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_general_ci COMMENT ='量化分析 - LV3主线板块（板块-月多2）';



SET FOREIGN_KEY_CHECKS = 1;
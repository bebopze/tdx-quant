# 期权 BS 回测（Option BS Backtest）

> 基于大盘中期顶底信号，交易 ETF / 指数期权的日频回测模块。
>
> 后端：`com.bebopze.tdx.quant.optionbs` ｜ 前端：`src/main/resources/static/option-backtest/`

---

## 1. 页面

| 页面 | 地址                                  | 说明                                                      |
|----|-------------------------------------|---------------------------------------------------------|
| 创建 | `/option-backtest/create.html`      | 参数配置、模板、实时预估、校验、创建并异步执行                                 |
| 列表 | `/option-backtest/list.html`        | 分页、排序、搜索、筛选、收藏、CSV 导出                                   |
| 详情 | `/option-backtest/detail.html?id=9` | KPI、净值/回撤/日收益、风险指标、信号、月度热力、卖出原因、收益归因、每日持仓/清仓/交易/净值、参数日志 |

右上角 **A 终端 / B 专业** 切换主题，选择保存在 localStorage；也可用 `?theme=b` 直接打开专业模式。

> 页面所有后端调用统一走全局 `static/js/config.js` 的 `window.ApiUtils`；`common.js` 的 `Obt.api` / `Obt.apiUrl`
> 只是业务封装，不直接使用裸 `fetch`。

当前实测基线：

- 最新任务：`OBT20261207-0003`（id=9），总收益 **+626,792.45%**、年化 **765.19%**、最大回撤 **-78.23%**、夏普 **2.0143**、交易 *
  *23,674** 笔。
- 回测区间：2022-01-01 ~ 2026-12-07；实际首笔 2022-11-15。
- 标的：159915、588000、IM1000。

> 当前使用 `capitalBase=EQUITY`（当前总资金）复利滚动预算，期末权益和收益率受后期复利放大影响极大；结果仅用于机制验证，不可直接作为实盘收益预期。

详见 [实测报告](./实测报告.md)。

---

## 2. 代码结构

```
src/main/java/com/bebopze/tdx/quant/optionbs/
├── OptionBtParams.java                 参数（创建页字段）
├── OptionBtModels.java                 合约/标的/信号/持仓/交易/净值模型
├── OptionBtData.java                   输入数据
├── OptionBtDataLoader.java             信号/标的/合约行情加载
├── OptionBtEngine.java                 回测引擎（日频）
├── OptionBtRepository.java             落库 / 查询 / 导出编排
├── OptionBtConfig.java                 Spring Bean
└── OptionBtCli.java                    命令行实测入口

service/OptionBacktestService.java          任务编排 / 异步 / 校验
service/impl/OptionBacktestServiceImpl.java 服务实现
web/OptionBacktestController.java           REST API
```

持久化分层（与项目现有风格一致）：

```
dal/entity/Obt*DO.java                   8 张表的 MyBatis-Plus 实体
dal/mapper/Obt*Mapper.java               BaseMapper + 自定义方法
resources/com/bebopze/.../mapper/Obt*Mapper.xml   自定义 SQL
```

表结构：`src/main/resources/db/optionbs.sql`

---

## 3. 启动

```bash
mvn -DskipTests package
bash scripts/deploy/restart.sh run
```

服务：`http://localhost:7001`

### 命令行实测（不启动 Spring、不触发交易任务）

```bash
mvn dependency:build-classpath -Dmdep.outputFile=/tmp/obt-cp.txt -DincludeScope=runtime
java -Xms2g -Xmx12g \
  -cp "target/classes:$(cat /tmp/obt-cp.txt)" \
  com.bebopze.tdx.quant.optionbs.OptionBtCli 2022-01-01 2026-12-07 1000000
```

---

## 4. 核心口径

1. 信号：`qa_market_mid_cycle.market_mid_status` 1=底、3=顶，按状态跃迁识别；同一底/顶周期内去抖。
2. 合约：当月 + 次月 + 当季；实值1 / 平值 / 虚值1 / 虚值2 / 虚值3；当前主任务 `fixedContracts=false`，按最新价动态重选。
3. 建仓：按资金基数每日 5%，逆势 ±5% 加 10%，累计成本 ≤ 100%；支持牛熊通用 / 牛熊分开两套规则（按
   `qa_market_mid_cycle.market_bull_bear_status` 切换）。当前主任务 `capitalBase=EQUITY`。
4. 卖出：单票 +100% 减 10%；账户 +50% 减 10%；信号逐日 -10%；强势 ±5% -20%；左侧 -5% -30%；左侧 MA5/MA10 -30%；右侧
   MA10/SSF/MA20 清仓。
5. 成交：收盘价，佣金 2.5 元/张/边，滑点默认 0；到期按内在价值结算。
6. 数据：ETF 使用**未复权**行情，避免复权价与期权行权价错配；中证1000 使用中金所 `IM1000` 指数期权。当前库无
   `obt_index_kline` 表。
7. 到期约束：**买入 DTE ≥30 天**；持仓 **DTE <15 天自动换月**（次月/当季/次季）；价格 ≤0.001、成交量 0 的合约不买。当前实测买入
   DTE<30 为 0，持仓 DTE<15 为 0。

---

## 5. 文档

- [企业级方案（架构 / 表 / API / 字段 / 规则）](./期权BS回测-企业级方案.md)
- [实测报告（基线结果 / 年度 / 归因 / 数据修正）](./实测报告.md)
- [设计稿（A/B/C 三套 UI 原型）](../../src/main/resources/static/option-backtest/design/index.html)

---

## 6. 已知限制

- 按收盘价成交，未建模盘口深度、涨跌停、真实成交量；深度虚值合约的成交量可能远低于回测数量。
- ETF 期权为实物交割，本回测按内在价值现金结算。
- 2020 年 COVID 行情下认沽期权贡献了大部分收益，属于尾部收益，不宜线性外推。
- 当前主任务按最新价动态重选合约；到期后不再补选同月新合约。
- 账户止盈首个基准为初始本金，触发后基准滚动到当前权益，复利效应显著。
- 当前最大回撤 **-78.23%**，高收益伴随高回撤，不能只看收益。

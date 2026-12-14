# 个股回测 V2 —— 企业级功能设计与 UI 方案

| 项    | 内容                                                             |
|------|----------------------------------------------------------------|
| 文档版本 | v1.0（方案稿）                                                      |
| 日期   | 2026-12-14                                                     |
| 范围   | 个股回测 V2 的任务创建、执行、结果列表、结果详情、ZST 数据集管理                           |
| 现状基线 | `BtV2EngineController` / `BtV2V1Engine` / `BtV2DatasetBuilder` |
| 对照基线 | `BacktestController` / `BacktestCompareDTO`                    |
| 本文性质 | 功能设计 + 差距分析 + API 建议 + UI 原型说明                                 |
| 实现状态 | **仅设计，不在本轮实现 V2 新功能代码**                                        |

---

## 0. 执行摘要

当前 V2 已经具备“数据集构建 + gates + 867 组合扫描 + TOP N 落库”的底层能力，但产品化只完成了两条基础页面：

```text
/backtest/v2/backtest-v2-rank.html     组合排行 + 一键落库
/backtest/v2/backtest-analysis-v2.html 按需取数的简化分析页
```

相对 V1 的完整回测产品，V2 缺少四类企业级能力：

1. **完整的任务创建**：V1 的 `BacktestCompareDTO` 参数没有对应的 V2 创建页。
2. **执行过程可视化**：`v1-persist` 是同步接口，没有 jobId、进度、阶段、日志、取消/重试。
3. **完整结果页**：列表未展示全部 `bt_task` 字段；详情缺少个股 K 线 B/S 标记和完整 B/S 明细。
4. **数据集产品化**：ZST 构建、门禁、更新到最近交易日、版本、校验、清理没有管理页面。

建议把 V2 定义成一个完整产品：

```text
数据准备 → 创建任务 → 执行监控 → 结果列表 → 结果详情
                ↘ 数据集管理 / 组合排行 / 对账 / 归档
```

---

## 1. 设计目标与原则

### 1.1 目标

- 让用户从“数据集是否就绪”到“查看某笔交易为什么买/卖”形成闭环。
- 867 组合不再是一个“接口调用”，而是一个可观测、可取消、可恢复的任务。
- 列表页展示全部 `bt_task` 字段，支持服务端分页、排序、组合筛选。
- 详情页覆盖净值、收益、回撤、持仓、清仓、成交、个股 K 线、B/S 明细。
- 数据集构建/更新可观测、可重复、可校验、可回滚。

### 1.2 原则

| 原则   | 说明                                              |
|------|-------------------------------------------------|
| 数据先行 | 没有匹配数据集/gates 不允许创建或执行                          |
| 异步任务 | 长任务必须有 jobId、状态机、进度、日志                          |
| 幂等   | 同一配置、同一数据集版本可重跑，不重复写业务结果                        |
| 可追溯  | 每个交易动作关联 `trade_signal_type/desc`、trigger、stock |
| 全量字段 | 列表页支持全部 `bt_task` 字段，按组显示                       |
| 可解释  | 详情页可从 K 线 B/S 点穿透到交易记录                          |
| 渐进实现 | 先补 P0 产品闭环，再补对账/归档/高级分析                         |

---

## 2. 现状与差距分析

### 2.1 V1 已有能力

`BacktestController` 提供：

| 能力            | V1 接口                                        |
|---------------|----------------------------------------------|
| 创建并发执行        | `POST /api/backtest/exec`                    |
| 批量更新指定区间      | `GET /api/backtest/update`                   |
| 自定义 B/S/主线创建  | `POST /api/backtest/exec2`                   |
| 实战交易          | `GET /api/backtest/exec/trade`               |
| 逐日交叉 check    | `GET /api/backtest/check`                    |
| 任务列表          | `GET /api/backtest/task/list`                |
| 批次 TOP-N 因子统计 | `GET /api/backtest/task/statistics`          |
| 结果分析          | `GET /api/backtest/analysis`                 |
| 收藏            | `GET /api/backtest/task/favorite`            |
| 异常任务删除        | `GET /api/backtest/task/delErrTaskByBatchNo` |
| 批量删除          | `GET /api/backtest/task/delete`              |
| 个股交易记录        | `GET /api/backtest/tradeRecord/stock`        |

### 2.2 V2 已有能力

`BtV2EngineController` 提供：

| 能力           | V2 接口                   |
|--------------|-------------------------|
| 数据集状态        | `GET /dataset/plan`     |
| 构建 ZST 数据集   | `POST /dataset/build`   |
| 构建门禁         | `POST /dataset/gates`   |
| 简化 867 扫描    | `POST /exec/sweep`      |
| v1 语义 867 扫描 | `POST /exec/v1-sweep`   |
| v1 语义扫描 + 落库 | `POST /exec/v1-persist` |

辅助接口：

```text
GET  /api/backtest/v2/analysis/summary
GET  /api/backtest/v2/analysis/series
GET  /api/backtest/v2/analysis/day
GET  /api/backtest/v2/analysis/trades
GET  /api/backtest/v2/analysis/top-count
GET  /api/backtest/v2/db/batches
GET  /api/backtest/v2/db/shards
```

### 2.3 差距矩阵

| 能力            | V1    | V2 现状       | 差距                  | 优先级 |
|---------------|-------|-------------|---------------------|-----|
| 个股回测创建        | ✅     | ❌ 只有底层扫描参数  | 需要完整创建页和参数校验        | P0  |
| 回测配置 DTO      | ✅     | ❌ 未落地 API   | 需要 V2 专用配置 DTO      | P0  |
| 任务执行进度        | 进度/日志 | ❌ 同步阻塞      | 需要 job + SSE/轮询     | P0  |
| 任务取消/重试       | 部分    | ❌           | 需要状态机               | P0  |
| 全部 bt_task 列表 | ✅     | 部分页面只显示少量字段 | 需要全字段/分页/排序         | P0  |
| 结果详情          | ✅     | 简化版         | 需要 K 线、B/S 明细、持仓/清仓 | P0  |
| 个股 K 线 B/S    | ✅     | ❌           | 需要行情 + 交易标记         | P1  |
| 数据集更新至最近日     | ❌     | ❌           | 需要增量/追加更新           | P0  |
| 数据集版本/回滚      | ❌     | 仅目录 key     | 需要版本管理              | P1  |
| gates 可见性     | 无     | 仅文件         | 需要状态/校验/重建          | P0  |
| 组合排行          | 部分    | ✅ 基础页       | 需要完整筛选/对比           | P1  |
| 对账/一致性        | check | CLI parity  | 需要产品化               | P1  |
| 归档/容量         | ❌     | db 体量只读     | 需要归档计划              | P2  |
| 权限/审计         | 项目通用  | 无专项         | 创建/删除/导出审计          | P0  |

---

## 3. 用户角色与主流程

### 3.1 角色

| 角色    | 权限                     |
|-------|------------------------|
| 策略研究员 | 创建、查看、收藏、导出自己的任务       |
| 数据运维  | 数据集构建、更新、gates 重建、容量查看 |
| 管理员   | 删除、归档、重跑、查看全部任务、审计     |
| 只读访客  | 查看已发布/收藏任务             |

### 3.2 主流程

```text
数据集管理：检查最新交易日 -> 构建/更新 ZST -> 校验 meta -> 构建 gates
       ↓
创建任务：选择区间/股票类型/B/S/主线/仓位/费用 -> 校验 -> 创建
       ↓
执行监控：排队 -> 数据集校验 -> gates 校验 -> 867 组合扫描
          -> TOP N 重放 -> 批量落库 -> 成功/失败
       ↓
结果列表：批次/策略/收益/回撤/夏普/淘汰/收藏/分页/导出
       ↓
结果详情：KPI/净值/回撤/持仓/清仓/成交/个股K线/B-S明细
```

---

## 4. 功能架构

### 4.1 数据层

```text
base_stock/base_block/qa_* 
   ↓
BtV2DatasetBuilder
   ↓
data/v2/{start}_{end}_t{types}_v{schema}/
   meta.bin + chunk-*.zst
   ↓
BtV2GateBuilder
   ↓
gates.bin
   ↓
BtV2V1Engine
```

### 4.2 任务层

```text
V2 任务配置（新 DTO）
   ↓
bt_v2_job（建议新增）
   ↓
执行器（复用 BtV2V1Engine）
   ↓
bt_task（867 个组合汇总）
bt_daily_return / bt_trade_record_* / bt_position_record_*
```

### 4.3 页面层

| 页面    | 路径建议                           | 说明              |
|-------|--------------------------------|-----------------|
| 数据集管理 | `/backtest/v2/dataset.html`    | ZST 构建/更新/门禁/版本 |
| 创建任务  | `/backtest/v2/create.html`     | 完整参数 + 预估 + 校验  |
| 执行监控  | `/backtest/v2/job.html?id=`    | 进度/阶段/日志/取消     |
| 结果列表  | `/backtest/v2/list.html`       | 全部 bt_task 字段   |
| 结果详情  | `/backtest/v2/detail.html?id=` | KPI/图表/明细/个股K线  |
| 组合排行  | `/backtest/v2/rank.html`       | 现有页面升级          |
| 对账/归档 | `/backtest/v2/ops.html`        | parity/容量       |

---

## 5. 详细功能设计

### 5.1 回测任务创建页

#### 5.1.1 基础信息

| 字段   | 控件       | 默认                | 校验      |
|------|----------|-------------------|---------|
| 任务名称 | input    | 个股回测 · B/S组合 · 日期 | 必填，≤64  |
| 标签   | input    | 研究/基线             | ≤5 个    |
| 备注   | textarea | 空                 | ≤500    |
| 回测类型 | select   | 个股多因子             | V2      |
| 股票类型 | select   | 1-A股              | 1/2/3   |
| 开始日期 | date     | 2017-01-01        | ≤结束     |
| 结束日期 | date     | 最新交易日             | ≤数据最新日  |
| 初始资金 | number   | 1,000,000         | ≥10,000 |
| 批次号  | number   | 空                 | 空则新批次   |
| 中断恢复 | switch   | 否                 | 开启需批次号  |

#### 5.1.2 策略配置

| 字段       | 来源                 | 说明                     |
|----------|--------------------|------------------------|
| B 策略组合   | `buyStrategy`      | 支持选择 867 组合/自定义/关键字    |
| S 策略     | `sellStrategy`     | 个股S/板块S/主线S            |
| 主线策略     | `topBlockStrategy` | LV3/TOP1 等             |
| B 策略 Key | `buyStrategyKey`   | A/B/C/D/E/F/Random/ETF |
| S 策略 Key | `sellStrategyKey`  | A/B/C/D/E/F            |
| B 条件集合   | `buyConSet`        | 自定义多选                  |
| S 条件集合   | `sellConSet`       | 自定义多选                  |

#### 5.1.3 执行参数（对应 BacktestCompareDTO）

| DTO 字段                    | 页面标签                  |    默认 | 说明                        |
|---------------------------|-----------------------|------:|---------------------------|
| `btStockType`             | 股票类型                  |     1 | A股/ETF/板块                 |
| `scoreSortN`              | 买入前 N 支               |   100 | 候选排序截断                    |
| `singleStockMaxPosPct`    | 单一个股总持仓上限%（占账户总资金比例）  |     5 | 账户总资金比例                   |
| `singleStockMinBuyPosPct` | 单一个股单次买入下限%（占账户总资金比例） |   0.5 | 低于则跳过/合并                  |
| `singleStockMaxBuyAvlPct` | 单一个股单次买入上限%（占剩余资金比例）  |    10 | 剩余资金比例                    |
| `ztFlag`                  | 涨停口径                  | false | true涨停/false非涨停/null不限    |
| `marketPosLimitFlag`      | 大盘仓位限制                |  true | gates 仓位上限                |
| `top1TopBlockFlag`        | TOP1 主线板块             |  true | 是否启用                      |
| `strategyPosPct`          | B 策略持仓占比（占账户总资金比例）    |   1.0 | 0~100%                    |
| `C_SSF_偏离率`               | C_SSF 偏离率             |   5.0 | 阈值                        |
| `failFastFlag`            | 快速失败                  |  true | 提前淘汰                      |
| `checkTradeFlag`          | 交易检查                  | false | 逐日 check，较慢               |
| `taskListFlag`            | 参数扫描模式                | false | 展开 zt/marketPos/posPct 组合 |

#### 5.1.4 数据依赖

创建前必须检查：

```text
1. 数据集存在且 schema 版本一致
2. 数据集最后交易日 >= 任务结束日（或允许按最近日截断）
3. gates.bin 存在
4. gates 日期范围与数据集一致
5. 股票类型与数据集 types 一致
```

不满足时：

```text
禁止创建
显示“前往数据集管理”
提供一键构建/更新入口
```

#### 5.1.5 预估与校验

右侧粘性摘要：

```text
任务区间
数据集：stocks / days / lastDate / schema
组合数：867
预计写库：867 task + TOP N 明细
预计耗时：分钟级/受磁盘和候选池影响
内存模式：ZST chunk 流式
风险：gates 缺失、数据过期、参数扫描展开数量
```

校验：

- 日期、资金、仓位、比例、B/S 必选；
- `taskListFlag=true` 时提示任务会展开为多个组合；
- `resume=true` 必须指定 batchNo；
- `endDate` 超过数据最后日时提示截断；
- 无 gates 时禁止提交。

### 5.2 执行监控页

#### 5.2.1 任务状态机

```text
QUEUED(0)
  → PREPARING(1)   校验数据集/gates
  → SWEEPING(2)    867 组合扫描
  → REPLAYING(3)   TOP N 重放
  → PERSISTING(4)  批量落库
  → SUCCESS(5)
  → FAILED(6)
  → CANCELED(7)
```

#### 5.2.2 页面字段

| 区域  | 字段                                   |
|-----|--------------------------------------|
| 任务头 | jobId、任务名、状态、创建人、开始/结束、耗时            |
| 进度  | 百分比、当前阶段、当前交易日/总交易日、已处理组合/总组合、吞吐、ETA |
| 阶段  | 数据集校验、gates 校验、sweep、TOP N、落库，逐项状态   |
| 资源  | 堆使用、chunk 缓存、磁盘、候选池大小                |
| 日志  | 时间、级别、阶段、消息、重试次数                     |
| 操作  | 取消、重试、查看已知结果、复制诊断信息                  |

#### 5.2.3 关键交互

- 每 2s 轮询或 SSE；
- 离开页面任务继续执行；
- 取消：设置 cancelFlag，当前阶段结束点安全退出；
- 失败：展示 errorCode/errorMsg/日志尾部/数据集 key；
- 成功后跳转结果列表并高亮 batchNo。

### 5.3 结果列表页

#### 5.3.1 展示全部 bt_task 字段

按组展示，默认显示核心列，列设置可开启全部：

**基础组**

```text
id, batch_no, stock_type, status, favorite_flag, fail_fast_flag
buy_strategy, sell_strategy, top_block_strategy
start_date, end_date, initial_capital, final_capital
gmt_create, gmt_modify
```

**净值/收益组**

```text
initial_nav, final_nav, total_days
total_return_pct, annual_return_pct
```

**风险组**

```text
win_pct, profit_factor, max_drawdown_pct
profit_days_pct, draw_days_pct, loss_days_pct
hold_pos_days_pct, clear_pos_days_pct
sharpe_ratio
```

**仓位/交易组**

```text
avg_pos_when_hold_pct, avg_pos_pct
avg_pos_when_hold_count, avg_pos_count
total_trades, total_trade_amount
```

**扩展组**

```text
trade_stat_result, drawdown_result, ext_data
```

#### 5.3.2 筛选与排序

- 批次号、taskId、关键字（B/S/主线）
- 股票类型、状态、收藏、是否淘汰
- 收益/回撤/夏普区间
- 创建时间范围
- 排序：任意数值字段，默认 `total_return_pct desc`
- 分页：20/50/100/200；总数；
- 批量：收藏、删除、导出 CSV、加入对比。

### 5.4 结果详情页

#### 5.4.1 任务基础信息

```text
taskId / batchNo / 任务名
B 策略 / S 策略 / 主线策略
股票类型 / 状态 / 是否淘汰
开始/结束日期 / 实际数据最后日
初始资金 / 期末资金 / 初始净值 / 期末净值
创建时间 / 更新时间 / 耗时
engineVersion / 数据集 key / gates 版本
```

#### 5.4.2 KPI

```text
总收益、年化、最大回撤、夏普、卡玛
胜率、盈亏比、交易笔数、平均仓位
盈利/平局/亏损天数占比
持仓/空仓天数占比
```

#### 5.4.3 图表

- 净值 K 线：策略净值、基准净值、回撤副图；
- 收益率 K 线：日收益柱/线、零轴、颜色；
- 支持缩放、十字光标、区间选择、导出 PNG；
- 点击某日联动下方持仓/清仓/交易。

#### 5.4.4 明细标签页

1. 当日持仓
2. 当日清仓
3. 当日交易
4. 信号事件
5. 参数与日志
6. 数据质量

#### 5.4.5 个股 K 线与 B/S

- 标的日 K：开高低收/成交量；
- B/S 标记：日期、价格、数量；
- 点击标记显示：
    - B/S 类型
    - 日期/价格/数量/成交金额
    - 仓位占比
    - 盈亏额/盈亏率
    - 交易信号
- 下方 B/S 明细表：

| 序号 | B/S | 日期 | 价格 | 数量 | 成交金额 | 仓位% | 盈亏额 | 盈亏率% | 交易信号 |
|---:|-----|----|---:|---:|-----:|----:|----:|-----:|------|

#### 5.4.6 数据来源建议

```text
GET /api/backtest/v2/analysis/summary
GET /api/backtest/v2/analysis/series
GET /api/backtest/v2/analysis/day
GET /api/backtest/v2/analysis/trades
GET /api/backtest/tradeRecord/stock
GET /api/backtest/analysis
```

后续建议增加：

```text
GET /api/backtest/v2/task/{id}/stock-kline?stockCode=
```

返回 K 线 + B/S 标记，避免前端多次拼装。

### 5.5 ZST 数据集管理页

#### 5.5.1 数据集卡片

```text
key: 2017-01-01_2026-12-13_t1-2_v2
schemaVersion: 2
recordBytes: 424
chunkDays: 64
stocks: 5,902
days: 2,407
disk: 2.5 GB
buildDate: 2026-12-14
firstDate / lastDate
gates: 存在/缺失/过期
```

#### 5.5.2 操作

- 构建数据集（全量）
- 更新到最近交易日（增量/追加）
- 重建 gates
- 校验数据集（meta/chunk/checksum）
- 清理旧版本
- 下载诊断报告

#### 5.5.3 更新到最近交易日设计

当前 `BtV2DatasetBuilder` 是**全量重建**，没有增量更新。产品化建议：

```text
1. 扫描目标 key 的 meta.lastDate
2. 查询最新交易日
3. 若 lastDate >= 最新日：无需更新
4. 若差距 <= 阈值（如 20 天）：增量补 chunk 末尾
5. 若 schema/股票域变化：全量重建
6. 更新 meta.buildDate/dayCount，生成新版本或原子替换
7. 重建 gates
8. 校验：行数、首末日期、随机样本
```

页面必须显示：

```text
当前数据最后日
目标最新日
待补天数
预计耗时
是否需要重建 gates
更新方式：增量/全量
```

#### 5.5.4 版本与回滚

建议目录：

```text
data/v2/{key}/
  meta.bin
  chunk-*.zst
  gates.bin
  build-report.json
  checksum.sha256
```

发布策略：

```text
v2-20261214-01（当前）
v2-20261207-01（上一版）
```

保留最近 N 版，支持回滚。

### 5.6 其他 V2 独有页面

| 页面    | 功能                        |
|-------|---------------------------|
| 组合排行  | 867 组合收益/回撤/夏普排序、筛选、对比、收藏 |
| 批次统计  | TOP-N 因子频率、收益分布、淘汰率       |
| 支持度扫描 | 条件 support、组合空间估计、阈值存活率   |
| 对账    | v1/v2 信号/交易/NAV 差异、逐日差异定位 |
| 归档    | batch 体量、分片表大小、归档/删除      |
| 任务对比  | 多 task 净值/回撤/指标对比         |

---

## 6. API 设计建议

### 6.1 数据集

| 方法   | 路径                                  | 说明             |
|------|-------------------------------------|----------------|
| GET  | `/api/backtest/v2/dataset/plan`     | 现有             |
| POST | `/api/backtest/v2/dataset/build`    | 现有             |
| POST | `/api/backtest/v2/dataset/gates`    | 现有             |
| POST | `/api/backtest/v2/dataset/update`   | 新增：更新到最近日      |
| GET  | `/api/backtest/v2/dataset/chunks`   | 新增：chunk 列表/校验 |
| POST | `/api/backtest/v2/dataset/validate` | 新增：完整性校验       |

### 6.2 任务

| 方法   | 路径                                       | 说明            |
|------|------------------------------------------|---------------|
| POST | `/api/backtest/v2/task/create`           | 新增：完整 V2 任务创建 |
| GET  | `/api/backtest/v2/task/page`             | 新增：全字段分页      |
| GET  | `/api/backtest/v2/task/{id}`             | 新增：详情         |
| GET  | `/api/backtest/v2/job/{jobId}`           | 新增：执行进度       |
| GET  | `/api/backtest/v2/job/{jobId}/events`    | 新增：SSE 进度     |
| POST | `/api/backtest/v2/job/{jobId}/cancel`    | 新增：取消         |
| POST | `/api/backtest/v2/job/{jobId}/retry`     | 新增：重试         |
| GET  | `/api/backtest/v2/task/{id}/stock-kline` | 新增：个股 K 线+B/S |

### 6.3 任务创建请求

```json
{
  "taskName": "个股回测 · 867组合 · 2017-2026",
  "tags": [
    "研究",
    "基线"
  ],
  "startDate": "2017-01-01",
  "endDate": "2026-12-13",
  "initialCapital": 1000000,
  "btStockType": 1,
  "buyStrategyKey": "D",
  "sellStrategyKey": "A",
  "topBlockStrategy": "LV3",
  "buyConSet": [
    "XZZB",
    "SSF多",
    "MA200多"
  ],
  "sellConSet": [
    "个股S",
    "板块S",
    "主线S"
  ],
  "scoreSortN": 100,
  "singleStockMaxPosPct": 5,
  "singleStockMinBuyPosPct": 0.5,
  "singleStockMaxBuyAvlPct": 100,
  "ztFlag": null,
  "marketPosLimitFlag": true,
  "top1TopBlockFlag": false,
  "strategyPosPct": 1.0,
  "C_SSF_偏离率": 5.0,
  "failFastFlag": true,
  "checkTradeFlag": false,
  "taskListFlag": false,
  "datasetKey": "2017-01-01_2026-12-13_t1-2_v2",
  "topN": 10
}
```

### 6.4 Job 状态

```text
QUEUED / PREPARING / SWEEPING / REPLAYING / PERSISTING
SUCCESS / FAILED / CANCELED
```

建议新增 `bt_v2_job`：

```text
id, job_no, task_name, status, phase, progress
dataset_key, config_json
total_combos, processed_combos, current_trade_date
batch_no, error_code, error_msg
started_at, finished_at, duration_ms, creator
```

---

## 7. 非功能设计

### 7.1 性能

| 场景     | 目标          |
|--------|-------------|
| 数据集构建  | 首次 1~3 分钟   |
| gates  | 5~30 秒      |
| 867 扫描 | 分钟级         |
| 列表分页   | <500ms      |
| 详情首屏   | <1s（标量+KPI） |
| 单日明细   | <300ms      |
| 个股 K 线 | <1s         |

### 7.2 并发与资源

- 同一数据集同时只允许一个 build/update；
- 同一 job 只能一个执行器；
- 默认扫描并发度 1，避免 chunk cache 翻倍；
- 堆建议 2~4GB 起步，不沿用 V1 22GB；
- 磁盘空间不足时阻止构建。

### 7.3 安全与审计

- 创建/删除/重跑/导出记录操作人；
- 数据集构建/删除仅数据运维/管理员；
- 导出校验任务归属；
- `config_json`/`params_json` 白名单校验；
- 失败日志脱敏，不返回堆栈给前端；
- 任务和 job 支持逻辑删除。

### 7.4 可观测性

- job 阶段耗时、当前日期、组合吞吐；
- chunk 缓存命中、磁盘 IO；
- 数据集构建行数/跳过数/校验结果；
- 失败分类：数据缺失/gates 缺失/schema 不一致/落库失败。

---

## 8. UI 设计方案

已提供 4 套可选原型：

| 方案 | 风格       | 适用               |
|----|----------|------------------|
| A  | 深色量化终端   | 研究员高频、密集表格、长时间盯盘 |
| B  | 浅色企业数据中台 | 团队协作、管理汇报、标准化    |
| C  | 深蓝驾驶舱    | 大屏、路演、运行监控       |
| D  | 浅色研究纸面   | 报告、审阅、低视觉疲劳      |

原型入口：

```text
/backtest/design-v2/index.html
```

每套原型均覆盖：

```text
创建任务 / 执行监控 / 结果列表 / 结果详情 / 数据集管理
```

最终选择后再进入 V2 代码实现。

---

## 9. 实施路线

### P0（产品闭环）

1. V2 创建页 + 创建 API
2. job 状态机 + 进度/取消/重试
3. 全字段任务列表（分页/排序/筛选）
4. 结果详情（KPI/净值/回撤/持仓/清仓/交易）
5. 数据集状态 + gates 检查 + 更新到最近日

### P1（分析增强）

1. 个股 K 线 B/S
2. B/S 明细穿透
3. 组合排行/批次统计
4. 对账报告
5. 导出/收藏/对比

### P2（平台化）

1. 数据集版本/回滚
2. 归档/容量治理
3. 权限/审计
4. 多 job 队列/资源配额

---

## 10. 验收标准

1. 无匹配数据集/gates 时，创建页阻止提交并给出明确入口。
2. 创建任务后 1s 内返回 jobId，页面可实时看到阶段和进度。
3. 867 组合执行可取消，取消后状态为 CANCELED，不产生半成品明细。
4. 列表页展示全部 `bt_task` 字段，支持服务端分页/排序/条件筛选。
5. 详情页可从净值某日联动持仓/清仓/交易，从个股 K 线 B/S 点打开交易明细。
6. 数据集页可看到 lastDate、gates 状态、schema、磁盘、chunk 校验。
7. 数据集更新到最近交易日后，旧版本可回滚。
8. 所有异常均有页面提示、job 日志和可复制诊断信息。

---

## 11. P0 已实现记录（2026-12-14）

### 11.1 新增后端

| 能力             | 实现                                           |
|----------------|----------------------------------------------|
| 任务创建           | `POST /api/backtest/v2/task/create`          |
| Job 查询         | `GET /api/backtest/v2/job/{id}`              |
| Job 日志         | `GET /api/backtest/v2/job/{id}/logs`         |
| Job 取消         | `POST /api/backtest/v2/job/{id}/cancel`      |
| 全字段列表          | `GET /api/backtest/v2/task/page`             |
| 个股 K 线 + B/S   | `GET /api/backtest/v2/task/{id}/stock-kline` |
| 最新行情日          | `GET /api/backtest/v2/dataset/latest`        |
| 数据集状态 gates 字段 | `GET /api/backtest/v2/dataset/plan`          |

新增表：

```text
bt_v2_job
bt_v2_job_log
```

新增服务：

```text
BtV2JobService
BtV2JobRunner
BtV2JobRepository
BtV2TaskQueryService
BtV2TaskController
```

### 11.2 新增前端

```text
/backtest/v2/create.html
/backtest/v2/job.html?id=
/backtest/v2/list.html
/backtest/v2/detail.html?id=
/backtest/v2/dataset.html
```

设计 A 布局已落地，默认明亮模式，支持：

```text
light
dark
midnight
eye
system
```

主题保存在 `localStorage`。

### 11.3 详情页增强（2026-12-14）

已实现：

- 净值 / 回撤 / 日收益三图切换
- 核心风险指标
- 净值底顶自动分段（ZigZag 8%）
- 点击任意日期定位所属底→顶 / 顶→底区间
- 任意日期区间手工统计
- 每日持仓 / 每日清仓 / 每日交易 / 每日净值 / 信号事件 / 参数与日志
- 表格日期筛选、关键字筛选、CSV导出
- 按批次关联 Job 并加载运行日志

### 11.4 详情页按需取数（2026-12-14）

详情页禁止调用旧接口：

```text
/api/backtest/analysis
```

改为：

```text
summary  标量汇总
series   净值/收益列式序列
positions 持仓分页
clears    清仓分页
trades    成交分页
day       单日明细
```

持仓、清仓、成交按日期或日期窗口独立查询，默认最新交易日，避免全量 JSON。

### 11.5 当前边界

- Job 进度为阶段级（数据集/gates、sweep、task、TOP N、落库），尚未做到逐交易日实时进度。
- 取消请求在当前阶段结束后生效，不能中断正在执行的单次 sweep。
- 数据集更新目前复用全量构建，增量补 chunk/版本回滚仍是后续项。
- 个股 K 线一次返回任务区间全部K线，超长区间后续应加分页/降采样。
- 867 组合全量落库属于重量级操作，测试环境只执行了单组合 smoke 验证。

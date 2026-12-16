# V3 全量组合回测操作说明

| 项           | 内容                                                |
|-------------|---------------------------------------------------|
| 入口          | `/backtest/v3/create.html`                        |
| 监控          | `/backtest/v3/job.html?id={jobId}`                |
| 历史          | `/backtest/v3/jobs.html`                          |
| 结果列表        | `/backtest/v3/list.html?id={jobId}`               |
| 结果详情        | `/backtest/v3/detail.html?id={taskId}`（跳转 V2 详情页） |
| 全量指标（兼容旧入口） | `/backtest/v3/results.html?id={jobId}`            |
| 组合口径        | 9 组 58 条件，N=1，无 V1 mandatory                      |
| 默认组合数       | 14,695,199                                        |
| 默认区间        | 近 3 年                                             |
| 默认 chunk    | 50,000 组合                                         |
| 默认线程        | 8                                                 |
| 默认 TOP 明细   | 1,000                                             |
| 默认偏离率       | 模式 1：`abs(dev) < abs(3)`                          |
| 兼容性         | 不兼容 V1/V2 组合任务                                    |

---

## 1. 当前实现范围

### 已实现

```text
V3 组合空间：14,695,199 唯一组合
9 组 58 条件
N=1
强/弱 MA 条件去重
不保留 V1 mandatory
绝对偏离率 / 原值偏离率双模式
50,000 组合 chunk
8 线程 chunk 内并行
chunk 级 manifest 断点
暂停 / 恢复
崩溃后重跑未完成 chunk
全部组合指标表：bt_v3_combo_result
TOP N 完整明细：bt_daily_return / bt_trade_record / bt_position_record
V2 详情页查看 TOP N 任务
```

### V3 表

```text
bt_v3_job          任务/进度/参数/暂停状态
bt_v3_job_chunk    chunk 清单与状态
bt_v3_combo_result 全部组合指标
bt_v3_top_task     TOP N 组合与 bt_task 映射
```

### 当前入口

```text
新建：http://localhost:7001/backtest/v3/create.html
监控：http://localhost:7001/backtest/v3/job.html?id={jobId}
历史：http://localhost:7001/backtest/v3/jobs.html
```

---

## 2. 新建任务

### 2.1 默认参数

页面打开后默认：

```text
开始日期：数据最后日往前 3 年
结束日期：数据最后日
chunkSize：50000
线程数：8
TOP N：1000
偏离率：模式 1（绝对值）
PLL：3.0
```

默认组合总数：

```text
14,695,199
```

预计 chunk 数：

```text
294
```

### 2.2 数据依赖

需要：

```text
数据集目录存在
gates.bin 存在
数据集覆盖请求日期
```

页面顶部会显示：

```text
dataset 最后交易日
gates 是否就绪
```

如果数据集缺失或 gates 缺失，创建会被服务端拒绝。

### 2.3 创建

点击：

```text
校验并创建
```

成功后自动跳到执行监控页面。

---

## 3. 执行监控

### 3.1 页面展示

监控页展示：

```text
job id
任务名称
数据集
状态
phase
完成组合数 / 总组合数
完成百分比
已完成 chunk / 总 chunk
当前 chunk
已用时间
速度 combo/s
预计剩余时间
TOP N 明细进度
chunk 明细表
TOP N 组合明细表
操作说明
```

### 3.2 状态

```text
QUEUED
RUNNING
PAUSING
PAUSED
RESUMING
TOP_DETAILS
COMPLETED
FAILED
```

### 3.3 暂停

点击：

```text
暂停
```

语义：

```text
设置 pause_requested
当前 chunk 继续执行完
当前 chunk 结果原子写入
当前 chunk 标记 COMPLETED
状态进入 PAUSED
```

不会出现：

```text
半个 chunk 留下脏状态
已完成组合重复计算
未读完的数据被标记完成
```

### 3.4 恢复

点击：

```text
恢复执行
```

语义：

```text
读取未完成 chunk 列表
跳过已完成 chunk
从第一个未完成 chunk 继续
```

### 3.5 崩溃恢复

如果应用重启或进程崩溃：

```text
最后提交的 chunk 仍在 DB
当前未提交 chunk 会重跑
已提交 chunk 不会重复输出
```

任务显示为：

```text
RUNNING
```

但当前进程没有 worker 时，页面提供：

```text
恢复（中断后）
```

点击后恢复。

### 3.6 状态、心跳与中断详情

V3 监控页现在按状态显示颜色和中文说明：

```text
排队中    灰蓝
运行中    绿色
暂停中    黄色（等待当前 chunk）
已暂停    黄色
已中断    红色
恢复中    蓝色
生成明细  紫色
已完成    绿色
执行失败  红色
```

页面同时显示：

```text
worker 在线/离线
最近心跳时间
心跳多久之前
最后更新时间
中断/暂停/失败事件
```

事件记录包含：

```text
事件类型
开始时间
检测/结束时间
恢复时间
持续时长
原因
断点详情（phase/currentChunk/已完成 chunk）
```

应用重启时，如果数据库里还有 `RUNNING` 任务但已经没有 worker，
启动恢复逻辑会将其标记为：

```text
INTERRUPTED
```

并写入中断事件，记录最后心跳、中断原因和持续时间。

恢复入口：

- PAUSED → 继续执行
- INTERRUPTED → 恢复中断任务
- FAILED → 重试失败任务

当前 Job #4 的一次用户暂停已记录为：

```text
用户暂停
start 07:53:56
resolved 07:54:34
duration 38000 ms
```

---

## 4. chunk 规则

当前：

```text
chunkSize = 50,000
总组合数 = 14,695,199
总块数 = 294
```

每个 chunk：

```text
最多 50,000 组合
内部按 8 个线程拆分组合区间
每个线程独立推进日期
完成后合并结果并批量写入指标表
```

组合顺序由 `BtV3ComboSpace` 固定枚举：

```text
9 组顺序
组内顺序
跳过 MAxx多 / 上MAxx 同时选中的重复分支
```

因此任务恢复时 chunk 的 `combo_start/combo_end` 可复现。

---

## 5. 结果口径

### 5.1 全部组合

```text
14,695,199 行指标
```

保存在：

```text
bt_v3_combo_result
```

字段包含：

```text
combo_id
combo_mask
total_return_pct
annual_return_pct
max_drawdown_pct
sharpe
win_pct
profit_factor
trades
holding_days
final_nav
total_trade_amount
days
fail_fast
last_day_idx
signal_count
candidate_count
avg_position_pct
profit_days_pct
draw_days_pct
loss_days_pct
hold_pos_days_pct
avg_pos_when_hold_pct
```

### 5.2 TOP N

按 `total_return_pct` 降序取：

```text
TOP 1,000
```

每个 TOP 组合：

```text
一条 bt_task
完整 bt_daily_return
完整 bt_trade_record
完整 bt_position_record
```

监控页点击条件跳转到 V2 详情页查看。

### 5.3 为什么不是 TOP 5%

```text
5% = 734,760 组合
完整明细约 61 亿行
约 1.5TB MySQL
```

不能作为本机默认方案。

### 5.4 结果查询不是实时计算

全部 14,695,199 组合指标在任务执行时已写入：

```text
bt_v3_combo_result
```

V3 列表接口只做分页查询，不重新执行回测。

只有 TOP 1,000 组合在：

```text
bt_task
```

生成完整明细任务。

页面第一次加载曾耗时约 69 秒，原因是：

```text
COUNT(*) 14,695,199 行：约 25 秒
LEFT JOIN + ORDER BY total_return_pct, combo_id：约 44 秒
```

现已优化：

```text
无筛选时总数直接使用 job.completedCombos，不再 COUNT(*)
默认排序使用 (job_id,total_return_pct) 索引
取消 LEFT JOIN 排序，TOP taskId 在返回当前页后单独补齐
```

实测第一页接口约 0.6 秒。

带条件关键词的筛选仍需要扫描 14.7m 行；例如 RPS 筛选约 20 秒级，属于全表条件过滤的预期成本，不是重跑回测。

---

## 6. 引擎口径

### B 条件

```text
9 组
58 条件
N=1
无 mandatory
去重：MAxx多 与 上MAxx 不可同时选中
```

### 偏离率

默认：

```text
模式 1：abs(dev) < abs(PLL_PCT)
PLL_PCT = 3
命中 (-3, 3)
```

可选：

```text
模式 2：0 <= dev && dev < PLL_PCT
命中 [0, 3)
```

### 交易规则

复用当前 V1 语义引擎：

```text
门禁
买入
卖出
等比减仓
信号冲突
涨停次日开盘
费用/整手/涨跌停规则
```

不兼容 V1/V2 任务结果模型，但交易执行逻辑保持同一套。

---

## 7. 当前本地验证记录

### 7.1 组合空间

```text
组合数：14,695,199
唯一 mask：14,695,199
```

### 7.2 小规模回放

使用 1,000 组合、717 个交易日、8 线程验证：

```text
结果：1,000
状态：COMPLETED
```

当前应用进程内实测：

```text
主指标 1,000 组合：约 54 秒
```

按该 smoke 结果粗略线性外推，14,695,199 组合的单机主指标约 9 天量级；最终耗时仍以全量实测为准，后续可继续优化条件位图共享。

### 7.3 结果列表页

V3 结果列表沿用 V2 的页面骨架、主题、表格、服务端分页、排序、筛选、导出操作：

```text
/backtest/v3/list.html?id={jobId}
```

支持：

```text
条件关键词筛选
总收益上下限
按总收益/年化/回撤/Sharpe/胜率/盈亏比/交易次数/组合ID 排序
服务端分页
当前页 CSV 导出
TOP 组合跳转详情
```

V2 的列表/详情页面本身未改动。V3 的 TOP 组合仍使用 `bt_task`，因此
`/backtest/v3/detail.html?id={taskId}` 会跳转到现有 V2 详情页，查看完整日净值、交易、持仓、K 线。

### 7.4 暂停恢复

1,000 + 1,000 两 chunk 测试：

```text
创建
暂停
第 1 chunk 完成
状态 PAUSED
恢复
第 2 chunk 完成
状态 COMPLETED
```

### 7.5 TOP 明细

TOP 5 测试：

```text
创建 5 个 bt_task
每个 task 写入 daily / trade / position
V2 详情页可以读取
```

---

## 8. 注意事项

### 8.1 全量任务尚未在当前机器实际跑完

当前只完成：

```text
1,000 组合级 smoke test
暂停恢复测试
TOP 5 明细测试
```

全量 14,695,199 组合需要实际运行确认最终耗时。

### 8.2 建议

```text
先跑 1,000 / 10,000 组合 smoke
确认数据库写入
确认 gates
确认 top 1000 明细
再创建全量任务
```

### 8.3 本地 MySQL

全组合指标和历史任务会占用磁盘：

```text
全组合指标约数 GB
TOP 1000 明细约 2GB 级别
建议至少预留 20GB
```

### 8.4 不建议 TOP 5% 完整明细

```text
5% 完整明细约 1.5TB MySQL
超出 24GB Mac Air 本地环境
```


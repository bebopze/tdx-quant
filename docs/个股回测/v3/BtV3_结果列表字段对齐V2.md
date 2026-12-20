# V3 结果列表字段 / 排序 / 分页对齐 V2

## 目标

`/backtest/v3/list.html?id=5` 的列表以 V2 结果列表字段为准：

```text
V2 字段全部补齐
V3 特有的 Combo / 条件 / 持仓天数 / 明细 保留
```

同时对齐：

```text
排序逻辑
分页查询
筛选条件
当前页 CSV 导出
```

## 字段

V2 结果列表字段全部保留：

```text
taskId、批次、状态、B策略、S策略、主线、开始日、结束日、
初始资金、期末资金、初始净值、净值、天数、
总收益%、年化%、胜率%、盈亏比、最大回撤%、
盈利天%、平局天%、亏损天%、持仓天%、空仓天%、
持仓均仓%、平均仓位%、夏普、成交笔数、成交额、
淘汰、收藏、胜率JSON、回撤JSON、扩展JSON、创建时间、更新时间
```

V3 额外保留：

```text
Combo（comboId）
条件（conditions）
持仓天数（holdingDays）
明细
```

字段总数由 11 列扩展到 39 列，表格横向滚动，与 V2 一致。

## 数据补齐

### TOP N 行

通过 `bt_v3_top_task.task_id` 关联 `bt_task`，使用真实 V2 任务字段：

```text
批次、状态、策略、日期、资金、净值、天数、
胜率、盈亏比、最大回撤、日度统计、
夏普、成交笔数、成交额、JSON、扩展数据、时间
```

### 非 TOP N 行

没有 `bt_task` 的组合，使用 V3 结果和 Job 参数补齐：

```text
状态       = Job 状态映射（完成/进行中）
B策略      = v3:<comboId>
S策略      = V3
主线       = V3
日期       = Job 日期
初始资金   = Job requestJson initialCapital
初始净值   = 1.0000
净值       = final_nav
期末资金   = initialCapital * final_nav
天数       = days
胜率等     = bt_v3_combo_result 对应字段
成交笔数   = trades
成交额     = total_trade_amount
淘汰       = fail_fast
收藏       = 0
```

`batchNo` 在 V3 TOP 任务中本身为空，因此显示 `—`。

## 排序

默认排序与 V2 一致：

```text
totalReturn desc
```

支持：

```text
点击表头排序
点击同一表头切换升/降序
下拉框排序（V3 额外保留）
切换排序自动回到第 1 页
```

兼容 V2 排序 key：

```text
id、batchNo、finalNav、finalCapital、annualReturn、
maxDrawdown、sharpe、winPct、profitFactor、
totalTrades、gmtCreate、totalReturn
```

V3 额外字段也支持：

```text
comboId、holdingDays、totalDays、totalTradeAmount、
failFastFlag、avgPosPct、avgPosWhenHoldPct、
profitDaysPct、drawDaysPct、lossDaysPct、
holdPosDaysPct、clearPosDaysPct
```

## 筛选

对齐 V2 增加：

```text
批次
状态
淘汰
```

保留 V3 的：

```text
条件关键词
总收益 ≥ %
总收益 ≤ %
```

`batchNo/status` 只匹配有 `bt_task` 的 TOP N 行；通过
`bt_v3_top_task` 先取 combo 白名单，避免在 14,695,199 行结果上做相关子查询。

`failFastFlag`、总收益区间、关键词在结果表上过滤。

## 分页

```text
服务端分页
默认每页 50
V3 保留每页 20 / 50 / 100 / 200 选择
total / page / pages 返回
上一页、下一页边界保护
排序/筛选/每页变化回到第 1 页
```

## API

```http
GET /api/backtest/v3/job/{id}/results
    ?page=1
    &size=50
    &sort=totalReturn
    &asc=false
    &keyword=
    &batchNo=
    &status=
    &failFastFlag=
    &minReturn=
    &maxReturn=
```

返回 `BtV3ResultDTO` 已包含 V2 列表字段 + V3 特有字段。

## 修改文件

```text
src/main/java/com/bebopze/tdx/quant/backtest/v3/BtV3ResultDTO.java
src/main/java/com/bebopze/tdx/quant/backtest/v3/BtV3JobRepository.java
src/main/java/com/bebopze/tdx/quant/backtest/v3/BtV3JobService.java
src/main/java/com/bebopze/tdx/quant/backtest/v3/BtV3JobController.java
src/main/resources/static/backtest/v3/assets/app.js
src/test/java/com/bebopze/tdx/quant/backtest/v3/BtV3JobServiceTest.java
```

## 验证

浏览器 `/backtest/v3/list.html?id=5`：

```text
表头 39 列
首行 taskId=8213
首行 Combo=2902379
首行 B策略=v3:2902379
首行 状态=完成
首行 资金=¥1,000,000 → ¥5,234,800
首行 净值=5.2348
首行 天数=2416
首行 持仓天数=1,134
首行 成交笔数=7415
首行 成交额=¥552,971,866.29
首行 夏普=1.169
状态筛选=2：14,695,199
状态筛选=1：0
```

无 JS 运行时错误。

测试：

```text
BtV3JobServiceTest
- TOP 行使用 bt_task 真实字段
- 非 TOP 行使用结果表/Job 派生字段
- status 过滤走 TOP 任务白名单

全量测试：165 tests，0 failures，0 errors
```

## 排序字段高亮

V2/V3 列表均增加排序字段颜色标注与升降序符号：

```text
⇅ 未排序
▼ 倒序
▲ 正序
```

当前排序列有 accent 背景和底部下划线。详见：

[V2/V3 列表排序字段高亮](../v2/BtV2_BtV3_列表排序字段高亮.md)

## 关键词多条件搜索

V3 的 B 条件关键词支持完整策略串：

```text
C_MA5_偏离率<3,XZZB,MA120多,上SSF,N60日新高,大均线多头
```

规则：

```text
按逗号 / 中文逗号 / 分号 / 空白拆分
多个 token 按 AND 要求同时满足
单个 token 按包含关系匹配 B 条件别名
允许逗号后带空格
任一 token 无法识别则返回空
```

任务 8213 示例：

```text
完整策略串 → 60 条，首行 taskId=8213
MA120多     → 1,123,200 条
N60日新高   → 2,939,040 条
MA20        → 5,904,000 条
```

性能优化：如果完整策略串的每个条件都能唯一映射到条件位，且匹配组合数很小
（<= 5000），先通过 `BtV3ComboSpace` 枚举出 `combo_id` 白名单，再按主键
`combo_id IN (...)` 查询，避免 14.7m 行多重位图扫描。任务 8213 的完整策略串
匹配 60 个组合，接口耗时约 0.3 秒；无法确定唯一集合时回退 SQL 位图过滤。

新增测试：

```text
BtV3ComboSpaceTest
- comboId 与 buildAllMasks 枚举顺序一致
- 完整策略串包含 60 个组合，包含 2902379

BtV3JobServiceTest
- TOP 行 bt_task 字段补齐
- 非 TOP 行结果表/Job 派生
- status 过滤走 TOP 任务白名单
```

全量测试：165 tests，0 failures，0 errors。

## 条件组合搜索说明

`V3` 组合空间每组最多选择一个条件，且使用 V3 Job 的 `pllPct` 阈值。
V2 引擎任务可以包含同组多个条件 / 不同偏离率阈值，因此 V2 列表中的组合
不一定存在于 V3 Job 的组合空间。

见：[V3 条件组合搜索与 V2 任务组合差异](BtV3_条件组合搜索与V2差异.md)

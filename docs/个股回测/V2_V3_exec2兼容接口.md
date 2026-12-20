# V2/V3 版 /api/backtest/exec2 兼容接口

日期：2026-12-17

## 新增接口

```text
POST /api/backtest/v2/exec2
POST /api/backtest/v3/exec2
```

两个接口的外部契约与 V1 `/api/backtest/exec2` 保持一致：

```text
query:
  topBlockStrategyEnum
  buyConList
  sellConList
  startDate
  endDate
  resume
  batchNo

body:
  BacktestCompareDTO

response:
  Result<Long>（data 为 null）
  {"code":200,"data":null,"msg":"success","success":true}
```

异步执行，与 V1 一样立即返回。

## 条件阈值

### V2 兼容版

```text
C_MA5_偏离率<5,XZZB,MA120多,上SSF,N60日新高,大均线多头
```

内部：

```text
BtV2EngineConfig.useCondV2 = true
BtV2EngineConfig.pllPct = 5.0
BtV2EngineConfig.v3FastCandidates = false
```

`C_MA5_偏离率<5` 使用 V3CondV2 的同一条件槽位，
但以 `pllPct=5` 求值，语义为 `<5`；同时兼容 XZZB / MA120多 / 上SSF /
N60日新高 / 大均线多头。

### V3 兼容版

```text
C_MA5_偏离率<3,XZZB,MA120多,上SSF,N60日新高,大均线多头
```

内部：

```text
BtV2EngineConfig.useCondV2 = true
BtV2EngineConfig.pllPct = 3.0
BtV2EngineConfig.v3FastCandidates = true
```

## 内存方案

不再使用 V1 的 `BacktestCache` 全量行情/指标缓存。

执行路径：

```text
BacktestController /v2/exec2 /v3/exec2
  -> BtCompatExecService.exec2
     -> BtV2DatasetBuilder（自动构建/复用二进制数据集）
     -> BtV2Gates（自动构建/复用 gates）
     -> BtV2PersistService（单组合 sweep + top1 明细）
        -> BtV2V1Engine（按日流式读取）
        -> bt_task / bt_daily_return / bt_trade_record / bt_position_record
```

数据集缺失时自动构建；gates 缺失时自动构建。

## 当前兼容范围

已支持：

```text
topBlockStrategyEnum = LV3
buyStrategyKey = Random
sellStrategyKey = A
sellConList = 个股S,板块S,主线S
ztFlag = null/true/false
marketPosLimitFlag
failFastFlag
taskListFlag（沿用 V1 controller 的 3×2×6 参数扫描）
btStockType = 1/2/3
scoreSortN
singleStockMaxPosPct
singleStockMinBuyPosPct
singleStockMaxBuyAvlPct
startDate / endDate
batchNo
```

暂不支持，并在异步执行日志中显式报错：

```text
topBlockStrategyEnum != LV3
buyStrategyKey != Random
sellStrategyKey != A
sellConList != 个股S,板块S,主线S
checkTradeFlag = true
top1TopBlockFlag = true
```

注意：

```text
1. V2/V3 兼容接口的任务仍写入 bt_task 任务表；
2. 任务 extData 保留 engineVersion=v2（便于 V2 任务列表展示）；
3. 额外写入 compatApiVersion=v2/v3 和 compatConditionThreshold 区分来源；
4. V3 兼容任务不是 V3 Job 的全量 14.7m 组合任务，而是单组合兼容任务；
5. V1 的 resume 在 backtest2 中本来就未使用，兼容接口同样忽略。
```

## 验证

短区间：

```text
startDate=2026-11-01
endDate=2026-12-15
```

V2 任务：

```text
taskId=9216
buyStrategy=N60日新高,XZZB,上SSF,C_MA5_偏离率<5,大均线多头,MA120多
total_trades=60
```

V3 任务：

```text
taskId=9217
buyStrategy=N60日新高,XZZB,C_MA5_偏离率<3,上SSF,大均线多头,MA120多
total_trades=60
```

全量 `2017-01-01 ~ 2026-12-16` 验证见下一节。

## 全量验证结果

```text
startDate=2017-01-01
endDate=2026-12-16
```

V2 兼容任务：

```text
taskId=9221
status=2
batch_no=0
total_return_pct=108.32
annual_return_pct=7.95
max_drawdown_pct=45.96
total_trades=18683
total_days=2417
compatApiVersion=v2
compatConditionThreshold=5
```

V3 兼容任务：

```text
taskId=9219
status=2
batch_no=0
total_return_pct=396.68
annual_return_pct=18.19
max_drawdown_pct=30.15
total_trades=8621
total_days=2417
compatApiVersion=v3
compatConditionThreshold=3
```

首次全量运行需要自动构建二进制数据集和 gates：

```text
data/v2/2017-01-01_2026-12-16_t1-2_v2
约 2.4 GB
dataset build: 约 3 分钟
gates build: 约 1 分钟
```

构建完成后，单组合 10 年回测（sweep + top1 明细）约 35~40 秒，
不再加载 V1 BacktestCache，不会出现 V1 全量内存卡死。

## 已被验证的差异：数值尚未与 V1 完全一致

用较短区间做对照：

```text
startDate=2020-01-01
endDate=2020-03-31
B 策略条件=C_MA5_偏离率<5,XZZB,MA120多,上SSF,N60日新高,大均线多头
```

V1 任务 9222：

```text
total_return_pct=9.33
total_trades=58
total_days=58
```

V2 兼容任务 9223：

```text
total_return_pct=-11.61
total_trades=810
total_days=58
```

说明当前 V2/V3 引擎虽然能完成全量回测、不再 OOM，但
**还没有达到 V1 数值完全一致**。

主要原因不是接口参数，而是内部策略语义：

```text
1. V1 buyStrategyKey=Random 的收盘 B 买入没有调用 ScoreSort；
   V2/V3 引擎会按 AMO+RPS 排序并取 scoreSortN。
2. V1 的卖出逻辑 BacktestSellStrategy 与 V2 BtV2SellRule 不完全等价。
3. V1 主线板块 / top1 / 大盘仓位门禁 与 V2 dataset gates 仍可能存在差异。
4. V1 买入列表是 HashSet 顺序；V2/V3 候选顺序是排序后的顺序。
```

因此当前结论应表述为：

```text
外部 API 契约已兼容（参数/响应形态一致）
内存问题已解决
V1/V2/V3 数值结果尚未 100% 一致
```

要达到严格的 100% 数值一致，需要继续做：

```text
1. 对同一个区间逐日比较 V1/V2/V3 的 B 信号集合
2. 比较 S 信号集合
3. 比较 topBlock/gates
4. 比较买入排序、候选减半、仓位分配
5. 将 V1 的 Random 策略、BacktestSellStrategy 语义移植到兼容层
```

在未完成这些前，不应宣称“功能、结果百分百一致”。

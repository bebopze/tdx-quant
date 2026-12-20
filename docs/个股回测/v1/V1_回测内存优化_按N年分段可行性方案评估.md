# V1 回测按 N 年分段加载 — 企业级可行性方案评估

| 项目 | 内容 |
|---|---|
| 日期 | 2026-12-18 |
| 范围 | V1 `BacktestStrategy.execBacktest(...)` |
| 入口 | `/api/backtest/exec`、`/api/backtest/exec2` |
| 目标 | 一次只加载 N 年行情（默认 N=3），分段执行到 `endDate`，每轮结束后彻底清理本轮全部 Cache |
| 结论 | **方向可行，但不能只包一层 `for` 循环；必须先完成数据加载层、状态连续性、并发隔离、任务恢复四项改造** |

---

## 0. 二次复核：完整读取 `/exec`、`/exec2` 后的最终回答

### 0.1 是否可以直接改

**不可以只改外层循环。** 当前两个入口最终都进入同一个 `BacktestStrategy`：

```text
/api/backtest/exec
  BacktestController.execBacktest
    -> BacktestServiceImpl.execBacktest
       -> BuyStrategy__ConCombiner.generateCombinations(3)   // 7029 个 B 组合
       -> filterFinishTaskList(start,end,resume,batchNo,...) // batchNo/finishSet
       -> createTaskList(...)                               // 仅 LV3；生成任务列表
       -> ParallelCalcUtil.forEach(..., ThreadPoolType.BACKTEST) // 并行
          -> BacktestStrategy.backtest(...)
             -> execBacktest(...)                             // 单任务

/api/backtest/exec2
  BacktestController.backtest2
    -> taskListFlag ? 3×2×6 参数扫描 : 单次
       -> BacktestServiceImpl.backtest2
          -> BacktestStrategy.backtest(...)
             -> execBacktest(...)
```

当前 `BacktestStrategy.backtest()` 只做 DTO 拷贝、填充 ThreadLocal、
`try/finally clearThreadLocal()`；`execBacktest()` 自己完成数据加载、任务创建、
逐日执行和最终汇总。因此分段逻辑应放在 `execBacktest` 内部，且 `/exec` 的多任务
并行必须一起处理。

### 0.2 难度到底大不大、改动多不多

**结论：不是小改，是核心重构级别的中等偏大改造。**

| 工作 | 复杂度 | 说明 |
|---|---:|---|
| 日期窗口数据加载 | 高 | 不能调用现有 `initData(start,end)`；需新增按日期范围 loader |
| 分段循环与边界 | 中 | 外层 cursor、chunk 起止、最后一段、failFast、汇总 |
| 账户/交易状态连续 | 高 | `x`、prevDaily、openBS、trade cache、持仓、failFast 状态 |
| 行情 Cache 生命周期 | 高 | 每轮彻底清本轮行情 cache，且不能破坏业务状态 |
| 并发隔离 | 高（最大） | `data`、`StockFun`、`market/topBlock` cache 全是 static |
| 失败恢复/幂等 | 中高 | task status、chunk checkpoint、重复写入 |
| 回归验证 | 高 | 全字段、逐日、并发、边界、故障注入 |

粗略工程估算（不含产品等待、只看代码+回归）：

```text
仅单任务 /exec2 的最小可行改造 + 回归：约 5~8 人日
/exec 并行多任务 + 全局 Cache 隔离 + 恢复：约 10~15 人日以上
若要求生产级并发、监控、灰度、完整回归：建议按 2~3 周迭代排期
```

改动不是集中在 1 个文件。确认需要触及的范围：

```text
BacktestStrategy.java                       分段执行/状态/清理（核心）
BacktestServiceImpl.java                   /exec 批量、resume、任务列表
BacktestController.java                    入口契约保持（原则上不改变）
InitDataServiceImpl.java                   cache 生命周期、窗口 reload
BacktestCache.java                         静态 Cache、clear/clearFunCache
BaseStockServiceImpl.java / BaseBlockServiceImpl.java
StockKlineLoader.java / BlockKlineLoader.java
BacktestServiceImpl / TopBlockStrategy / MarketService / Strategy...
BacktestBuyStrategy_Random.java
BacktestSellStrategy.java
所有接收 BacktestCache 的策略（搜索到 26 个文件）
```

全局静态耦合（`BacktestStrategy.data`、`InitDataServiceImpl.data`、
`BacktestCache.stockFunCache`、`marketCache`、`topBlockCache`、
`stock__inTopBlockCache` 等）决定了：**如果只做外层循环，结果和并发都不可靠。**

### 0.3 N=3 与全量结果能否 100% 完全一致

**理论上可以，前提是严格实现 V1 的连续状态机；现有代码直接用循环改造则不行。**

正确性判断：

```text
全量执行 = 按交易日 D1, D2, ..., Dn 依次执行 f(Di, state, cache)
分段执行 = 把同一条序列切成若干段，段间保持完全相同的 state 和必要历史 cache
```

如果每段都：

```text
1. 使用与全量完全相同的当日数据（含 warmup、top block、market、extData 等）；
2. 保留 x、prev_dailyReturnDO、btOpenBSDTO、tradeRecord缓存、持仓等全部业务状态；
3. 保留必要的跨段派生缓存（尤其 stock__inTopBlockCache）；
4. 不改变任务 startDate、failFast 起点、初始资金、日期顺序；
5. 不通过有精度损失的数据库回填来替代内存状态；
6. final summary 只在最后一次调用；
```

那么**结果可以逐日完全一致**。V1 是确定性顺序状态机，并非依赖全量数据的集合型算法；
只要每日输入和持久状态完全一致，切成 N 年不会改变结果。

但必须强调：**“每轮彻底清空全部 Cache”与“100% 结果一致”存在一个关键边界：**

```text
不能把 stock__inTopBlockCache、tradeRecord 缓存、x、prevDaily、btOpenBSDTO
当作行情 Cache 清掉。
```

特别是 `BacktestCache.stock__inTopBlockCache` 不是普通行情缓存：

```text
TopBlockStrategy 在 B 信号时写入 stock__inTopBlockCache
get__stock_topBlock__fromCache 会在当前日和往前 50 天内倒查该缓存
```

它保存的是**交易过程中形成的业务历史**。如果每轮结束 `data.clear()` /
`clearFunCache()` 把它也清掉，下一轮前 50 个交易日的持仓/卖出 `S_topBlock`
判断会缺失，**结果不可能 100% 一致**。因此必须把它排除在“行情 cache 清理”之外，
或持久化/从历史窗口重建（但重建会引入差异，优先保留）。

另一个关键点：现有 `BacktestCache.clear()` 的 `clearFunCache()` 会
`invalidateAll()` 所有 static Caffeine cache，包括上面这个业务缓存；
在 `/exec` 并行时还会清掉**其他任务**的 cache。因此不能直接调用现有 `clear()` 作为
每轮清理方案。

### 0.4 直接回答三问

| 问题 | 回答 |
|---|---|
| 难度大不大 | **中等偏大**；数据加载层 + 状态机 + 并发隔离是三项硬工程 |
| 改动多不多 | **多**；核心在 `BacktestStrategy`/`InitDataServiceImpl`/loader，且受 26 个 `BacktestCache` 使用方和静态 cache 影响 |
| 能否 100% 一致 | **设计上可以；当前代码直接循环调用不可以**；必须按本报告的状态/缓存/边界/回归要求实现后才能承诺 |

### 0.5 最小可行建议

如果目标是**先让 2017~2026 跑完且与 V1 全量一致**：

```text
优先做 V1-native 分段 + 日期范围 loader
先限制为单任务 /exec2 或整任务串行
保持 all business state，行情 cache 每轮 dispose
用 chunkYears=0 的全量模式做逐日基线
```

如果目标是**/exec 多组合并发生产化**：

```text
必须先把静态 data/BacktestCache 改为 per-task/ThreadLocal context
否则清缓存会误伤其他任务，未清缓存又会互相覆盖
```

---

---

## 1. 执行摘要

### 1.1 结论

按 N 年分段执行是**可行的内存优化方向**，但当前代码直接改造为：

```text
for (chunk) {
    initData(chunkStart, chunkEnd);
    执行 chunk;
}
```

**不可行**，会产生以下问题：

```text
1. initData 会重置 x Stat，导致第二段回测账户资金/持仓归零
2. InitDataServiceImpl.initData 会把旧 cache 与新窗口合并，越加载越大
3. BaseStockService.listAllKline(ALL_RANGE) 先加载全历史再切片，峰值内存仍可能由全历史决定
4. data 是全局静态字段，多个 task 并行时会互相覆盖
5. 跨段的 prev_dailyReturnDO、btOpenBSDTO、交易缓存会丢失
6. chunk 边界日期容易跳日/重复
7. chunk 失败后没有任务级 checkpoint/幂等恢复
8. 每轮结束后的缓存清理必须显式实现；仅替换 data 指针不等于释放旧缓存
```

### 1.2 推荐路线

```text
方案 A（推荐，若要求 V1 数值 100% 一致）：
V1 引擎保持 + 新增日期窗口数据加载器 + 外层分段调度 + 任务级状态/隔离

方案 B（仅当可以接受 V1/V2/V3 数值差异）：
复用 V2/V3 二进制数据集和引擎，做 V1 API 兼容门面
```

**本报告只评估方案 A。**

### 1.3 前置阻塞项（不改则不能上线）

| 阻塞项 | 当前问题 | 必须动作 |
|---|---|---|
| 全历史加载 | `loadAllStockKline` 调 `listAllKline(ALL_RANGE)` | 增加按日期范围加载/流式加载 |
| cache 膨胀 | `initData` 不在范围内时把边界扩展为旧范围∪新范围 | 窗口 reload 不做 union；强制替换 |
| 状态重置 | `initData` 里 `x.set(new Stat())` | 拆成“任务初始化”和“分段数据加载” |
| 全局数据竞争 | `BacktestStrategy.data` / `InitDataServiceImpl.data` 静态共享 | 改为 per-task 实例或串行整个任务 |
| 边界日期 | 现有 `tradeDateIncr` 只在当前 cache 内找日期 | 显式 cursor + 轻量交易日历 + 跨段前取下一交易日 |
| 失败恢复 | 只有 task 级 status，无 chunk checkpoint | 增加 checkpoint / 幂等清理 |

---

## 2. 当前 V1 回测路径

### 2.1 入口

```text
BacktestController
  /api/backtest/exec       -> BacktestService.execBacktest            (批量组合)
  /api/backtest/exec2      -> BacktestService.backtest2              (单任务/参数扫描)
                              -> BacktestStrategy.backtest(...)
                              -> BacktestStrategy.execBacktest(...)
```

`/exec` 会构造大量组合，通过：

```text
ParallelCalcUtil.forEach(taskList, ..., ThreadPoolType.BACKTEST)
```

并行调用 V1 `BacktestStrategy`。

`/exec2` 也会创建任务；`taskListFlag=true` 时控制器会循环 3×2×6 组参数。

因此优化必须同时覆盖 `/exec` 与 `/exec2`，不能只改其中一个入口。

### 2.2 `execBacktest` 当前主流程

```text
endDate = min(endDate, today)
initData(startDate, endDate)                         // 全量加载
endDate = min(endDate, data.endTradeDate())
taskDO = createBacktestTask(..., startDate, endDate)
tradeDate = max(taskDO.startDate, data.startTradeDate())
x.prevCapital = initialCapital
x.prevAvlCapital = initialCapital

while (tradeDate < endDate) {
    failFast(taskDO, tradeDate)
    tradeDate = tradeDateIncr(tradeDate)
    execBacktestDaily(..., tradeDate, taskDO)
}

sumTotalReturn(taskDO)
```

### 2.3 `initData` 当前做了什么

```java
@Synchronized
private void initData(LocalDate startDate, LocalDate endDate) {
    x.set(new Stat());                              // 重置账户统计
    tradeRecord___idSet__cache.set(new HashSet());
    tradeRecordList__cache.set(new ArrayList());

    data = initDataService.initData(startDate, endDate, btStockTypeSet, false);
}
```

这一步既“加载数据”，又“初始化任务状态”。分段调用时会破坏状态。

### 2.4 数据加载链路

```text
BacktestStrategy.initData(startDate,endDate)
  -> InitDataServiceImpl.initData(...)
     -> clearData()
     -> loadAllStockKline(startDate,endDate,...)
        -> baseStockService.listAllKline(UpdateTypeEnum.ALL_RANGE, typeSet, false)
           -> listAllFromDiskCache(...) / listByCursor(ALL_RANGE)
        -> StockKlineLoader.loadAllStockKline(...)  // 之后才按 startDate-10天 ~ endDate 截取
     -> loadAllBlockKline(...)
        -> baseBlockService.listAllKline()
        -> BlockKlineLoader 再按日期截取
     -> loadAllBlockRelaStock()
     -> data.clearFunCache()
```

### 2.5 `InitDataServiceImpl.initData` 的 cache 复用/扩展

关键行为：

```java
if (init && !refresh) {
    if (inCacheDateRange(startDate,endDate)) {
        return data;                       // 请求窗口被旧 cache 覆盖 -> 直接返回全量旧 cache
    }
    startDate = min(startDate, data.dataCacheStartDate);
    endDate = max(endDate, data.dataCacheEndDate);
}
clearData();
load...;
data.setDataCacheStartDate(startDate);
data.setDataCacheEndDate(endDate);
```

后果：

```text
第 1 段：加载 2017~2019
第 2 段：请求 2020~2022
  -> 不在旧 cache 内
  -> startDate=min(2020,2017)，endDate=max(2022,2019)
  -> 实际重新加载 2017~2022
第 3 段：实际重新加载 2017~2025
第 4 段：实际重新加载 2017~2026
```

也就是说，**直接循环调用现有 `initData`，cache 会逐步变大，最后仍逼近全量**。

另外，如果旧 cache 已经覆盖全量，后续请求反而会走 `inCacheDateRange` 直接返回全量 cache，不会变小。

**因此必须新增窗口 reload API，不能复用现有 `initData` 的“自动扩展边界”语义。**

### 2.6 `listAllKline(ALL_RANGE)` 是第二个内存瓶颈

`InitDataServiceImpl.loadAllStockKline` 当前：

```text
listAllKline(UpdateTypeEnum.ALL_RANGE, ...)
    -> listAllFromDiskCache / listByCursor
    -> 先取得全量原始行情
    -> StockKlineLoader 再按日期截取
```

也就是说：

```text
把 endDate 改成 3 年窗口，只是在“全量原始数据”加载完成后截掉后面的日期，
峰值内存仍可能是“全量原始数据 + 切片前对象”。
```

`StockKlineLoader` 现在已经用二分定位 + `subList` 降低切片成本，但如果输入本来就是 `ALL_RANGE`，峰值问题不解决。

**必须新增按日期范围从 DB/缓存文件读取的路径**，例如：

```text
loadAllStockKlineByRange(startDate-warmup, endDate, typeSet)
loadAllBlockKlineByRange(startDate-warmup, endDate)
```

或者在现有 disk cache 读取层按日期流式反序列化；不能仅修改 `BacktestStrategy.initData` 的入参。

---

## 3. 目标方案

### 3.1 配置

```yaml
bt:
  v1:
    chunk-years: 3           # 默认 3
    chunk-overlap-days: 10   # 最小前置数据；是否足够需按信号审计确认
    max-window-years: 3
```

要求：

```text
N 可通过配置修改，默认 3
N=0 或不配置时保持全量模式（用于对照/回滚）
生产环境 N 不得导致窗口超过内存预算
```

### 3.2 外层分段

以“交易日”为边界，不以自然日循环：

```text
fullEnd = min(request.endDate, data/data service latestDate)
cursor  = 上一次已处理交易日（初始 = 任务开始日前一交易日）

while (cursor < fullEnd) {
    windowStart = cursor.plusDays(1)
    windowEnd = min(windowStart.plusYears(N).minusDays(1), fullEnd)

    firstTrade = firstTradingDate >= windowStart
    lastTrade  = lastTradingDate <= windowEnd
    if (firstTrade == null || lastTrade == null) break

    loadWindow(windowStart, lastTrade, warmup)
    runChunk(cursor, lastTrade, ...)
    cursor = lastTrade
}

sumTotalReturn(taskDO)
```

示例（`N=3`）：

```text
2017-01-01 ~ 2026-12-16
  chunk1: 2017-01-01 ~ 2019-12-31
  chunk2: 2020-01-01 ~ 2022-12-31
  chunk3: 2023-01-01 ~ 2025-12-31
  chunk4: 2026-01-01 ~ 2026-12-16
```

实际执行日只取其中交易日，不允许重复执行边界交易日。

### 3.3 必须保留的跨段状态

| 状态 | 位置 | 跨 chunk 要求 |
|---|---|---|
| `x` Stat（prevCapital、prevAvlCapital、prev 持仓、taskId、positionLimitRate） | ThreadLocal `BacktestStrategy.x` | **不能重置**，必须是上一日 final state |
| `prev_dailyReturnDO__cache` | ThreadLocal | **不能清空**；`calcDailyReturn`/`failFast` 依赖昨日 nav |
| `btOpenBSDTO`（次日开盘 B 订单） | ThreadLocal | 若 chunk 最后一天产生 open-B，下一段第一日必须能消费 |
| `tradeRecord___idSet__cache` / `tradeRecordList__cache` | ThreadLocal | 任务级保留；只在任务开始/结束清，不在 chunk 边界清 |
| `btCompareDTO` | ThreadLocal | 整个任务不变 |
| `taskId`、`startDate`、`endDate` | `BtTaskDO` | 一个任务只创建一次，整个区间不变 |
| `prevCapital` / `prevAvlCapital` / `prev__stockCode_positionDO_Map` | `x` | 由 `refresh_statData__prev()` 在上一段结束日已经生成 |
| `prev_dailyReturnDO` | ThreadLocal | 由上一段最后一天 `calcDailyReturn` 写入 |

因此：

```text
initData 必须拆为：
  resetTaskStateForNewTask()       // 仅在整次 execBacktest 开始时调用一次
  loadWindowData(start,end,...)    // 每个 chunk 调用，不碰 x/ThreadLocal
```

### 3.4 特别约束：每轮执行完必须彻底清理本轮 N 年数据

用户明确要求：

```text
1. initData(startDate, endDate, N)，默认 N=3；
2. 每一轮 N 年数据回测执行完成后；
3. 必须彻底清除本轮 N 年数据的全部 Cache；
4. 再加载下一轮 N 年数据并重复，直到日期到达 endDate。
```

这是硬约束，不能只“覆盖 data 指针”，也不能让下一轮继续复用上一轮 cache。

#### 清理边界

| 类别 | 处理 | 原因 |
|---|---|---|
| 个股/板块 kline、extData、dateIndexMap | 每轮结束后清理 | 本轮行情数据，占用最大 |
| `stockFunCache`、`blockFunCache`、`marketCache`、`topBlockCache` | 每轮结束后清理 | StockFun/指标引用本轮数据 |
| 本轮 `BacktestCache` 内所有 map/list/数组 | 每轮结束后清理 | 防止对象图继续可达 |
| `x` Stat | **不能清** | 账户资金、持仓、prev 状态必须连续 |
| `prev_dailyReturnDO__cache` | **不能清** | 日收益/failFast 依赖 |
| `btOpenBSDTO` | **不能清** | 本轮末日的次日开盘 B 订单 |
| `tradeRecord___idSet__cache`、`tradeRecordList__cache` | 保留或从 DB 重建 | 属于任务业务状态，不是行情窗口 cache |
| `btCompareDTO` | **不能清** | 整任务配置 |
| taskId / task 行 | **不能清** | 跨轮任务归属 |

#### 清理顺序（必须）

```text
runChunk(...)
  -> 写 daily/trade/position
  -> 保存必要业务状态（x/prevDaily/openBS）
  -> 保存下一轮 cursor / nextTradeDate
  -> disposeChunkData()
  -> 触发/观察 GC/内存（可选）
  -> 加载下一轮窗口
```

`disposeChunkData()` 至少要覆盖：

```text
1. clearFunCache()：stockFunCache/blockFunCache/marketCache/topBlockCache
2. data.clear()：清空 BacktestCache 的 stock/block/map/list 引用
3. 移除线程/局部变量对旧 data 的引用
4. 确认没有 StockFun、BaseStockDO、KlineArrDTO、ExtDataArrDTO 等旧引用
5. 确认旧窗口不可再次被 `data` / 任意 static 字段访问
```

**不要依赖显式 `System.gc()` 作为正确性保证**；上线前用 heap dump/GC 日志验证对象是否真正不可达。

#### 与并发隔离的关系

如果仍是全局静态 `BacktestStrategy.data`：

```text
任务 A 清理 data
=> 任务 B 正在执行的 data 也被清掉
```

因此“每轮彻底清理”与“per-task BacktestCache（或整任务串行）”必须一起实施。

#### 清理后的状态校验

每轮开始前应校验：

```text
x.taskId 仍是同一个 task
x.prevCapital == 上一轮最后一天 capital
x.prevAvlCapital == 上一轮最后一天 avlCapital
x.prev__stockCode_positionDO_Map == 上一轮持仓
prev_dailyReturnDO__cache 存在
btOpenBSDTO 中 pending 订单被保留/消费
当前 data 仅包含本轮窗口 + warmup，不包含更早/更晚窗口
```

#### 建议的窗口 API 形态

保留旧方法兼容，新增/重载：

```java
void initData(LocalDate startDate, LocalDate endDate, int chunkYears);
void disposeChunkData();
```

其中 `chunkYears` 默认从配置读取：

```yaml
bt.v1.chunk-years: 3
```

`initData(start,end,N)` 的语义必须明确为：

```text
仅加载这个窗口；不合并旧 cache；不重置任务业务状态；
调用前必须已 dispose 上一轮窗口。
```

### 3.4 日期边界

必须显式维护 `cursor`，不要用 `data.startTradeDate()` 推导 chunk 起点。

原因：

```text
StockKlineLoader 会自动在 startDate 前加 10 天
（BlockKlineLoader 还会按 nMonth 往前）
所以 chunk 内 data.startTradeDate() 是“热身数据起点”，不是“本段应执行起点”
```

边界要求：

```text
1. 每个交易日恰好执行一次；
2. 上一段最后一天 = cursor，下一段从 cursor 的下一个交易日开始；
3. 节假日、周末、无行情日不能造成跳日或重复；
4. 最后一段必须处理到 endDate 之前的最后一个交易日；
5. failFast 提前结束后，不再加载后续 chunk，也不覆盖 task.endDate；
6. 不能在 chunk 最后一天调用 tradeDateIncr 后，把下一段第一日再执行一遍；
7. 10 天热身数据只用于 `getPrevClosePrice`/`tradeDateDecr` 等查询，不能被当成实际执行日。
```

建议：

```text
新增一个轻量交易日历服务/查询（只查交易日，不加载行情工厂）
chunk 结束前用当前 chunk 的 dateList 计算 nextTradingDate
或者在每个 chunk 加载前先用交易日历确定 windowStart/windowEnd
```

### 3.5 指标热身（warm-up）

当前 V1 主要信号来自 `ExtDataDTO` 预计算字段（MA多、SSF多、C_MA偏离率、N60日新高、大均线多头等），不是从窗口 close 重新计算；因此理论上前置 10 天使 `getPrevClosePrice`/`tradeDateDecr` 可用。

但必须完成审计：

```text
1. StockFun 仍包含从 close 现场计算的 TdxFun/TdxExtFun 方法（MA/SSF 等）；
2. 若任一 V1 B/S 路径用了现场指标，3 年窗口起点的指标会缺少前置历史；
3. 需要统一 warm-up >= 最长指标窗口（至少 250 交易日，工程上留 300/365 天）；
4. 或禁止这些现场指标路径，全部改走预计算 ExtDataDTO。
```

**建议要求：chunk 数据加载始终 inclusive `warmupStart <= startDate`；不能仅依赖 loader 的 10 天硬编码。**

---

## 4. 数据加载层改造（核心）

### 4.1 新增 API

建议新增明确接口，而不是修改旧 `initData` 的隐式语义：

```java
BacktestCache initDataWindow(LocalDate windowStart,
                             LocalDate windowEnd,
                             LocalDate warmupStart,
                             Set<Integer> btStockTypeSet,
                             boolean forceReload);
```

或者单独方法：

```text
reloadWindow(startDate, endDate, warmupDays, typeSet)
```

要求：

```text
1. 不检查/复用旧 cache 的“覆盖范围”；
2. 不把 startDate/endDate 扩展为旧 cache 的并集；
3. 先释放旧窗口，再加载新窗口；
4. 只加载日期范围内的 kline / ext data；
5. 只保留执行窗口 + warmup；不加载未来日期；
6. 加载完成后 clearFunCache，避免 StockFun 引用旧窗口；
7. 返回/确认 per-task BacktestCache。
```

### 4.2 `initData` 拆分

当前 `@Synchronized initData` 不要继续作为 chunk API。建议拆成：

```text
resetTaskState(taskDO)             // x 初始化；trade caches 初始化
loadWindowData(window, taskDO)     // 只替换 data，不 reset x
initTaskAccount(taskDO)            // prevCapital/prevAvlCapital
```

`resetTaskState` 只能调用一次：

```text
execBacktest 开始
  -> resetTaskState
  -> create task
  -> load first chunk
  -> loop chunks
  -> sumTotalReturn
```

不要在 chunk 中执行：

```text
x.set(new Stat())
tradeRecord___idSet__cache.set(...)
tradeRecordList__cache.set(...)
```

### 4.3 旧 cache 清理

每个 chunk 加载前：

```text
data.clear();              // 或等价 clear/clearFunCache
data = new BacktestCache(); // 如果可安全替换
```

注意旧 `data` 可能被以下对象引用：

```text
StockFunCache
blockFunCache
marketCache
topBlockCache
trade 缓存 (若持有 DO 对象)
线程中正在使用的局部变量
```

因此不要只把 `data` 指针赋新对象，必须确认旧引用全部释放，并观察 Full GC 后老年代占用。

---

## 5. 并发与数据隔离（必须解决）

### 5.1 当前并发问题

```text
BacktestStrategy.data            static volatile BacktestCache
InitDataServiceImpl.data         public static final BacktestCache
x / TradeLocal Caches            ThreadLocal
```

`/api/backtest/exec` 通过 `ParallelCalcUtil.forEach(..., ThreadPoolType.BACKTEST)` 并行执行多个组合；多个线程共享同一个静态 `data`。

当前 `@Synchronized` 只保证“单次 initData 调用”互斥，**不保证任务执行期间 data 不被另一任务替换**。

分段后每个任务会多次 initData，竞争频率升高，风险：

```text
任务 A 执行 chunk1
任务 B 加载 chunk2
任务 A 读取 data -> 实际读到任务 B 的窗口
=> 交易价格、日期索引、持仓价格全部错乱
```

### 5.2 必须二选一

#### 方案 1（优先）：per-task data

```text
data -> ThreadLocal<BacktestCache> 或 BacktestContext 参数
```

所有访问 `data` 的 B/S 策略从 context 取，不使用静态变量。

需要改：

```text
BacktestStrategy
BuyStrategyFactory / BuyStrategy / BacktestBuyStrategy_Random
SellStrategyFactory / BacktestSellStrategy
TopBlockStrategy / StockFun cache 引用
MarketService / DataService 读取路径
```

#### 方案 2（临时）：整任务串行

```text
对 BacktestStrategy.execBacktest 加任务级分布式锁/本地锁
```

可行但吞吐下降，且必须覆盖 `/exec` 所有并行任务；仅锁 `initData` 不够。

### 5.3 建议

若要支持企业级并发：

```text
必须 per-task BacktestCache
```

若短期只服务于单任务 `/exec2`，可先做任务级锁并标记为过渡方案。

---

## 6. 任务生命周期、恢复和幂等

### 6.1 任务创建时机

当前：

```text
initData -> endDate = min(...) -> createBacktestTask
```

分段后建议：

```text
1. 先确定实际 endDate/lastTradeDate
2. createBacktestTask 一次，写入完整 start/end
3. 初始化 x / taskId
4. 分段执行
5. 全部成功 -> sumTotalReturn -> status=2
```

不能在 chunk 中反复 `createBacktestTask`，否则会产生多条 `bt_task`。

### 6.2 失败状态

当前 `sumTotalReturn` 是唯一把 task 写成 status=2 的地方；中途失败会留下 status=1（进行中/异常无法区分）。

建议状态机：

```text
0/1  -> CREATE / RUNNING
2    -> FINISHED
3    -> UPDATING
4    -> FAILED
```

并写入：

```text
error_msg
completed_until_trade_date
current_chunk_index
```

当前 `bt_task` 可能没有 error_msg，需确认 schema；可用新增表或扩展字段。

### 6.3 幂等/恢复

失败重试有两种策略：

#### 方案 A：整任务重跑

```text
删除该 task 的所有 daily/trade/position
重新从 startDate 跑
```

最简单、结果一定一致；代价大。

#### 方案 B：chunk checkpoint

```text
记录 last_completed_trade_date / chunk index
重跑时跳过已完整完成的 chunk
```

必须保证：

```text
1. 每日 daily_return 唯一（task_id + trade_date）
2. trade/position 按 task_id + trade_date 可安全删除重建
3. 最后一个未完成日/未完成 chunk 重跑前清理当日残留
4. 不在 chunk 中间“跳过去”，只允许跳完整 chunk 或整日
```

**没有唯一约束/幂等清理之前，不要上线 chunk checkpoint。**

---

## 7. 性能与容量评估

### 7.1 预期效果

以 10 年区间、N=3 为例：

```text
全量：1 次加载 10 年
分段：4 次加载 3 年（最后一次可能 1 年）
```

如果数据加载层仍 `ALL_RANGE`：

```text
全量 10 年：1 次全历史峰值
分段 4 次：4 次全历史峰值 + 4 次切片
=> 不仅不省，还更慢
```

如果新增 date-bounded loader：

```text
峰值由“3 年窗口 + warmup + 运行中 StockFun/缓存”决定
数据加载时间约线性于窗口大小
总耗时可能略高于全量（多次初始化、多次查库）
```

### 7.2 关键指标

上线前必须测：

```text
1. 峰值堆内存（JVM old gen / RSS）
2. Full GC 后存活对象
3. 每个 chunk 加载时间
4. 每个 chunk 执行时间
5. 总耗时与全量对比
6. 数组/StockFun cache 峰值
```

### 7.3 N 选择

```text
N=3 默认，适合 16G~32G 级别（需实测）
N=1 内存更低，但加载/初始化次数更多
N=5/10 可能超过内存预算
```

要求：

```text
N 只能从配置读取，不在代码硬编码
运行时 task 记录 chunkYears
```

---

## 8. API / 参数兼容要求

必须保持：

```text
/api/backtest/exec
/api/backtest/exec2
```

的：

```text
URL
HTTP method
query/body 参数
返回 Result<Void>（当前接口返回结构）
异步行为
taskId / batchNo / taskListFlag / resume 语义
bt_task extData
daily/trade/position 写入
```

新增配置建议使用：

```yaml
bt.v1.chunk-years: 3
```

或被忽略的环境配置，不改变已有请求参数；若需要请求级覆盖，再新增可选参数 `chunkYears`，默认 3，旧调用不传仍等价旧行为（但默认开启优化会改变内存行为）。

---

## 9. 回归验证方案

### 9.1 基线

必须保留一个 `chunkYears=0` 的旧全量模式作为 baseline。

选可承受区间（如 2020-01-01~2020-03-31）：
```text
全量 V1 跑一遍，保存：
  bt_task 全部字段
  bt_daily_return 逐日
  bt_trade_record
  bt_position_record
```

### 9.2 等价性断言

同参数对比：

```text
每日 nav/capital/marketValue/avlCapital/positionPct
每笔 BUY/SELL 的日期/价格/数量/金额/信号类型
持仓记录
总收益/年化/最大回撤/胜率/盈亏比
failFast 结束日期
task.endDate
```

要求全字段一致，不只比较 totalReturn。

### 9.3 边界测试

```text
1. startDate 是交易日 / 非交易日
2. endDate 是交易日 / 非交易日
3. chunk 边界落在周末、节假日
4. chunk 边界落在跨年/跨春节
5. 最后 chunk 不足 N 年
6. 区间不足 N 年（不应触发分段）
7. 区间正好 N 年
8. 最后一个交易日产生 open-B，跨段次日消费
9. failFast 在 chunk 边界前一天触发
10. 持仓跨 chunk 继续存在（不能强制清仓）
```

### 9.4 并发测试

```text
/exec 同时跑多个组合，至少 2 个不同 start/end 的任务
断言：
  每个 task 的窗口/数据不串
  daily/trade/position 归属正确
  不出现另一窗口的价格
```

### 9.5 失败测试

```text
在 chunk2 中途抛异常：
  status 正确
  可重试
  不重复 trade/daily/position
  task endDate 不错误
```

### 9.6 与 V2/V3 的关系

当前已有 V2/V3 兼容接口能完成 10 年，但 V1 与 V2/V3 在样本区间已发现数值差异（V1 9.33%/58笔 vs V2 -11.61%/810笔）。

因此：

```text
不能把 V2/V3 的结果当作 V1 分段优化的等价性基线
V1 优化必须用 V1 全量模式做基线
```

---

## 10. 风险登记

| 风险 | 等级 | 后果 | 缓解 |
|---|---:|---|---|
| `listAllKline(ALL_RANGE)` 仍加载全历史 | 致命 | 分段无效，仍 OOM | 新增 date-bounded loader |
| `initData` cache union | 致命 | 窗口越跑越大 | window reload 不 union / clear |
| `initData` 清空 `x` | 致命 | 第二段资金归零 | 拆状态初始化与数据加载 |
| 静态 `data` 并发覆盖 | 致命 | 交易错乱 | per-task data 或整任务锁 |
| `prev_dailyReturnDO` 丢失 | 高 | failFast/日收益错误 | chunk 不清 ThreadLocal |
| `btOpenBSDTO` 丢失 | 高 | 跨段 pending 订单丢失 | 保留 ThreadLocal |
| chunk 边界跳日/重复 | 高 | 收益、交易差异 | 显式 cursor + 日历测试 |
| warm-up 不足 | 高 | 指标错 | 审计现场指标，warmup≥250 |
| 重试重复写记录 | 高 | 统计错误 | 唯一约束/幂等清理 |
| summary 全表读取 | 中 | 完成后仍占内存 | 必要时分页汇总 |
| 多次加载变慢 | 中 | 10年总耗时上升 | 缓存窗口/流式加载/并行控制 |
| 旧子任务仍在跑 | 中 | 旧数据覆盖 | task 级锁/取消接口 |

---

## 11. 工作分解与建议排期

### Phase 0：可行性验证（1~2 天）

```text
1. 用 1~3 年区间 profile 当前全量 V1 内存峰值
2. 验证 listAllKline(ALL_RANGE) 是否占主要峰值
3. 审计所有 V1 B/S 是否使用现场 MA/SSF 指标
4. 记录基线 daily/trade/position
```

### Phase 1：数据加载层（3~5 天）

```text
1. 新增按日期范围的 stock/block loader
2. 新增 initDataWindow / reloadWindow
3. 去除 ALL_RANGE 全历史中间对象
4. 清旧 cache，避免 union
5. 单元测试窗口大小、热身、边界
```

### Phase 2：状态与分段执行（3~5 天）

```text
1. 拆分 resetTaskState 与 loadWindowData
2. 外层 chunk loop + cursor
3. 保持 ThreadLocal 状态
4. 任务只创建一次
5. failFast/sumTotalReturn 只在正确时点
```

### Phase 3：并发隔离（2~4 天）

```text
1. per-task BacktestCache，或过渡锁
2. /exec 并行测试
3. 任务级取消/异常
```

### Phase 4：恢复/幂等（2~3 天）

```text
1. task status/error
2. checkpoint 或整任务重跑
3. 唯一约束/idempotent cleanup
```

### Phase 5：回归与上线（2~3 天）

```text
1. 全量 baseline vs 分段全字段比较
2. 并发/故障注入
3. 内存/耗时压测
4. 灰度开关/回滚
```

---

## 12. 验收标准（Go / No-Go）

必须全部满足：

```text
[ ] N 默认 3，可通过配置修改
[ ] chunk 边界无跳日/重复
[ ] 所有 V1 历史区间结果与全量 baseline 一致
[ ] 3 年窗口峰值内存显著低于 10 年全量（实测）
[ ] 不再调用 listAllKline(ALL_RANGE) 作为 chunk 数据源
[ ] initData 不重置 x Stat
[ ] 跨段持仓、prevCapital、prev_dailyReturnDO、open-B 正确
[ ] 10 年任务能完整结束，task.status=2
[ ] /exec 多任务并发不串数据
[ ] chunk 失败可恢复，不重复写 trade/daily/position
[ ] 旧 API 参数、返回、task 字段兼容
[ ] 有 chunkYears=0 可回滚旧模式
```

任何一项不满足，不应上线。

---

## 13. 最终建议

### 结论

```text
方向：V1 按 N 年分段加载，可行性成立
前提：必须同时改数据加载层、状态生命周期、并发隔离、恢复机制
```

### 不建议的伪方案

```text
只把 execBacktest 里的 initData(start,end)
改成 initData(chunkStart,chunkEnd)
```

原因：

```text
1. initDataService 会扩展 cache 到旧范围∪新范围
2. 当前 loader 先 ALL_RANGE 加载再切片
3. initData 会 x.set(new Stat()) 清空账户
4. data 静态共享
```

### 推荐实施顺序

```text
先做 Phase 0 的探测和基线，确认峰值来源
然后 Phase 1 数据窗口 loader（没有它，其他优化无效）
再 Phase 2 分段执行/状态连续
最后并发、恢复、回归
```

### 如果目标只是让 2017~2026 跑完

短期可以继续使用 V2/V3 二进制数据集接口（已跑通），但必须接受目前 V1/V2/V3 数值差异；
若要求 V1 结果完全一致，必须做本报告的 V1 分段方案，而不是直接切换 V2/V3 引擎。


---

## 14. 补充说明：每轮清理后的实现检查清单

根据“本轮 N 年数据回测完成后彻底清除本轮全部 Cache”的要求，实施时必须额外检查：

```text
[ ] execBacktest 中每轮 runChunk 后调用 disposeChunkData()
[ ] disposeChunkData 会清空本轮所有行情/指标/StockFun cache
[ ] disposeChunkData 不会清空 x、prev_dailyReturnDO、btOpenBSDTO 等业务状态
[ ] 下一轮 initData 不从旧 cache union 扩展，也不复用旧 cache
[ ] 清理后 data 只存在下一轮窗口数据，旧窗口对象不再可达
[ ] 清理后不会因为全局 data 把其他并发任务的 cache 清掉
[ ] 通过 heap/GC 验证旧窗口已经可以被回收
```

结论仍然是：

```text
可以按 N 年分段 + 每轮彻底清 Cache 实现 V1 内存优化；
但不能只做外层 for 循环。必须先实现窗口 loader、
业务状态与行情 cache 分离、per-task 隔离、显式 dispose。
```


---

## 16. 二次复核新增的关键细节

### 16.1 当前 `clear()` 的副作用

`BacktestCache.clear()` 当前实现会调用 `clearFunCache()`，而
`clearFunCache()` 会一并清理：

```text
stockFunCache
blockFunCache
marketCache
topBlockCache
TOP1__topBlockCache
stock__inTopBlockCache   // 业务历史缓存，不能清
```

`BacktestCache.stockFunCache`、`blockFunCache`、`marketCache`、`topBlockCache`、
`TOP1__topBlockCache`、`stock__inTopBlockCache` 都是 `static final`。
这意味着“每轮调用 clear 清空所有缓存”在 `/exec` 并行任务是全局副作用。

### 16.2 必须保留的跨轮业务 Cache

```text
stock__inTopBlockCache：持仓/卖出 topBlock 历史；至少保留最近 50 天访问窗口
tradeRecord___idSet__cache / tradeRecordList__cache
prev_dailyReturnDO__cache
btOpenBSDTO
x Stat
```

实现建议：

```text
把 stock__inTopBlockCache 从通用 clearFunCache 中拆出来
按 task 隔离，且按 chunk 保留必要 50 天窗口
或至少：清理时只删除过期日期的 entry，不能 invalidateAll()
```

### 16.3 若使用数据库恢复状态，会有精度风险

`restoreThreadLocal__update` 会从 `bt_daily_return.capital` (BigDecimal) 恢复
`x.prevCapital` / `prevAvlCapital`；而全量运行中 x 使用直接计算出的 double
状态。若依赖 DB 回填：

```text
可能因为 BigDecimal 舍入产生微小差异
后续仓位/金额/trade 结果可能放大差异
```

因此为了严格 100% 一致，推荐：

```text
段间保持内存 x / prevDaily / openBS
必要时只持久化 checkpoint，不在正常路径从 DB round-trip state
```

### 16.4 当前代码复核后的结论

```text
1. /exec 与 /exec2 最终都调用同一个 V1 execBacktest；
2. /exec 生成 7029 组合并用 ParallelCalcUtil 并行；
3. initData 会重置 x 和交易缓存；
4. initDataService.initData 会扩展旧 cache 边界；
5. listAllKline(ALL_RANGE) 先全历史加载后切片；
6. BacktestCache 的静态 cache 是全局共享的；
7. stock__inTopBlockCache 是跨日业务状态，不能按普通行情 cache 清理；
8. 因此不能只改 execBacktest 的 for 循环就说“结果 100% 一致”。
```

只有把上述状态/缓存/并发/数据加载问题一并解决，才可以把
“N=3 分段结果 = 全量结果”作为可验证的承诺。

---

## 17. 如何验证“修改前 vs 修改后”的回测结果一致性

### 17.1 先定义“结果一致”

企业级验收不能只比较最终收益率。建议将“回测结果一致”定义为：

```text
同一输入快照
+ 同一任务参数
+ 同一回测区间
+ 同一数据日期
=> 所有业务结果字段逐项一致
```

需要比较的对象：

```text
bt_task                汇总指标
bt_daily_return        每日收益/净值/资金/仓位
bt_trade_record        每笔买卖信号、价格、数量、金额
bt_position_record     每日持仓
```

不参与比较的数据库运行字段：

```text
bt_task.id
bt_daily_return.id / bt_trade_record.id / bt_position_record.id
gmt_create / gmt_modify
耗时字段（totalTime 等）
batch_no（如果 old/new 是独立库导致自动批次号不同）
```

如果要求“字节级完全相同”，必须先固定数据库自增 ID、任务 ID、时间戳和库状态；
正常一致性验收应比较**业务字段**，而不是比较数据库物理 ID。

### 17.2 固化旧版本基线

在修改 chunk 逻辑之前，必须先保存：

```text
1. Git commit hash / diff 范围；
2. 旧版本 JAR 或可复现的旧版本工作目录；
3. 当时的配置（chunkYears=0、JVM 参数、数据库连接、数据日期）；
4. 旧版本产生的任务 ID 与结果快照。
```

建议用独立的 `git worktree` 或单独构建目录构建旧版本：

```text
baseline commit -> old.jar
new commit      -> new.jar
```

不能在同一工作目录里边改边跑，否则无法证明旧结果对应哪一份代码。

### 17.3 固定输入数据

旧/新版本必须读同一个数据快照：

```text
同一份数据库备份
同一份盘后数据
同一份本地 disk cache
同一交易日期
同一复权口径
```

禁止在两轮之间刷新行情、复权数据、扩展数据、topBlock/market 数据。
如果无法冻结数据库，至少在结果中记录并核对：

```text
数据快照时间
latestTradeDate
dataCacheStartDate / dataCacheEndDate
股票池版本
```

否则即使结果不同，也不能证明是 chunk 改造导致。

### 17.4 隔离数据库和任务

推荐使用独立 schema/snapshot：

```text
old_result 数据库
new_result 数据库
```

不要在同一个正在运行的批次里同时运行旧代码和新代码，避免：

```text
batchNo/auto id 互相影响
旧任务未清理数据干扰 resume
static cache/数据文件互相覆盖
```

如果必须在同一库运行，至少用不同 batchNo，导出结果后按自然键映射比较。

### 17.5 单任务验证路径

以 `/api/backtest/exec2` 为例：

```text
旧版本：
  POST /api/backtest/exec2
  parameters = 同一组参数
  => 产生 old_task_id

新版本：
  POST /api/backtest/exec2
  parameters = 同一组参数
  chunkYears=3
  => 产生 new_task_id
```

`/exec2` 当前响应是 `Result<Long>` 但 data 为 null，不一定能直接拿到 taskId；
验证脚本应在任务表中按以下条件定位：

```text
start_date = 请求 startDate
end_date = 请求 endDate
buy_strategy / sell_strategy / top_block_strategy = 请求值
stock_type / extData = 请求值
batch_no（若可控）
创建时间窗口
```

或者使用一个只在测试环境启用的调用方式，直接调用
`BacktestStrategy.backtest(...)` 并记录返回的 taskId；不要为了测试改变生产 API。

### 17.6 对比 SQL / 脚本方法

建议编写一个独立的 compare 脚本（Python/Java）：

```text
1. 读取 old_task_id, new_task_id
2. 读取四个表的业务列
3. 以自然键排序
4. 规范化 decimal / date / JSON
5. 逐行 diff
6. 输出第一个差异日期、差异字段、旧值、新值
7. 对每张表生成 canonical JSON 的 SHA-256
```

自然键建议：

```text
bt_task: 无（一个 task 对一份结果）
bt_daily_return: (task_id, trade_date)
bt_trade_record: (task_id, trade_date, trade_type, stock_code, 顺序)
bt_position_record: (task_id, trade_date, stock_code, pos_type)
```

比较要求：

```text
数值：BigDecimal/数据库原始字符串精确比较，不使用页面展示四舍五入值
日期：LocalDate 精确比较
集合顺序：有顺序含义的 trade 列表按业务日期+序号比较
JSON：按 key 排序后比较；不比较运行耗时
```

### 17.7 必须先验证的回归矩阵

#### A. 基础区间

```text
区间 <= N 年：
  新旧代码执行路径应一致（不触发 chunk 或仅一段）

区间 > N 年：
  N=3 的实际多段执行
  N=1 的密集边界执行
  最后一段不足 N 年
```

#### B. 日期边界

```text
startDate 是交易日 / 周末 / 节假日
endDate 是交易日 / 周末 / 节假日
chunk 边界落在周六周日
chunk 边界落在春节/国庆
跨年
最后一段只有 1 个交易日
仅有 1 个交易日
无交易日
```

#### C. 状态边界

```text
跨 chunk 持仓
跨 chunk 有持仓市值变化
跨 chunk 有挂起的 open-B（涨停次日买）
chunk 最后一天触发 S
chunk 第一天触发 B
跨段 failFast
跨段 prevCapital / prevAvlCapital
```

#### D. 参数边界

```text
failFastFlag true / false
marketPosLimitFlag true / false
ztFlag null / true / false
taskListFlag true / false
btStockType 1 / 2 / 3
buyConSet 不同数量（1 个、6 个、更多）
sellConSet 不同数量
```

#### E. 入口边界

```text
/exec2 单任务
/exec2 taskListFlag=true 参数扫描
/exec 批量多组合（ParallelCalcUtil）
resume=true / false（尤其 /exec）
当前 DB 存在已完成任务
当前 DB 存在未完成任务
```

### 17.8 比较结果失败的定位方法

如果第一处差异出现，按以下顺序定位：

```text
1. 是否只在 chunk 边界后第 1 天出现？
   => 看 warmup、data.startTradeDate、tradeDate cursor、prev state
2. 是否只在持仓跨段后出现？
   => 看 x、positions、stock__inTopBlockCache、T+1
3. 是否只在有涨停/挂起 open-B 的边界出现？
   => 看 btOpenBSDTO 是否保留
4. 是否只有 topBlockSet / S_topBlock 不一致？
   => 看 stock__inTopBlockCache 是否被清空
5. 是否日收益有微小差异但交易一致？
   => 看 DB 恢复导致的 BigDecimal 舍入
6. 是否只有并行 /exec 出现？
   => 看 static data、static Caffeine cache 并发覆盖
7. 是否边界前 1~2 天就出现信号差异？
   => 看 loader 的 warmup 是否不足
```

建议在测试版本中增加调试快照：

```text
每个 chunk 结束后的状态 hash：
  x.prevCapital
  x.prevAvlCapital
  x.positionStockCodeSet
  x.stockCode_positionDO_Map（排序后）
  prev_dailyReturnDO（taskId/date/nav/capital）
  btOpenBSDTO（next_date/stockCodeSet）
  stock__inTopBlockCache（最近 50 天）
```

full run 也在相同日期计算同一 hash，先比较 hash，再比较明细；
这样能快速确认是状态丢失还是行情数据差异。

### 17.9 修正：本机已实测的旧版本 full baseline 是 2019-01-01 ~ 2025-12-31

根据用户最新澄清热机范围及现场任务：

```text
旧版本 /api/backtest/exec2 单任务 full
2019-01-01 ~ 2025-12-31
在当前机器可以正常跑完

taskId=9232 / 9233 / 9234 即该范围的旧版本 full 实测任务。
```

**此前报告把可实测范围写成 2017-01-01 ~ 2026-12-16 是错误外推，现修正。**
2017-01-01 ~ 2026-12-16 是否能在本机用旧版本单任务跑完，尚未确认；
2017-01-01 ~ 2021-12-31 另有 taskId 9229 / 9230 的 5 年 full 实测证据。

因此不需要把“必须找到 128GB+ 机器才能获得 baseline”当作前提。
也不需要跑：

```text
/api/backtest/exec 的 7029 组合全量
```

来证明等价性。`/exec` 的 7029 组合并行是另一项压力测试；一致性验证只需要
挑选 3~10 组随机 B 策略，逐个调用 `/api/backtest/exec2`：

```text
旧版本：exec2 -> old task id
新版本：exec2 -> new task id（chunkYears=3）
```

### 17.9.1 已有旧版本基线实证：taskId 9229 / 9230

用户提供的案例：

```text
taskId=9229、taskId=9230
startDate=2017-01-01
endDate=2021-12-31
buyConList=SSF多,月多
sellConList=个股S,板块S,主线S
buyStrategyKey=Random
sellStrategyKey=A
scoreSortN=100
singleStockMaxPosPct=5
```

查询结果：

```text
taskId 9229:
  status=2
  total_return_pct=112.68
  annual_return_pct=16.93
  max_drawdown_pct=-26.55
  total_trades=11873
  total_days=1216
  final_nav=2.1268

taskId 9230:
  同参数、同范围、同结果
```

已对两个任务的业务结果表逐字段、排序后比较：

```text
bt_task:           35 个业务字段，完全相同
bt_daily_return:   1216 行，完全相同
bt_trade_record:   36530 行，完全相同
bt_position_record:63543 行，完全相同
```

比较时排除了：

```text
id
task_id
gmt_create
gmt_modify
```

说明这两次旧版本 full exec2 运行在相同输入快照下，结果业务字段完全一致。
这是旧版本基线的实际样例。

### 17.9.2 建议的 baseline 组合

至少选 3~10 组，覆盖不同 B 条件数量/风格，例如：

```text
SSF多,月多
N60日新高,XZZB,上SSF,大均线多头,MA120多,C_MA5_偏离率<5
N60日新高,XZZB,上SSF,大均线多头,MA120多,C_MA5_偏离率<3
XZZB,SSF多,MA200多
月多,均线预萌出,RPS红
```

每个组合都跑：

```text
旧版本 full exec2: 2019-01-01 ~ 2025-12-31（用户已实测可完成）
新版本 chunk exec2: N=3, 2019-01-01 ~ 2025-12-31

另外，2017-01-01 ~ 2021-12-31 已有旧 full 任务 9229 / 9230；
2017-01-01 ~ 2026-12-16 的旧 full 尚未由用户确认可在本机完成，不能直接当作已知 baseline。
```

并分别对比四个结果表。

### 17.9.3 仍需注意的边界

不能因为 `/exec2` full 可跑，就认为“所有场景 10 年都没问题”：

```text
1. /exec 的 7029 个组合并行仍然存在整体内存和 static cache 竞争问题；
2. 单个 exec2 full 成功不代表 chunk 改造后 /exec 多任务自动安全；
3. 对比必须使用旧的同一份数据快照，不能用 V2/V3 结果；
4. 旧 full 和 new chunk 要在独立库/独立批次运行，避免任务和 batchNo 互相污染。
```

### 17.9.4 追加基线复核：taskId 9232 / 9233 / 9234

用户又提供了同一参数、同一区间的三组旧版本 full exec2：

```text
taskId=9232 / 9233 / 9234
startDate=2019-01-01
endDate=2025-12-31
buyConList=SSF多,月多
buyStrategyKey=Random
sellStrategyKey=A
singleStockMaxPosPct=5
```

基本结果：

```text
status=2
total_return_pct=159.49
annual_return_pct=15.20
max_drawdown_pct=-32.45
total_trades=23016
total_days=1698
final_nav=2.5949
```

逐表比较结果：

```text
bt_task:             35 个业务字段，三者完全一致
bt_daily_return:     1698 行，三者完全一致
bt_position_record:  130790 行，三者完全一致
bt_trade_record:     73311 行，9233 与 9234 完全一致
                      9232 与 9233/9234 不完全一致
```

`bt_trade_record` 的差异定位结果：

```text
差异字段：top_block_set
差异行数：2679 / 73311
9232 中 top_block_set=null：17888 行
9233 中 top_block_set=null：17188 行
9234 中 top_block_set=null：17188 行

除 top_block_set 外：
  其余 12 个 trade 业务字段（trade_date、trade_type、signal、stock_code、
  price、quantity、amount、position_pct、fee 等）完全一致
```

**这说明旧版本 full exec2 在 `top_block_set` 这个结果字段上本身出现了不一致。**

极可能的根因是：

```text
BacktestCache.stock__inTopBlockCache 是 static 全局 Caffeine cache
top_block_set 由 get__stock_topBlock__fromCache 从该 cache 读取
多个旧版本任务/前后任务共享上述静态 cache
```

这不是 chunk 改造产生的差异，但它直接说明：

```text
在验证 N=3 chunk 与 full 100% 一致之前，
必须先确保旧 full 本身在相同输入下是可重复的；
至少要先修复/隔离 stock__inTopBlockCache 和 static cache 并发问题。
```

结论修正：

```text
9232/9233/9234 的汇总指标、daily、position 一致；
top_block_set 在旧 full 运行之间出现 2679 行差异；
严格意义上的“结果数据 100% 一致”目前已经被旧版本自身否定。
```

因此，验证计划新增前置工作：

```text
[ ] 固定/隔离 stock__inTopBlockCache
[ ] 明确任务开始时是否清理该缓存
[ ] 复跑同参数旧 full 验证 top_block_set 可重复
[ ] 将 top_block_set 纳入一致性对比（不能排除）
```

### 17.10 验收门槛

```text
[ ] 旧版本 JAR/commit 固化
[ ] 同一数据库 + 同一数据快照
[ ] 每个测试区间旧全量任务成功完成
[ ] 新分段任务成功完成
[ ] bt_task 业务字段 100% 相同
[ ] bt_daily_return 每个交易日 100% 相同
[ ] bt_trade_record 每笔交易 100% 相同
[ ] bt_position_record 每持仓记录 100% 相同
[ ] 第一个差异可定位
[ ] 多段边界/跨年/节假日/持仓/open-B 全部通过
[ ] /exec 并行不串数据
[ ] 用户实测可完成的 2019-01-01 ~ 2025-12-31 至少有 3~10 组 exec2 旧版本 golden baseline
```

### 17.11 最终判定

```text
可以证明一致：
  同一输入 + 同一旧/新代码基线 + 上述全部回归通过。

不能证明一致：
  只跑新代码、只比较 totalReturn、或者使用 V2/V3 结果代替 V1 旧基线。

因此：
  “N=3 分段结果 100% 一致”必须是测试结论，
  不能仅凭代码推理或可行性报告就宣布。
```

---

## 18. 决策确认（2026-12-18）

用户已对关键问题作出决策，后续改造按以下口径执行：

### 18.1 top_block_set 不一致的处理

已确认 `taskId 9232 / 9233 / 9234`：

```text
top_block_set 差异：
  2679 / 73311 行（仅 bt_trade_record）
  bt_task 全部字段一致
  bt_daily_return 一致
  bt_position_record 一致
  除 top_block_set 外的全部 trade 业务字段一致
```

影响判断：

```text
对策略交易、资金曲线、每日收益、持仓、成交价格/数量：
  无影响（当前证据显示不一致只出现在展示字段 top_block_set）

对“全部业务字段 100% 一致”验收：
  有影响（不能通过全字段对比）
```

代码依赖确认：`stock__inTopBlockCache` 的读取点仅用于给
`bt_trade_record.top_block_set` / `bt_position_record.top_block_set` 赋值，
未发现它参与 B/S 选股、仓位计算或成交判断。

决策：

```text
由于用户选择了“比较全部业务字段”，必须修复；
修复动作作为 chunk 改造的前置提交：
  1. 将 stock__inTopBlockCache 改为 per-task BacktestCache/Context；
  2. 任务开始不继承其他任务的历史；
  3. 任务内保留最近 50 天业务窗口，跨 chunk 不清；
  4. 用同一组参数重复跑，验证 top_block_set 可重复；
  5. 修复后再建立 chunk 对照 baseline。
```

修复前不能把存在 top_block_set 差异的旧版本结果当作全字段 golden baseline。
建议先打一个只修复 cache 隔离的前置版本，重新生成稳定的 baseline，
再开始 chunk 改造。

### 18.2 并发方案

用户选择：

```text
方案 A：优先保持 /exec 并行性能
每个任务独立 BacktestCache / Context
```

执行要求：

```text
BacktestStrategy.data、InitDataServiceImpl.data 的全局静态引用
BacktestCache 内 static Caffeine cache
stockFunCache / blockFunCache / marketCache / topBlockCache /
TOP1__topBlockCache / stock__inTopBlockCache
全部改为 per-task context 或按 taskId 隔离；
不得因一个任务清理 cache 影响其他任务。
```

### 18.3 100% 一致性字段范围

```text
比较全部业务字段：
  bt_task
  bt_daily_return
  bt_trade_record（包括 top_block_set）
  bt_position_record

仅排除：
  id / task_id / gmt_create / gmt_modify
  自动自增 ID 和运行时间
```

### 18.4 full baseline 范围

```text
只以 2019-01-01 ~ 2025-12-31 作为本机旧版本 full baseline 范围
taskId 样例：9232 / 9233 / 9234

不再要求 2017-01-01 ~ 2026-12-16 的旧 full 结果。
```

### 18.5 update / check 路径

用户要求：

```text
update / check 最好也同步分段或兼容改造
```

范围增加：

```text
execBacktest__update
execBacktestUpdate（/api/backtest/update）
checkBacktest（/api/backtest/check）
相关 batch/update 测试
```

### 18.6 清理 Cache 的边界

```text
清除：本轮行情数据、指标数据、StockFun/BlockFun、market/topBlock 行情派生 cache 等无关数据
保留：x Stat、prev_dailyReturnDO、btOpenBSDTO、tradeRecord 业务状态、
     stock__inTopBlockCache 业务历史
```

复核时曾发现 `BacktestCache.clear()` 会调用 `clearFunCache()` 清掉
`stock__inTopBlockCache`；因此不能再直接使用整个 `clear()` 作为 chunk 清理接口，
必须拆分：

```text
disposeWindowMarketCaches()      // 清行情/指标 cache
preserveBusinessState()          // 保留跨 chunk 业务状态
```

### 18.7 当前待办（按优先级）

```text
P0：隔离所有 static BacktestCache / Context
P0：修复 stock__inTopBlockCache，重做 2019-2025 full baseline 可重复性验证
P1：日期范围 loader（不能 ALL_RANGE）
P1：分段 execBacktest + disposeWindowMarketCaches
P1：update/check 兼容改造
P2：checkpoint/恢复/幂等
P2：3~10 组 exec2 旧 full vs 新 chunk 全字段对比
P2：/exec 并行隔离与并发回归
```

---

## 19. 当前结论（决策后）

```text
用户六项决策已确认。

仍需先完成的前置工作：
  修复 top_block_set 的 per-task 隔离（因为验收要求全部业务字段一致）

完成前置工作后：
  旧版本 2019-2025 full baseline（稳定、可重复）
    vs
  新版本 N=3 分段（2019-2025，3~10 组 B 策略）
  全业务字段 100% 一致
  才可作为企业级验收结论。
```

本次文档更新没有修改回测执行代码。

---

## 20. P0 完成记录：stock__inTopBlockCache per-task 隔离

### 20.1 实现改动

已修改：

```text
src/main/java/com/bebopze/tdx/quant/common/cache/BacktestCache.java
src/main/java/com/bebopze/tdx/quant/strategy/TopBlockStrategy.java
src/main/java/com/bebopze/tdx/quant/strategy/backtest/BacktestStrategy.java
```

内容：

```text
1. BacktestCache.stock__inTopBlockCache
   从 static final Cache 改为
   ThreadLocal<Cache<LocalDate, Map<String, Set<String>>>>

2. 新增 BacktestCache.resetStockInTopBlockCache()
   -> 清除当前线程/任务的主线板块业务缓存

3. BacktestStrategy.backtest(...) 开始前调用 reset
   BacktestStrategy.backtest_update(...) 开始前调用 reset
   BacktestStrategy.clearThreadLocal() 结束时调用 reset

4. TopBlockStrategy 的读写通过
   BacktestCache.stock__inTopBlockCache.get() 访问当前任务的 Cache

5. BacktestCache.clearFunCache() 只 invalidate 当前线程的
   stock__inTopBlockCache

说明：
  这是 P0 针对 stock__inTopBlockCache 的 per-task 隔离；
  其他 static cache 的全面 per-task 化属于后续 P1/P2 改造。
```

### 20.2 验证任务

修复后重新提交同一参数、2019-01-01 ~ 2025-12-31：

```text
taskId=9235
taskId=9236
```

两个任务创建时间相同，并发执行：

```text
gmt_create = 2026-12-18 05:21:14
gmt_modify = 2026-12-18 05:28:24
```

结果：

```text
taskId 9235:
  status=2
  total_return_pct=159.49
  annual_return_pct=15.20
  max_drawdown_pct=-32.45
  total_trades=23016
  total_days=1698

taskId 9236:
  同参数、同结果
```

### 20.3 全字段对比结果

对比对象：

```text
9235 / 9236：修复后并发重跑
9232：修复前旧 full 的 clean 结果
9233 / 9234：修复前旧 full 的跨任务污染结果
```

哈希（排除 id/task_id/gmt_create/gmt_modify）：

```text
bt_task:
  9232 = 9235 = 9236 = 9f71069bae729f14

bt_daily_return:
  9232 = 9235 = 9236 = f84882e090b348f8

bt_position_record:
  9232 = 9235 = 9236 = 17c8ae86dd2a6c63

bt_trade_record:
  9232 = 9235 = 9236 = 3334bdb464b08ef8
  9233 = 9234        = 9477693235cff80e
```

top_block_set：

```text
9232 / 9235 / 9236:
  top_block_set=null 行数 = 17888
  trade record hash = 3334bdb464b08ef8

9233 / 9234:
  top_block_set=null 行数 = 17188
  trade record hash = 9477693235cff80e
```

结论：

```text
修复后 9235、9236 并发重跑：
  - 所有业务字段完全一致，包括 top_block_set
  - 与修复前 clean 结果 9232 完全一致
  - 不再出现旧结果 9233/9234 的跨任务污染
```

### 20.4 结论

P0：

```text
[完成] stock__inTopBlockCache 的 per-task 隔离
[完成] 修复后 2019-2025 full 重跑
[完成] 所有业务字段可重复验证
```

### 20.5 测试

```text
新增 BacktestCacheTopBlockIsolationTest
全量测试：168 tests，0 failures，0 errors
BUILD SUCCESS
```

本次改动没有执行 chunk 分段；旧 full 模式仍可正常运行。

---

## 21. 对 top_block_set 机制的源码复核与更正

### 21.1 更正之前的表述

之前写过：

```text
任务 A put 2019-03-07 002797 ["880946-区块链"]
任务 B put 2019-03-07 002797 ["880493-软件服务"]
```

这个举例不严谨，现更正。

在同一个日期、同一个股票、同一个 `topBlockStrategyEnum`、同一个
`top1TopBlockFlag` 下，`topBlockCodeSet ∩ 该股票所属板块` 的结果是同一个集合，
不会因为 B 策略条件不同而在同一个 key 上写入不同的 topBlock 集合。

也就是说：

```text
真正的 top_block 值 = 同一 date + 同一 stock + 同一 topBlockStrategy/top1
=> 应该相同
```

### 21.2 真正的差异来源：稀疏 Cache + 50 日回溯

源码读取点：

```text
AbstractBuyStrategy.buy(...)
  -> TopBlockStrategy.inTopBlock__stockCodeSet(topBlockCodeSet, buy__topStock__codeSet,...)
     -> 只对“当日 B 候选股”写 stock__inTopBlockCache
```

读取点：

```text
BacktestStrategy.createAndSave__BUY/SELL_TradeRecord
  -> TopBlockStrategy.get__stock_topBlock__fromCache(tradeDate, stockCode)

get__stock_topBlock__fromCache:
  1. 先读 tradeDate 当天的 cache
  2. 如果没有，从 tradeDate-1 开始往前找，最多 50 个自然日
  3. 返回碰到的第一个非空结果
```

关键点：

```text
stock__inTopBlockCache 不是“每天全市场所有股票都已填好”的完整映射

它只写“当天 B 候选股”的 entry
持仓/卖出记录却可能读取任意股票
当 exact date 没有 entry 时，会回退到更早日期
```

所以：

```text
9229/9230/9232 可能只写入了部分日期的 entry
9233/9234 继承了此前任务留下的额外日期 entry
=> 同一个日期/股票，在某个任务没有 exact entry 时读到了回退值
=> 在另一个任务有 exact entry 时读到了当日值
```

### 21.3 现场样本：300033，2019-03-07

9232：

```text
2019-03-06 BUY top_block_set =
["880954-大数据","880592-互联金融","880948-人工智能"]
2019-03-07 SELL top_block_set =
["880954-大数据","880592-互联金融","880948-人工智能"]
```

9233：

```text
2019-03-06 BUY top_block_set =
["880954-大数据","880592-互联金融","880948-人工智能"]
2019-03-07 SELL top_block_set =
["880954-大数据","880916-国产软件","880493-软件服务"]
```

9232 在 2019-03-07 的卖出记录与前一天相同，符合“exact date 没有 entry -> 回退到
03-06”的路径；9233 读到的是当日 exact entry。

这证明：**差异不一定是同一 key 被写成不同值，也可能是 cache entry 是否存在 /
读取路径回退不同。**

### 21.4 对全局 static cache 的准确结论

```text
1. 同一 date + stock + topBlockStrategy 下，top_block 的“值”本身不应随 B 策略变化；
2. 但 stock__inTopBlockCache 是一个稀疏、按 B 候选写入的缓存；
3. 读取失败会回溯 50 个自然日；
4. 全局 static cache 让其他任务多写/少写 key，从而改变回退结果；
5. 所以全局共享仍然不可靠，per-task 隔离仍然必要。
```

### 21.5 额外发现（待后续决定）

`top_block_set` 目前可能是回退日期的旧 topBlock 集合，而不是该交易日的真实 topBlock：
这是因为 exact date 没有 cache entry 时直接读更早日期。

严格说这是 `top_block_set` 字段的业务语义问题：

```text
如果要求 top_block_set 必须是当日真实值：
  - 要么为持仓/卖出股票补写当日 entry
  - 要么 get__stock_topBlock__fromCache 不再回退旧日期
  - 要么用独立的当日 topBlock 查询

它不影响 B/S 决策（只影响结果展示字段），
但会影响“全部业务字段一致”的验收。
```

P0 的 per-task 隔离先解决了跨任务 entry 污染和重跑不一致问题；
是否进一步修正“回退 value 是否语义正确”需要单独决定。

---

## 22. 补充复核：同一天内并不总是“先写入再读取”

之前的解释仍不够完整，源码顺序还需要补充。

### 22.1 真实执行顺序

`BacktestStrategy.execBacktestDaily` 中：

```text
618: sellStrategyFactory.get(sellStrategyKey).rule(...)       // S 策略
638: createAndSave__SELL_TradeRecord(...)                    // 卖出 record
      -> 内部 get__stock_topBlock__fromCache(tradeDate, stockCode)
      -> 此时尚未执行当日 close B 的 B 策略

674: buyStrategyFactory.get(buyStrategyKey).rule(...)          // 收盘 B 策略
      -> AbstractBuyStrategy.buy(...)
      -> inTopBlock__stockCodeSet(...)
      -> 此时才写入当日 stock__inTopBlockCache

700: createAndSave__BUY_TradeRecord(...)                      // 买入 record
      -> 此时读取当日 topBlock
```

另外：

```text
open_B / open_S 在 close S 之前执行
它们也会读取 topBlock cache
但当日 close B 的 topBlock 写入还没执行
```

所以：

```text
同一日期内，SELL 记录（以及 open_B/open_S）
并不保证已经有当日 topBlock cache entry；
它们可能只能回退到之前日期。

当日 close B 的 B 策略先写 cache，
随后 BUY record 才能读到当日值。
```

### 22.2 对 9232 / 9233 的解释更准确了

以 300033 在 2019-03-07 为例：

```text
9232：
  当天 SELL 发生在 close B 之前
  当日 cache entry 尚未由 9232 自己写入
  -> 回退到 2019-03-06 的值

  之后 9232 当天 B 策略可能写入 2019-03-07 entry

9233：
  9232 任务已经把 2019-03-07 entry 留在全局 cache
  9233 在当日 SELL 时直接读到 exact-date entry
  -> 得到 2019-03-07 的值
```

也就是说：

```text
同一天/同一股票的真实 topBlock 值仍应相同；
但“卖出记录读取时，当日 entry 是否已经存在”不同。
```

这一点进一步证明：

```text
全局 static cache 即使 key 不带 taskId，也不一定出现“同一 key 被 PUT 不同值”；
但它会让后一个任务提前读到前一个任务当天稍后才写入的 entry，
改变 top_block_set 字段，造成跨任务结果不一致。
```

### 22.3 结论

```text
1. 不能假设“今天的所有数据已经先写好，再读”；
2. 当日 SELL 记录读取 top_block_set 时，当日 B 候选的 cache 往往还没写入；
3. 这是当前 top_block_set 既可能取 exact-date 值、也可能取 50 日回退值的原因；
4. per-task 隔离仍然是必要的：
   否则下一个任务会在 SELL 时读到上一个任务当天稍后写入的 entry；
5. 如果要把 top_block_set 定义为“当日真实值”，
   则还需要调整 BUY/S 的读写顺序或对 SELL/持仓单独计算当日 topBlock。
```

---

## 23. 再补充：S 读取的通常是“之前 B 已写入的 Cache”

需要把“同日 close S 在 close B 之前”这句话说准确：

```text
它只说明：
  当前交易日 close B 尚未写入当日 entry

不说明：
  S 读取时完全没有 Cache entry

事实上，S 的股票是持仓，之前一定有过 B 买入信号：
  它在之前某个交易日已经通过 B 策略写入 stock__inTopBlockCache
  get__stock_topBlock__fromCache 会向前回查（最多 50 个自然日）
  -> 找到之前 B 写入的 entry
```

源码注释也写明：

```text
一般只会记录 首次买入日期 [个股 当日满足 B策略时 -> 写入Cache]
（持仓阶段 -> 需要 轮询倒查）
```

所以在**单个干净任务**内：

```text
S 读取的 top_block_set：
  正常来源 = 之前 B 信号日写入的 Cache
  不是当前交易日尚未执行的 close B 写入
  超过 50 天或缓存被淘汰时可能为 null
```

这也解释了 9232 的 SELL 300033 使用 2019-03-06 的 B entry（持仓来自前一日 B）。

### 全局 static cache 的准确问题

全局 cache 下，9233 的 S 读取可能看到：

```text
9232 任务在 2019-03-07 当天稍后的 B 策略写入的 exact-date entry
```

这个 entry 对 9233 当前任务的执行顺序来说，是“**未来的 B**”：

```text
9233 的 S 在 9233 自己的 B 之前
但全局 cache 已有另一个任务的 2019-03-07 B entry
=> S 读到另一个任务未来的 B 写入值
```

所以：

```text
“S 读取的 entry 来自之前的 B”对单任务成立；
全局共享打破了“来自当前任务的之前 B”这个语义；
S 可能读到其他任务在当前日期稍后的 B 写入。
```

### 结论更新

```text
1. 单任务内：S 的 topBlock 读取来自之前的 B entry（或回退）——用户的判断正确。
2. 全局 Cache 下：S 可能读到其他任务在相同时日更晚执行的 B entry。
3. 因此 per-task 隔离仍然是必要的，原因不是“S 之前完全没有 entry”，
   而是“entry 可能来自另一个任务的时间线”。
4. 之前第 22 节的“S 时当日 B 未写入”要按此方式理解，
   不能写成 S 没有任何可读 entry。

---

## 24. P1 分段执行验证记录（2019-01-01 ~ 2025-12-31）

### 24.1 已实现

```text
BacktestStrategy.execBacktest:
  默认 chunkYears=3
  按 window 加载
  每轮结束 dispose 当前 BacktestCache
  保留 x / prevDaily / btOpenBSDTO / tradeRecord cache / stock__inTopBlockCache

InitDataServiceImpl:
  initDataWindowForTask(start,end,types,warmup,lookahead)
  loadAllStockKlineWindow:
    listByCursor 分页加载（不再 listAllKline ALL_RANGE）
  full calendar:
    dateList/dateIndexMap 使用完整交易日历（holdingDays 需要）
  stock data：
    后续窗口 warmup 800 天（覆盖停牌价格回溯 500 交易日）
  lookahead：
    非最后窗口向后多加载 30 天，保证最后一天涨停股可写次日 openB
    最后窗口不 lookahead，与 full 的 endDate 一致

BacktestCache:
  股票/行情 caches 改为实例级 per-task snapshot
  stock__inTopBlockCache 使用 ThreadLocal（任务内保留、任务结束清理）
  跨 chunk 不清理 stock__inTopBlockCache
```

### 24.2 单策略验证：taskId 9241 vs full baseline 9232

参数：

```text
startDate=2019-01-01
endDate=2025-12-31
buyConList=SSF多,月多
buyStrategyKey=Random
sellStrategyKey=A
singleStockMaxPosPct=5
```

结果：

```text
task all business fields:   相同
bt_daily_return:            1698 行完全一致
bt_position_record:         130790 行完全一致
bt_trade_record:            73311 行
  - 除了 trade_signal_desc 中 |idx-N 的数组下标外，全部业务字段一致
```

验证过程中的中间版本还暴露出并修复了：

```text
9237：cross-chunk buyDate 不在 dateIndexMap -> 使用完整交易日历
9239：边界 openB pending 丢失（StockFun 缺少 idx+1）-> 非最后窗口 lookahead
9240：末尾一天 full 数据边界差异 -> 最后窗口不 lookahead
```

### 24.3 未完成/未验证事项（不能宣称全部完成）

```text
[未完成] execBacktest__update 的 chunk 分段
[未完成] checkBacktest 的 chunk 兼容
[未完成] /exec 多组合并行内存/结果回归
[未完成] 3~10 组不同 B 策略的全字段对比
[未完成] trade_signal_desc 中 |idx-N 的 exact 一致
         （数组下标随窗口起点变化；剔除 idx 后其他所有 trade 字段一致）
[未完成] 任务级 checkpoint/幂等恢复
```

当前只能把本次结果表述为：

```text
单策略 2019-2025 的 N=3 chunk 已跑通；
除 trade_signal_desc 的 idx 元数据外，所有数值/交易/持仓结果与 full 一致；
剩余 update/check/多策略/idx 仍需处理。
```

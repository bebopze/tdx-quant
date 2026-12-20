# V1 个股回测 — N 年分段加载（复用 `/api/backtest/update`）全新方案可行性评估

| 项目 | 内容 |
|---|---|
| 日期 | 2026-12-19 |
| 范围 | V1 个股回测，`/api/backtest/exec`、`/api/backtest/exec2`、`/api/backtest/update` |
| 机器条件 | Mac，8 核 CPU，24GB 内存 |
| 当前问题 | 2017-01-01 ~ 2026-12-16 一次性加载，内存不足导致卡死 |
| 方案 | 按 N 年（默认 N=3）分段；每段加载→回测→释放→下一段；复用 update 的恢复/删除/重算/保存流程 |
| 结论 | **方向可行，但不能直接把现有 `/api/backtest/update` 当成分段引擎；当前 update 缺失的状态恢复、窗口加载、内存释放和事务/恢复能力必须先补齐** |

---

## 1. 结论摘要

### 1.1 新思路的核心判断

按 N 年分段加载数据、每段完成后释放，是解决 V1 24GB 内存问题的正确方向。

但新方案建议使用：

```text
/api/backtest/exec2 创建首段任务
  -> /api/backtest/update 更新下一段
  -> /api/backtest/update 更新再下一段
  -> 直到 endDate
```

这一路线**目前不能直接上线**。

### 1.2 为什么不能直接把 `/update` 当分段执行器

当前 `execBacktest__update` 实际只是：

```text
initData(updateStart, updateEnd)
  -> task.status=3
  -> initData(updateStart, updateEnd)
  -> delete daily/trade/position [updateStart, updateEnd]
  -> lastDaily = lastByTaskId(taskId)
  -> restoreThreadLocal__update(...)
  -> loop tradeDateIncr -> execBacktestDaily
  -> sumTotalReturn
```

它没有：

```text
1. 真正按窗口加载数据（当前 initData 仍是 listAllKline(ALL_RANGE)）
2. 自动拆分 N 年窗口
3. 恢复 prev_dailyReturnDO__cache
4. 恢复 btOpenBSDTO（跨日挂起 open-B/open-S）
5. 恢复 stock__inTopBlockCache（跨日期业务 history）
6. 恢复/重建上一段结束时完整业务状态
7. 失败回滚/幂等 checkpoint
8. 多任务之间的 per-task cache 隔离
9. 每轮结束后释放全局 InitDataServiceImpl.data 的缓存
```

所以：

```text
“用 /update 循环替代 /exec 的全量加载” = 可行方向
“现有 /update 已经可直接做到” = 不可行
```

### 1.3 推荐结论

```text
方案 A（短期可行）：
  在现有 N 年 chunk 分支里继续完善
  （已在内存中保持状态、每段窗口 loader、每段清理 cache）
  先把单策略 2019-2025 做成 100% 全字段一致，再扩 update/check。

方案 B（新方案，长期用于可恢复/可运维）：
  增强 `/api/backtest/update` 为真正的 chunk execute API：
  窗口 loader + 完整状态恢复 + 删除事务/幂等 + checkpoint + 单任务顺序调度。
```

**最终建议：不要把方案 B 当作简单替代；它是更高工程量的“可恢复分段执行架构”。**

---

## 2. 当前三个入口的完整调用链

### 2.1 `/api/backtest/exec`

```text
BacktestController.execBacktest
  -> BacktestService.execBacktest ( @Async("taskExecutor") )
     -> BuyStrategy__ConCombiner.generateCombinations(3)   // 7029 个 B 组合
     -> filterFinishTaskList(start,end,resume,batchNo,finishSet,dto)
     -> createTaskList(...)                               // LV3；生成任务列表
     -> ParallelCalcUtil.forEach(taskList, ThreadPoolType.BACKTEST)
        -> BacktestStrategy.backtest(...)
           -> execBacktest(...)
```

特点：

```text
1. /exec 是“批量组合生成”入口；
2. 并行执行多个组合任务；
3. resume 是 batch 级 finishSet，按 (batchNo, topBlock, buySet, sellSet) 过滤；
4. update 是另一条独立链路，不经过这里的 createTaskList。
```

### 2.2 `/api/backtest/exec2`

```text
BacktestController.backtest2
  -> 解析 buyConList / sellConList
  -> 如果 taskListFlag=true：3×2×6 参数扫描循环
  -> BacktestService.backtest2
     -> BacktestStrategy.backtest
        -> execBacktest
```

特点：

```text
1. 面向单个 B/S 组合；
2. resume 在 backtest2 中实际未使用；
3. taskListFlag 参数扫描与 /update 的 taskIdList 是两套入口；
4. 目前 execBacktest 是唯一的“新建 task 并执行”的入口。
```

### 2.3 `/api/backtest/update`

Controller：

```java
@GetMapping("/update")
public Result<Void> execBacktestUpdate(
    @RequestParam(required = false) Integer batchNo,
    @RequestParam(required = false, defaultValue = "-1") String taskIdList,
    @RequestParam(defaultValue = "2100-12-31") LocalDate endDate)
```

真实调用：

```text
BacktestController.execBacktestUpdate
  -> BacktestService.execBacktestUpdate ( @Async("taskExecutor") )
     -> taskIdList = str2LongList(...)
     -> checkAndGetTaskIdList(batchNo, taskIdList, startDate, endDate)
        - 校验 start<=end/start<=now
        - batchNo != null ? listIdByBatchNoAndStatus(batchNo, null) : 必须 taskIdList 非空
        - 不校验 task 是否存在、不校验目标区间连续性、不校验 task 状态
     -> ParallelCalcUtil.forEach(taskIdList, IO_INTENSIVE)
        -> BacktestStrategy.backtest_update(taskId, startDate, endDate)
           -> execBacktest__update(...)
```

### 2.4 `execBacktest__update` 完整步骤

按源码顺序：

```text
1. updateEnd = min(updateEnd, now)

2. initData(updateStart, updateEnd)
   - 注意：此时还没有从 taskDO 读取 extData / btStockType / btCompareDTO
   - 仍使用 btCompareDTO ThreadLocal 里旧的/default 值
   - 当前 initData 还使用 initDataService.initDataForTask(...)，
     不是 initDataWindowForTask(...)

3. BtTaskDO taskDO = btTaskService.getById(taskId)
   - 不存在直接 Assert
   - 设置 status=3

4. 解析 taskDO 的 buyStrategy / sellStrategy / topBlockStrategy

5. btTaskService.delBacktestDataByTaskIdAndDate(taskId, updateStart, updateEnd)
   - 删除 bt_trade_record / bt_position_record / bt_daily_return 的该日期区间

6. BtDailyReturnDO last_dailyReturnDO = btDailyReturnService.lastByTaskId(taskId)
   - 注意：发生在 DELETE 之后
   - 如果更新区间从头开始、没有剩余 daily，则 last_dailyReturnDO == null
     => 后面 getTradeDate() NPE

7. tradeDate = last_dailyReturnDO.getTradeDate()
   updateEnd = min(updateEnd, data.endTradeDate())

8. restoreThreadLocal__update(taskId, tradeDate, last_dailyReturnDO)
   - x.prevCapital / prevAvlCapital 从 lastDaily 的 BigDecimal 恢复
   - x.prev__stockCode_positionDO_Map 从 bt_position_record 恢复
   - tradeRecord___idSet__cache / tradeRecordList__cache 从 DB 全任务记录重建

9. 从 taskDO.extData 解析 BacktestCompareDTO
   - 设置 batchNo/topBlock/buy/sell/startDate=task.startDate/endDate=task.endDate
   - 此时才把 task 的配置放到 ThreadLocal btCompareDTO

10. while tradeDate < updateEnd:
      failFast(taskDO, tradeDate)
      tradeDateIncr(tradeDate)
      backupThreadLocal()
      execBacktestDaily(...)
      catch -> retryExecBacktestDaily

11. taskDO.setEndDate(updateEnd)
12. sumTotalReturn(taskDO)
    - 读取 taskId 全部 daily/trade
    - 重新计算 totalReturn/winPct/drawdown/etc
```

### 2.5 update 的关键语义

```text
update 不是“从测试范围尾部继续增量”，而是：

  先恢复 task 剩余结果
  + 删除待更新日期区间
  + 用 lastByTaskId(删除后的最后一条) 的日期作为循环起点
  + 重新生成区间内明细
  + 全量重算 task 汇总
```

所以它和 N 年 chunk 组合的前提是：

```text
上一段结束时，task 已有最后一天 daily；
下一段 updateStart = 上一段最后一天 + 1（或可连续的边界）
```

---

## 3. 新方案分步可行性判断

### 3.1 步骤 1：恢复回测任务数据

当前能恢复：

```text
x.prevCapital
x.prevAvlCapital
x.prev__stockCode_positionDO_Map
tradeRecord___idSet__cache
tradeRecordList__cache
taskDO 的 buy/sell/topBlock/extData
```

当前没有恢复：

| 缺失状态 | 当前状态 | 对结果的影响 |
|---|---|---|
| `prev_dailyReturnDO__cache` | backtest_update 开始时期为 null | `failFast` 首个 update 区间无昨日 nav；`calcDailyReturn` 不做昨日资本校验 |
| `btOpenBSDTO` | ThreadLocal 新空对象 | 前一段末日的涨停次日 open-B、跌停 open-S pending 丢失 |
| `stock__inTopBlockCache` | 任务结束/update 后 ThreadLocal 为空 | 跨段的 top_block_set 回退/持仓卖出 topBlock 历史丢失 |
| 行情实例 caches | 只保留 data 快照里的 caches，update 还要重新加载 | Cache 清理/恢复需要明确边界 |
| `x` 的完整双精度状态 | 从 last daily BigDecimal 转回 double | 可能出现浮点舍入差异 |
| `data` 窗口数据 | update 当前 initData 全量加载 | 没有真正 N 年窗口；内存未释放 |

**结论：**

```text
update 当前的“恢复”只覆盖了账户和 tradeRecord 的一部分；
对于 N 年分段，跨段业务状态并不完整，不能保证 100% 与 full 一致。
```

### 3.2 步骤 2：加载指定时间段内的全量行情 Cache

当前：

```text
execBacktest__update -> initData(updateStart, updateEnd)
  -> initDataService.initDataForTask(...)
     -> InitDataServiceImpl.initData(...)
        -> clearData
        -> loadAllStockKline -> baseStockService.listAllKline(ALL_RANGE)
        -> StockKlineLoader 先拿全历史再截取
```

问题：

```text
1. 本轮 initData 仍然先 ALL_RANGE 读取全历史，再截取 update 区间
2. update 入口还没有使用 initDataWindowForTask / listByCursor 分页窗口 loader
3. 如果 update 区间在现有 global data cache 范围内，还可能直接复用整个旧 cache
4. 所有 task 的 update 使用同一个 InitDataServiceImpl.data 工作区
5. update 末尾不会自动 clearData
```

所以：

```text
如果继续用现有 update 做 N 年分段，
内存问题仍然存在，不会因为调用 update 自动解决。
```

**必须改造：**

```text
execBacktest__update
  -> 使用 initDataWindowForTask(updateStart, updateEnd, taskTypes, warmup, lookahead)
     -> listByCursor date-window loader
     -> per-task snapshot
  -> chunk 结束 clear window data
```

### 3.3 步骤 3：删除时间段内旧回测明细数据

当前：

```text
btTaskService.delBacktestDataByTaskIdAndDate(taskId, updateStart, updateEnd)
  -> btTradeRecordService.deleteByTaskIdAndTradeDateRange
  -> btPositionRecordService.deleteByTaskIdAndTradeDateRange
  -> btDailyReturnService.deleteByTaskIdAndTradeDateRange
```

问题：

```text
1. 没有事务边界：如果 update 过程中失败，旧数据已删、新数据可能只生成一部分
2. 删除后再 lastByTaskId：首段或空任务 lastDaily=null -> NPE
3. 没有校验 updateStart 与 lastDate 的连续性；
   update 可误删更早历史数据，后续 lastDaily 可能变成更早日期
4. 没有幂等 checkpoint：失败后重试要重新跑完整段
5. 多任务并发 update 时，没有 per-task update lock；
   同一个 task 并发 update 可能互相删除/重复写入
6. 删除含最后一天时，lastDaily 变成前一段，如果 range 不衔接可能导致重复/重算
```

建议：

```text
新增 update 前置断言：
  task 存在
  task 已有历史结果（首段 seeded）
  updateStart == lastByTaskId(taskId).tradeDate + 1
  updateEnd >= updateStart
  task 不在 UPDATING
  task 行有乐观锁/任务锁

新增 update 事务/幂等：
  删除与重建在可恢复事务中
  或写入 chunk checkpoint（lastCompletedDate）
  失败时允许从 checkpoint 重放
```

### 3.4 步骤 4：更新新回测明细数据

当前流程使用 `restoreThreadLocal__update` 后按日执行。

关键问题：

```text
1. 以上“恢复不完整”的状态会直接导致新区间结果变化
2. lastDaily 的 BigDecimal 恢复 x 可能出现精度差异
3. 失去 btOpenBSDTO 会使边界日 open-B/open-S 缺失
4. 失去 stock__inTopBlockCache 会改变 top_block_set 和部分 topBlock 回退行为
5. failFast 依赖 prev_dailyReturnDO__cache；update 初始为 null
6. update 使用 `initData(updateStart, updateEnd)` 区间，
   缺 warmup（停牌回溯 500 交易日）会改变价格/持仓
7. update 里的 `btCompareDTO` 是在 `initData` 之后才从 taskDO 恢复的：
   `initData` 使用默认/旧 btStockType，可能加载错股票类型范围
   （A股默认值 1 与 1 组一样，但 ETF/其他类型会错）
```

### 3.5 步骤 5：保存回测结果

当前 `sumTotalReturn`：

```text
读取 taskId 全量 dailyReturn/tradeRecord
重新计算最大回撤、胜率、年化等
更新 task.status=2 / endDate
```

可行，但：

```text
1. 每个 chunk update 都会重算一次全量汇总，可能重复大量读取
2. 失败时 status=3 是否回滚没有保证
3. task.endDate 被设置成当前 updateEnd；
   整体请求 endDate 与每段 endDate 需要明确：是任务最终 endDate，还是当前段 endDate
4. 全量读取 10 年 daily/trade 在 update 中也要考虑内存/IO
```

---

## 4. 新方案可行性的核心结论

### 4.1 概念上可行

```text
N 年窗口 -> 释放 -> 下一个窗口
等价于多个小回测 update 拼接
```

这个思路成立，而且比“一个 for 循环里反复 initData”的朴素方案更接近现有系统设计：

```text
它复用了：
  restoreThreadLocal__update
  delBacktestDataByTaskIdAndDate
  execBacktestDaily
  sumTotalReturn
  taskId / batchNo
  task start/end
```

这有利于已有任务页面、报告和数据库结构复用。

### 4.2 但不是“现成可用”

当前 `/api/backtest/update` 不能直接作为 N 年分段执行器，原因按严重程度：

| 等级 | 问题 | 后果 |
|---|---|---|
| 致命 | update 仍调用 full initData（ALL_RANGE） | 内存优化失效，仍可能 OOM |
| 致命 | 删除后再 `lastByTaskId`；首段/空任务 null | NPE，不能作为首段入口 |
| 致命 | update 不恢复 prevDaily/btOpenBSDTO/stock__inTopBlockCache | 跨段结果 != full |
| 高 | update 只恢复了 x/tradeRecord 的一部分，x 来自 BigDecimal | 精度/交易差异 |
| 高 | update 初始化 data 在 taskDO 读取之前 | btStockType 可能用错 |
| 高 | update 区间没有 warmup/lookahead | 停牌价、跨段涨停 openB 不一致 |
| 高 | 删除无事务/幂等 | 失败后数据缺失、重试重复 |
| 高 | update 是 @Async + ParallelCalcUtil | 不能直接按顺序串联 chunk，必须等待/编排 |
| 中 | update 不清理 global data / cache | chunk 结束后内存不释放 |
| 中 | checkBacktest 仍 initData 全量 | check 也会 OOM |

### 4.3 能 100% 一致吗

```text
设计上：可以。
条件：必须恢复所有 V1 连续状态、使用相同窗口数据、相同 warmup/lookahead、
      保持 task.startDate/failFast 起点、最终 sum 一次。
```

但以当前 update 代码直接循环调用：

```text
不可以声称 100% 一致。
```

当前实测已经看到：

```text
N=3 内存 chunk（execBacktest 内部循环）：
  9232 full vs 9241 chunk
  bt_task 全部业务字段相同
  bt_daily_return 1698 行完全相同
  bt_position_record 130790 行完全相同
  bt_trade_record：
    除 trade_signal_desc 的 |idx-N 本地数组下标外，
    其余全部字段完全相同
```

注意：这个实测是用 `execBacktest` 内部 chunk 路径，不是 `/api/backtest/update` 路径。
update 路径的缺失状态（openBS/prevDaily/topBlockCache）尚未被证明可用。

---

## 5. 建议的新方案架构

### 5.1 方案 B：增强 update 为正式 chunk API

目标接口保持现有：

```text
GET /api/backtest/update
  batchNo / taskIdList / startDate / endDate
```

内部改为：

```text
1. 任务锁：
   taskId -> lock；同 task 不允许并发 update
2. 前置校验：
   task 存在
   task.status 允许
   updateStart == last_completed_trade_date + 1
   updateEnd >= updateStart
   data 窗口存在 / 可构建
3. 窗口加载：
   initDataWindowForTask(updateStart, updateEnd, taskStockTypes, warmup, lookahead)
   per-task snapshot
4. 完整状态恢复：
   x / prevDaily / tradeRecord / btOpenBSDTO / stock__inTopBlockCache
5. 删除旧区间：
   start/end 的 daily/trade/position
   建议在同一事务/幂等保护下
6. 逐日执行：
   使用完整日期地图、warmup
7. 保存：
   sumTotalReturn
   task.status=2, task.endDate=segmentEnd
   checkpoint = lastCompletedDate
8. 释放：
   clear window data / caches
   （业务状态已在新 chunk 所需范围内保留/持久化）
```

### 5.2 完整状态保存/恢复建议

当前 `restoreThreadLocal__update` 只恢复：

```text
x.prevCapital
x.prevAvlCapital
x.prev__stockCode_positionDO_Map
tradeRecord___idSet__cache
tradeRecordList__cache
```

为 100% 一致性，需要增加：

```text
prev_dailyReturnDO__cache <- 从 last_daily_return 恢复
btOpenBSDTO              <- 从 checkpoint 或倒推前一日 pending
stock__inTopBlockCache   <- 从 checkpoint 保存/恢复最近 50 天业务 history
x 全部 double 字段       <- 从 checkpoint 保存精确 raw state，而不是只从 DB 恢复
data dateIndexMap/dateList <- 使用完整交易日历
```

建议 checkpoint 内容：

```text
task_id
last_completed_trade_date
prevCapital / prevAvlCapital（double 原始值）
prevDaily: nav/capital/avlCapital
prevPositions: 最新持仓 map
btOpenBSDTO: next_date + openB/openS sets + info maps
stock__inTopBlockCache: 最近 50 天 entries 的集合
state_hash
updated_at
```

但 checkpoint 也需注意：

```text
1. 业务缓存不能按“行情 cache”清除，否则 100% 不一致
2. checkpoint 写入是否包含全部 caches 要严格定义
3. checkpoint 与删除区间/写入结果必须原子或可幂等重建
```

### 5.3 首段 seed 问题

`/update` 不能用于第一段（删除后没有 lastDaily）：

```text
需要：
  1. /exec2 创建首段任务（建议只跑第一 N 年）
     或
  2. 新增 /api/backtest/exec2/seed 创建 task 并在首段执行
     或
  3. 在 update 内检测 lastDaily==null 时拒绝并提示先 seed
```

推荐：

```text
/exec2 首段任务（或新建 chunk job）完整执行第一段
后续每段调用 /update
```

### 5.4 chunk 编排

不能依赖客户端手动调用 update 的安全性：

```text
新增后端 ChunkJob / ChunkOrchestrator：
  while cursor < finalEnd:
      chunkEnd = min(cursor + N years - 1, finalEnd)
      await update(taskId, cursor, chunkEnd)
      verify lastCompletedDate == chunkEnd(trading days)
      cursor = nextTradingDate
      clear data
```

注意：

```text
update 当前是 @Async + ParallelCalcUtil：
  需要新增等待/任务状态查询；
  不能并发发两个 update 给同一个 task；
  batchNo 批量 update 任务必须串行或按 task 锁。
```

---

## 6. 与既有“内存 chunk 方案”的对比

| 维度 | execBacktest 内部 chunk（已有） | update 分段（新方案） |
|---|---|---|
| 状态连续性 | 内存保留，已验证能匹配多数业务字段 | 依赖 DB 恢复，缺 prevDaily/openBS/topBlockCache |
| 内存释放 | 可每段清 data/cache | 需改造 update 的 initData 并显式 clear |
| 可恢复性 | 任务内状态丢，需 checkpoint | 天然依赖 task/daily，更适合断点续跑 |
| 失败影响 | 整个 task 开始/失败需重试 | update 先删除区间，失败会丢旧数据 |
| 与原 API | /exec2 自动 chunk | /update 本来独立 | 
| 100% 一致性 | 单策略 2019-2025 除 signal_desc idx 外一致 | 尚未证明，存在多个明确缺口 |
| 适合短期 | 是 | 否，先增强 update |
| 适合企业运维 | 需补 checkpoint | 是，但需事务/锁/恢复 |

---

## 7. 验证方案（新方案专用）

### 7.1 基线

```text
full baseline：
  2019-01-01 ~ 2025-12-31
  taskId=9232（旧 full）
  taskId=9241（新的 N=3 in-memory chunk，已验证大部分字段一致）
```

### 7.2 update 分段测试

为了验证 update 方案，必须新建：

```text
seed task：
  /exec2 只跑 2019-01-01 ~ 2021-12-31
  后续 update:
    2022-01-01 ~ 2024-12-31
    2025-01-01 ~ 2025-12-31
```

不能复用 9232 full task 作为 update seed（否则一开始已有全量数据，不验证内存释放和跨段状态）。

### 7.3 每段必须断言

```text
1. updateStart == lastDaily.date + 1 trading day
2. update 后 task.endDate = chunkEnd
3. daily/trade/position 区间行数正确
4. 无重复行、无缺失日期
5. sumTotalReturn 汇总 == full baseline
6. 以下状态逐段 hash：
   x.prevCapital/prevAvlCapital
   x.prevDaily
   x.positions
   btOpenBSDTO
   stock__inTopBlockCache 最近 50 天
7. update 与 full 比较：
   task / daily / trade / position 全 business fields
   除 id/task_id/gmt_create/gmt_modify
```

### 7.4 失败注入

```text
在第 2 段删除后/写入中途抛异常：
  status 不应错误标为2
  旧数据不能被永久破坏（或可从 checkpoint 恢复）
  重试不能重复插入
  latest completed date 明确
```

### 7.5 并发

```text
同一 task 两个 update 并发 -> 必须被锁拒绝
batchNo 多 task update -> 每个 task 独立状态，不能共享 data cache
```

---

## 8. 风险登记

| 风险 | 等级 | 缓解 |
|---|---:|---|
| initData 继续 ALL_RANGE | 致命 | update 改 initDataWindowForTask |
| 删除后 lastDaily null | 致命 | seed 检查/拒绝首段 update |
| prevDaily 未恢复 | 高 | checkpoint / last daily 恢复 |
| btOpenBSDTO 未恢复 | 高 | checkpoint 保存 pending |
| stock__inTopBlockCache 未恢复 | 高 | 持久化最近 50 天业务 cache 或任务内保持 |
| BigDecimal 回填精度 | 高 | 保存 raw double checkpoint |
| update 删除无事务 | 高 | 事务/幂等/checkpoint |
| multiple update 并发 | 高 | task lock / 顺序 orchestrator |
| btStockType 初始化顺序错误 | 中高 | 先读 task/extData 再 initData |
| data cache 不释放 | 中 | 每段 clearData / clearFunCache / snapshot release |
| checkBacktest 全量 | 中 | 同样使用 window loader |
| signal_desc idx 不同 | 中 | display metadata 与业务字段分离；或保存 baseline idx offset |

---

## 9. 实施优先级与工作量

### P0（必须先做）

```text
1. update 入口读取 task/extData 后再加载数据
2. update 改 initDataWindowForTask（cursor 分页 + warmup/lookahead）
3. 删除后 lastDaily 安全处理；首段 seed 检查
4. restore prevDaily/btOpenBSDTO/stock__inTopBlockCache
5. per-task lock + 顺序 orchestrator
```

### P1

```text
6. task checkpoint 表（raw x/prevDaily/openBS/topBlockCache）
7. update 区间事务/幂等删除重建
8. checkBacktest 分段/兼容
9. task.endDate/ status 状态机
```

### P2

```text
10. 3~10 策略全字段回归
11. /exec 多任务并发回归
12. 内存/GC/中断恢复压测
13. trade_signal_desc idx 一致化（如果需要严格全字段）
```

估算：

```text
仅单任务 update 分段改造：约 6~10 人日
多任务并行 + checkpoint/恢复 + 全量回归：约 15~20 人日以上
```

---

## 10. 最终建议

```text
新思路可行，且很适合作为“可恢复的分段任务”长期架构。
但它不是直接调用现有 /api/backtest/update 就能实现。

当前最合理的落地顺序：
1. 继续使用已经验证的 in-memory chunk（execBacktest 内部）
   完成单策略 2019-2025 的剩余差异和 3~10 策略回归；
2. 同时按本报告补齐 update 的状态恢复/窗口 loader/删除事务；
3. 两者统一到一个 ChunkOrchestrator；
4. 最后再对外提供“按 N 年自动 update”的正式接口。
```

### 最终判定

```text
方向：可行
现有 update 直接复用：不可行
完整企业级方案：需要改造后才能成立
100% 一致：设计上可达成；当前 update 尚未满足条件
```

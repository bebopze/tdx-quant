# V1 /api/backtest/exec2 内存问题与 V2/V3 替换可行性评估

| 项    | 内容                                              |
|------|-------------------------------------------------|
| 日期   | 2026-12-17                                      |
| 目标接口 | `POST /api/backtest/exec2`                      |
| 目标范围 | `2017-01-01 ~ 2026-12-16`                       |
| 问题   | V1 内存加载模式在长区间下卡死                                |
| 结论   | 现有 V2/V3 API **不能**直接 100% 替代；可新增兼容层，但需移植 V1 语义 |

---

## 1. 结论

### 1.1 V1 为什么内存不够

V1 `BacktestStrategy` 的 `initData`：

```text
initDataService.initData(startDate, endDate, ...)
  -> BacktestCache
     - stock__dateCloseMap
     - stock__dateOpenMap
     - block__dateCloseMap
     - 全量股票对象
     - 指标/信号缓存
```

会把整个回测区间（2017~2026，约 10 年、5000+ 标的）的行情和指标结构加载进 JVM；
并且 V1 每个任务还会使用多组 cache/ThreadLocal。长区间下内存占用过大，
表现为 GC 卡死、系统无响应。

V2/V3 使用的是：

```text
data/v2/<datasetKey>/ 二进制日快照数据集
```

V2/V3 引擎按日读取、按需计算，不构建 V1 那种全量 `BacktestCache`，这是正确的
内存优化方向。

### 1.2 现有 V2/V3 API 不能直接 100% 替换 V1 exec2

原因：

```text
1. URL、参数形态、响应类型不同
2. V2 只支持 22 个 V1 条件，V1 请求中的部分条件不支持
3. V2/V3 的卖出策略是固定引擎规则，V1 sellStrategyKey / sellConSet 不能原样映射
4. V1 buyStrategyKey = Random 是 BuyStrategyFactory 策略选择
5. V1 taskListFlag 参数扫描逻辑在 V2/V3 不存在
6. V1 resume/batchNo/任务展示语义不同
7. V1 任务 extData 无 engineVersion，V2 列表默认不显示
8. V3 Job 是全量 14.7m 组合扫描，不是单组合任务
9. 2026-12-16 的数据集当前未构建
```

### 1.3 新写兼容版本：可以，但分两层

```text
外部契约层：可以做到 100% 相同
  同一个 URL/同样的 query/body
  同样的 Result<Void> 立即响应
  同样的异步执行形态

内部结果层：不能直接保证 100%
  需要移植 V1 B策略/S策略/参数语义，
  并用历史 V1 任务做逐项结果回归
```

推荐新增：

```text
POST /api/backtest/v3/exec2
```

或保留原 URL，让原 `/api/backtest/exec2` 变成兼容门面。
内部委托 V3 二进制数据集 + 单组合 V3 引擎，而不是 V1 内存引擎。

---

## 2. V1 请求/响应契约

V1 当前：

```http
POST /api/backtest/exec2
  ?topBlockStrategyEnum=LV3
  &buyConList=...
  &sellConList=...
  &startDate=2017-01-01
  &endDate=2026-12-16
  &resume=true
  &batchNo=0
```

Body：

```json
{
  "btStockType": "1",
  "buyStrategyKey": "Random",
  "sellStrategyKey": "A",
  "scoreSortN": 100,
  "singleStockMaxPosPct": 20,
  "singleStockMinBuyPosPct": 0,
  "singleStockMaxBuyAvlPct": 100,
  "ztFlag": null,
  "marketPosLimitFlag": true,
  "failFastFlag": false,
  "checkTradeFlag": false,
  "top1TopBlockFlag": false,
  "taskListFlag": false
}
```

响应（立即返回）：

```json
{
  "code": 200,
  "data": null,
  "msg": "success",
  "success": true
}
```

然后异步执行回测，创建 `bt_task` 和明细数据。

---

## 3. 现有 V2/V3 API 对比

### 3.1 V2 `/api/backtest/v2/task/create`

接口：

```http
POST /api/backtest/v2/task/create
Content-Type: application/json

{
  "startDate": "...",
  "endDate": "...",
  "buyConSet": ["..."],
  "sellConSet": ["..."],
  ...
}
```

响应：

```text
Result<BtV2JobDTO>
data:
  id
  jobNo
  taskName
  status
  phase
  progress
  datasetKey
  totalCombos
  processedCombos
  batchNo
  ...
```

与 V1 不一致：

```text
参数形态：JSON body 而不是 V1 query + body
响应：返回 Job DTO 而不是 Result<Void>
resume：V2 无 V1 等价语义
taskListFlag：V2 无参数扫描循环
执行模型：V2 Job -> 异步创建/扫描任务
```

### 3.2 V2 条件支持不足

V2 runner 使用：

```text
BtV2ComboMasks.of(...)
  -> BtV2Cond.KEY_TO_BIT
```

`BtV2Cond` 只有 22 个 key，例如：

```text
C_SSF_偏离率<5
C_MA20_偏离率<5
C_MA60_偏离率<5
SSF多
MA200多
N60日新高
```

V1 请求中的：

```text
C_MA5_偏离率<3
上SSF
MA120多
```

不在 V2 的 22 个条件中。

如果把这些条件交给 V2 create：

```text
BtV2ComboMasks.of 抛：
v2 不支持以下 B 策略条件...
```

V2 Job 可能先返回 Job DTO，随后异步失败。

V2 另有 `BtV2CondV2`（55/58 个条件）和 `useCondV2` 配置，
但 V2 JobRunner 当前配置：

```text
c.useCondV2 = false
```

所以 V2 现有接口不会走 58 条件引擎。

### 3.3 V2 的 S 策略

V1：

```text
sellStrategyKey = A/B/C...
sellConSet = 个股S,板块S,主线S
```

V2：

```text
BtV2SellRule 是固定卖出规则
sellConSet 仅作为任务元数据写入 bt_task
BtV2JobRunner.config 不根据 sellStrategyKey/sellConSet 切换卖出逻辑
```

不能保证任意 V1 sellStrategyKey / sellConSet 等价。

### 3.4 V2/BuyStrategyKey

V1：

```text
buyStrategyKey=Random
```

会走：

```text
BuyStrategyFactory.get("Random").rule(...)
```

V2：

```text
buyStrategyKey 仅作为元数据/创建参数
BtV2JobRunner 通过 buyConSet 掩码运行
```

没有 `Random` 策略选择语义。

### 3.5 V3 `/api/backtest/v3/job`

V3 是：

```text
14,695,199 组合的全量扫描
```

响应也是 Job DTO，不是 V1 Result<Void>。

虽然 V3 的 `BtV2CondV2` 支持 58 个条件，包含 V1 当前请求的条件，
但现有 V3 API 不能指定：

```text
一个任意 B 条件集合
一个 V1 S 策略
V1 参数扫描
V1 任务响应
```

V3 Job 还会固定扫描整个组合空间，不适合作为 V1 单任务替代。

### 3.6 数据集前提

V2/V3 运行前要求：

```text
data/v2/<datasetKey>/
  meta.bin
  gates.bin
```

当前请求：

```text
startDate=2017-01-01
endDate=2026-12-16
```

V2 dataset plan 返回：

```text
requestedKey=2017-01-01_2026-12-16_t1-2_v2
exists=false
gates=false
```

也就是说 V2/V3 当前没有 2026-12-16 的数据集，必须先构建数据集和 gates。

---

## 4. 现有 API 是否能 100% 替代？

**不能。**

| 维度             | V1 exec2                   | V2 task/create                 | V3 job                 |
|----------------|----------------------------|--------------------------------|------------------------|
| URL            | `/api/backtest/exec2`      | `/api/backtest/v2/task/create` | `/api/backtest/v3/job` |
| 参数形态           | query + body               | JSON body                      | JSON body              |
| 响应             | `Result<Void>`             | `Result<BtV2JobDTO>`           | `Result<BtV3JobDTO>`   |
| 单组合            | 可                          | 支持但条件仅 22                      | 不支持指定单组合               |
| 任意 B 条件        | 支持 V1 条件集                  | 仅 22                           | 58 但只能全量扫描             |
| S 策略           | sellStrategyKey/sellConSet | 固定规则                           | 固定规则                   |
| BuyStrategyKey | 策略工厂选择                     | 无 Random 语义                    | 无                      |
| taskListFlag   | 36 组参数扫描                   | 未实现                            | 无                      |
| resume/batchNo | V1 task batch              | Job batch                      | V3 job 分块恢复            |
| 内存             | V1 全量行情 Cache，长区间溢出        | 二进制数据集                         | 二进制数据集                 |

---

## 5. 新兼容版本的可行方案

### 方案 A：外部兼容门面（推荐）

新增：

```text
POST /api/backtest/v3/exec2
```

或：

```text
保留 /api/backtest/exec2 作为兼容门面
```

请求/响应保持 V1：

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
  Result<Void>
```

内部：

```text
1. 解析 buyConList / sellConList
2. 转换成 V3Condition mask
3. 使用 data/v2 二进制数据集
4. 用 V3 engine 跑单个组合
5. 写入 bt_task + daily/trade/position
6. 异步返回 Result<Void>
```

优点：

```text
外部调用方无需修改
不再使用 V1 BacktestCache 全量行情
内存恢复可控
2017-2026 可运行
```

但需要补：

```text
- 58 条件到 V3 mask 的映射
- sellStrategyKey A / sellConSet 默认规则映射
- buyStrategyKey Random 等价语义
- taskListFlag 参数扫描
- resume/batchNo 语义
- V1 任务展示/列表归属
- 与 V1 历史结果的逐项回归
```

### 方案 B：直接改 V2 create

不推荐。原因：

```text
V2 响应、参数、条件集、卖出规则、任务模型都和 V1 不完全一致
```

### 方案 C：改 V3 job

不推荐。原因：

```text
V3 是全量组合扫描，无法作为单组合 exec2 的等价接口
```

### 方案 D：继续用 V1 但换数据层

理论可行：

```text
保留 V1 BacktestStrategy / BuyStrategyFactory / SellStrategyFactory
把 V1 BacktestCache 全量行情改成二进制数据集/分块读取
```

优点：

```text
V1 策略逻辑和响应 100% 保持
```

缺点：

```text
改造 V1 数据访问层较大
V1 指标计算和缓存依赖强
```

如果“结果 100% 相同”优先级高于“复用 V2/V3 引擎”，方案 D 反而更可控。

---

## 6. 当前请求的差异清单

请求中的参数与 V2/V3 的现状：

| V1 参数                    | V2 现状                           | V3 现状            |
|--------------------------|---------------------------------|------------------|
| topBlockStrategyEnum=LV3 | 数据集 gates 固定 LV3 主线，可覆盖当前请求     | V3 数据集同样固定       |
| buyConList 6 个条件         | 部分条件不在 BtV2Cond 22              | BtV2CondV2 58 支持 |
| sellConList=个股S,板块S,主线S  | sellConSet 只写元数据，规则固定           | 固定卖出规则           |
| buyStrategyKey=Random    | 无 Random 策略选择                   | 无                |
| sellStrategyKey=A        | 无策略选择                           | 无                |
| ztFlag=null              | V2 配置支持                         | V3 配置支持          |
| marketPosLimitFlag=true  | V2 支持                           | V3 支持            |
| failFastFlag=false       | V2 支持                           | V3 支持            |
| checkTradeFlag=false     | V2 未实现                          | V3 未实现           |
| top1TopBlockFlag=false   | V2 dataset gates 固定 top1=false  | 同                |
| strategyPosRatio=1.0     | V2 runner 未映射                   | V3 未映射           |
| C_SSF_偏离率=5.0            | V2 runner 未映射                   | V3 条件目录固定 `<3`   |
| taskListFlag=false       | 当前未触发                           | 无                |
| resume=true              | V1 backtest2 当前实际未使用；V2 job 无等价 | V3 job 分块恢复      |
| batchNo=0                | V2 job batch 语义                 | V3 job ID        |

---

## 7. 结论与建议

```text
1. V1 exec2 内存问题真实存在，不能继续用 V1 全量行情 Cache 跑 2017~2026。
2. 现有 V2/V3 接口不能直接 100% 替代 V1 exec2。
3. 可以新写 V2/V3 兼容版本，但必须做外部契约兼容层 + 内部语义移植。
4. 推荐先做最小可用兼容层：
   - 保留 /api/backtest/exec2 的参数和 Result<Void> 响应
   - 内部改用 V3 二进制数据集 + 单组合引擎
   - 先支持 LV3 + 当前 B 条件 + 默认 S 策略 + failFast/marketPosLimit 等已验证参数
   - 对不支持参数显式拒绝，不能静默忽略
5. 要做到 100% 结果一致，必须逐个对照 V1 历史任务做回归：
   - 交易日期
   - 交易记录/持仓记录/每日收益
   - 总收益、年化、回撤、胜率、盈亏比
```

## 8. 建议的下阶段任务

```text
Step 1:
  构建 2017-01-01 ~ 2026-12-16 的 V2/V3 数据集与 gates

Step 2:
  实现 V3 单组合执行器（指定 B mask，不扫 14.7m）

Step 3:
  实现 /api/backtest/exec2 兼容门面，保持 V1 query/body/response

Step 4:
  用同一个条件在 2017~2020 等区间对比：
    V1 旧任务 vs V3 单组合兼容任务
  对比每日收益、交易、持仓、汇总指标

Step 5:
  补齐 taskListFlag / sellStrategyKey / buyStrategyKey / resume/batchNo

Step 6:
  将原 V1 执行路径切换为兼容门面，保留 V1 入口
```

本次只输出可行性评估，没有修改 V1/V2/V3 回测执行代码。

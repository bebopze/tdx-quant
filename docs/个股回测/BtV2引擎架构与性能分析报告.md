# 回测 V2 引擎架构、控制器实现与内存/性能优化报告

| 项    | 内容                                                |
|------|---------------------------------------------------|
| 文档版本 | v1.0                                              |
| 日期   | 2026-12-14                                        |
| 适用范围 | `com.bebopze.tdx.quant.backtest.v2`               |
| 入口   | `/api/backtest/v2/*`                              |
| 代码基线 | `src/main/java/com/bebopze/tdx/quant/backtest/v2` |
| 报告性质 | 架构分析 + 代码走查 + 实测数据 + 设计测算                         |

> 本文把“代码事实”“实测数据”“设计估算”分开标注，避免把目标值当成已验证结果。

---

## 0. 执行摘要

`backtest.v2` 的核心目标不是重写策略，而是解决 V1 在 **10 年全市场 × 867 组合** 场景下的两类问题：

1. **内存爆炸**
   V1 同时常驻 DTO、列数组、日期 Map、板块对象，设计分析测算稳态约 **25.8 GB**。
2. **计算极慢**
   867 个组合重复做“全市场逐日扫描 + 反射 + HashMap 分配”，估算 **122 亿 cell**，实跑 20 小时起步。

V2 的总体思路：

```text
一次性把行情压成定长数据块
→ 一次性预计算门禁
→ 每个交易日只算一次条件位图
→ 867 个组合用 long mask 共享这份位图
→ 867 个虚拟账户在同一天循环中推进
→ 只对 TOP N 组合重放并落库明细
```

核心收益来自：

```text
数据读取次数：867 次 → 1 次
JSON 解析：867 次 → 1 次
条件求值：867 × 全市场 → 1 × 全市场 + 867 × 位与
DTO/Map/反射：有 → 无
明细落库：867 份 → TOP N 份
```

---

## 1. 背景：V1 为什么内存爆炸

### 1.1 V1 的对象结构

V1 对每只股票同时保留：

```text
List<KlineDTO>
List<ExtDataDTO>
KlineArrDTO
ExtDataArrDTO
stock__dateCloseMap
stock__dateOpenMap
KlineArrDTO.dateCloseMap
StockFun.dateIndexMap
```

同一份收盘价存在 4 套副本，113 个 ext 字段存在 2 套副本。

### 1.2 设计分析给出的量级

在 5,859 只 A+ETF、2,400 个交易日下：

| 阶段           |       常驻堆 |
|--------------|----------:|
| 仅 `initData` | 约 13.4 GB |
| 首日全市场扫描后     | 约 25.8 GB |
| 加板块对象        | 约 27.6 GB |
| 加 ZGC 工作集    |   约 33 GB |

本机 24 GB 物理内存、`-Xmx22g`，因此表现为：

```text
不抛 OOM
但持续 Full GC / ZGC 停顿
CPU 100%
整机卡死
```

### 1.3 V1 的热循环成本

每个“股票-日-组合”：

```java
Map<String, Boolean> conMap = conMap(...);
boolean hit = BuyStrategy__ConCombiner.calcCon(buySet, conMap);
```

其中：

- `conMap` 每次约 50 KB 临时对象；
- 反射读取 `ExtDataDTO` 字段；
- 多个 HashMap；
- 867 个组合重复执行。

设计分析估算：

```text
867 × 2,400 × 5,859 ≈ 122 亿 cell
```

这就是 V2 必须解决的结构性成本。

---

## 2. V2 设计目标与边界

### 2.1 目标

| 目标          | 设计值                       |
|-------------|---------------------------|
| 10 年全市场堆内常驻 | 远低于 V1；目标 ≤ 1.5 GB        |
| 单次 867 组合扫描 | 分钟级                       |
| 数据构建        | 一次构建，多次复用                 |
| 落库          | 全部组合写 `bt_task`，TOP N 写明细 |
| 兼容          | 不修改 V1 类；新旧接口并存           |
| 可对账         | v1 语义引擎可输出逐日 NAV/成交       |

### 2.2 非目标

V2 当前**不是**：

- 分布式回测；
- GPU 加速；
- 全组合并行；
- 完整替代 V1 所有边界语义；
- 自动保证与 V1 完全一致。

尤其 `/exec/sweep` 使用的是简化引擎，不能直接用于 V1 对账。

---

## 3. 总体架构

```text
┌──────────────────────────────────────────────────────────────┐
│ 数据层 dataset                                               │
│  BtV2DatasetBuilder → chunk-*.zst + meta.bin                │
│  BtV2GateBuilder   → gates.bin                              │
└───────────────────────────┬──────────────────────────────────┘
                            │
┌───────────────────────────▼──────────────────────────────────┐
│ 求值层 eval                                                  │
│  BtV2Evaluator：每股票每日一个 long 条件位图                  │
│  BtV2ComboMasks：867 个组合 → long mask                      │
│  BtV2CondV2：动态 55 买 / 35 卖条件                          │
└───────────────────────────┬──────────────────────────────────┘
                            │
┌───────────────────────────▼──────────────────────────────────┐
│ 引擎层 engine                                                │
│  BtV2SweepEngine：简化规则，快                           │
│  BtV2V1Engine：门禁 + 完整卖出 + 等比减仓 + 对账           │
└───────────────────────────┬──────────────────────────────────┘
                            │
┌───────────────────────────▼──────────────────────────────────┐
│ 落库层 persist / 查询层 analysis                            │
│  bt_task / bt_daily_return / 分片 trade / 分片 position      │
│  列式 series + 单日分片查询 + 分页成交                       │
└──────────────────────────────────────────────────────────────┘
```

---

## 4. 包结构与类职责

### 4.1 `dataset` 数据平面

| 类                    | 职责                            |
|----------------------|-------------------------------|
| `BtV2Schema`         | 版本、424B 定长记录、字段偏移、布尔位、块天数     |
| `BtV2Codec`          | 手写 CSV → ByteBuffer，无反射、无 DTO |
| `BtV2Calendar`       | 交易日数组、二分查找、floor              |
| `BtV2Universe`       | 股票稠密下标、代码索引、类型索引              |
| `BtV2DatasetBuilder` | 分页读取源表，流式构建数据集                |
| `BtV2Dataset`        | 数据集只读入口、meta、日历、股票域           |
| `BtV2ChunkStore`     | 按天读块、zstd 解压、LRU 缓存           |
| `BtV2DaySnapshot`    | 单日全市场截面数组                     |
| `BtV2Gates`          | 预计算门禁数据结构                     |
| `BtV2GateBuilder`    | 从板块/榜单/大盘数据构建门禁               |
| `BtV2GateLoader`     | 纯 JDBC 门禁数据加载                 |

### 4.2 `eval` 求值层

| 类                 | 职责                            |
|-------------------|-------------------------------|
| `BtV2Cond`        | V1 22 个原子条件位编号                |
| `BtV2Evaluator`   | 每股票每日计算 V1 条件位图               |
| `BtV2CondV2`      | 动态 B/S 条件注册表（55 买 / 35 卖市场条件） |
| `BtV2ComboMasks`  | 复用 V1 组合器，867 个组合 → long mask |
| `BtV2ComboCodec`  | 混合进制组合编码、随机采样、数量计算            |
| `BtV2SupportScan` | 条件/组合支持度扫描，独立分析工具             |

### 4.3 `engine` 引擎层

| 类                      | 职责                         |
|------------------------|----------------------------|
| `BtV2EngineConfig`     | 初始资金、持仓上限、费用、兼容口径、failFast |
| `BtV2SweepEngine`      | 简化卖出规则，867 组合一次扫描          |
| `BtV2V1Engine`         | v1 语义：门禁、卖出、减仓、信号冲突、涨停次日开盘 |
| `BtV2SellRule`         | 卖出规则                       |
| `BtV2Recorder`         | 引擎事件接口                     |
| `BtV2EngineController` | 数据集/门禁/扫描/落库 HTTP 入口       |

### 4.4 `persist` 落库层

| 类                     | 职责                             |
|-----------------------|--------------------------------|
| `BtV2PersistService`  | 先 sweep，再写全部 task，再重放 TOP N 明细 |
| `BtV2PersistRecorder` | 单组合事件 → `bt_*` 实体              |
| `BtV2ResultPersister` | 纯 JDBC 批量写入、分片表名               |
| `BtV2DbController`    | 批次/分片体量只读查询                    |

### 4.5 `analysis` 查询层

| 类                        | 职责                                  |
|--------------------------|-------------------------------------|
| `BtV2AnalysisController` | summary/series/day/trades/top-count |
| `BtV2AnalysisService`    | 标量汇总、列数组、单日分片、分页                    |
| `BtV2AnalysisDTO`        | 列式序列、单日明细、分页 DTO                    |

### 4.6 `tool`

`BtV2DatasetCli`：

```text
--cmd=build
--cmd=gates
--cmd=sweep
--cmd=support
--cmd=persist
--cmd=parity
```

---

## 5. 数据集设计

### 5.1 定长记录

`BtV2Schema`：

```text
VERSION       = 2
RECORD_BYTES  = 424
CHUNK_DAYS    = 64
```

记录只保留回测读取的列：

- K 线：open/high/low/close/amount/changePct
- ext 数值：MA/SSF/RPS/涨幅/偏离率
- ext 整数：支撑线、klineType
- ext 布尔：压进一个 `long` 位图

不再保留 DTO、Map、列数组对象。

### 5.2 物理布局

目录：

```text
data/v2/{start}_{end}_t{types}_v{schemaVersion}/
├── meta.bin
├── chunk-000.zst
├── chunk-001.zst
└── ...
```

每个 chunk 覆盖 64 个交易日，内部按：

```text
[股票序 × 块内天序] × 424B
```

组织。

因此严格说：

```text
物理：chunk 内 stock-major
逻辑：读取时按 day 转成全市场截面
```

不是“整个 10 年按天连续平铺”。

### 5.3 日期与股票域

- 交易日历来自 `base_block.code=880515` 的 K 线日期。
- 股票按 `id` 升序分页读取，形成稠密 ordinal。
- `meta.bin` 保存日历、股票 id/code/name/type、构建日期、schema 版本。

### 5.4 当前实测规模

当前已有数据集：

```text
目录：data/v2/2017-01-01_2026-11-25_t1-2_v2
stocks      = 5,859
days        = 2,400
recordBytes = 424
chunkDays   = 64
压缩后磁盘  = 约 2.27 GB
单块原始    = 151.6 MiB
3 块缓存    = 454.9 MiB
```

原始记录总量：

```text
5,859 × 2,400 × 424 ≈ 5.55 GiB
```

zstd 压缩后约 2.27 GB。

> `BtV2ChunkStore` 注释仍写着“272B / 102MB / 1.5MB”，是旧 schema 的数据；实际按 424B、约 152MB、约 3MB 快照理解。实际实现也*
*不是 mmap**，而是把 zstd 块解压到堆内 LRU 缓存（最多 3 块）；设计稿中的 mmap 目标没有落地。

---

## 6. 条件与组合求值

### 6.1 V1 条件位

`BtV2Evaluator.eval` 每日对每只股票计算：

```text
MA20多、百日新高、N60日新高、月多、均线预萌出、
小均线多头、大均线多头、RPS红、XZZB、SSF多、
C_SSF_偏离率<5、C_MA20_偏离率<5、C_MA60_偏离率<5、
中期涨幅<35/50/100、MA200多
```

结果写入：

```java
long[] bits
```

后续所有组合共享该位图。

### 6.2 组合掩码

`BtV2ComboMasks.all(3)`：

```text
调用 V1 BuyStrategy__ConCombiner.generateCombinations(3)
→ 867 个组合
→ 每个组合一个 long mask
```

组合判断：

```java
(bits[s]&combo.mask)==combo.mask
```

不再构造 `Map<String,Boolean>`。

### 6.3 公共候选池

`BtV2SweepEngine` / `BtV2V1Engine` 计算：

```java
poolMask =
所有组合 mask
的交集
```

只有满足公共条件的股票进入候选池。

V1 的组合都带必选组：

```text
XZZB、SSF多、MA200多
```

因此候选池通常远小于 5,859 只，进一步降低 867 次组合扫描的基数。

### 6.4 动态组合编码

`BtV2ComboCodec` 用混合进制编码：

```text
digit=0     该组不选
digit=1..n  选该组第 i 个条件
```

用于：

- 全空间组合数量计算；
- 随机采样；
- mass 扫描；
- 组合 ID 与名称互转。

它和 V1 的 867 组合不是同一层：

```text
Sweep 867 = V1 固定组合集
ComboCodec = 动态 8 组大空间
```

### 6.5 SupportScan 的定位

`BtV2SupportScan` 扫描：

```text
每日每条件的 bitset
→ 条件 support
→ 抽样组合 support
→ 阈值存活率/外推组合数
```

它是独立的组合空间评估工具，**不在主 sweep 热路径中**。

---

## 7. 引擎执行流程

### 7.1 日循环

```text
读取 day 快照
→ updateLastClose
→ BtV2Evaluator.eval 生成 bits
→ 候选池过滤
→ for 每个组合：
     maybeFailFast
     beginDay
     openPhase（昨日涨停待买）
     sellPhase
     trimPhase（等比减仓）
     buyPhase
     endOfDay
```

### 7.2 两个引擎的差异

| 能力       | `BtV2SweepEngine` | `BtV2V1Engine` |
|----------|-------------------|----------------|
| 门禁       | 无                 | 有（gates 可空）    |
| 卖出规则     | 3 条简化             | v1 完整规则        |
| 等比减仓     | 无                 | 有              |
| 信号冲突     | 无                 | 有              |
| 涨停次日开盘   | 无                 | 有              |
| failFast | 无                 | 有              |
| 用途       | 快速组合筛选            | 对账/落库          |

---

## 8. `BtV2EngineController` 接口详解

路由前缀：

```text
/api/backtest/v2
```

### 8.1 `GET /dataset/plan`

输入：

```text
startDate 默认 2017-01-01
endDate   默认今天
types     默认 1,2
```

逻辑：

1. 计算数据集目录。
2. 检查 `meta.bin`。
3. 返回 schema/记录大小/块天数。
4. 存在则打开数据集，返回股票数、天数、磁盘、构建日、首末日期。

副作用：

```text
无
```

### 8.2 `POST /dataset/build`

输入：

```text
startDate / endDate / types / force
```

逻辑：

1. 默认 2017-01-01 ~ 今天。
2. `force=true` 清理旧 chunk/meta。
3. 从 880515 读交易日历。
4. 按 id 游标分页读取 `base_stock`，每页 32 只。
5. 解压 kline/ext，解析 JSON。
6. 对每个交易日写 424B 记录。
7. 写 zstd chunk 和 meta。
8. 返回 `BuildReport`。

副作用：

```text
写 data/v2 文件
```

### 8.3 `POST /exec/sweep`

输入默认值：

```text
minConditionCount    3
maxHoldings          10
singleStockMaxPosPct 20
compat               true
signalOnly           false
```

逻辑：

1. 生成 867 个组合掩码。
2. 打开/构建数据集。
3. 使用 `BtV2SweepEngine`。
4. 不读 gates，不落库。
5. 返回全部组合结果。

适用：

```text
快速筛选、观察哪些 B 组合收益高
```

不适用：

```text
与 v1 严格对账
```

### 8.4 `POST /dataset/gates`

逻辑：

1. 数据集不存在则先构建。
2. 打开 JDBC。
3. 加载板块 ext、成员关系、涨停/跌停/百日新高榜、大盘状态。
4. 构建 `gates.bin`。
5. 已存在且 `force=false` 时直接返回 exists。

副作用：

```text
写 gates.bin
```

### 8.5 `POST /exec/v1-sweep`

逻辑：

1. 读取 gates；不存在则 `null`。
2. 打开数据集。
3. `BtV2V1Engine` 跑 867 组合。
4. 返回逐组合指标。
5. 不落库。

适用：

```text
v1 语义对账
```

### 8.6 `POST /exec/v1-persist`

前置条件：

```text
必须有 gates.bin
```

逻辑：

1. 读 gates。
2. 打开数据集和 JDBC。
3. `BtV2PersistService`：
    - 先 sweep 867；
    - 全部写 `bt_task`；
    - 按收益取 TOP N；
    - 对 TOP N 重放写日收益/成交/持仓。
4. 返回 batchNo、组合数、明细组合数、taskIds、耗时。

副作用：

```text
写 bt_task
写 bt_daily_return
写分片 bt_trade_record_*
写分片 bt_position_record_*
```

默认：

```text
topN = 10
maxHoldings = 10
singleStockMaxPosPct = 20
compat = true
marketPosLimit = true
```

### 8.7 `parseTypes`

```text
"1,2" -> {1,2}
空/空串 -> {1,2}
```

非法数字会抛 `NumberFormatException`。

---

## 9. 落库与查询

### 9.1 落库

`BtV2ResultPersister`：

- `bt_task`：867 条组合汇总；
- `bt_daily_return`：TOP N 日曲线；
- `bt_trade_record_*`：TOP N 成交；
- `bt_position_record_*`：TOP N 持仓/清仓。

分片：

```text
db    = task_id % 2
table = (task_id / 2) % 100
```

ShardingSphere 连接时使用逻辑表名，纯 JDBC 时拼物理表。

### 9.2 查询

`BtV2AnalysisService` 的原则：

- summary 只读 task 标量；
- series 返回列数组；
- day 精确查 `task_id + trade_date`；
- trades 分页；
- top-count 限制区间。

避免一次性加载几万条明细。

---

## 10. 内存优化分析

### 10.1 V1 / V2 对比

| 项     | V1              | V2                 |
|-------|-----------------|--------------------|
| 对象    | DTO + 列数组 + Map | 定长 byte 记录         |
| 全市场常驻 | 约 25.8 GB       | 3 块 chunk 约 455 MB |
| 日期索引  | 多个 Map          | 日历数组 + 二分          |
| 条件计算  | 反射 + Map        | long 位图            |
| 组合    | 867 套任务         | 867 个虚拟账户          |
| 明细    | 867 份           | TOP N              |

### 10.2 V2 堆内组成

```text
chunk 缓存          ≤ 3 × 151.6 MiB ≈ 455 MiB
日快照              2 × 约 3 MiB ≈ 6 MiB
gates               约 6.5 MiB
867 个 Book         约数 MB ~ 十几 MB
meta/universe/其它  少量
----------------------------------------
核心堆              约 0.5 GB 量级
```

这说明：

```text
V2 不需要沿用 V1 的 -Xmx22g。
实际可用 1~2 GB 起步验证，按机器和并发调整。
```

> 这是结构测算，不等于完整 JVM 实测；GC、线程栈、构建页、Spring 容器另计。

### 10.3 构建峰值

`BtV2DatasetBuilder` 每页 32 只：

```text
32 × 单只 kline/ext JSON 解析结果
+ 当前记录缓冲
+ 所有 chunk 输出流
```

远小于全市场 DTO 常驻；但仍需给构建过程留出几百 MB。

### 10.4 仍然存在的内存点

- `BtV2SupportScan` 会分配：

  ```text
  days × conditions × words × 8B
  ```

  2400 天 × 90 条件 × 92 words 约 159 MB，属于分析工具，不是主引擎。

- `BtV2PersistRecorder` 会持有单组合明细列表；TOP N 顺序处理，不会 867 份同时驻留。

- chunk 缓存上限 3 块，扫描顺序推进时通常只驻留 1~2 块。

### 10.5 注释过时问题

以下注释仍是旧 schema：

- `BtV2ChunkStore`：272B、102MB、300MB；
- `BtV2DaySnapshot`：1.5MB。

实际按 424B、152MB、约3MB/快照理解。

---

## 11. 到底预计算了什么

### 11.1 持久化预计算

| 产物            | 内容                          | 何时构建            |
|---------------|-----------------------------|-----------------|
| `chunk-*.zst` | 定长行情/ext 记录                 | `dataset/build` |
| `meta.bin`    | 日历/股票域/schema               | `dataset/build` |
| `gates.bin`   | 主线板块、IN 主线 bitset、大盘状态、仓位上限 | `dataset/gates` |

### 11.2 请求时预计算

| 内容        | 位置                    |
|-----------|-----------------------|
| 867 个组合掩码 | `BtV2ComboMasks`      |
| 全市场条件位图   | 每个交易日 `BtV2Evaluator` |
| 公共候选池     | `poolMask`            |
| 动态组合 ID   | `BtV2ComboCodec`      |

### 11.3 没有预计算

- 没有预计算每个组合的最终净值；
- 没有预计算每个组合的逐日持仓；
- 没有把 867 个组合展开成 867 份结果；
- 条件位图不落盘，每次 sweep 重算。

“一次扫描”准确含义是：

```text
一次数据日循环
+ 一次全市场条件求值
+ 867 个内存账户同日推进
```

不是“一个操作算出867个结果”。

---

## 12. 性能提升分析

### 12.1 理论复杂度

V1：

```text
O(867 × 2400 × 5859 × 条件数)
+ 每 cell 的 Map/反射/分配
```

V2：

```text
O(2400 × 5859 × 条件数)        // 条件只算一次
+ O(2400 × 候选池 × 867)       // 每组合一次位与
+ TOP N 重放
```

### 12.2 常数因子差异

V1 每个 cell：

```text
Map 分配 + 反射 + HashMap 查找
```

V2 每个组合-股票：

```text
一次 long AND + 比较
```

即使两者都做 122 亿次判断，V2 的单次成本也低一到两个数量级。

### 12.3 数据与落库

- V1：每任务重复读行情/重复解析；每日 DB 读写。
- V2：数据集一次读；sweep 无 DB；TOP N 批量写。
- V1：867 份明细。
- V2：867 条 task + TOP N 明细。

### 12.4 100~1000 倍的来源

设计文档的基线：

```text
V1：10 年全市场 867 组合，20 小时起步
V2：分钟级
```

换算：

```text
20h / 1min = 1200x
20h / 3min = 400x
```

因此“100~1000 倍”是**相对 V1 10 年全市场 867 组合**的数量级估算。

### 12.5 必须说明的边界

1. 仓库目前没有独立 JMH/基准报告。
2. Controller 注释“1~3 分钟”是设计/经验值，不是可复现实验记录。
3. 实际倍数取决于：
    - V1 是否被 GC 拖慢；
    - 数据区间；
    - 候选池大小；
    - JVM/磁盘；
    - 是否启用 gates/TOP N 明细。
4. 第一次 `dataset/build` 有一次性成本；收益体现在重复扫描。
5. 数据集 key 含结束日期，默认 `endDate=今天` 会导致每天构建新目录。生产应固定日期或复用已有 key。

---

## 13. 正确性与风险清单

| 风险         | 说明                             | 建议                                       |
|------------|--------------------------------|------------------------------------------|
| 简化引擎被误当 v1 | `/exec/sweep` 只有 3 条卖出规则       | 对账必须用 `/exec/v1-sweep`                   |
| gates 缺失   | `/exec/v1-sweep` 允许 gates=null | 严格模式应强制 gates                            |
| 数据集过期      | key 含日期，行情更新后旧数据集不自动失效         | 固定 endDate 或校验 buildDate                 |
| 条件覆盖       | 动态 55/35 条件与 V1 组合器需持续校验       | 运行 `BtV2CondV2.validateAgainstCombiners` |
| 注释与实现不一致   | 424B/152MB 已替代 272B/102MB      | 修正注释，避免误导容量规划                            |
| 单线程 sweep  | 867 账户循环未并行                    | 需要更快时按日期/组合分片                            |
| 首次构建耗时     | 解析全市场 10 年数据                   | 预构建并版本化数据集                               |
| 明细不全       | 只有 TOP N 有明细                   | 分析页需提示“仅 TOP N 可下钻”                      |

---

## 14. 运维与使用建议

### 14.1 推荐调用顺序

```text
GET  /api/backtest/v2/dataset/plan
POST /api/backtest/v2/dataset/build
POST /api/backtest/v2/dataset/gates
POST /api/backtest/v2/exec/v1-sweep
POST /api/backtest/v2/exec/v1-persist
GET  /api/backtest/v2/analysis/summary
```

### 14.2 命令行

```bash
java -Xms1g -Xmx3g \
  -cp "target/classes:$(cat /tmp/bt-cp.txt)" \
  com.bebopze.tdx.quant.backtest.v2.tool.BtV2DatasetCli \
  --cmd=sweep --start=2017-01-01 --end=2026-11-25 --types=1,2
```

### 14.3 容量建议

- sweep：`-Xmx2g` 起步；
- 数据集构建：`-Xmx2~3g`；
- 不要沿用 V1 的 `-Xmx22g`；
- 监控 chunk cache、单次 sweep 耗时、GC 分配速率。

### 14.4 基准测试建议

要证明“100~1000 倍”，应固定：

```text
数据版本
股票池
日期区间
JVM 参数
867 组合
V1 任务号
```

记录：

```text
V1 总耗时 / GC 次数 / 分配速率
V2 数据集构建耗时
V2 sweep 耗时
V2 persist 耗时
峰值堆
```

建议形成 `benchmark.csv` 和 GC 日志，而不是只依赖注释。

---

## 15. 结论

V2 的本质是四件事：

```text
1. 行情数据从“对象图”变成“定长块”
2. 每日条件从“867 次重复计算”变成“一次位图”
3. 867 个组合从“867 个任务”变成“一次日循环中的虚拟账户”
4. 明细从“全部组合”变成“TOP N 重放”
```

内存优化来自：

```text
424B 记录 + 64 天压缩块 + 3 块 LRU + 日快照 + 无 DTO/Map/反射
```

速度优化来自：

```text
一次数据加载 + 一次条件求值 + 位与组合 + 无逐日 DB + TOP N 落库
```

`100~1000 倍` 是相对 V1 10 年全市场 867 组合基线的量级结论，当前缺少正式基准报告；架构方向成立，但工程上仍应以固定数据、固定
JVM 的实际 benchmark 为准。

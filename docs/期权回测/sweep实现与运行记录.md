# 期权BS Sweep 实现与运行记录

> 2026-12-27 已完成  
> 记录对象：sweepId=3，sweepNo=OBS20261226-215040-F21F  
> 状态：**COMPLETED（5,313,072 / 5,313,072；failed=0；5189/5189 chunks）**  
> 最终结果报告：[期权BS回测sweep全量结果报告_20261227.md](期权BS回测sweep全量结果报告_20261227.md)  
> 本文下面的“当前运行实测”为完成前的阶段记录，保留作过程审计。

## 1. 已实现

### 代码

- `OptionBtSweepPlanner`：确定性生成 5,313,072 个候选；
    - C=48，R=2,304，D=2,304，RD=5,308,416；
    - 每生效规则组48点：daily 4 × add 3 × step 1(5%) × max 4；
    - inactive规则组不参与hash；每组独立取值；
    - SHA-256 configHash。
- `OptionBtEngine(..., summaryOnly=true)`：sweep专用轻量模式；
    - 继续使用同一套交易逻辑；
    - 不保留 trade / positionRows / closeRecords / signals明细；
    - 仍保留equity用于逐日风险/分段指标；
    - 每日equity写`cumulativeTrades`只供摘要窗口统计。
- `OptionBtSweepWindowMetrics`：从内存equity计算 full / W_A / W_B 指标，无DB查询；
    - W_A=2023-06-05..2024-12-31；W_B=2025-01-01..2025-12-31；
    - 只在摘要里保存KPI，不保存明细数组。
- `OptionBtContractSelectionCache`：跨候选共享每日/每方向合约选择结果；
- 缓存 roll target（date|oldCode），避免重复全量扫描12k合约；
- `OptionBtSweepService`：
    - 独立worker线程池（默认8，最多8）；
    - 固定CHUNK_SIZE=1024，分片写入 `trials/part-00000.jsonl.gz`；
    - `.tmp`→close→atomic rename，manifest.json；
    - resume扫描已有分片；status写入`obt_sweep_run`；
    - **不调用saveResult()，不写obt_task/obt_trade/obt_daily_equity/obt_daily_position/obt_close_record/obt_signal_event
      **；
    - 线程安全：所有候选共用一个只读OptionBtData；并发上下文由compiler测试+运行验证。
- `OptionBacktestSweepController`：
    - `POST /api/option/backtest/sweep/start?threads=8`
    - `GET /api/option/backtest/sweep/{id}`
    - `POST /api/option/backtest/sweep/{id}/cancel`
    - `POST /api/option/backtest/sweep/{id}/resume`
- Schema：`obt_sweep_run`、`obt_sweep_top`（只摘要/小表）。SQL在`src/main/resources/db/optionbs.sql`追加。

### 本次实现前的失败/性能测试运行

- sweep id=1：原版引擎直接8线程；约2.3 candidate/s；在223秒无完成chunk，手动停止，状态5 interrupted。
- sweep id=2：加入contract selection cache；约16.6 candidate/s；停止，状态5。
- 上述运行的分片未计入最终结果；最终有效sweep从id=3开始。
- 原因：原引擎每日每方向`selectContracts`扫描12k合约，且每个候选重复；加入跨候选合约选择cache + roll target
  cache后，吞吐提升到约36–43 candidate/s（8 worker）。
- 已停止always-on JFR（jcmd JFR.stop name=1），不影响策略结果。

## 2. 完成前运行检查点（历史记录）

- status=RUNNING，failed=0
- 启动：2026-12-26 21:50:40
- 进度检查点（elapsed 446s）：completed=16,384；chunksCompleted=16；chunksTotal=5189
- 当前输出目录：`data/option-bs-sweeps/OBS20261226-215040-F21F`（约7.7MB at16,384 rows；全量预计约2.5GB压缩摘要）
- ETA粗估：5,313,072 / 36.7/s ≈ 40小时（包含测试竞争；无竞争时43/s≈34小时）
- （历史）当时 full sweep 尚未完成；最终已完成，最终数据见下方补充及结果报告。

## 3. 详情表未写验证

在sweep进行中执行MySQL计数：

```text
obt_task=0
obt_trade=0
obt_daily_equity=0
obt_daily_position=0
obt_close_record=0
obt_signal_event=0
obt_sweep_run=3（启动测试2次 + 当前1次）
```

证明没有一个候选调用旧的`saveResult()`，也没有创建普通任务；MySQL只新增sweep小表。

## 4. 测试

- `mvn -o test`：**297 tests, 0 failures, 0 errors**（最后一次全量测试）
- 新增：
    - `OptionBtSweepPlannerTest`：计数48/2304/2304/5,308,416/5,313,072；四种mode映射；hash确定性与唯一性；锁定基线。
    - `OptionBtCycleStartBaseTest.summaryOnlyMatchesNormalRunMetricsWithoutDetailLists`：同输入 normal vs summaryOnly
      的指标、totalTrades/buy/sell、cumulativeTrades一致，summaryOnly的trades/positions/close/signals为空。
- 完成后已执行：
    - Top-N筛选（71条短名单）；每结构Top5完整明细复跑（20个任务）；2026 holdout；
    - summary vs普通 `/run` 20个任务逐字段对账，0超容差差异；
    - C36成本/本金压力测试3个任务；
    - 最终报告（见顶部链接）。

## 5. 运行中需要的注意

- 不要重启服务；重启会通过@PostConstruct把running标记为5 interrupted，需要调用`POST /sweep/{id}/resume`。
- 运行期间不要再次submit普通大回测（会抢CPU并可能影响吞吐）。
- 当前每1024候选一个chunk，取消/中断丢失当前chunk的临时文件，resume会重算该chunk。
- 进度通过`GET /api/option/backtest/sweep/3`查看；DB仅在chunk完成时更新，所以 completed 可能滞后，状态为RUNNING属正常。

---

## 6. 最终完成补充（阶段记录之后）

- 完成时间：2026-12-27 21:15:35；耗时84,295,172ms≈23.42小时；摘要文件约1.7GB。
- 最终：`completed=5,313,072`，`failed=0`，chunks `5189/5189`。
- 全量硬门槛通过366,561；L1短名单 C11/R20/D20/RD20=71条；已写入`obt_sweep_top`。
- Top5/结构20个普通`/run`任务（task 1..20）全部成功，全部与sweep摘要逐字段一致（0超容差）。
- 2026 holdout：20/20年化为正；若沿用2026最大回撤≤50%门槛，只有C36/C40/C44通过（指标相同），严格推荐C36；RD4320997虽L1第一但2026
  MaxDD -75.22%，未通过。
- C36成本/本金压力：佣金5+滑点20bps、50万、200万均通过并保持正收益。
- 最终DB：`obt_task`23（20个Top5 +3个C36压力测试），`obt_sweep_top`71，`obt_sweep_run`3（2个中止试验+完成id3）。
- 最终报告：[期权BS回测sweep全量结果报告_20261227.md](期权BS回测sweep全量结果报告_20261227.md)

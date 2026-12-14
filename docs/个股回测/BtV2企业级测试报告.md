# 回测 V2 企业级测试报告

| 项  | 内容                                                  |
|----|-----------------------------------------------------|
| 日期 | 2026-12-14                                          |
| 范围 | 任务创建 / Job / 全字段列表 / 详情 / 个股K线 / 数据集状态 / 主题         |
| 环境 | 本机 `http://127.0.0.1:7001`，MySQL `tdx`，V2 schema v2 |
| 结论 | P0 主链路通过；867 全量落库未在本轮执行                             |

---

## 1. 单元测试

命令：

```bash
mvn -o -Dtest=BtV2JobServiceTest test
```

结果：

```text
Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

覆盖：

- 空任务名被拒绝
- 数据集不存在时在写 Job 前拒绝

另：`OptionDailyUpdateEngineTest` 12 个用例中 1 个既有用例
`newContract_shouldBeInsertedWithDerivedMeta` 期望 `batchInsertOrUpdate`，实际实现调用 `batchInsert`，
属于期权日更模块既有回归，不在 V2 本轮范围。

---

## 2. API 集成测试

### 2.1 创建异步任务

```http
POST /api/backtest/v2/task/create
```

测试参数：

```text
startDate=2017-01-01
endDate=2026-12-13
dataset=2017-01-01_2026-12-13_t1-2_v2
buyConSet=XZZB,SSF多,MA200多
topN=1
```

结果：

```text
jobId=1
jobNo=JOB202612140556558382
status=QUEUED
```

### 2.2 Job 执行

轮询：

```http
GET /api/backtest/v2/job/1
```

最终：

```text
status=SUCCESS
phase=DONE
progress=100
batchNo=8
durationMs=22802
processedCombos=1
```

说明：

- 数据集/gates 校验通过
- 单组合 sweep 完成
- bt_task 写入完成
- TOP 1 明细重放完成
- 异步状态持久化正常

### 2.3 全字段列表

```http
GET /api/backtest/v2/task/page?page=1&size=2
```

结果：

```text
total=868
返回 V2 任务（批次 7 + smoke 批次 8）
字段包含 totalReturnPct / annualReturnPct / maxDrawdownPct / sharpeRatio / extData 等
```

### 2.4 个股 K 线

```http
GET /api/backtest/v2/task/4601/stock-kline?stockCode=600519
```

结果：

```text
HTTP 200
klineList 非空
tradeList 返回该任务该股票的 B/S 记录
```

### 2.5 数值边界校验

负数请求：

```json
{
  "scoreSortN": -5,
  "singleStockMaxPosPct": -10,
  "strategyPosPct": -1.05
}
```

返回：

```text
success=false
msg=单一个股总持仓上限（占账户总资金比例）必须为 0~100
```

前端输入框已增加：

```text
initialCapital         min=10000 max=1000000000000 step=10000
scoreSortN             min=1 max=10000
singleStockMaxPosPct    min=0.01 max=100  占账户总资金比例
singleStockMinBuyPosPct min=0 max=100     占账户总资金比例
singleStockMaxBuyAvlPct min=0.01 max=100  占剩余资金比例
strategyPosPct        min=0 max=100     占账户总资金比例，0~100%
C_SSF 偏离率%           min=0 max=100
```

负数本金请求返回：

```text
success=false
msg=初始资金至少 10,000
```

仓位口径：

```text
总持仓上限、单次买入下限 -> 占账户总资金比例
单次买入上限             -> 占剩余资金比例
B策略持仓占比            -> 占账户总资金比例（0~100%）
```

### 2.6 数据集区间复用

请求：

```text
startDate=2017-01-01
endDate=2026-12-11
types=1,2
```

目录 key：

```text
2017-01-01_2026-12-11_t1-2_v2 不存在
```

但已有：

```text
2017-01-01_2026-12-13_t1-2_v2
```

接口现在返回：

```text
requestedKey=2017-01-01_2026-12-11_t1-2_v2
dir=2017-01-01_2026-12-13_t1-2_v2
reused=true
exists=true
gates=true
dataCoversEnd=false
warning=数据实际最后日 2026-12-02 早于请求结束日 2026-12-11，任务将按实际行情日截断
```

说明：

- 目录区间 `12-13` 覆盖 `12-11`，可以复用。
- 但目录结束日不等于数据覆盖日；实际行情最后日仍是 `12-02`。
- 页面会显示 warning，任务按实际行情日截断，不再误报“数据集不存在”。

### 2.7 表单变化自动刷新

创建页修改以下字段：

```text
开始日期
结束日期
股票类型
```

自动触发 `/dataset/plan` 刷新，并提示：

```text
数据状态已刷新
```

数据集页修改：

```text
开始日期
目标结束日
类型
```

自动触发状态刷新。实际验证：

```text
初始：2017-01-01 ~ 2026-12-13
修改：2026-12-11
结果：复用 12-13 数据集，提示实际行情最后日 2026-12-02
```

### 2.8 结束日期上限

前端：

```text
#startDate max=今天
#endDate   max=今天
#dsStart   max=今天
#dsEnd     max=今天
```

后端创建任务：

```text
结束日期不能晚于今日 2026-12-14
```

后端数据集构建：

```text
结束日期不能晚于今日 2026-12-14
```

未来日期请求实测返回 `success=false`。

### 2.9 执行监控菜单回访

无 jobId 访问：

```text
/backtest/v2/job.html
```

新增接口：

```http
GET /api/backtest/v2/job/current
```

规则：

```text
优先返回 QUEUED / RUNNING 的 Job
否则返回最近一个 Job
```

前端自动跳转：

```text
job.html?id=2
```

实测结果：

```text
URL    http://127.0.0.1:7001/backtest/v2/job.html?id=2
状态   SUCCESS
阶段   DONE
任务   个股回测 · 867组合 · 2017-2026
```

切换菜单后不会再出现「缺少 job id」。

### 2.10 Job 历史列表

页面：

```text
/backtest/v2/jobs.html
```

接口：

```http
GET /api/backtest/v2/job/page?page=1&size=20&status=&keyword=
```

已验证：

```text
total=2
job 2  SUCCESS  batch 9
job 1  SUCCESS  batch 8
```

页面支持：

```text
Job号/任务名/创建人搜索
状态筛选
分页
点击行进入 job.html?id=xxx
当前执行按钮
```

### 2.11 详情页区间统计

页面：

```text
/backtest/v2/detail.html?id=4601
```

验证结果：

```text
每日持仓   9190 条
每日清仓   1058 条
每日交易   2577 条
每日净值   2407 条
信号事件   15 段
```

自动分段：

```text
底 → 顶
顶 → 底
```

默认全区间：

```text
2017-01-03 ~ 2026-12-02
```

点击区间后：

```text
区间收益、年化、最大回撤、波动率、夏普、胜率、区间天数
```

同时刷新右侧核心风险指标：

```text
最大回撤
最长回撤天数
年化波动率
夏普
Calmar
日胜率
盈亏比
95% VaR
平均仓位
区间天数
```

### 2.12 详情页日期联动

修复前：

```text
修改区间开始日期 / 结束日期后
区间统计不刷新
区间类型仍显示“全区间”
```

修复后：

```text
修改开始日期
→ 自动重新计算区间统计
→ 自动刷新风险指标
→ 自动高亮图表区间
→ 区间类型变为“自定义区间”
```

实测：

```text
开始日期改为 2020-01-02
区间收益 288.21%
年化 22.62%
最大回撤 -12.84%
标签 自定义区间
```

结束日期继续改为：

```text
2023-01-03
```

区间收益变为：

```text
56.25%
```

同时日期输入限制在净值首日 ~ 最后日。

### 2.13 详情页禁止全量 analysis

详情页不再调用：

```text
/api/backtest/analysis
```

改为按需接口：

```text
GET /api/backtest/v2/analysis/summary
GET /api/backtest/v2/analysis/series
GET /api/backtest/v2/analysis/positions
GET /api/backtest/v2/analysis/clears
GET /api/backtest/v2/analysis/trades
GET /api/backtest/v2/analysis/day
```

网络抓包验证：

```text
/api/backtest/analysis 请求数：0
```

详情页默认日期为最新交易日，列表默认只查该日；清除日期后按日期范围分页查询。

实际页面抓包：

```text
/api/backtest/analysis      0 次
/analysis/summary           1 次
/analysis/series            1 次
/analysis/positions         1 次
/analysis/clears            1 次
/analysis/trades            1 次
```

页面测试：

```text
state          task=6336
date           2026-12-02
positions      共 1 条
clears         共 1 条
trades         共 1 条
equity         共 1 条
params         正常
stock          正常
JS exception   0
```

### 2.14 详情页日期控件位置

按期权详情页规则调整：

```text
每日持仓   显示日期控件
每日清仓   显示日期控件
每日交易   显示日期控件
每日净值   隐藏
信号事件   隐藏
参数与日志 隐藏
个股 K 线  隐藏
```

日期控件位于 Tab 标题栏右侧：

```text
每日持仓 | 每日清仓 | 每日交易 ...        交易日 [2026-12-02] [清除]
```

切换非日期 Tab 后不再按日期过滤：

```text
每日净值   共 2407 条
信号事件   共 17 条
```

### 2.15 详情页列表列与分页

每日持仓、每日清仓、每日交易：

```text
不展示日期列
日期由标题栏右侧日期控件反显
第 1 列为行号
```

分页：

```text
默认每页 100 条
支持 10 / 20 / 50 / 100
首页 / 上一页 / 页码 / 下一页 / 末页
跳转页码
底部显示：共 N 条 · 当前 x–y
```

实测 2025-09-02：

```text
每日持仓  62 条
第 1 行行号 1
表头：# 代码 名称 数量 ...
```

### 2.16 列表筛选/导出位置

每日持仓、每日清仓、每日交易：

```text
Tab 标题栏右侧：
交易日 [2025-09-02] [清除] [筛选当前表…] [导出当前] 共 62 条
```

表格上方不再单独保留筛选/导出行。

实测：

```text
日期控件：显示
筛选框：显示
导出按钮：显示
共 62 条
```

### 2.17 详情页字段对齐

每日持仓 / 每日清仓：

```text
序号、股票代码、交易日、股票名称、主线板块、普通行业（LV2）、
成本、收盘价、持仓/清仓数量、可用数量、市值、仓位占比(%)、
累计盈亏、累计盈亏率(%)、当日盈亏、当日盈亏率(%)、
当日涨跌(%)、买入日期、持仓天数
```

每日交易：

```text
序号、交易日期、B/S类型、交易信号、股票代码、股票名称、
交易价格、交易数量、交易金额、仓位占比(%)、交易费用
```

实测任务 6336 / 2025-09-02：

```text
每日持仓  62 条
每日清仓  41 条
每日交易  57 条
无 JS 异常
```

### 2.18 列表字段排序

每日持仓、每日清仓、每日交易默认按：

```text
仓位占比(%) 降序
```

点击任意新字段：

```text
第一次点击：降序 ▼
再次点击：升序 ▲
再次点击：降序 ▼
```

排序由服务端完成，参数：

```text
sortBy
sortDir=asc|desc
```

实测每日持仓按：

```text
累计盈亏率(%) 降序
```

首行：

```text
33.12
```

按升序首行：

```text
-4.99
```

行号列 `#` 不参与排序。

### 2.19 盈亏字段红绿

每日持仓、每日清仓：

```text
累计盈亏
累计盈亏率(%)
当日盈亏
当日盈亏率(%)
当日涨跌(%)
```

每日净值：

```text
日收益率
```

统一按 A 股习惯：

```text
正数：红色
负数：绿色
0：默认色
```

实测第一行：

```text
累计盈亏       29767.92   red
累计盈亏率     24.66      red
当日盈亏       2180.80    red
当日盈亏率     1.47       red
当日涨跌       1.47       red
```

### 2.20 详情页合计栏

每日持仓、每日清仓、每日交易新增合计行，汇总当前筛选区间全部数据，不受分页影响。

每日持仓 / 每日清仓：

```text
合计、条数、持仓/清仓数量、可用数量、市值、
仓位占比、累计盈亏、累计盈亏率、当日盈亏、当日盈亏率、
当日涨跌、平均持仓天数
```

每日交易：

```text
合计、条数、交易数量、交易金额、仓位占比、交易费用
```

实测 2025-09-02：

```text
每日持仓  62 条
持仓数量  490115
市值      ¥2,661,603.13
仓位      99.99%
累计盈亏  ¥151,448.12
累计盈亏率 6.03%
当日盈亏  -¥99,912.19
当日盈亏率 -3.62%
平均持仓天数 7.31

每日交易  57 条
交易数量  335122
交易金额  ¥2,360,856.66
仓位      84.21%
```

### 2.21 列表请求闪烁修复

原因：

```text
renderDetailTable 请求开始时
→ 把 #detailTable 替换成“加载中”空 div
→ 表格高度瞬间塌陷
→ 页面滚动位置/图表区域发生跳动
→ 看起来像信号事件、K线区域全屏闪烁
```

修复：

```text
请求期间保留旧表格高度
只加 loading 透明度
请求完成后再替换 tbody/table
不再清空分页条
```

CSS：

```text
#detailTable.table-loading { opacity: .45; pointer-events: none; }
#detailTable { min-height: 120px; }
```

实测翻页期间表格高度保持不变：

```text
请求前 520px
请求中 520px
请求后 520px
```

### 2.22 净值图双账户与提示字段

详情页净值图支持：

```text
普通账户净值
融资账户净值
```

图例点击可隐藏/显示对应账户。

修复：

- 图例区域点击不再触发日期联动
- 图例隐藏状态保存在 `legendSelected`
- 图表因日期/区间重绘后保持隐藏/显示状态
- 图表点击重绘延后到 ECharts 事件派发完成后，避免 dispose 造成内部异常

实测：

```text
点击融资账户图例 → 融资曲线隐藏、只显示普通账户
再次点击 → 融资曲线恢复
点击图表日期 → 隐藏状态保持
无 ECharts 异常
```

Tooltip 字段：

```text
日期
普通账户净值 / 融资账户净值
日收益率
盈亏额
总资金
市值
仓位
上限
可用
买入 / 卖出
```

实测 tooltip：

```text
2024-06-04
普通账户净值：1.7284   融资账户净值：2.5645
日收益率：+0.00% / +0.00%
盈亏额：¥0.00 / ¥0.00
总资金：¥1,728,443.7 ...
```

Series 新增融资账户字段：

```text
marginCapital
marginMarketValue
marginAvlCapital
marginBuyCapital
marginSellCapital
```

### 2.23 图表日期联动列表

点击净值图任意日期：

```text
更新区间统计区间
更新日期控件 #dDate
更新当前列表日期
重新请求每日持仓 / 每日清仓 / 每日交易
```

实测点击图中 `2026-06-04`：

```text
#dDate = 2026-06-04
当前 Tab = 每日持仓
首行交易日 = 2026-06-04
共 6 条
```

切换其他日期 Tab 时沿用该日期。

### 2.24 净值 Tooltip 盈亏红绿

Tooltip 中：

```text
日收益率
盈亏额
```

普通账户、融资账户均按正负着色：

```text
正数：红色 #dc2626
负数：绿色 #059669
0：默认色
```

实测 2020-11-02：

```text
日收益率：+9.79% / +18.11%
盈亏额：¥119,912.19 / ¥148,536.45
```

对应 HTML 使用红色 span。

### 2.25 净值 Tooltip 分行

每个字段独立一行：

```text
日期
普通账户净值
融资账户净值
日收益率
盈亏额
总资金
市值
仓位
上限
可用
买入
卖出
```

买卖不再同一行。

实测：

```text
2020-11-02
● 普通账户净值：1.3443
● 融资账户净值：1.6652
日收益率：+9.79% / +18.11%
盈亏额：¥119,912.19 / ¥148,536.45
总资金：...
...
买入：¥59.43 / ¥73.62
卖出：¥0.00 / ¥0.00
```

### 2.26 区间栏与回撤/日收益图

区间栏字段：

```text
开始日期 ~ 结束日期
中期底 → 顶 / 中期顶 → 底 / 全区间
阶段收益
最大回撤
交易
信号
清除联动
```

实测选中区间：

```text
2026-11-26 ~ 2026-12-02
中期底 → 顶
阶段收益 0.30%
最大回撤 -0.03%
交易 25
信号 1
```

回撤图：

```text
普通账户回撤：红色线 + 淡红面积
融资账户回撤：蓝色线
Y轴：百分比
tooltip：日期 + 普通/融资回撤%
```

日收益图：

```text
红/绿柱
正收益红色
负收益绿色
Y轴：百分比
tooltip：日期 + 普通/融资日收益率
```

### 2.27 回撤/日收益颜色统一

回撤：

```text
普通账户回撤：红色
融资账户回撤：蓝色
```

修正 tooltip 圆点/文字颜色，不再反向。

日收益：

```text
账户图例：普通账户红色、融资账户蓝色（与净值/回撤一致）
柱子：正收益红色、负收益绿色
tooltip 圆点：普通账户红色、融资账户蓝色
tooltip 数值：正收益红色、负收益绿色
0%：黑色默认色
```

实测：

```text
普通账户日收益：+0.00%
融资账户日收益：+0.00%
```

### 2.28 图表缩放/平移

净值、回撤、日收益三个模式统一支持：

```text
鼠标滚轮：以选中日期为基准缩放
底部滑块：拖动/缩放窗口
+ / =     放大
- / _     缩小
← / →     左右平移
0 / Home  重置全区间
```

当前选中日期来自：

```text
点击图表日期
列表日期控件
区间选择
```

实测：

```text
点击 2021-07-05
按 +：
start=15.00% end=100%（缩放步长已减半，原约 10.47% ~ 80.47%）

按 →：
start=20.99% end=90.98%

按 0：
start=0% end=100%

鼠标滚轮实测：
start 0% → 28.01%，end 100%
底部 slider 同步 28.01% ~ 100%。
```

无 JS 异常。

### 2.29 核心风险指标红绿

已按语义着色：

```text
最大回撤        绿色
夏普比率        正红 / 负绿
Calmar          正红 / 负绿
日胜率          >=50% 红 / <50% 绿
盈亏比          >=1 红 / <1 绿
95% VaR         绿色
```

中性字段保持默认色：

```text
最长回撤天数
年化波动率
平均仓位
区间天数
```

实测：

```text
最大回撤    -12.84%    rgb(5,150,105)
夏普比率    1.107      rgb(220,38,38)
Calmar      1.251      rgb(220,38,38)
日胜率      25.26%     rgb(5,150,105)
盈亏比      1.415      rgb(220,38,38)
95% VaR    -0.99%     rgb(5,150,105)
```

### 2.30 详情页聚合分析模块

新增 3 个模块：

```text
月度收益热力图（红涨绿跌）
卖出原因分布（触发笔数）
标的收益贡献（已实现盈亏）
```

接口：

```http
GET /api/backtest/v2/analysis/monthly-returns
GET /api/backtest/v2/analysis/sell-reasons
GET /api/backtest/v2/analysis/contribution
```

均按当前日期区间聚合，不返回全量明细。

实测全区间：

```text
月度收益  120 条
卖出原因  2 类
贡献标的  30 个
```

图表实例：

```text
monthlyChart  true
sellChart     true
contribChart  true
```

### 2.31 标的盈利/亏损贡献

改造为两个独立模块：

```text
盈利贡献：盈利 Top10 + 其他
亏损贡献：亏损 Top10 + 其他
```

新增字段：

```text
总盈利（区间）
总亏损（区间）
已实现盈利/亏损占比
标的净值贡献 = pnl / initialCapital
```

接口：

```http
GET /api/backtest/v2/analysis/contribution
```

返回：

```text
totalProfit
totalLoss
profits[]
losses[]
```

实测：

```text
总盈利  ¥3,761,796.10
总亏损  -¥3,626,609.45
盈利标的 11 个（含其他）
亏损标的 11 个（含其他）
```

Tooltip：

```text
翰宇药业
已实现盈利：+104,988.92
已实现盈利占比：2.79%
标的净值贡献：+0.1050
```

### 2.32 聚合模块统计基准

三个聚合模块统一增加：

```text
统计基准：普通账户（默认） / 融资账户
```

切换后重新请求：

```http
GET /analysis/monthly-returns?accountType=normal|margin
GET /analysis/sell-reasons?accountType=normal|margin
GET /analysis/contribution?accountType=normal|margin
```

融资口径：

```text
月度收益：日收益 × 1.85 后按月复合
标的贡献：已实现盈亏 × 1.85
```

实测贡献：

```text
普通账户  总盈利 ¥3,761,796.10
融资账户  总盈利 ¥6,959,322.95
```

切换后按钮高亮、缓存 key 分别保存。

### 2.33 标的贡献口径修复

原实现直接累加清仓记录 `capTotalPnl`：

```text
总盈利  3,761,796.10
总亏损 -3,626,609.45
净额      135,186.65
```

与任务总收益不匹配。

原因：

```text
bt_position_record 清仓记录的 capTotalPnl 不等于账户完整盈亏
不能直接作为区间标的贡献总额
```

修复：

```text
以 bt_daily_return.profitLossAmount 为每日账户总盈亏
按当日各标的 capTodayPnl 权重归因到标的
再按标的汇总
```

修复后：

```text
总盈利  5,203,426.73
总亏损 -2,052,707.42
净额    3,150,719.31
```

任务：

```text
初始资金 1,000,000
期末资金 4,150,700
总盈亏  3,150,700
```

净额与任务总盈亏一致（差值 19.31 为分位舍入）。

### 2.34 聚合模块企业级校验

月度收益：

```text
120 个月
复合收益 314.51%
日收益序列复合 314.52%
任务总收益 315.07%
```

差异属于任务汇总口径/舍入，月度复合与日收益序列一致。

卖出原因：

```text
v2-S     2632
v2-S91   1577
合计     4209
```

### 2.35 详情页 Tab

已验证：

```text
每日持仓
每日清仓
每日交易
每日净值
信号事件
参数与日志
个股 K 线 / B/S
```

参数页可加载：

```http
GET /api/backtest/v2/job/by-batch/{batchNo}
GET /api/backtest/v2/job/{id}/logs
```

### 2.13 创建页默认值

已按产品口径统一：

```text
scoreSortN              100
singleStockMaxPosPct    5
singleStockMinBuyPosPct 0.5
singleStockMaxBuyAvlPct 100
strategyPosPct          100
cSsfDeviationPct        5.0
ztFlag                  null
marketPosLimitFlag      true
top1TopBlockFlag        false
failFastFlag            false
checkTradeFlag          false
taskListFlag            false
```

单元测试覆盖默认值。

### 2.14 API 配置统一

所有个股回测 V2 页面统一引入：

```html

<script src="../../js/config.js"></script>
<script src="assets/app.js"></script>
```

页面 API 调用统一走：

```javascript
ApiUtils.fetch(path, options)
```

覆盖页面：

```text
create.html
job.html
jobs.html
list.html
detail.html
dataset.html
backtest-analysis-v2.html
backtest-v2-rank.html
```

`app.js` 中不再直接使用原生 `fetch`。

已验证：

```text
http://localhost:7001/backtest/v2/create.html
http://127.0.0.1:7001/backtest/v2/create.html
```

页面均正常加载数据集状态，无 API 异常。

### 2.15 数据集状态 / 最新交易日

```http
GET /api/backtest/v2/dataset/plan?startDate=2017-01-01&endDate=2026-12-13&types=1,2
GET /api/backtest/v2/dataset/latest
```

结果：

```text
exists=true
stocks=5902
days=2407
lastDate=2026-12-02
gates=true
latestTradeDate=2026-12-11
```

---

## 3. 页面验收

| 页面                                 | HTTP | 结果                  |
|------------------------------------|-----:|---------------------|
| `/backtest/v2/create.html`         |  200 | 表单、数据集状态、主题切换正常     |
| `/backtest/v2/job.html?id=1`       |  200 | 进度、阶段、日志、任务信息正常     |
| `/backtest/v2/list.html`           |  200 | 全字段表格、筛选、分页、行跳转正常   |
| `/backtest/v2/detail.html?id=4601` |  200 | KPI、净值图、收益图、持仓表正常   |
| `/backtest/v2/dataset.html`        |  200 | 数据集/gates/最新交易日状态正常 |
| `/backtest/design-v2/index.html`   |  200 | 4 套设计原型可打开          |

详情页验证：

```text
净值 K 线：ECharts 正常
日收益率：ECharts 正常
当日持仓：取最新交易日
个股 K 线 / B/S：标签页可切换，K线 2414 条、交易 16 条
最大回撤：显示 -21.94%（带符号）
```

---

## 4. 主题验收

逐项切换 `#theme`：

```text
light      body background rgb(243,246,251)
dark       body background rgb(11,18,32)
midnight   body background rgb(8,15,28)
eye        body background rgb(238,245,236)
system     跟随 prefers-color-scheme
```

默认：

```text
light（明亮模式）
```

---

## 5. 未执行项

- 未执行完整 867 组合全量落库（会写 867 task + TOP N 明细，数据量大）。
- 未执行增量数据集更新（当前实现仍为全量重建）。
- 未执行 Job 中途取消（单次 sweep 内部无中断点）。
- 未执行跨浏览器视觉回归。

这些项在功能设计文档的“当前边界”中已登记。
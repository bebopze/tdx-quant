# V2 结果详情页：大盘中期顶底 vs 净值中期顶底

## 1. 需求

```text
当前页面中期“底→顶 / 顶→底”使用的是净值拐点（buildPhases）。
需要：
1. 默认使用 qa_market_mid_cycle 大盘中期信号
2. 保留净值中期顶底
3. 页面可点击切换
```

## 2. 数据口径

### 大盘-中期顶底（默认）

来源：

```text
qa_market_mid_cycle.market_mid_status
1-底部
2-底->顶
3-顶部
4-顶->底
```

枢轴：

```text
每个连续 1（底部）/ 3（顶部）状态块的首个交易日
```

区间：

```text
底部枢轴 → 下一个顶部枢轴 = 底 → 顶 / UP
顶部枢轴 → 下一个底部枢轴 = 顶 → 底 / DOWN
最后一个枢轴之后 = 进行中周期，结束日取任务结束日
```

任务 8213（2017-01-03 ~ 2026-12-15）：

```text
大盘中期区间：43 段
第一个：2017-01-16 底 → 2017-02-22 顶
最后进行中：2026-10-30 底 → 2026-12-15 当前
```

### 净值中期顶底（保留）

来源：

```text
BtV2 buildPhases(nav, 8%)
```

任务 8213：

```text
净值中期区间：21 段
确认信号：20 个
最后一段为未确认段（END）
```

## 3. 页面行为

默认：

```text
信号事件 来源 = 大盘中期顶底
```

卡片标题：

```text
信号事件   大盘中期顶底 · 43 个
           [大盘中期顶底] [净值中期顶底]
```

切换后：

```text
信号事件   净值顶底确认 · 20 个
           [大盘中期顶底] [净值中期顶底]
```

切换联动：

```text
区间图/阶段条
图表点击区间
信号事件卡片
信号事件表
区间统计阶段标签
```

都会使用当前来源。

来源切换按钮已增加到“信号事件”卡片头部。

## 4. API

新增：

```http
GET /api/market/marketMidCycle/phases?startDate=2017-01-01&endDate=2026-12-15
```

返回 `MarketCyclePhaseDTO`：

```text
startDate
endDate
type          UP / DOWN
startLabel    底 / 顶
endLabel      顶 / 底 / 当前
startStatus   1 / 3
endStatus     1 / 3 / null
open          是否进行中
```

页面加载时同时读取：

```text
/api/backtest/v2/analysis/summary
/api/backtest/v2/analysis/series
/api/market/marketMidCycle/phases
```

## 5. 实现位置

```text
MarketCyclePhaseDTO.java
MarketService.java
MarketServiceImpl.java
MarketController.java
static/backtest/v2/assets/app.js
static/backtest/v2/assets/v2.css
```

## 6. 验证

API：

```text
GET /api/market/marketMidCycle/phases
→ 43 段
```

浏览器：

```text
默认 source = market
默认 phases = 43
默认 signals = 43
默认标题 = 大盘中期顶底 · 43 个
切换 nav：
  phases = 21
  signals = 20
  标题 = 净值顶底确认 · 20 个
切换回 market：
  phases = 43
  signals = 43
```

无 JS 运行时错误。

测试：

```text
MarketServiceImplTest
- 大盘枢轴取连续 1/3 状态块首日
- 区间内过滤开始早于查询区间的区间
- 最后一段标记 open
```

全量测试：162 tests，0 failures，0 errors。

# 从 V3 列表进入详情后保留 V3 导航

## 问题

V3 结果列表：

```text
/backtest/v3/list.html?id=5
→ 点击“查看明细”
→ /backtest/v3/detail.html?id=8213
→ 当前实现重定向到 /backtest/v2/detail.html?id=8213
```

重定向后：

- 左侧菜单变成 V2 菜单
- 没有按钮可以回到 V3 列表
- V3 上下文（Job 5）丢失

## 修复

### 1. V3 明细链接携带上下文

V3 列表、V3 执行监控 TOP 明细链接增加：

```text
from=v3
jobId=<当前 V3 job id>
```

例如：

```html
detail.html?id=8213&from=v3&jobId=5
```

### 2. V3 兼容详情页保留参数

`src/main/resources/static/backtest/v3/detail.html` 重定向时保留：

```text
from=v3
jobId=5
```

最终跳转：

```text
/backtest/v2/detail.html?id=8213&from=v3&jobId=5
```

### 3. V2 详情页识别 V3 来源

当 URL 带 `from=v3` 时：

```text
品牌：V3 / 回测中心 · V3 ENGINE
标题：结果详情 · 个股回测 V3
左侧菜单：新建全量回测 / 执行监控 / 执行历史 / 结果列表 / 数据集
面包屑：回测中心 / 结果详情
主按钮：返回 V3 结果列表
侧栏结果列表指向：../v3/list.html?id=5
执行监控指向：../v3/job.html?id=5
```

同时保留 V2 详情页全部原有功能。

如果 URL 只带 `from=v3`、没有 `jobId`，会从任务的
`extData.jobId` 自动补齐 V3 Job id。

### 4. 直接访问 V2 不受影响

```text
/backtest/v2/detail.html?id=8213
```

仍显示 V2 菜单与 V2 返回列表。

## 验证

浏览器实际操作：

```text
V3 列表 /backtest/v3/list.html?id=5
→ 点击查看明细
→ 跳转到 /backtest/v2/detail.html?id=8213&from=v3&jobId=5
→ 左侧显示 V3 菜单
→ 点击“返回 V3 结果列表”
→ 回到 /backtest/v3/list.html?id=5
```

无 JS 运行时错误。

另外验证：

```text
/backtest/v2/detail.html?id=8213&from=v3
→ 自动从 extData.jobId=5 补齐 V3 执行监控/结果列表链接
```

后端口径未改动，全量测试仍为 162 tests。

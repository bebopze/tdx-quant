# V2 / V3 结果列表：排序字段高亮与升降序标记

## 需求

1. 排序字段显示化，颜色突出
2. 排序字段标注正序 / 倒序符号

## 页面

```text
V2: /backtest/v2/list.html?id=3
V3: /backtest/v3/list.html?id=5
```

## 实现

### 可排序表头

所有可排序表头统一显示为 accent 蓝色，并显示：

```text
⇅   未排序，可点击排序
▼   当前倒序
▲   当前正序
```

### 当前排序列突出

当前排序的表头额外增加：

```text
accent 背景色
底部 accent 下划线
▼ / ▲ 状态符号
```

非排序字段保持原来的 muted 灰色，不显示排序符号。

### 交互

```text
点击表头：按该字段排序
点击已排序表头：切换升序 / 降序
切换排序：自动回到第 1 页
V3 下拉排序框与表头状态同步
```

默认状态：

```text
V2：总收益% ▼
V3：总收益% ▼
```

## V2 可排序字段

```text
taskId、批次、期末资金、净值、
总收益%、年化%、胜率%、盈亏比、最大回撤%、
夏普、成交笔数、创建时间
```

## V3 可排序字段

V2 可排序字段全部支持，额外支持：

```text
Combo、天数、持仓天数、成交额、淘汰、
盈利天%、平局天%、亏损天%、持仓天%、空仓天%、
持仓均仓%、平均仓位%
```

## 样式

共享样式追加到：

```text
src/main/resources/static/backtest/v2/assets/v2.css
```

选择器限定：

```text
.sortable-table thead th.sortable
```

不影响 V2 详情页表格原有的排序样式。

## 修改文件

```text
src/main/resources/static/backtest/v2/assets/app.js
src/main/resources/static/backtest/v3/assets/app.js
src/main/resources/static/backtest/v2/assets/v2.css
```

## 验证

浏览器检查：

```text
V2：
- totalReturn 表头 active，显示 ▼
- 总收益% 表头蓝色 + 背景高亮
- 点击年化% 后，年化% active 并显示 ▼，总收益% 恢复 ⇅
- 非排序列保持 muted 灰色

V3：
- 39 列表头正常加载
- 24 个排序字段显示蓝色 ⇅
- 当前总收益% active，显示 ▼
- 非排序列保持 muted 灰色
- 无 JS 运行时错误
```

全量测试：165 tests，0 failures，0 errors。

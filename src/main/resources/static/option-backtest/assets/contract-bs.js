/* =====================================================================
   期权 BS 回测 · 合约 K线 + B/S 明细复盘（C 抽屉 + E 独立工作台）
   复用现有 Obt API / ECharts / 主题变量；不改变回测引擎与数据口径。
   ===================================================================== */
(function () {
    'use strict';
    var O = window.Obt;
    if (!O) return;

    var RED = '#d92b2b', GREEN = '#0f9e4f', BLUE = '#2f6feb';
    var MA_COLORS = {ma5: '#ffffff', ma10: '#eab308', ma20: '#ec4899', ma50: '#22c55e'};

    function esc(v) {
        return String(v == null ? '' : v).replace(/[&<>"]/g, function (c) {
            return {'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;'}[c];
        });
    }

    function num(v) {
        var n = Number(v);
        return isFinite(n) ? n : null;
    }

    function fmtPrice(v) {
        v = num(v);
        return v == null ? '—' : v.toFixed(4);
    }

    function isIndexUnderlying(code) {
        return /^(IH|IF|IM)/i.test(String(code || ''));
    }

    function fmtStrike(v, underlyingCode) {
        v = num(v);
        if (v == null) return '—';
        var d = isIndexUnderlying(underlyingCode) ? 0 : 4;
        return v.toLocaleString('en-US', {minimumFractionDigits: d, maximumFractionDigits: d});
    }

    function fmtQty(v) {
        v = num(v);
        return v == null ? '—' : Math.round(v).toLocaleString('en-US');
    }

    function fmtMoney(v, sign) {
        v = num(v);
        if (v == null) return '—';
        var a = Math.abs(v), body;
        if (a >= 100000000) body = (a / 100000000).toLocaleString('en-US', {
            minimumFractionDigits: 2,
            maximumFractionDigits: 2
        }) + '亿';
        else if (a >= 10000) body = (a / 10000).toLocaleString('en-US', {
            minimumFractionDigits: 2,
            maximumFractionDigits: 2
        }) + '万';
        else body = a.toLocaleString('en-US', {minimumFractionDigits: 2, maximumFractionDigits: 2});
        return (sign ? (v > 0 ? '+' : v < 0 ? '-' : '') : (v < 0 ? '-' : '')) + '¥' + body;
    }

    function fmtPct(v, plus) {
        v = num(v);
        return v == null ? '—' : (plus && v > 0 ? '+' : '') + v.toFixed(2) + '%';
    }

    function tone(v) {
        v = num(v);
        return v == null ? 'flat' : v > 0 ? 'up' : v < 0 ? 'down' : 'flat';
    }

    function shortDate(v) {
        return String(v || '').slice(5);
    }

    function clsForDir(dir) {
        return dir === 'B' ? 'b' : 's';
    }

    function dirName(t) {
        return Number(t.tradeType) === 2 ? '卖出' : '买入';
    }

    function badgeHtml(e, solid) {
        return '<span class="cb-badge ' + (e.dir === 'B' ? (solid ? 'b-solid' : 'b') : (solid ? 's-solid' : 's')) + '">' + e.dir + '</span>';
    }

    /** 交易数据来自 obt_trade；成本均价 / 实现盈亏与 OptionBtEngine 同口径：
     *  买入：加权平均成本，不含手续费；卖出：已实现 = (卖价 - 均价) × 数量 × 乘数 - 卖费。 */
    function buildEvents(trades, multiplier) {
        var mult = Number(multiplier) || 1;
        var sorted = (trades || []).slice().sort(function (a, b) {
            var d = String(a.tradeDate || '').localeCompare(String(b.tradeDate || ''));
            if (d !== 0) return d;
            var sa = Number(a.seq) || 0, sb = Number(b.seq) || 0;
            if (sa !== sb) return sa - sb;
            return (Number(a.id) || 0) - (Number(b.id) || 0);
        });
        var qty = 0, avg = 0, realized = 0;
        return sorted.map(function (t, i) {
            var p = num(t.price) || 0;
            var q = Number(t.qty) || 0;
            var fee = num(t.fee) || 0;
            var preQty = qty;
            var preAvg = avg;
            var pnlPct = null, eventPnl = 0;

            if (Number(t.tradeType) === 1) {
                var newQty = t.qtyAfter != null ? Number(t.qtyAfter) : preQty + q;
                avg = newQty > 0 ? (preAvg * preQty + p * q) / newQty : 0;
                qty = newQty;
            } else {
                eventPnl = (p - preAvg) * q * mult - fee;
                realized += eventPnl;
                pnlPct = preAvg > 0 ? (p / preAvg - 1) * 100 : null;
                qty = t.qtyAfter != null ? Number(t.qtyAfter) : preQty - q;
                if (qty === 0) avg = 0;
            }

            return Object.assign({}, t, {
                index: i,
                dir: Number(t.tradeType) === 1 ? 'B' : 'S',
                dirName: dirName(t),
                avgAfter: qty > 0 ? avg : 0,
                qtyAfterCalc: qty,
                eventPnl: eventPnl,
                realizedAfter: realized,
                pnlPct: pnlPct,
                markPct: null
            });
        });
    }

    /** 买入日以当日收盘标记浮动收益率；卖出事件使用本笔实现收益率。 */
    function attachMarkPct(events, bars) {
        var map = {};
        (bars || []).forEach(function (b) {
            map[b.date] = b;
        });
        (events || []).forEach(function (e) {
            var b = map[e.tradeDate];
            e.markPct = b && e.qtyAfterCalc > 0 && e.avgAfter > 0
                ? (Number(b.close) / e.avgAfter - 1) * 100 : null;
        });
        return events;
    }

    function eventReturn(e) {
        return e.dir === 'B' ? e.markPct : e.pnlPct;
    }

    function eventReturnHtml(e) {
        var r = eventReturn(e);
        return r == null ? '<span class="dim">—</span>' : '<span class="' + tone(r) + '">' + fmtPct(r, true) + '</span>';
    }

    function summarize(events) {
        var ls = events || [];
        var last = ls.length ? ls[ls.length - 1] : null;
        var buy = ls.filter(function (e) {
            return e.dir === 'B';
        });
        var sell = ls.filter(function (e) {
            return e.dir === 'S';
        });
        return {
            buyCount: buy.length, sellCount: sell.length,
            buyAmount: buy.reduce(function (s, e) {
                return s + Number(e.amount || 0);
            }, 0),
            sellAmount: sell.reduce(function (s, e) {
                return s + Number(e.amount || 0);
            }, 0),
            fee: ls.reduce(function (s, e) {
                return s + Number(e.fee || 0);
            }, 0),
            realized: last ? last.realizedAfter : 0,
            finalQty: last ? last.qtyAfterCalc : 0
        };
    }

    /* ---------------------------------------------------------------------------------------------
       K 线 + B/S marker
       --------------------------------------------------------------------------------------------- */
    function chartTheme() {
        var t = O.chartTheme ? O.chartTheme() : {};
        var cs = getComputedStyle(document.documentElement);
        return {
            axis: t.axis || '#8d9db5', grid: t.grid || 'rgba(125,145,175,.1)',
            tooltipBg: t.tooltipBg || 'rgba(10,15,24,.95)', tooltipBorder: t.tooltipBorder || 'rgba(255,255,255,.12)',
            tooltipText: t.tooltipText || '#dbe6f5',
            up: t.up || cs.getPropertyValue('--up').trim() || RED,
            down: t.down || cs.getPropertyValue('--down').trim() || GREEN,
            text: cs.getPropertyValue('--text').trim() || '#17202c',
            text2: cs.getPropertyValue('--text-2').trim() || '#475569',
            muted: cs.getPropertyValue('--muted').trim() || '#7c8ba1'
        };
    }

    function groupByDate(events) {
        var map = {};
        (events || []).forEach(function (e) {
            (map[e.tradeDate] || (map[e.tradeDate] = [])).push(e);
        });
        return Object.keys(map).sort().map(function (d) {
            return {date: d, list: map[d]};
        });
    }

    function safeEcharts() {
        return window.echarts || null;
    }

    function maSeries(bars, t) {
        return [5, 10, 20, 50].map(function (n) {
            var key = 'ma' + n;
            var c = MA_COLORS[key];
            var style = {color: c, width: 1.3};
            if (n === 5) {
                // MA5 is white as requested; on the light B theme add a dark halo so it stays visible.
                var light = (document.documentElement.getAttribute('data-theme') || 'a') === 'b';
                style.shadowColor = light ? 'rgba(15,23,42,.68)' : 'rgba(0,0,0,.35)';
                style.shadowBlur = light ? 2.4 : 1.5;
            }
            return {
                id: 'cb' + key.toUpperCase(), name: 'MA' + n, type: 'line', xAxisIndex: 0, yAxisIndex: 0, z: 4,
                showSymbol: false, connectNulls: false, smooth: false, silent: true,
                data: bars.map(function (b) {
                    return b[key] == null ? null : Number(b[key]);
                }),
                lineStyle: style, itemStyle: {color: c}, emphasis: {disabled: true}
            };
        });
    }

    /**
     * @param el product container
     * @param opts.onSelect(eventId), opts.onDateSelect(date)
     */
    function createKline(el, opts) {
        opts = opts || {};
        var ec = safeEcharts();
        if (!ec) {
            el.innerHTML = '<div class="cb-empty-state">ECharts 未加载</div>';
            return noopChart();
        }
        var chart = ec.init(el);
        var state = {events: opts.events || [], bars: opts.bars || [], selectedId: opts.selectedId || null};
        var barMap = {}, ro = null;

        function paint() {
            var t = chartTheme();
            var bars = state.bars || [], events = state.events || [];
            barMap = {};
            bars.forEach(function (b) {
                barMap[b.date] = b;
            });
            var dates = bars.map(function (b) {
                return b.date;
            });
            var buyData = groupByDate(events.filter(function (e) {
                return e.dir === 'B';
            })).map(function (g) {
                var b = barMap[g.date];
                if (!b) return null;
                return {
                    value: [g.date, Number(b.low) * 0.955], eventIds: g.list.map(function (e) {
                        return e.id;
                    }), count: g.list.length
                };
            }).filter(Boolean);
            var sellData = groupByDate(events.filter(function (e) {
                return e.dir === 'S';
            })).map(function (g) {
                var b = barMap[g.date];
                if (!b) return null;
                return {
                    value: [g.date, Number(b.high) * 1.045], eventIds: g.list.map(function (e) {
                        return e.id;
                    }), count: g.list.length
                };
            }).filter(Boolean);
            var selected = state.selectedId != null ? events.filter(function (e) {
                return String(e.id) === String(state.selectedId);
            })[0] : null;
            var markLine = selected && barMap[selected.tradeDate] ? [{xAxis: selected.tradeDate}] : [];
            var candles = bars.map(function (b) {
                return [Number(b.open), Number(b.close), Number(b.low), Number(b.high)];
            });
            var volumes = bars.map(function (b) {
                return {
                    value: Number(b.vol),
                    itemStyle: {color: Number(b.close) >= Number(b.open) ? withAlpha(t.up, .46) : withAlpha(t.down, .46)}
                };
            });
            // Dense histories (e.g. 80+ bars) need smaller markers; sparse histories keep larger readable markers.
            var denseMarkers = bars.length >= 70;
            var markerSize = denseMarkers ? 13 : 18;
            var markerFont = denseMarkers ? 8.5 : 10;

            chart.setOption({
                animation: false,
                backgroundColor: 'transparent',
                textStyle: {
                    fontFamily: '-apple-system,BlinkMacSystemFont,"PingFang SC","Microsoft YaHei",sans-serif',
                    color: t.muted
                },
                grid: [{left: 51, right: 16, top: 18, height: '58%'}, {left: 51, right: 16, top: '72%', height: '16%'}],
                xAxis: [
                    {
                        type: 'category',
                        data: dates,
                        gridIndex: 0,
                        boundaryGap: true,
                        axisLine: {lineStyle: {color: t.grid}},
                        axisTick: {show: false},
                        axisLabel: {show: false}
                    },
                    {
                        type: 'category',
                        data: dates,
                        gridIndex: 1,
                        boundaryGap: true,
                        axisLine: {lineStyle: {color: t.grid}},
                        axisTick: {show: false},
                        axisLabel: {
                            color: t.axis, fontSize: 9, margin: 8, formatter: function (v) {
                                return shortDate(v);
                            }
                        }
                    }
                ],
                yAxis: [
                    {
                        scale: true,
                        gridIndex: 0,
                        splitNumber: 4,
                        axisLabel: {
                            color: t.axis, fontSize: 9, margin: 8, formatter: function (v) {
                                return Number(v) >= 1 ? Number(v).toFixed(2) : Number(v).toFixed(4);
                            }
                        },
                        splitLine: {lineStyle: {color: t.grid}},
                        axisLine: {show: false}
                    },
                    {
                        scale: true,
                        gridIndex: 1,
                        splitNumber: 2,
                        axisLabel: {
                            color: t.axis, fontSize: 8, formatter: function (v) {
                                return Number(v) >= 10000 ? (Number(v) / 10000).toFixed(0) + '万' : String(v);
                            }
                        },
                        splitLine: {show: false},
                        axisLine: {show: false}
                    }
                ],
                dataZoom: [{type: 'inside', xAxisIndex: [0, 1], start: 0, end: 100}],
                tooltip: {
                    trigger: 'axis',
                    confine: true,
                    backgroundColor: t.tooltipBg,
                    borderColor: t.tooltipBorder,
                    borderWidth: 1,
                    padding: [9, 11],
                    textStyle: {color: t.tooltipText, fontSize: 11},
                    axisPointer: {
                        type: 'cross',
                        crossStyle: {color: t.axis, type: 'dashed'},
                        lineStyle: {color: t.axis, type: 'dashed'}
                    },
                    extraCssText: 'border-radius:8px;box-shadow:0 9px 28px rgba(0,0,0,.22);font-family:-apple-system,BlinkMacSystemFont,"PingFang SC",sans-serif;',
                    formatter: function (params) {
                        var date = params && params.length ? params[0].axisValue : null;
                        var b = date && barMap[date];
                        if (!b) return '';
                        var h = '<div style="font-weight:700;font-family:ui-monospace,monospace;margin-bottom:4px">' + esc(date) + '</div>';
                        h += '<div style="font-size:10px;line-height:1.7;opacity:.82">开 ' + fmtPrice(b.open) + '　高 ' + fmtPrice(b.high) + '<br>低 ' + fmtPrice(b.low) + '　收 <b>' + fmtPrice(b.close) + '</b>　量 ' + fmtQty(b.vol) + '</div>';
                        var maHtml = '';
                        [5, 10, 20, 50].forEach(function (n) {
                            var v = b['ma' + n];
                            if (v == null) return;
                            var c = MA_COLORS['ma' + n];
                            maHtml += '<span style="color:' + c + ';margin-right:7px">MA' + n + ' ' + Number(v).toFixed(4) + '</span>';
                        });
                        if (maHtml) h += '<div style="font-size:10px;line-height:1.7">' + maHtml + '</div>';
                        var list = groupByDate(events).filter(function (g) {
                            return g.date === date;
                        })[0];
                        if (list) {
                            h += '<div style="height:1px;opacity:.25;background:currentColor;margin:6px 0 5px"></div>';
                            list.list.forEach(function (e) {
                                h += '<div style="margin-top:3px"><b style="display:inline-block;min-width:15px;color:' + (e.dir === 'B' ? t.up : t.down) + '">' + e.dir + '</b> ' + fmtPrice(e.price) + ' × ' + fmtQty(e.qty) + '张 <span style="opacity:.7">' + fmtMoney(e.amount) + '</span></div>';
                            });
                        }
                        return h;
                    }
                },
                series: [
                    {
                        id: 'cbKline',
                        name: 'K线',
                        type: 'candlestick',
                        data: candles,
                        xAxisIndex: 0,
                        yAxisIndex: 0,
                        barMaxWidth: 9,
                        itemStyle: {color: t.up, color0: t.down, borderColor: t.up, borderColor0: t.down},
                        markLine: {
                            symbol: ['none', 'none'],
                            silent: true,
                            animation: false,
                            label: {show: false},
                            lineStyle: {color: BLUE, type: 'dashed', width: 1.5},
                            data: markLine
                        }
                    },
                    {
                        id: 'cbVolume',
                        name: '成交量',
                        type: 'bar',
                        data: volumes,
                        xAxisIndex: 1,
                        yAxisIndex: 1,
                        barMaxWidth: 10
                    },
                    ...maSeries(bars, t),
                    {
                        id: 'cbBuy',
                        name: 'B 买入',
                        type: 'scatter',
                        data: buyData,
                        xAxisIndex: 0,
                        yAxisIndex: 0,
                        z: 10,
                        symbol: 'circle',
                        symbolSize: markerSize,
                        itemStyle: {
                            color: t.up,
                            borderColor: t.tooltipBg,
                            borderWidth: 1.1,
                            shadowBlur: denseMarkers ? 2.5 : 4,
                            shadowColor: withAlpha(t.up, .25)
                        },
                        label: {
                            show: true,
                            color: '#fff',
                            fontSize: markerFont,
                            fontWeight: 800,
                            fontFamily: 'ui-monospace,monospace',
                            formatter: function (p) {
                                return 'B' + (p.data.count > 1 ? p.data.count : '');
                            }
                        }
                    },
                    {
                        id: 'cbSell',
                        name: 'S 卖出',
                        type: 'scatter',
                        data: sellData,
                        xAxisIndex: 0,
                        yAxisIndex: 0,
                        z: 10,
                        symbol: 'circle',
                        symbolSize: markerSize,
                        itemStyle: {
                            color: t.down,
                            borderColor: t.tooltipBg,
                            borderWidth: 1.1,
                            shadowBlur: denseMarkers ? 2.5 : 4,
                            shadowColor: withAlpha(t.down, .25)
                        },
                        label: {
                            show: true,
                            color: '#fff',
                            fontSize: markerFont,
                            fontWeight: 800,
                            fontFamily: 'ui-monospace,monospace',
                            formatter: function (p) {
                                return 'S' + (p.data.count > 1 ? p.data.count : '');
                            }
                        }
                    }
                ]
            }, true);
        }

        chart.on('click', function (p) {
            if (!p || !p.data) return;
            var eventIds = p.data.eventIds;
            if (eventIds && eventIds.length && opts.onSelect) opts.onSelect(eventIds[0]);
        });
        chart.on('click', 'series', function (p) {
            if (p && p.componentType === 'series' && p.seriesType === 'candlestick' && opts.onDateSelect) opts.onDateSelect(p.name);
        });
        window.addEventListener('resize', function () {
            clearTimeout(ro);
            ro = setTimeout(function () {
                chart.resize();
            }, 120);
        });
        if (window.ResizeObserver) {
            var roObs = new ResizeObserver(function () {
                try {
                    chart.resize();
                } catch (e) {
                }
            });
            roObs.observe(el);
        }
        var disposed = false;

        function onTheme() {
            if (disposed) return;
            paint();
            chart.resize();
        }

        window.addEventListener('obt-theme', onTheme);
        paint();
        return {
            chart: chart,
            update: function (events, bars, selectedId) {
                state.events = events === undefined ? state.events : events;
                state.bars = bars === undefined ? state.bars : bars;
                state.selectedId = selectedId === undefined ? state.selectedId : selectedId;
                paint();
            },
            select: function (id) {
                state.selectedId = id;
                paint();
            },
            resize: function () {
                try {
                    chart.resize();
                } catch (e) {
                }
            },
            dispose: function () {
                disposed = true;
                window.removeEventListener('obt-theme', onTheme);
                try {
                    chart.dispose();
                } catch (e) {
                }
            }
        };
    }

    function withAlpha(hex, alpha) {
        hex = String(hex || '').trim();
        if (hex.charAt(0) === '#') {
            var h = hex.slice(1);
            if (h.length === 3) h = h[0] + h[0] + h[1] + h[1] + h[2] + h[2];
            if (h.length === 6) {
                var r = parseInt(h.slice(0, 2), 16), g = parseInt(h.slice(2, 4), 16), b = parseInt(h.slice(4, 6), 16);
                return 'rgba(' + r + ',' + g + ',' + b + ',' + alpha + ')';
            }
        }
        return hex;
    }

    function noopChart() {
        return {
            chart: null, update: function () {
            }, select: function () {
            }, resize: function () {
            }, dispose: function () {
            }
        };
    }

    /* ---------------------------------------------------------------------------------------------
       Data loading
       --------------------------------------------------------------------------------------------- */
    async function fetchAllContractTrades(taskId, optionCode) {
        var page = 1, size = 5000, all = [], total = 0;
        for (var guard = 0; guard < 50; guard++) {
            var d = await O.api('/api/option/backtest/' + taskId + '/trades?optionCode=' +
                encodeURIComponent(optionCode) + '&page=' + page + '&size=' + size);
            var list = (d && d.list) || [];
            total = Number(d && d.total) || 0;
            all = all.concat(list);
            if (!list.length || all.length >= total) break;
            page++;
        }
        return {list: all, total: total};
    }

    function normalizeBars(kline) {
        return (kline && kline.klineList ? kline.klineList : []).map(function (b) {
            return Object.assign({}, b, {
                date: String(b.date || '').slice(0, 10),
                open: Number(b.open),
                high: Number(b.high),
                low: Number(b.low),
                close: Number(b.close),
                vol: Number(b.vol)
            });
        }).filter(function (b) {
            return b.date && isFinite(b.close);
        });
    }

    function attachMovingAverages(bars) {
        [5, 10, 20, 50].forEach(function (n) {
            var sum = 0;
            for (var i = 0; i < bars.length; i++) {
                sum += Number(bars[i].close);
                if (i >= n) sum -= Number(bars[i - n].close);
                bars[i]['ma' + n] = i >= n - 1 ? sum / n : null;
            }
        });
        return bars;
    }

    async function loadContract(taskId, optionCode) {
        var code = encodeURIComponent(optionCode);
        var results = await Promise.all([
            O.api('/api/option/kline?code=' + code),
            fetchAllContractTrades(taskId, optionCode),
            O.api('/api/option/backtest/' + taskId)
        ]);
        var kline = results[0] || {};
        var bars = attachMovingAverages(normalizeBars(kline));
        var events = attachMarkPct(buildEvents(results[1].list || [], kline.multiplier), bars);
        return {
            task: results[2] || {},
            kline: kline,
            bars: bars,
            events: events,
            tradeTotal: results[1].total || events.length,
            summary: summarize(events),
            optionCode: optionCode
        };
    }

    function tquoteUrl(ctx) {
        var k = ctx.kline || {};
        var lastEv = ctx.events.length ? ctx.events[ctx.events.length - 1] : null;
        var lastBar = ctx.bars && ctx.bars.length ? ctx.bars[ctx.bars.length - 1] : null;
        var date = (lastEv && lastEv.tradeDate) || (lastBar && lastBar.date) || '';
        var p = new URLSearchParams();
        if (date) p.set('date', date);
        if (k.underlyingCode) p.set('underlying', k.underlyingCode);
        p.set('contract', ctx.optionCode || k.code || '');
        return '/option/option-tquote.html?' + p.toString();
    }

    function themeParam() {
        return O.currentTheme ? O.currentTheme() : 'a';
    }

    function detailUrl(taskId) {
        return '/option-backtest/detail.html?id=' + encodeURIComponent(taskId) + '&theme=' + encodeURIComponent(themeParam());
    }

    function reviewUrl(taskId, code, eventId) {
        var p = new URLSearchParams();
        p.set('taskId', taskId);
        p.set('code', code);
        if (eventId != null && eventId !== '') p.set('event', eventId);
        p.set('theme', themeParam());
        return 'contract-review.html?' + p.toString();
    }

    /* ---------------------------------------------------------------------------------------------
       C · detail page right-side review drawer
       --------------------------------------------------------------------------------------------- */
    var drawerCtx = null;

    function detailDrawerMarkup() {
        return `
<div id="cbReviewRoot" class="cb-review-root" aria-hidden="true">
  <div class="cb-backdrop" data-cb-close></div>
  <aside class="cb-drawer" role="dialog" aria-modal="true" aria-labelledby="cbDrawerTitle">
    <div id="cbHead"></div>
    <div class="cb-tabs">
      <button type="button" class="cb-tab on" data-cb-tab="chart">K线 &amp; B/S</button>
      <button type="button" class="cb-tab" data-cb-tab="ledger">B/S 明细 · <span id="cbTabCount">—</span></button>
      <span class="cb-task-badge" id="cbTaskBadge"></span>
    </div>
    <div class="cb-drawer-body cb-scroll" id="cbDrawerScroll">
      <div id="cbLoading" class="cb-state cb-loading"><span class="cb-spinner"></span><div><b>正在加载合约复盘</b><span>K线 · 回测 B/S 明细</span></div></div>
      <div id="cbError" class="cb-state cb-error" hidden></div>
      <div id="cbContent" hidden>
        <div id="cbChartBlock">
          <div class="cb-summary" id="cbSummary"></div>
          <div class="cb-chart-toolbar">
            <div class="cb-legend"><span><i class="cb-dot b">B</i>买入</span><span><i class="cb-dot s">S</i>卖出</span><span><i class="cb-bar"></i>成交量</span><span><i class="cb-ma-line ma5"></i>MA5</span><span><i class="cb-ma-line ma10"></i>MA10</span><span><i class="cb-ma-line ma20"></i>MA20</span><span><i class="cb-ma-line ma50"></i>MA50</span></div>
            <div class="cb-tag-row"><button type="button" class="cb-chip on" data-cb-days="0">全部</button><button type="button" class="cb-chip" data-cb-days="50">近50日</button><button type="button" class="cb-chip" data-cb-days="20">近20日</button></div>
          </div>
          <div id="cbChart" class="cb-chart"></div>
        </div>
        <div class="cb-table-head"><h3>B/S 成交明细</h3><div class="cb-tag-row" id="cbFilterRow"><button type="button" class="cb-chip on" data-cb-filter="ALL">全部</button><button type="button" class="cb-chip" data-cb-filter="B">买入</button><button type="button" class="cb-chip" data-cb-filter="S">卖出</button></div></div>
        <div class="cb-event-list cb-scroll"><table class="cb-event-table"><thead><tr><th>日期</th><th>方向</th><th class="num">成交价</th><th class="num">数量</th><th class="num">成交额</th><th class="num">成交后持仓</th><th class="num">成交后成本</th><th class="num">收益率</th><th>触发原因</th></tr></thead><tbody id="cbBody"></tbody></table></div>
        <div class="cb-note" id="cbNote">点击 B/S 圆点或明细行 → 蓝色虚线定位到对应 K 线；不离开当前回测表格上下文。</div>
      </div>
    </div>
  </aside>
</div>`;
    }

    function ensureDetailDrawer() {
        if (drawerCtx && document.getElementById('cbReviewRoot')) return drawerCtx;
        var host = document.createElement('div');
        host.innerHTML = detailDrawerMarkup();
        document.body.appendChild(host.firstElementChild);
        var root = document.getElementById('cbReviewRoot');
        drawerCtx = {
            root: root,
            chart: null,
            state: null,
            seq: 0,
            lastFocus: null,
            loading: document.getElementById('cbLoading'),
            error: document.getElementById('cbError'),
            content: document.getElementById('cbContent'),
            body: document.getElementById('cbBody'),
            head: document.getElementById('cbHead')
        };
        root.addEventListener('click', onDetailRootClick);
        document.addEventListener('keydown', function (ev) {
            if (ev.key === 'Escape' && root.classList.contains('open')) {
                closeDetailDrawer();
                return;
            }
            if (!root.classList.contains('open')) return;
            if (document.getElementById('cbReviewRoot').contains(ev.target) && ev.key === 'Tab') {
                // small focus trap: keep keyboard focus inside drawer
                var focusables = root.querySelectorAll('a[href],button:not([disabled]),[tabindex]:not([tabindex="-1"])');
                if (!focusables.length) return;
                var first = focusables[0], last = focusables[focusables.length - 1];
                if (ev.shiftKey && document.activeElement === first) {
                    ev.preventDefault();
                    last.focus();
                } else if (!ev.shiftKey && document.activeElement === last) {
                    ev.preventDefault();
                    first.focus();
                }
            }
        });
        return drawerCtx;
    }

    function initDetail() {
        if (document.getElementById('cbReviewRoot')) return;
        ensureDetailDrawer();
        document.addEventListener('click', function (ev) {
            var btn = ev.target.closest('.contract-review-link');
            if (!btn) return;
            ev.preventDefault();
            ev.stopPropagation();
            var taskId = Number(O.qs('id', 0));
            if (!taskId) return;
            openDetailDrawer(taskId, btn.getAttribute('data-option-code'));
        });
    }

    function showDetailState(kind, message) {
        if (!drawerCtx) return;
        drawerCtx.loading.hidden = kind !== 'loading';
        drawerCtx.error.hidden = kind !== 'error';
        drawerCtx.content.hidden = kind !== 'content';
        if (kind === 'error') {
            drawerCtx.error.innerHTML = '<div class="cb-empty-state"><b>加载失败</b><span>' + esc(message || '请稍后重试') + '</span><button type="button" class="cb-btn cb-btn-primary" data-cb-retry>重试</button></div>';
        }
    }

    function detailHeaderHtml(ctx) {
        var k = ctx.kline || {};
        var cp = String(k.callPutType || '').toUpperCase() === 'C' ? '认购 C' : '认沽 P';
        var task = ctx.task || {};
        var events = ctx.events || [];
        var lastEv = events.length ? events[events.length - 1] : null;
        return `<div class="cb-drawer-head">
          <div class="cb-title-main">
            <h2 id="cbDrawerTitle">${esc(k.name || ctx.optionCode)} <span class="cb-pill ${cp === '认购 C' ? 'c' : 'p'}">${cp}</span></h2>
            <div class="cb-title-sub"><span class="cb-pill">${esc(k.underlyingName || '')} · ${esc(k.underlyingCode || '')}</span><span class="cb-pill">行权价 ${fmtStrike(k.strikePrice, k.underlyingCode)}</span><span class="cb-pill">到期 ${esc(k.endDate || '')}</span><span class="cb-mono cb-muted">${esc(k.code || ctx.optionCode)}</span></div>
          </div>
          <div class="cb-head-actions">
            <a class="cb-btn" href="${esc(tquoteUrl(ctx))}" target="_blank" rel="noopener noreferrer">T型报价 ↗</a>
            <a class="cb-btn cb-btn-primary" id="cbDeepLink" target="_blank" rel="noopener noreferrer" href="${esc(reviewUrl(task.id || O.qs('id', ''), ctx.optionCode, lastEv ? lastEv.id : ''))}">深度复盘 ↗</a>
            <button type="button" class="cb-icon-close" data-cb-close aria-label="关闭">×</button>
          </div>
        </div>
        <div class="cb-context-strip"><b>回测 B/S 标注</b><span><span class="cb-badge b-solid">B</span> ${ctx.summary.buyCount} 笔买入</span><span><span class="cb-badge s-solid">S</span> ${ctx.summary.sellCount} 笔卖出</span><span class="cb-sep"></span><span>任务 #${esc(task.id || O.qs('id', ''))} · ${esc(task.taskNo || '')}</span></div>`;
    }

    function detailSummaryHtml(s) {
        return '<div class="cb-mini"><span>已实现盈亏</span><b class="' + tone(s.realized) + '">' + fmtMoney(s.realized, true) + '</b></div>'
            + '<div class="cb-mini"><span>买入总额</span><b>' + fmtMoney(s.buyAmount) + '</b></div>'
            + '<div class="cb-mini"><span>卖出总额</span><b>' + fmtMoney(s.sellAmount) + '</b></div>'
            + '<div class="cb-mini"><span>交易费用</span><b>' + fmtMoney(s.fee) + '</b></div>';
    }

    function detailRowsHtml(list, selectedId) {
        if (!list.length) return '<tr><td class="cb-table-empty" colspan="9">该合约在本回测任务中暂无 B/S 成交记录</td></tr>';
        return list.map(function (e) {
            return '<tr data-event-id="' + esc(e.id) + '" class="' + (String(e.id) === String(selectedId) ? 'selected' : '') + '">' +
                '<td class="cb-date">' + esc(e.tradeDate) + '</td><td>' + badgeHtml(e) + '</td>' +
                '<td class="num">' + fmtPrice(e.price) + '</td><td class="num">' + fmtQty(e.qty) + '</td>' +
                '<td class="num">' + fmtMoney(e.amount) + '</td><td class="num">' + fmtQty(e.qtyAfterCalc) + '</td>' +
                '<td class="num">' + (e.avgAfter ? fmtPrice(e.avgAfter) : '—') + '</td>' +
                '<td class="num">' + eventReturnHtml(e) + '</td>' +
                '<td class="cb-why" title="' + esc(e.reasonDesc) + '">' + esc(e.reasonDesc) + '</td></tr>';
        }).join('');
    }

    function detailTableEvents(state) {
        var ls = state.events.slice().reverse();
        if (state.filter !== 'ALL') ls = ls.filter(function (e) {
            return e.dir === state.filter;
        });
        return ls;
    }

    function detailBars(state) {
        return state.days ? state.bars.slice(-state.days) : state.bars;
    }

    function detailChartEvents(state) {
        var dates = detailBars(state).map(function (b) {
            return b.date;
        });
        var ls = state.events.filter(function (e) {
            return dates.indexOf(e.tradeDate) >= 0;
        });
        if (state.filter !== 'ALL') ls = ls.filter(function (e) {
            return e.dir === state.filter;
        });
        return ls;
    }

    function paintDetail() {
        if (!drawerCtx || !drawerCtx.state) return;
        var st = drawerCtx.state;
        var ls = detailTableEvents(st);
        if (!ls.some(function (e) {
            return String(e.id) === String(st.selectedId);
        })) {
            st.selectedId = ls.length ? String(ls[0].id) : null;
        }
        drawerCtx.body.innerHTML = detailRowsHtml(ls, st.selectedId);
        var s = st.summary;
        document.getElementById('cbSummary').innerHTML = detailSummaryHtml(s);
        document.getElementById('cbTabCount').textContent = String(st.events.length);
        document.getElementById('cbTaskBadge').textContent = '回测任务 #' + esc(st.task.id || '');
        document.querySelectorAll('#cbReviewRoot [data-cb-filter]').forEach(function (b) {
            b.classList.toggle('on', b.getAttribute('data-cb-filter') === st.filter);
            if (b.getAttribute('data-cb-filter') === 'ALL') b.textContent = '全部 ' + st.events.length;
            if (b.getAttribute('data-cb-filter') === 'B') b.textContent = '买入 ' + s.buyCount;
            if (b.getAttribute('data-cb-filter') === 'S') b.textContent = '卖出 ' + s.sellCount;
        });
        document.querySelectorAll('#cbReviewRoot [data-cb-days]').forEach(function (b) {
            b.classList.toggle('on', Number(b.getAttribute('data-cb-days')) === Number(st.days));
        });
        var deep = document.getElementById('cbDeepLink');
        if (deep) deep.href = reviewUrl(st.task.id, st.optionCode, st.selectedId);
        if (drawerCtx.chart) drawerCtx.chart.update(detailChartEvents(st), detailBars(st), st.selectedId);
    }

    async function openDetailDrawer(taskId, optionCode, trigger) {
        if (!optionCode) return;
        var ctx = ensureDetailDrawer();
        ctx.lastFocus = trigger || document.activeElement;
        ctx.lastTaskId = taskId;
        ctx.lastOptionCode = optionCode;
        ctx.seq++;
        var seq = ctx.seq;
        ctx.root.classList.add('open');
        ctx.root.setAttribute('aria-hidden', 'false');
        document.body.classList.add('cb-no-scroll');
        ctx.state = null;
        document.getElementById('cbHead').innerHTML = '';
        document.getElementById('cbTaskBadge').textContent = '';
        showDetailState('loading');
        var closeBtn = ctx.root.querySelector('[data-cb-close]');
        if (closeBtn) closeBtn.focus();

        try {
            var loaded = await loadContract(taskId, optionCode);
            if (seq !== ctx.seq || !ctx.root.classList.contains('open')) return;
            if (!loaded.bars.length) throw new Error('未获取到该合约的 K 线数据');
            var st = {
                task: loaded.task, kline: loaded.kline, optionCode: loaded.optionCode,
                bars: loaded.bars, events: loaded.events, summary: loaded.summary,
                filter: 'ALL', days: 0, tab: 'chart',
                selectedId: loaded.events.length ? String(loaded.events[loaded.events.length - 1].id) : null
            };
            ctx.state = st;
            ctx.head.innerHTML = detailHeaderHtml(loaded);
            showDetailState('content');
            if (!ctx.chart) {
                ctx.chart = createKline(document.getElementById('cbChart'), {
                    events: detailChartEvents(st), bars: detailBars(st), selectedId: st.selectedId,
                    onSelect: function (id) {
                        selectDetailEvent(id);
                    },
                    onDateSelect: function (date) {
                        var found = st.events.filter(function (e) {
                            return e.tradeDate === date;
                        })[0];
                        if (found) selectDetailEvent(found.id);
                    }
                });
            }
            ctx.root.classList.toggle('cb-ledger-mode', false);
            paintDetail();
            setTimeout(function () {
                ctx.chart && ctx.chart.resize();
            }, 60);
        } catch (e) {
            if (seq !== ctx.seq) return;
            showDetailState('error', e && e.message ? e.message : String(e));
        }
    }

    function closeDetailDrawer() {
        if (!drawerCtx || !drawerCtx.root.classList.contains('open')) return;
        drawerCtx.seq++;
        drawerCtx.root.classList.remove('open');
        drawerCtx.root.setAttribute('aria-hidden', 'true');
        document.body.classList.remove('cb-no-scroll');
        var lf = drawerCtx.lastFocus;
        if (lf && typeof lf.focus === 'function') {
            try {
                lf.focus();
            } catch (e) {
            }
        }
    }

    function selectDetailEvent(id) {
        if (!drawerCtx || !drawerCtx.state) return;
        var st = drawerCtx.state;
        var ev = st.events.filter(function (e) {
            return String(e.id) === String(id);
        })[0];
        if (!ev) return;
        st.selectedId = String(ev.id);
        if (st.filter !== 'ALL' && ev.dir !== st.filter) st.filter = 'ALL';
        paintDetail();
    }

    function onDetailRootClick(ev) {
        if (!drawerCtx) return;
        if (ev.target.closest('[data-cb-close]')) {
            closeDetailDrawer();
            return;
        }
        if (ev.target.closest('[data-cb-retry]')) {
            if (!drawerCtx.lastTaskId || !drawerCtx.lastOptionCode) return;
            openDetailDrawer(drawerCtx.lastTaskId, drawerCtx.lastOptionCode, drawerCtx.lastFocus);
            return;
        }
        var tab = ev.target.closest('[data-cb-tab]');
        if (tab && drawerCtx.state) {
            drawerCtx.state.tab = tab.getAttribute('data-cb-tab');
            drawerCtx.root.classList.toggle('cb-ledger-mode', drawerCtx.state.tab === 'ledger');
            document.querySelectorAll('#cbReviewRoot [data-cb-tab]').forEach(function (b) {
                b.classList.toggle('on', b.getAttribute('data-cb-tab') === drawerCtx.state.tab);
            });
            if (drawerCtx.state.tab === 'chart') setTimeout(function () {
                drawerCtx.chart && drawerCtx.chart.resize();
            }, 40);
            return;
        }
        var flt = ev.target.closest('[data-cb-filter]');
        if (flt && drawerCtx.state) {
            drawerCtx.state.filter = flt.getAttribute('data-cb-filter');
            paintDetail();
            return;
        }
        var days = ev.target.closest('[data-cb-days]');
        if (days && drawerCtx.state) {
            drawerCtx.state.days = Number(days.getAttribute('data-cb-days'));
            paintDetail();
            setTimeout(function () {
                drawerCtx.chart && drawerCtx.chart.resize();
            }, 30);
            return;
        }
        var row = ev.target.closest('#cbBody tr[data-event-id]');
        if (row && drawerCtx.state) {
            selectDetailEvent(row.getAttribute('data-event-id'));
            return;
        }
    }

    /* ---------------------------------------------------------------------------------------------
       E · standalone three-pane review workspace
       --------------------------------------------------------------------------------------------- */
    var reviewCtx = null;

    function reviewDetailHtml(e) {
        if (!e) return '<div class="cb-empty-state">未选择 B/S 事件</div>';
        var ret = eventReturn(e);
        return '<div class="cb-detail-head"><div class="cb-detail-kicker">' + badgeHtml(e, true) +
            '<span class="cb-mono cb-muted">' + esc(e.tradeDate) + '</span><span class="cb-pill cb-blue" style="margin-left:auto">' + esc(e.reasonCode) + '</span></div>' +
            '<h2>' + (e.dir === 'B' ? '买入' : '卖出') + '事件详情</h2><div class="cb-detail-sub">' + esc(e.reasonDesc) + '</div></div>' +
            '<div class="cb-detail-body"><div class="cb-detail-price"><span class="cb-big">' + fmtPrice(e.price) +
            '</span><span class="cb-small">成交价</span><span class="cb-small" style="margin-left:auto">' + esc(String(e.tradeTime || '').slice(0, 5)) + '</span></div>' +
            '<dl class="cb-detail-grid">' +
            '<div><dt>成交数量</dt><dd>' + fmtQty(e.qty) + ' 张</dd></div>' +
            '<div><dt>成交金额</dt><dd>' + fmtMoney(e.amount) + '</dd></div>' +
            '<div><dt>手续费</dt><dd>' + fmtMoney(e.fee) + '</dd></div>' +
            '<div><dt>成交后持仓</dt><dd>' + fmtQty(e.qtyAfterCalc) + ' 张</dd></div>' +
            '<div><dt>成交后成本</dt><dd>' + (e.avgAfter ? fmtPrice(e.avgAfter) : '—') + '</dd></div>' +
            '<div><dt>本笔收益率</dt><dd>' + eventReturnHtml(e) + '</dd></div>' +
            '<div><dt>本笔已实现</dt><dd class="' + (e.dir === 'S' ? tone(e.eventPnl) : '') + '">' + (e.dir === 'S' ? fmtMoney(e.eventPnl, true) : '—') + '</dd></div>' +
            '<div><dt>累计已实现</dt><dd class="' + tone(e.realizedAfter) + '">' + fmtMoney(e.realizedAfter, true) + '</dd></div>' +
            '<div><dt>所属周期</dt><dd>#' + esc(e.cycleId) + '</dd></div>' +
            '<div><dt>触发值</dt><dd>' + (e.triggerValue == null ? '—' : Number(e.triggerValue).toFixed(1)) + '</dd></div>' +
            '</dl><div class="cb-reason"><small>触发原因</small>' + esc(e.reasonDesc) + ' <span class="cb-mono cb-dim">(' + esc(e.reasonCode) + ')</span></div>' +
            '<div class="cb-detail-note">点击左侧事件或 K 线 B/S 圆点联动 · ↑↓ 切换 · 数据来自回测成交记录与合约日 K 线</div></div>';
    }

    function reviewRowHtml(e, selectedId) {
        var ret = eventReturn(e);
        return '<div class="cb-event-row ' + (String(e.id) === String(selectedId) ? 'selected' : '') + '" data-event-id="' + esc(e.id) + '">' +
            '<div class="cb-event-top">' + badgeHtml(e) + '<span class="cb-event-date">' + esc(e.tradeDate) + '</span><span class="cb-event-price">' + fmtPrice(e.price) + '</span></div>' +
            '<div class="cb-event-second"><span>× ' + fmtQty(e.qty) + ' 张</span><span>' + fmtMoney(e.amount) + '</span><span class="cb-event-ret ' + tone(ret) + '">' + (ret == null ? '—' : fmtPct(ret, true)) + '</span></div>' +
            '<div class="cb-event-why" title="' + esc(e.reasonDesc) + '">' + esc(e.reasonDesc) + '</div></div>';
    }

    function reviewSummaryHtml(s) {
        return '<div class="cbr-item"><span>本轮已实现盈亏</span><b class="' + tone(s.realized) + '">' + fmtMoney(s.realized, true) + '</b></div>' +
            '<div class="cbr-item"><span>买入总额 / 卖出总额</span><b class="cbr-small-value">' + fmtMoney(s.buyAmount) + ' / ' + fmtMoney(s.sellAmount) + '</b></div>' +
            '<div class="cbr-item"><span>交易费用</span><b>' + fmtMoney(s.fee) + '</b></div>' +
            '<div class="cbr-item"><span>期末持仓</span><b>' + fmtQty(s.finalQty) + ' <small>张</small></b></div>';
    }

    function initReview() {
        var params = new URLSearchParams(location.search);
        var taskId = Number(params.get('taskId') || params.get('id') || 0);
        var optionCode = params.get('code') || params.get('optionCode') || '';
        var initialEvent = params.get('event') || null;
        var loading = document.getElementById('crLoading');
        var error = document.getElementById('crError');
        var workspace = document.getElementById('crWorkspace');
        if (!taskId || !optionCode) {
            loading.hidden = true;
            workspace.hidden = true;
            error.hidden = false;
            error.innerHTML = '<div class="cb-empty-state"><b>缺少复盘参数</b><span>请从回测详情的「深度复盘」入口打开。</span><a class="cb-btn" href="/option-backtest/list.html">返回任务列表</a></div>';
            return;
        }

        O.api('/api/option/backtest/' + taskId).then(function (task) {
            var back = document.getElementById('crBackLink');
            if (back) back.href = detailUrl(taskId);
            document.getElementById('crTaskNo').textContent = task.taskNo || ('#' + taskId);
            document.getElementById('crBack').href = detailUrl(taskId);
        }).catch(function () {
        });

        function showError(msg) {
            loading.hidden = true;
            workspace.hidden = true;
            error.hidden = false;
            error.innerHTML = '<div class="cb-empty-state"><b>无法加载合约复盘</b><span>' + esc(msg || '请稍后重试') + '</span><a class="cb-btn cb-btn-primary" href="' + detailUrl(taskId) + '">返回回测详情</a></div>';
        }

        loadContract(taskId, optionCode).then(function (ctx) {
            if (!ctx.bars.length) {
                showError('未获取到该合约的 K 线数据');
                return;
            }
            var st = {
                task: ctx.task, kline: ctx.kline, optionCode: optionCode, bars: ctx.bars, events: ctx.events,
                summary: ctx.summary, filter: 'ALL', days: 0, selectedId: null
            };
            var match = initialEvent ? ctx.events.filter(function (e) {
                return String(e.id) === String(initialEvent);
            })[0] : null;
            st.selectedId = String(match ? match.id : (ctx.events.length ? ctx.events[ctx.events.length - 1].id : ''));

            var k = ctx.kline;
            var cp = String(k.callPutType || '').toUpperCase() === 'C' ? '认购 C' : '认沽 P';
            document.getElementById('crTitle').innerHTML = esc(k.name || optionCode) + ' <span class="cb-pill ' + (cp === '认购 C' ? 'c' : 'p') + '">' + cp + '</span>';
            document.getElementById('crMeta').innerHTML =
                '<span>合约 <b class="cb-mono">' + esc(k.code || optionCode) + '</b></span>' +
                '<span>标的 <b>' + esc(k.underlyingName || '') + ' ' + esc(k.underlyingCode || '') + '</b></span>' +
                '<span>行权价 <b class="cb-mono">' + fmtStrike(k.strikePrice, k.underlyingCode) + '</b></span>' +
                '<span>到期 <b>' + esc(k.endDate || '') + '</b></span>' +
                '<span>乘数 <b class="cb-mono">' + fmtQty(k.multiplier) + '</b></span>';
            document.getElementById('crTquote').href = tquoteUrl(ctx);
            document.getElementById('crTaskLine').textContent = '回测 #' + taskId + ' · ' + ((ctx.task && ctx.task.taskNo) || '') + ' · ' + ((ctx.task && ctx.task.startDate) || '') + ' → ' + ((ctx.task && ctx.task.endDate) || '');
            document.title = (k.name || optionCode) + ' · 合约 B/S 复盘';

            var chart = createKline(document.getElementById('crChart'), {
                events: reviewChartEvents(st), bars: reviewBars(st), selectedId: st.selectedId,
                onSelect: function (id) {
                    selectReviewEvent(id);
                },
                onDateSelect: function (date) {
                    var ev = st.events.filter(function (e) {
                        return e.tradeDate === date;
                    })[0];
                    if (ev) selectReviewEvent(ev.id);
                }
            });
            reviewCtx = {state: st, chart: chart, taskId: taskId, optionCode: optionCode};

            function leftList() {
                var ls = st.events.slice().reverse();
                if (st.filter !== 'ALL') ls = ls.filter(function (e) {
                    return e.dir === st.filter;
                });
                return ls;
            }

            function paint() {
                var ls = leftList();
                if (!ls.some(function (e) {
                    return String(e.id) === String(st.selectedId);
                })) {
                    st.selectedId = ls.length ? String(ls[0].id) : '';
                }
                document.getElementById('crCount').textContent = ls.length + ' 笔';
                document.getElementById('crEvents').innerHTML = ls.length ? ls.map(function (e) {
                        return reviewRowHtml(e, st.selectedId);
                    }).join('')
                    : '<div class="cb-empty-state">当前筛选无 B/S 事件</div>';
                var sel = st.events.filter(function (e) {
                    return String(e.id) === String(st.selectedId);
                })[0] || null;
                document.getElementById('crRight').innerHTML = reviewDetailHtml(sel);
                document.getElementById('crSummary').innerHTML = reviewSummaryHtml(st.summary);
                document.getElementById('crFilters').innerHTML =
                    '<button type="button" class="cb-chip ' + (st.filter === 'ALL' ? 'on' : '') + '" data-cr-filter="ALL">全部 ' + st.events.length + '</button>' +
                    '<button type="button" class="cb-chip ' + (st.filter === 'B' ? 'on' : '') + '" data-cr-filter="B">买入 ' + st.summary.buyCount + '</button>' +
                    '<button type="button" class="cb-chip ' + (st.filter === 'S' ? 'on' : '') + '" data-cr-filter="S">卖出 ' + st.summary.sellCount + '</button>';
                document.querySelectorAll('[data-cr-days]').forEach(function (b) {
                    b.classList.toggle('on', Number(b.getAttribute('data-cr-days')) === Number(st.days));
                });
                chart.update(reviewChartEvents(st), reviewBars(st), st.selectedId);
                var u = new URL(location.href);
                if (st.selectedId) u.searchParams.set('event', st.selectedId); else u.searchParams.delete('event');
                try {
                    history.replaceState(null, '', u);
                } catch (e) {
                }
            }

            window.__reviewPaint = paint;
            window.__reviewState = st;

            loading.hidden = true;
            error.hidden = true;
            workspace.hidden = false;
            paint();

            document.getElementById('crEvents').addEventListener('click', function (ev) {
                var row = ev.target.closest('.cb-event-row');
                if (row) selectReviewEvent(row.getAttribute('data-event-id'));
            });
            document.getElementById('crFilters').addEventListener('click', function (ev) {
                var b = ev.target.closest('[data-cr-filter]');
                if (!b) return;
                st.filter = b.getAttribute('data-cr-filter');
                paint();
            });
            document.querySelectorAll('[data-cr-days]').forEach(function (b) {
                b.addEventListener('click', function () {
                    st.days = Number(b.getAttribute('data-cr-days'));
                    paint();
                    setTimeout(function () {
                        chart.resize();
                    }, 25);
                });
            });
            document.addEventListener('keydown', function (ev) {
                if (ev.key !== 'ArrowUp' && ev.key !== 'ArrowDown') return;
                if (ev.target && /INPUT|SELECT|TEXTAREA/.test(ev.target.tagName)) return;
                var ls = leftList();
                if (!ls.length) return;
                var idx = ls.findIndex(function (e) {
                    return String(e.id) === String(st.selectedId);
                });
                if (idx < 0) idx = 0;
                idx = Math.max(0, Math.min(ls.length - 1, idx + (ev.key === 'ArrowDown' ? 1 : -1)));
                ev.preventDefault();
                selectReviewEvent(ls[idx].id);
            });

            function selectReviewEvent(id) {
                var ev = st.events.filter(function (e) {
                    return String(e.id) === String(id);
                })[0];
                if (!ev) return;
                st.selectedId = String(ev.id);
                if (st.filter !== 'ALL' && ev.dir !== st.filter) st.filter = 'ALL';
                paint();
            }

            // Expose selection helper for chart callbacks, which are defined before this function declaration.
        }).catch(function (e) {
            showError(e && e.message ? e.message : String(e));
        });

        function reviewBars(state) {
            return state.days ? state.bars.slice(-state.days) : state.bars;
        }

        function reviewChartEvents(state) {
            var dates = reviewBars(state).map(function (b) {
                return b.date;
            });
            var ls = state.events.filter(function (e) {
                return dates.indexOf(e.tradeDate) >= 0;
            });
            if (state.filter !== 'ALL') ls = ls.filter(function (e) {
                return e.dir === state.filter;
            });
            return ls;
        }
    }

    window.ContractBs = {
        initDetail: initDetail,
        openDetailDrawer: openDetailDrawer,
        closeDetailDrawer: closeDetailDrawer,
        initReview: initReview,
        loadContract: loadContract,
        buildEvents: buildEvents,
        summarize: summarize,
        fmt: {price: fmtPrice, strike: fmtStrike, qty: fmtQty, money: fmtMoney, pct: fmtPct},
        version: '1.0.0'
    };
})();

/* 个股回测 V1 — 全生命周期页面控制器（静态 HTML，无框架） */
(function () {
    'use strict';

    const APP = '/api/backtest/v1';
    const PAGE = document.body.dataset.page || 'list';
    const $ = s => document.querySelector(s);
    const $$ = s => Array.from(document.querySelectorAll(s));
    const esc = s => String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g, c => ({
        '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
    }[c]));
    const dateOnly = v => v ? String(v).slice(0, 10) : '—';
    const dateTime = v => v ? String(v).replace('T', ' ').slice(0, 19) : '—';
    const fmt = (v, d = 2) => v === null || v === undefined || Number.isNaN(Number(v)) ? '—' : Number(v).toFixed(d);
    const num = v => v === null || v === undefined || v === '' ? null : Number(v);
    const money = v => v === null || v === undefined || v === '' ? '—' : '¥' + Number(v).toLocaleString('zh-CN', {maximumFractionDigits: 2});
    const cls = v => Number(v) > 0 ? 'pos' : (Number(v) < 0 ? 'neg' : '');
    const sleep = ms => new Promise(r => setTimeout(r, ms));
    const splitCsv = v => String(v || '').split(/[，,\s]+/).map(x => x.trim()).filter(Boolean);
    const NAV = [
        ['create', 'create.html', '新建回测'],
        ['job', 'job.html', '执行监控'],
        ['jobs', 'jobs.html', '执行历史'],
        ['list', 'list.html', '结果列表']
    ];
    let toastTimer = 0;
    let metaCache = null;

    function call(path, opt) {
        const api = window.ApiUtils;
        if (!api) throw new Error('ApiUtils 未加载，请检查 ../../js/config.js');
        const url = path.startsWith('/api/') ? path : APP + path;
        return api.fetch(url, Object.assign({headers: {'Accept': 'application/json'}}, opt)).then(async res => {
            let body;
            try {
                body = await res.json();
            } catch (e) {
                throw new Error(`HTTP ${res.status}：后端未返回 JSON`);
            }
            if (!res.ok || !body || body.success !== true) throw new Error((body && body.msg) || `HTTP ${res.status}`);
            return body.data;
        });
    }

    function toast(msg, bad) {
        const el = $('#toast');
        if (!el) return;
        el.textContent = msg;
        el.style.display = 'block';
        el.style.borderColor = bad ? 'var(--up)' : 'var(--accent)';
        clearTimeout(toastTimer);
        toastTimer = setTimeout(() => el.style.display = 'none', 3200);
    }

    function fail(context, e) {
        toast(`${context}：${e.message || e}`, true);
        console.error(context, e);
    }

    function applyTheme(theme) {
        const t = theme === 'system' ? (matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light') : theme;
        document.documentElement.setAttribute('data-theme', t || 'light');
        const sel = $('#theme');
        if (sel) sel.value = theme || 'light';
    }

    function initTheme() {
        const saved = localStorage.getItem('bt-v1-theme') || 'light';
        applyTheme(saved);
        const sel = $('#theme');
        if (sel) sel.onchange = () => {
            localStorage.setItem('bt-v1-theme', sel.value);
            applyTheme(sel.value);
        };
    }

    function shell() {
        const navHtml = NAV.map(([id, href, label]) =>
            `<a href="${href}" class="${PAGE === id ? 'active' : ''}">${label}</a>`).join('');
        const crumb = NAV.find(x => x[0] === PAGE)?.[2] || '回测中心';
        return `<div class="shell">
      <aside class="side">
        <div class="brand"><div class="logo">V1</div><div><b>TDX QUANT</b><small>个股回测 · V1 ENGINE</small></div></div>
        <nav class="nav">${navHtml}</nav>
        <div class="side-foot">
          <div><span class="dot"></span>服务正常 · 7001</div>
          <div>执行方式：<span>N 年分段加载</span></div>
          <div>最新批次：<span id="sideLatest">检查中…</span></div>
          <div class="small" style="margin-top:6px"><a class="v1-detail-link" href="../backtest-list.html">旧版 V1 页面 ↗</a></div>
        </div>
      </aside>
      <main class="main">
        <div class="top">
          <div class="crumb">回测中心 / <b>${crumb}</b></div>
          <span class="chip">N年分段 · 默认 3 年</span>
          <span class="chip" id="topBatch">batch —</span>
          <span class="sp"></span>
          <select id="theme" class="theme" title="主题">
            <option value="light">明亮</option><option value="dark">暗黑</option><option value="midnight">午夜蓝</option><option value="eye">护眼</option>
          </select>
          <a class="btn" href="jobs.html">执行历史</a>
          <a class="btn primary" href="create.html">＋ 新建回测</a>
        </div>
        <div id="screen"><div class="card"><div class="card-bd muted">加载中…</div></div></div>
      </main>
      <div id="toast" class="toast"></div>
    </div>`;
    }

    async function updateSide() {
        try {
            const b = await call('/execution/latest');
            if (b) {
                $('#sideLatest').textContent = `batch #${b.batchNo} · ${b.statusText || b.status}`;
                $('#topBatch').textContent = `batch #${b.batchNo}`;
            } else {
                $('#sideLatest').textContent = '暂无批次';
            }
        } catch (e) { /* side status is best effort */
        }
    }

    function hero(title, sub, actions) {
        return `<div class="hero"><div><h1>${title}</h1><p>${sub || ''}</p></div><div>${actions || ''}</div></div>`;
    }

    function statusBadge(s) {
        const map = {
            RUNNING: ['warn', '进行中'],
            SUCCESS: ['ok', '已完成'],
            PENDING_UPDATE: ['', '待更新'],
            INCOMPLETE: ['err', '未完成']
        };
        const a = map[s] || ['', s || '—'];
        return `<span class="badge ${a[0]}">${a[1]}</span>`;
    }

    function statusOfTask(s) {
        return s === 1 ? ['warn', '进行中'] : s === 2 ? ['ok', '完成'] : s === 3 ? ['', '待更新'] : ['', s == null ? '—' : String(s)];
    }

    function durText(ms) {
        if (ms === null || ms === undefined) return '—';
        let s = Math.max(0, Math.round(Number(ms) / 1000));
        if (s < 60) return s + 's';
        const m = Math.floor(s / 60);
        s = s % 60;
        if (m < 60) return m + 'm ' + s + 's';
        return Math.floor(m / 60) + 'h ' + (m % 60) + 'm';
    }

    function optionsList(list, selected, labelFn) {
        return (list || []).map(o => {
            const v = typeof o === 'object' ? (o.value !== undefined ? o.value : o.name) : o;
            const l = labelFn ? labelFn(o) : o;
            return `<option value="${esc(v)}" ${String(v) === String(selected) ? 'selected' : ''}>${esc(l)}</option>`;
        }).join('');
    }

    async function loadMeta() {
        if (metaCache) return metaCache;
        try {
            metaCache = await call('/meta/options');
        } catch (e) {
            console.warn('加载元数据失败，使用退化选项', e);
            metaCache = {
                topBlockStrategies: [
                    {name: 'LV2', desc: 'LV2（百日新高-占比Top1）'},
                    {name: 'LV3', desc: 'LV3（板块-月多2）'},
                    {name: 'LV2_LV3', desc: 'LV2<- 升级/降级 ->LV3'}
                ],
                buyStrategyKeys: ['Random', 'D', 'C'],
                sellStrategyKeys: ['A', '微盘股'],
                stockTypes: [{value: 1, label: 'A股'}, {value: 2, label: 'ETF'}],
                defaults: {
                    topBlockStrategy: 'LV3',
                    buyStrategyKey: 'Random',
                    sellStrategyKey: 'A',
                    buyConList: 'SSF多,月多',
                    sellConList: '个股S,板块S,主线S',
                    chunkYear: 3
                }
            };
        }
        return metaCache;
    }

    // -------------------------------------------------------------------------------------------
    //                                      新建回测
    // -------------------------------------------------------------------------------------------

    async function renderCreate() {
        const meta = await loadMeta();
        const d = meta.defaults || {};
        const today = new Date().toLocaleDateString('en-CA');
        const topBlocks = optionsList(meta.topBlockStrategies, d.topBlockStrategy,
            o => o.desc || o.name || o);
        const stockTypes = optionsList(meta.stockTypes, 1, o => `${o.value} · ${o.label}`);
        const buyKeys = optionsList(meta.buyStrategyKeys, d.buyStrategyKey);
        const sellKeys = optionsList(meta.sellStrategyKeys, d.sellStrategyKey);

        $('#screen').innerHTML = hero('新建 V1 回测', '完整配置 · N 年分段加载（默认 N=3 年） · 支持标准精确回测与全组合扫描',
            '<a class="btn" href="jobs.html">执行历史</a><a class="btn" href="list.html">结果列表</a>') + `
      <div class="card"><div class="card-hd">1 · 执行入口与区间</div><div class="card-bd">
        <div class="grid3">
          <label class="field"><span>执行 API</span>
            <select id="apiType">
              <option value="exec2">/exec2 · 指定策略组合回测</option>
              <option value="exec">/exec · 全组合策略扫描</option>
            </select>
          </label>
          <label class="field"><span>股票类型</span><select id="btStockType">${stockTypes}</select></label>
          <label class="field"><span>分段加载年数 chunkYear（默认 3）</span>
            <input id="chunkYear" type="number" min="1" max="100" value="${esc(d.chunkYear || 3)}">
          </label>
          <label class="field"><span>开始日期</span><input id="startDate" type="date" value="2017-01-01" max="${today}"></label>
          <label class="field"><span>结束日期</span><input id="endDate" type="date" value="${today}" max="${today}"></label>
          <label class="field"><span>初始资金（V1 引擎固定 1,000,000）</span><input value="1,000,000" disabled></label>
        </div>
        <div class="alert v1-mode-hint" id="modeHint"></div>
        <div class="v1-step-hint">chunkYear=3 时服务端按约 3 年一段依次加载行情并续跑；chunkYear 大于回测区间年数时等价于一次性加载。设为 100 表示不分段。</div>
      </div></div>

      <div class="card"><div class="card-hd">2 · 策略配置</div><div class="card-bd">
        <div class="grid3">
          <label class="field"><span>主线策略 TopBlockStrategyEnum</span><select id="topBlockStrategy">${topBlocks}</select></label>
          <label class="field"><span>B 策略实现 Key</span><select id="buyStrategyKey">${buyKeys}</select></label>
          <label class="field"><span>S 策略实现 Key</span><select id="sellStrategyKey">${sellKeys}</select></label>
          <label class="field" style="grid-column:span 3"><span>B 条件集合 buyConList（逗号分隔，仅 /exec2 使用）</span>
            <input id="buyConList" value="${esc(d.buyConList || 'SSF多,月多')}">
          </label>
          <label class="field" style="grid-column:span 3"><span>S 条件集合 sellConList（逗号分隔，仅 /exec2 使用）</span>
            <input id="sellConList" value="${esc(d.sellConList || '个股S,板块S,主线S')}">
          </label>
        </div>
      </div></div>

      <div class="card"><div class="card-hd">3 · 仓位 / 因子 / 控制参数</div><div class="card-bd">
        <div class="grid3">
          <label class="field"><span>买入前 N 支 scoreSortN</span><input id="scoreSortN" type="number" min="1" value="100"></label>
          <label class="field"><span>单一个股 总持仓上限（占账户总资金%） singleStockMaxPosPct</span><input id="singleStockMaxPosPct" type="number" step="0.1" value="5"></label>
          <label class="field"><span>单一个股 单次买入下限（占账户总资金%） singleStockMinBuyPosPct</span><input id="singleStockMinBuyPosPct" type="number" step="0.1" value="0"></label>
          <label class="field"><span>单一个股 单次买入上限（占剩余资金%） singleStockMaxBuyAvlPct</span><input id="singleStockMaxBuyAvlPct" type="number" step="0.1" value="100"></label>
          <label class="field"><span>B 策略持仓占比 strategyPosRatio（0~1）</span><input id="strategyPosRatio" type="number" step="0.01" min="0" max="1" value="1"></label>
          <label class="field"><span>C_SSF_偏离率（%）</span><input id="C_SSF_偏离率" type="number" step="0.1" value="5"></label>
          <label class="field"><span>涨停口径 ztFlag</span>
            <select id="ztFlag"><option value="">不限（null）</option><option value="false">仅未涨停</option><option value="true">仅涨停</option></select>
          </label>
          <label class="field"><span>大盘仓位限制 marketPosLimitFlag</span><select id="marketPosLimitFlag"><option value="true" selected>开启</option><option value="false">关闭</option></select></label>
          <label class="field"><span>TOP1 主线板块 top1TopBlockFlag</span><select id="top1TopBlockFlag"><option value="true">开启</option><option value="false" selected>关闭</option></select></label>
          <label class="field"><span>快速失败 failFastFlag</span><select id="failFastFlag"><option value="true">开启</option><option value="false" selected>关闭</option></select></label>
          <label class="field"><span>逐日交易检查 checkTradeFlag</span><select id="checkTradeFlag"><option value="false" selected>关闭</option><option value="true">开启</option></select></label>
          <label class="field"><span>参数扫描 taskListFlag</span><select id="taskListFlag"><option value="false" selected>关闭</option><option value="true">开启（多组参数批次）</option></select></label>
          <label class="field"><span>anyMatch__topStock_buyStrategy</span><select id="anyMatch__topStock_buyStrategy"><option value="false" selected>false</option><option value="true">true</option></select></label>
        </div>
      </div></div>

      <div class="card"><div class="card-hd">4 · 恢复执行（仅 /exec 支持中断恢复）</div><div class="card-bd">
        <div class="grid3">
          <label class="field"><span>是否中断恢复 resume</span><select id="resume"><option value="false">否 · 新开批次</option><option value="true" selected>是 · 继续指定批次</option></select></label>
          <label class="field"><span>恢复批次号 batchNo（resume=true 时必填）</span><input id="batchNo" type="number" min="0" value="0" placeholder="例如 10"></label>
        </div>
        <div class="v1-step-hint">当前 V1 的 /exec2 标准模式未消费 resume 参数；需要从已有批次继续执行时，请用 /exec 模式并填写 batchNo。</div>
      </div></div>

      <div class="card"><div class="card-bd" style="display:flex;align-items:center;gap:10px;flex-wrap:wrap">
        <button class="btn primary" id="btnRun">开始执行</button>
        <span class="muted small" id="runMsg"></span>
      </div></div>`;

        const showModeHint = () => {
            const t = $('#apiType').value;
            if (t === 'exec') {
                $('#modeHint').innerHTML = '全组合扫描：服务端自动生成 B 条件组合（仅 LV3），S 条件固定为 个股S,板块S,主线S；本页的 B/S 条件集合与主线策略仅用于展示，不会覆盖服务端全组合枚举。会生成大量任务，请确认后在执行历史/监控查看进度。';
            } else {
                $('#modeHint').innerHTML = '标准精确回测：使用本页的 topBlockStrategyEnum + buyConList + sellConList 创建一条策略组合任务；N 年分段由 chunkYear 控制。';
            }
        };
        $('#apiType').onchange = showModeHint;
        showModeHint();

        $('#btnRun').onclick = async () => {
            const apiType = $('#apiType').value;
            const startDate = $('#startDate').value;
            const endDate = $('#endDate').value;
            const resume = $('#resume').value === 'true';
            const batchNoRaw = $('#batchNo').value.trim();
            const batchNo = batchNoRaw === '' ? null : Number(batchNoRaw);
            const chunkYear = num($('#chunkYear').value);
            if (!startDate || !endDate) return toast('请选择开始/结束日期', true);
            if (startDate > endDate) return toast('开始日期不能晚于结束日期', true);
            if (!chunkYear || chunkYear < 1) return toast('chunkYear 必须 >= 1', true);
            if (resume && (batchNo === null || !Number.isInteger(batchNo) || batchNo < 0)) {
                return toast('resume=true 时必须填写合法的 batchNo（>= 0）', true);
            }
            if (apiType === 'exec' && !resume) {
                if (!confirm('全组合扫描会生成大量回测任务（约数千个），可能长时间占用回测线程，是否继续？')) return;
            }
            const topBlock = $('#topBlockStrategy').value;
            const buyList = splitCsv($('#buyConList').value);
            const sellList = splitCsv($('#sellConList').value);
            if (apiType === 'exec2' && buyList.length === 0) return toast('buyConList 不能为空', true);
            if (apiType === 'exec2' && sellList.length === 0) return toast('sellConList 不能为空', true);

            const body = {
                btStockType: Number($('#btStockType').value),
                scoreSortN: Number($('#scoreSortN').value),
                singleStockMaxPosPct: Number($('#singleStockMaxPosPct').value),
                singleStockMinBuyPosPct: Number($('#singleStockMinBuyPosPct').value),
                singleStockMaxBuyAvlPct: Number($('#singleStockMaxBuyAvlPct').value),
                ztFlag: $('#ztFlag').value === '' ? null : $('#ztFlag').value === 'true',
                marketPosLimitFlag: $('#marketPosLimitFlag').value === 'true',
                top1TopBlockFlag: $('#top1TopBlockFlag').value === 'true',
                strategyPosRatio: Number($('#strategyPosRatio').value),
                C_SSF_偏离率: Number($('#C_SSF_偏离率').value),
                topBlockStrategyEnum: topBlock,
                buyConSet: buyList,
                sellConSet: sellList,
                startDate: startDate,
                endDate: endDate,
                chunkYear: chunkYear,
                failFastFlag: $('#failFastFlag').value === 'true',
                checkTradeFlag: $('#checkTradeFlag').value === 'true',
                buyStrategyKey: $('#buyStrategyKey').value,
                sellStrategyKey: $('#sellStrategyKey').value,
                taskListFlag: $('#taskListFlag').value === 'true',
                anyMatch__topStock_buyStrategy: $('#anyMatch__topStock_buyStrategy').value === 'true'
            };
            const q = new URLSearchParams({startDate, endDate, resume: String(resume)});
            if (resume && batchNo !== null) q.set('batchNo', String(batchNo));
            if (apiType === 'exec2') {
                q.set('topBlockStrategyEnum', topBlock);
                q.set('buyConList', buyList.join(','));
                q.set('sellConList', sellList.join(','));
            }

            $('#btnRun').disabled = true;
            $('#runMsg').textContent = '正在提交回测任务…';
            let before = 0;
            try {
                if (!resume) {
                    const latest = await call('/execution/page?page=1&size=1');
                    before = latest && latest.list && latest.list[0] ? Number(latest.list[0].batchNo || 0) : 0;
                    // /exec2 的 batchNo 会直接写入 bt_task；普通新建必须显式分配下一个批次号，
                    // 否则 batch_no 落库为 NULL，执行历史/监控无法按批次展示。
                    const nextBatchNo = await call('/execution/next-batch-no');
                    q.set('batchNo', String(nextBatchNo));
                }
                const res = await ApiUtils.fetch(`/api/backtest/${apiType}?${q.toString()}`, {
                    method: 'POST',
                    headers: {'Accept': 'application/json', 'Content-Type': 'application/json'},
                    body: JSON.stringify(body)
                });
                const resp = await res.json();
                if (!res.ok || !resp || resp.success !== true) throw new Error((resp && resp.msg) || `HTTP ${res.status}`);
                if (resume && batchNo !== null) {
                    toast('已提交：继续批次 ' + batchNo);
                    location.href = 'job.html?batchNo=' + encodeURIComponent(batchNo);
                    return;
                }
                $('#runMsg').textContent = '任务已提交，等待服务端创建批次…';
                const target = await waitForNewBatch(before);
                if (target) {
                    location.href = 'job.html?batchNo=' + encodeURIComponent(target);
                } else {
                    toast('任务已提交，但尚未检测到新批次，请到执行历史查看', true);
                    location.href = 'jobs.html';
                }
            } catch (e) {
                fail('提交回测失败', e);
                $('#runMsg').textContent = '提交失败';
                $('#btnRun').disabled = false;
            }
        };
    }

    async function waitForNewBatch(before) {
        for (let i = 0; i < 90; i++) {
            await sleep(1000);
            try {
                const d = await call('/execution/page?page=1&size=5');
                const found = (d.list || []).find(x => Number(x.batchNo) > Number(before || 0));
                if (found) return found.batchNo;
            } catch (e) { /* retry */
            }
        }
        return null;
    }

    // -------------------------------------------------------------------------------------------
    //                                      执行历史
    // -------------------------------------------------------------------------------------------

    async function renderJobs() {
        $('#screen').innerHTML = hero('V1 执行历史', 'V1 以 bt_task.batch_no 作为执行批次（没有独立 job 表） · 点击行查看执行监控',
            '<button class="btn" id="btnJobRefresh">刷新</button><a class="btn primary" href="create.html">＋ 新建回测</a>') + `
      <div class="card"><div class="card-bd">
        <div style="display:flex;gap:7px;flex-wrap:wrap;margin-bottom:10px;align-items:center">
          <input id="jobKeyword" class="v1-small-input" placeholder="批次号 / 策略关键词" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
          <select id="jobStatus" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
            <option value="">全部状态</option><option value="RUNNING">进行中</option><option value="SUCCESS">已完成</option>
            <option value="PENDING_UPDATE">待更新</option><option value="INCOMPLETE">未完成</option>
          </select>
          <button class="btn primary" id="jobSearch">查询</button><button class="btn" id="jobReset">重置</button>
          <span class="sp"></span><span class="muted small" id="jobTotal"></span>
        </div>
        <div class="tbl-wrap"><table><thead><tr>
          <th>批次号</th><th>状态</th><th>进度</th><th class="num">任务总数</th><th class="num">成功</th><th class="num">进行中</th><th class="num">待更新</th>
          <th class="num">最佳净值</th><th>主线策略</th><th>B策略</th><th>S策略</th><th>回测区间</th><th>首建 / 最后更新</th><th class="num">跨度</th><th>操作</th>
        </tr></thead><tbody id="jobBody"></tbody></table></div>
        <div style="display:flex;justify-content:space-between;align-items:center;padding-top:9px">
          <span class="muted small" id="jobPageInfo"></span>
          <div style="display:flex;gap:4px"><button class="btn" id="jobPrev">‹</button><span id="jobPageNum" class="muted small" style="padding:6px"></span><button class="btn" id="jobNext">›</button></div>
        </div>
      </div></div>`;
        let page = 1, size = 20, pages = 1;
        const load = async () => {
            const q = new URLSearchParams({page: String(page), size: String(size)});
            const kw = $('#jobKeyword').value.trim(), st = $('#jobStatus').value;
            if (kw) q.set('keyword', kw);
            if (st) q.set('status', st);
            try {
                const d = await call('/execution/page?' + q.toString());
                pages = Math.max(1, d.pages || 1);
                $('#jobTotal').textContent = `共 ${d.total} 个执行批次`;
                $('#jobPageInfo').textContent = `第 ${d.page} / ${pages} 页 · 总 ${d.total} 条`;
                $('#jobPageNum').textContent = `${page} / ${pages}`;
                $('#jobBody').innerHTML = (d.list || []).map(b => {
                    const p = Math.max(0, Math.min(100, Number(b.progress) || 0));
                    return `<tr data-batch="${b.batchNo}">
                      <td class="mono"><b>#${b.batchNo}</b></td>
                      <td>${statusBadge(b.status)} <span class="muted small">${esc(b.statusText || '')}</span></td>
                      <td><div class="progress" style="width:100px;display:inline-block;vertical-align:middle"><i style="width:${p}%"></i></div> <span class="mono small">${p}%</span></td>
                      <td class="num">${b.taskCount || 0}</td><td class="num">${b.successCount || 0}</td>
                      <td class="num">${b.runningCount || 0}</td><td class="num">${b.pendingUpdateCount || 0}</td>
                      <td class="num">${b.bestTaskId ? `<a class="v1-detail-link" onclick="event.stopPropagation()" href="detail.html?taskId=${b.bestTaskId}">${fmt(b.bestFinalNav, 4)} → #${b.bestTaskId}</a>` : '—'}</td>
                      <td>${esc(b.topBlockStrategy || '—')}</td><td>${esc(b.buyStrategy || '—')}</td><td>${esc(b.sellStrategy || '—')}</td>
                      <td class="small">${dateOnly(b.startDate)} ~ ${dateOnly(b.endDate)}</td>
                      <td class="small">${dateTime(b.firstCreateTime)}<br><span class="muted">${dateTime(b.lastModifyTime)}</span></td>
                      <td class="num small">${durText(b.durationMs)}</td>
                      <td><a class="btn" onclick="event.stopPropagation()" href="job.html?batchNo=${b.batchNo}">监控</a> <a class="btn" onclick="event.stopPropagation()" href="list.html?batchNo=${b.batchNo}">结果</a></td>
                    </tr>`;
                }).join('') || '<tr><td colspan="15" class="muted">暂无执行批次</td></tr>';
                $$('#jobBody tr[data-batch]').forEach(tr => tr.onclick = () => location.href = 'job.html?batchNo=' + tr.dataset.batch);
            } catch (e) {
                fail('查询执行历史失败', e);
            }
        };
        $('#jobSearch').onclick = () => {
            page = 1;
            load();
        };
        $('#jobReset').onclick = () => {
            $('#jobKeyword').value = '';
            $('#jobStatus').value = '';
            page = 1;
            load();
        };
        $('#btnJobRefresh').onclick = () => load();
        $('#jobPrev').onclick = () => {
            if (page > 1) {
                page--;
                load();
            }
        };
        $('#jobNext').onclick = () => {
            if (page < pages) {
                page++;
                load();
            }
        };
        await load();
    }

    // -------------------------------------------------------------------------------------------
    //                                      执行监控
    // -------------------------------------------------------------------------------------------

    async function renderJob() {
        let batchNo = new URLSearchParams(location.search).get('batchNo');
        if (!batchNo) {
            try {
                const d = await call('/execution/page?page=1&size=1');
                if (d.list && d.list[0]) batchNo = String(d.list[0].batchNo);
            } catch (e) { /* fallthrough */
            }
            if (batchNo) history.replaceState(null, '', 'job.html?batchNo=' + batchNo);
        }
        if (!batchNo) {
            $('#screen').innerHTML = hero('V1 执行监控', '当前没有可监控的执行批次', '<a class="btn primary" href="create.html">新建回测</a>');
            return;
        }

        let timer = null, auto = true, taskPage = 1, taskPages = 1, lastDetail = null;
        const stopTimer = () => {
            if (timer) {
                clearTimeout(timer);
                timer = null;
            }
        };
        const schedule = () => {
            stopTimer();
            if (auto && lastDetail && lastDetail.status === 'RUNNING') {
                timer = setTimeout(() => load(), 3000);
            }
        };

        const load = async () => {
            try {
                const [b, t] = await Promise.all([
                    call('/execution/detail?batchNo=' + encodeURIComponent(batchNo)),
                    call(`/task/page?batchNo=${encodeURIComponent(batchNo)}&page=${taskPage}&size=50&sortBy=id&sortDir=desc`)
                ]);
                if (!b) {
                    $('#screen').innerHTML = hero('V1 执行监控', `批次 #${batchNo} 不存在`, '<a class="btn" href="jobs.html">返回执行历史</a>');
                    return;
                }
                lastDetail = b;
                taskPages = Math.max(1, t.pages || 1);
                const p = Math.max(0, Math.min(100, Number(b.progress) || 0));
                $('#screen').innerHTML = hero(`V1 执行监控 · Batch #${b.batchNo}`,
                    `${esc(b.statusText || b.status)} · 主线 ${esc(b.topBlockStrategy || '—')} · 区间 ${dateOnly(b.startDate)} ~ ${dateOnly(b.endDate)}`,
                    `<a class="btn" href="jobs.html">返回执行历史</a><a class="btn" href="list.html?batchNo=${b.batchNo}">结果列表</a><a class="btn primary" href="create.html">＋ 新建回测</a>`) + `
                  <div class="card"><div class="card-bd">
                    <div style="display:flex;gap:10px;align-items:center;flex-wrap:wrap">
                      <div style="flex:1;min-width:240px"><div class="progress"><i style="width:${p}%"></i></div></div>
                      <div class="mono" style="font-weight:800;font-size:16px">${p}%</div>${statusBadge(b.status)}
                      <span class="muted small">${esc(b.statusText || '')}</span>
                      <label class="muted small"><input type="checkbox" id="autoRefresh" ${auto ? 'checked' : ''}> 自动刷新(3s)</label>
                      <button class="btn" id="btnJobReload">立即刷新</button>
                    </div>
                    <div class="grid4" style="margin-top:12px">
                      <div class="kpi"><div class="k">任务总数</div><div class="v">${b.taskCount || 0}</div></div>
                      <div class="kpi"><div class="k">成功（status=2）</div><div class="v">${b.successCount || 0}</div></div>
                      <div class="kpi"><div class="k">进行中（status=1）</div><div class="v">${b.runningCount || 0}</div></div>
                      <div class="kpi"><div class="k">待更新（status=3）</div><div class="v">${b.pendingUpdateCount || 0}</div></div>
                    </div>
                    <div class="kv" style="margin-top:9px"><span>配置快照</span><b>股票类型 ${b.stockType ?? '—'} · ${esc(b.buyStrategy || '—')} / ${esc(b.sellStrategy || '—')}</b></div>
                    <div class="kv"><span>首建时间 / 最后更新</span><b>${dateTime(b.firstCreateTime)} / ${dateTime(b.lastModifyTime)} · 跨度 ${durText(b.durationMs)}</b></div>
                    <div class="kv"><span>最佳任务</span><b>${b.bestTaskId ? `<a class="v1-detail-link" href="detail.html?taskId=${b.bestTaskId}">#${b.bestTaskId} · finalNav ${fmt(b.bestFinalNav, 4)}</a>` : '—'}</b></div>
                    <div class="alert v1-mode-hint">进度口径：progress =（已完成 status=2 + 待更新 status=3）/ 任务总数；V1 的 N 年分段续跑期间任务状态可能先显示为已完成，当前批次是否存在进行中任务请以「进行中 status=1」计数为准。</div>
                    <details style="margin-top:8px"><summary class="muted small">进度管理 · 批量更新本批次指定区间</summary>
                      <div class="v1-update-range">
                        <label class="v1-inline-field"><span>更新开始日期</span><input id="updStartDate" type="date" value="${dateOnly(b.endDate).replace('—', '')}"></label>
                        <label class="v1-inline-field"><span>更新结束日期</span><input id="updEndDate" type="date" value="${new Date().toLocaleDateString('en-CA')}"></label>
                        <button class="btn primary" id="btnUpdateRange">提交批量更新</button>
                        <span class="muted small" id="updMsg"></span>
                      </div>
                    </details>
                  </div></div>

                  <div class="card"><div class="card-hd">任务明细 <span class="muted small">按 taskId 倒序 · 点击行打开结果详情</span></div><div class="card-bd">
                    <div class="tbl-wrap" style="max-height:520px"><table><thead><tr>
                      <th>Task ID</th><th>状态</th><th>主线策略</th><th>B策略</th><th>S策略</th><th>回测区间</th>
                      <th class="num">finalNav</th><th class="num">总收益%</th><th class="num">最大回撤%</th><th class="num">成交笔数</th><th>更新时间</th><th>操作</th>
                    </tr></thead><tbody id="jobTaskBody"></tbody></table></div>
                    <div style="display:flex;justify-content:space-between;align-items:center;padding-top:9px">
                      <span class="muted small" id="jobTaskPageInfo"></span>
                      <div style="display:flex;gap:4px"><button class="btn" id="jobTaskPrev">‹</button><span id="jobTaskPageNum" class="muted small" style="padding:6px"></span><button class="btn" id="jobTaskNext">›</button></div>
                    </div>
                  </div></div>`;
                $('#jobTaskPageInfo').textContent = `第 ${t.page} / ${taskPages} 页 · 共 ${t.total} 个任务`;
                $('#jobTaskPageNum').textContent = `${taskPage} / ${taskPages}`;
                $('#jobTaskBody').innerHTML = (t.list || []).map(x => {
                    const a = statusOfTask(x.status);
                    return `<tr data-id="${x.id}"><td class="mono">#${x.id}</td><td><span class="badge ${a[0]}">${a[1]}</span></td>
                      <td>${esc(x.topBlockStrategy || '—')}</td><td class="small">${esc(x.buyStrategy || '—')}</td><td class="small">${esc(x.sellStrategy || '—')}</td>
                      <td class="small">${dateOnly(x.startDate)} ~ ${dateOnly(x.endDate)}</td><td class="num">${fmt(x.finalNav, 4)}</td>
                      <td class="num ${cls(x.totalReturnPct)}">${fmt(x.totalReturnPct)}</td><td class="num ${cls(x.maxDrawdownPct)}">${fmt(x.maxDrawdownPct)}</td>
                      <td class="num">${x.totalTrades == null ? '—' : x.totalTrades}</td><td class="small">${dateTime(x.gmtModify)}</td>
                      <td><a class="btn" onclick="event.stopPropagation()" href="detail.html?taskId=${x.id}">详情</a></td></tr>`;
                }).join('') || '<tr><td colspan="12" class="muted">暂无任务</td></tr>';
                $$('#jobTaskBody tr[data-id]').forEach(tr => tr.onclick = () => location.href = 'detail.html?taskId=' + tr.dataset.id);

                $('#autoRefresh').onchange = e => {
                    auto = e.target.checked;
                    schedule();
                };
                $('#btnJobReload').onclick = () => load();
                $('#jobTaskPrev').onclick = () => {
                    if (taskPage > 1) {
                        taskPage--;
                        load();
                    }
                };
                $('#jobTaskNext').onclick = () => {
                    if (taskPage < taskPages) {
                        taskPage++;
                        load();
                    }
                };
                $('#btnUpdateRange').onclick = async () => {
                    const sd = $('#updStartDate').value, ed = $('#updEndDate').value;
                    if (!sd || !ed) return toast('请选择更新区间', true);
                    if (sd > ed) return toast('更新开始日期不能晚于结束日期', true);
                    if (!confirm(`将对批次 #${batchNo} 的 ${sd} ~ ${ed} 区间提交批量更新，继续？`)) return;
                    try {
                        $('#btnUpdateRange').disabled = true;
                        await call(`/api/backtest/update?batchNo=${batchNo}&startDate=${encodeURIComponent(sd)}&endDate=${encodeURIComponent(ed)}`);
                        $('#updMsg').textContent = '批量更新已提交，3 秒后刷新状态…';
                        setTimeout(() => load(), 3000);
                    } catch (e) {
                        fail('提交批量更新失败', e);
                        $('#btnUpdateRange').disabled = false;
                    }
                };
                schedule();
            } catch (e) {
                $('#screen').innerHTML = hero('V1 执行监控', `批次 #${batchNo} 加载失败`, '<a class="btn" href="jobs.html">返回执行历史</a>') + `<div class="card"><div class="card-bd alert bad">${esc(e.message || e)}</div></div>`;
            }
        };
        await load();
    }

    // -------------------------------------------------------------------------------------------
    //                                      结果列表
    // -------------------------------------------------------------------------------------------

    const COLS = [
        ['id', 'Task ID', 'num'], ['batchNo', '批次', 'num'], ['status', '状态', ''],
        ['topBlockStrategy', '主线策略', ''], ['buyStrategy', 'B策略', ''], ['sellStrategy', 'S策略', ''],
        ['startDate', '开始日', ''], ['endDate', '结束日', ''], ['finalNav', '净值', 'num'],
        ['totalReturnPct', '总收益%', 'num'], ['annualReturnPct', '年化%', 'num'],
        ['maxDrawdownPct', '最大回撤%', 'num'], ['winPct', '胜率%', 'num'], ['sharpeRatio', '夏普', 'num'],
        ['totalTrades', '成交笔数', 'num'], ['totalDays', '天数', 'num'], ['gmtModify', '更新时间', ''],
        ['favoriteFlag', '收藏', 'num'], ['action', '操作', '']
    ];

    async function renderList() {
        const initialBatch = new URLSearchParams(location.search).get('batchNo') || '';
        $('#screen').innerHTML = hero('V1 回测结果列表', '服务端分页 / 条件查询 / 排序 · V1 个股回测',
            '<button class="btn" id="btnExport">导出当前页 CSV</button><a class="btn primary" href="create.html">＋ 新建回测</a>') + `
      <div class="card"><div class="card-bd">
        <div style="display:flex;gap:7px;flex-wrap:wrap;margin-bottom:10px;align-items:center">
          <input id="fKeyword" class="v1-small-input" placeholder="策略 / 关键字（B / S / 主线）" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
          <input id="fTaskId" type="number" placeholder="Task ID" style="width:100px;background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
          <input id="fBatch" type="number" placeholder="批次" value="${esc(initialBatch)}" style="width:90px;background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
          <select id="fStatus" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px"><option value="">全部状态</option><option value="1">进行中</option><option value="2">完成</option><option value="3">待更新</option></select>
          <select id="fFavorite" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px"><option value="">收藏：全部</option><option value="1">已收藏</option><option value="0">未收藏</option></select>
          <select id="fFail" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px"><option value="">淘汰：全部</option><option value="1">已淘汰</option><option value="0">未淘汰</option></select>
          <label class="muted small">起始≥<input id="fStartDate" type="date" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:5px 7px;font-size:10.5px"></label>
          <label class="muted small">结束≤<input id="fEndDate" type="date" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:5px 7px;font-size:10.5px"></label>
          <select id="fSize" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px"><option value="20">20 / 页</option><option value="50" selected>50 / 页</option><option value="100">100 / 页</option></select>
          <button class="btn primary" id="btnSearch">查询</button><button class="btn" id="btnReset">重置</button>
          <span class="sp"></span><span class="muted small" id="total"></span>
        </div>
        <div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap;margin-bottom:8px">
          <span class="muted small" id="selectedCount">已选 0 项</span>
          <button class="btn danger" id="btnBatchDelete" disabled>批量删除</button>
          <button class="btn" id="btnClearSelection" disabled>清除选择</button>
          <span class="muted small">删除会同时清理关联的交易、持仓、每日收益数据，且不可恢复。</span>
        </div>
        <div class="tbl-wrap"><table class="sortable-table"><thead><tr><th style="width:34px"><input type="checkbox" id="selectAll" title="全选当前页"></th>${COLS.map(([k, l, type]) => `<th class="${type === 'num' ? 'num' : ''}" data-key="${k}">${l}${['id', 'batchNo', 'status', 'finalNav', 'totalReturnPct', 'annualReturnPct', 'maxDrawdownPct', 'winPct', 'sharpeRatio', 'totalTrades', 'totalDays', 'gmtModify', 'startDate', 'endDate'].includes(k) ? '<span class="sort-arrow">⇅</span>' : ''}</th>`).join('')}</tr></thead><tbody id="listBody"></tbody></table></div>
        <div style="display:flex;justify-content:space-between;align-items:center;padding-top:9px">
          <span class="muted small" id="pageInfo"></span>
          <div style="display:flex;gap:4px"><button class="btn" id="prev">‹</button><span id="pageNum" class="muted small" style="padding:6px"></span><button class="btn" id="next">›</button></div>
        </div>
      </div></div>`;

        let page = 1, size = Number($('#fSize').value), totalPages = 1;
        let sortBy = 'totalReturnPct', sortDir = 'desc', lastRows = [];
        const selectedIds = new Set();
        const selectedStatus = new Map();
        const sortKeyMap = {
            id: 'id', batchNo: 'batchNo', status: 'status', finalNav: 'finalNav',
            totalReturnPct: 'totalReturnPct', annualReturnPct: 'annualReturnPct', maxDrawdownPct: 'maxDrawdownPct',
            winPct: 'winPct', sharpeRatio: 'sharpeRatio', totalTrades: 'totalTrades', totalDays: 'totalDays',
            gmtModify: 'gmtModify', startDate: 'startDate', endDate: 'endDate'
        };

        const syncSelection = () => {
            const ids = Array.from(selectedIds);
            $('#selectedCount').textContent = `已选 ${ids.length} 项`;
            $('#btnBatchDelete').disabled = ids.length === 0;
            $('#btnClearSelection').disabled = ids.length === 0;
            const boxes = $$('#listBody .row-select');
            const checked = boxes.filter(cb => cb.checked).length;
            const selectAll = $('#selectAll');
            selectAll.checked = boxes.length > 0 && checked === boxes.length;
            selectAll.indeterminate = checked > 0 && checked < boxes.length;
        };
        const clearSelection = () => {
            selectedIds.clear();
            selectedStatus.clear();
            $$('#listBody .row-select').forEach(cb => cb.checked = false);
            syncSelection();
        };

        $('#selectAll').onchange = e => {
            const checked = e.target.checked;
            $$('#listBody .row-select').forEach(cb => {
                cb.checked = checked;
                const id = String(cb.dataset.id);
                if (checked) selectedIds.add(id); else selectedIds.delete(id);
            });
            syncSelection();
        };
        $('#btnClearSelection').onclick = clearSelection;

        const load = async () => {
            const q = new URLSearchParams({page: String(page), size: String(size), sortBy, sortDir});
            const kw = $('#fKeyword').value.trim();
            if (kw) q.set('keyword', kw);
            for (const [id, key] of [['fTaskId', 'taskId'], ['fBatch', 'batchNo'], ['fStatus', 'status'], ['fFavorite', 'favoriteFlag'], ['fFail', 'failFastFlag'], ['fStartDate', 'startDate'], ['fEndDate', 'endDate']]) {
                const v = $('#' + id).value.trim();
                if (v) q.set(key, v);
            }
            try {
                const d = await call('/task/page?' + q.toString());
                lastRows = d.list || [];
                totalPages = Math.max(1, d.pages || 1);
                if (d.total > 0 && page > totalPages) {
                    page = totalPages;
                    return load();
                }
                $('#total').textContent = `共 ${d.total} 条`;
                $('#pageInfo').textContent = `共 ${d.total} 条 · 第 ${d.page} / ${d.pages || 1} 页`;
                $('#pageNum').textContent = `${page} / ${totalPages}`;
                $('#listBody').innerHTML = lastRows.map(t => {
                    const cells = COLS.map(([k, l, type]) => {
                        let v = t[k], c = type === 'num' ? 'num' : '';
                        if (k === 'status') v = `<span class="badge ${statusOfTask(t.status)[0]}">${statusOfTask(t.status)[1]}</span>`;
                        else if (k === 'favoriteFlag') v = t.favoriteFlag ? '★' : '—';
                        else if (k === 'finalNav') v = fmt(t.finalNav, 4);
                        else if (['totalReturnPct', 'annualReturnPct', 'maxDrawdownPct', 'winPct', 'sharpeRatio'].includes(k)) v = `<span class="${cls(t[k])}">${fmt(t[k], k === 'sharpeRatio' ? 3 : 2)}</span>`;
                        else if (k === 'gmtModify') v = `<span class="small">${dateTime(t.gmtModify)}</span>`;
                        else if (k === 'startDate' || k === 'endDate') v = dateOnly(v);
                        else if (k === 'action') v = `<a class="btn" onclick="event.stopPropagation()" href="detail.html?taskId=${t.id}">详情</a> <a class="btn" onclick="event.stopPropagation()" href="job.html?batchNo=${t.batchNo}">批次</a>`;
                        else if (k === 'totalTrades' || k === 'totalDays') v = v === null || v === undefined ? '—' : v;
                        else v = esc(v === null || v === undefined ? '—' : v);
                        return `<td class="${c}">${v}</td>`;
                    }).join('');
                    const checked = selectedIds.has(String(t.id)) ? ' checked' : '';
                    return `<tr data-id="${t.id}"><td><input type="checkbox" class="row-select" data-id="${t.id}"${checked}></td>${cells}</tr>`;
                }).join('') || `<tr><td colspan="${COLS.length + 1}" class="muted">暂无结果</td></tr>`;
                $$('#listBody tr[data-id]').forEach(tr => tr.onclick = () => location.href = 'detail.html?taskId=' + tr.dataset.id);
                lastRows.forEach(t => selectedStatus.set(String(t.id), t.status));
                $$('#listBody .row-select').forEach(cb => {
                    cb.onclick = e => e.stopPropagation();
                    cb.onchange = () => {
                        const id = String(cb.dataset.id);
                        if (cb.checked) selectedIds.add(id); else selectedIds.delete(id);
                        syncSelection();
                    };
                });
                syncSelection();
                $$('#screen table thead th[data-key]').forEach(th => {
                    const k = th.dataset.key, apiKey = sortKeyMap[k];
                    if (!apiKey) return;
                    const active = sortBy === apiKey;
                    th.classList.toggle('active', active);
                    th.classList.toggle('asc', active && sortDir === 'asc');
                    th.classList.toggle('desc', active && sortDir === 'desc');
                    th.querySelector('.sort-arrow').textContent = active ? (sortDir === 'asc' ? '▲' : '▼') : '⇅';
                    th.onclick = () => {
                        if (sortBy === apiKey) sortDir = sortDir === 'asc' ? 'desc' : 'asc'; else {
                            sortBy = apiKey;
                            sortDir = 'desc';
                        }
                        page = 1;
                        load();
                    };
                });
            } catch (e) {
                fail('查询结果列表失败', e);
            }
        };
        $('#btnBatchDelete').onclick = async () => {
            const ids = Array.from(selectedIds).sort((a, b) => Number(a) - Number(b));
            if (!ids.length) return toast('请先勾选要删除的任务', true);
            const running = ids.filter(id => selectedStatus.get(id) === 1);
            const preview = ids.slice(0, 20).join(', ') + (ids.length > 20 ? ' …' : '');
            const runningWarning = running.length
                ? `\n\n警告：其中 ${running.length} 个任务状态为「进行中」，删除可能影响正在执行的回测。`
                : '';
            if (!confirm(`确定批量删除选中的 ${ids.length} 个任务吗？\nTask ID：${preview}${runningWarning}\n\n将同时删除关联的交易、持仓、每日收益数据，操作不可恢复。`)) return;

            $('#btnBatchDelete').disabled = true;
            let deleted = 0;
            try {
                // 已有 GET /api/backtest/task/delete 接口；按 200 个一组避免 URL 过长。
                for (let i = 0; i < ids.length; i += 200) {
                    const part = ids.slice(i, i + 200);
                    const n = await call('/api/backtest/task/delete?taskIdList=' + encodeURIComponent(part.join(',')));
                    deleted += Number.isFinite(Number(n)) ? Number(n) : part.length;
                }
                toast(`批量删除完成：共删除 ${deleted} 个任务`);
            } catch (e) {
                fail(`批量删除失败（已删除 ${deleted} 个）`, e);
            } finally {
                clearSelection();
                await load();
                updateSide();
            }
        };
        $('#btnSearch').onclick = () => {
            clearSelection();
            page = 1;
            load();
        };
        $('#btnReset').onclick = () => {
            ['fKeyword', 'fTaskId', 'fBatch', 'fStatus', 'fFavorite', 'fFail', 'fStartDate', 'fEndDate'].forEach(id => $('#' + id).value = '');
            clearSelection();
            page = 1;
            load();
        };
        $('#fSize').onchange = () => {
            clearSelection();
            size = Number($('#fSize').value);
            page = 1;
            load();
        };
        $('#prev').onclick = () => {
            if (page > 1) {
                page--;
                load();
            }
        };
        $('#next').onclick = () => {
            if (page < totalPages) {
                page++;
                load();
            }
        };
        $('#btnExport').onclick = () => {
            if (!lastRows.length) return toast('当前页没有可导出的数据', true);
            const head = COLS.map(x => x[1]).filter(x => x !== '操作');
            const csvEsc = v => '"' + String(v === null || v === undefined ? '' : v).replace(/"/g, '""') + '"';
            const lines = [head.map(csvEsc).join(',')].concat(lastRows.map(t => COLS.filter(x => x[0] !== 'action').map(([k]) => csvEsc(t[k])).join(',')));
            const blob = new Blob(['\ufeff' + lines.join('\n')], {type: 'text/csv;charset=utf-8'});
            const a = document.createElement('a');
            a.href = URL.createObjectURL(blob);
            a.download = 'bt-v1-tasks-' + new Date().toISOString().slice(0, 10) + '.csv';
            a.click();
            URL.revokeObjectURL(a.href);
            toast('已导出当前页 CSV');
        };
        await load();
    }

    function boot() {
        document.body.innerHTML = shell();
        initTheme();
        updateSide();
        setInterval(updateSide, 30000);
        const render = {create: renderCreate, job: renderJob, jobs: renderJobs, list: renderList}[PAGE] || renderList;
        Promise.resolve().then(render).catch(e => {
            console.error(e);
            $('#screen').innerHTML = `<div class="card"><div class="card-bd alert bad">${esc(e.message || e)}</div></div>`;
        });
    }

    boot();
})();

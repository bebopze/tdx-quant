/* 个股回测 V2 - 企业级页面控制器（无框架，静态 HTML） */
(function () {
    'use strict';
    const APP = '/api/backtest/v2';
    const PAGE = document.body.dataset.page || 'create';
    const $ = s => document.querySelector(s);
    const $$ = s => Array.from(document.querySelectorAll(s));
    const fmt = (v, d = 2) => v === null || v === undefined || Number.isNaN(Number(v)) ? '—' : Number(v).toFixed(d);
    const date = v => v ? String(v).slice(0, 10) : '—';
    const today = () => new Date().toLocaleDateString('en-CA');
    const esc = s => String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g, c => ({
        '&': '&amp;',
        '<': '&lt;',
        '>': '&gt;',
        '"': '&quot;',
        "'": '&#39;'
    }[c]));
    const cls = v => Number(v) > 0 ? 'pos' : (Number(v) < 0 ? 'neg' : '');
    let charts = [];
    let aggCharts = [];
    let toastTimer = 0;
    let planTimer = 0;
    let dsTimer = 0;
    let rangeTimer = 0;

    const NAV = [
        ['create', 'create.html', '新建回测'],
        ['job', 'job.html', '执行监控'],
        ['jobs', 'jobs.html', '执行历史'],
        ['list', 'list.html', '结果列表'],
        ['detail', 'detail.html', '结果详情'],
        ['v4', '../v4/create.html', '动量妖股 V4'],
        ['v5', '../v5/create.html', '主线板块 V5'],
        ['dataset', 'dataset.html', '数据集 / ZST']
    ];

    const FROM_V3 = new URLSearchParams(location.search).get('from') === 'v3';
    const V3_JOB_ID = new URLSearchParams(location.search).get('jobId') || '';

    function currentV3JobId() {
        return window.__v3JobId || V3_JOB_ID || '';
    }

    function taskV3JobId(task) {
        if (!task) return '';
        let ext = task.extDataJson;
        if (typeof ext === 'string') {
            try {
                ext = JSON.parse(ext);
            } catch (e) {
                ext = null;
            }
        }
        return ext && ext.jobId ? String(ext.jobId) : '';
    }

    function v3ListHref(jobId) {
        return '../v3/list.html' + (jobId ? '?id=' + encodeURIComponent(jobId) : '');
    }

    function v3JobHref(jobId) {
        return '../v3/job.html' + (jobId ? '?id=' + encodeURIComponent(jobId) : '');
    }

    function v3NavItems(jobId) {
        return [
            ['create', '../v3/create.html', '新建全量回测'],
            ['job', v3JobHref(jobId), '执行监控', 'job'],
            ['jobs', '../v3/jobs.html', '执行历史'],
            ['results', v3ListHref(jobId), '结果列表', 'results'],
            ['dataset', 'dataset.html', '数据集 / ZST']
        ];
    }

    function refreshV3Links(jobId) {
        if (!FROM_V3 || !jobId) return;
        window.__v3JobId = jobId;
        $$('a[data-v3-link="job"]').forEach(a => a.href = v3JobHref(jobId));
        $$('a[data-v3-link="results"]').forEach(a => a.href = v3ListHref(jobId));
        const back = $('#v3Back');
        if (back) back.href = v3ListHref(jobId);
    }

    function applyTheme(theme) {
        const t = theme === 'system' ? (matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light') : theme;
        document.documentElement.setAttribute('data-theme', t || 'light');
        const sel = $('#theme');
        if (sel) sel.value = theme || 'light';
    }

    function initTheme() {
        const saved = localStorage.getItem('bt-v2-theme') || 'light';
        applyTheme(saved);
        const sel = $('#theme');
        if (sel) sel.onchange = () => {
            localStorage.setItem('bt-v2-theme', sel.value);
            applyTheme(sel.value);
        };
        matchMedia('(prefers-color-scheme: dark)').addEventListener?.('change', () => {
            if ((localStorage.getItem('bt-v2-theme') || 'light') === 'system') applyTheme('system');
        });
    }

    async function call(path, opt) {
        const api = window.ApiUtils;
        if (!api) throw new Error('ApiUtils 未加载，请检查 ../../js/config.js');
        const url = path.startsWith('/api/') ? path : APP + path;
        const res = await api.fetch(url, Object.assign({headers: {'Accept': 'application/json'}}, opt));
        let body;
        try {
            body = await res.json();
        } catch (e) {
            throw new Error(`HTTP ${res.status}：后端未返回 JSON`);
        }
        if (!res.ok || !body || body.success !== true) throw new Error((body && body.msg) || `HTTP ${res.status}`);
        return body.data;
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

    function shell() {
        const navItems = FROM_V3 ? v3NavItems(currentV3JobId()) : NAV;
        const activeNav = FROM_V3 ? (PAGE === 'detail' ? 'results' : PAGE) : PAGE;
        const navHtml = navItems.map(([id, href, label, key]) =>
            `<a href="${href}" class="${activeNav === id ? 'active' : ''}"${key ? ` data-v3-link="${key}"` : ''}>${label}</a>`).join('');
        const crumbLabel = FROM_V3 && PAGE === 'detail' ? '结果详情' : (navItems.find(x => x[0] === PAGE)?.[2] || '');
        const actions = FROM_V3
            ? `<a class="btn" data-v3-link="results" href="${v3ListHref(currentV3JobId())}">返回 V3 结果列表</a><a class="btn primary" href="../v3/create.html">＋ 新建全量回测</a>`
            : `<a class="btn" href="list.html">结果列表</a><a class="btn primary" href="create.html">＋ 新建回测</a>`;
        return `<div class="shell">
      <aside class="side">
        <div class="brand"><div class="logo">${FROM_V3 ? 'V3' : 'V2'}</div><div><b>TDX QUANT</b><small>回测中心 · ${FROM_V3 ? 'V3 ENGINE' : 'V2 ENGINE'}</small></div></div>
        <nav class="nav">${navHtml}</nav>
        <div class="side-foot"><div><span class="dot"></span>服务正常 · 7001</div><div>数据：<span id="sideData">检查中…</span></div><div>数据集：<span id="sideDataset">检查中…</span></div></div>
      </aside>
      <main class="main">
        <div class="top">
          <div class="crumb">回测中心 / <b>${crumbLabel}</b></div>
          <span class="chip" id="topGates">gates —</span><span class="chip" id="topBatch">batch —</span>
          <span class="sp"></span>
          <select id="theme" class="theme" title="主题">
            <option value="light">明亮</option><option value="dark">暗黑</option><option value="midnight">午夜蓝</option><option value="eye">护眼</option><option value="system">跟随系统</option>
          </select>
          ${actions}
        </div>
        <div id="screen"><div class="card"><div class="card-bd muted">加载中…</div></div></div>
      </main>
      <div id="toast" class="toast"></div>
    </div>`;
    }

    async function updateSide() {
        try {
            const d = await call('/dataset/plan?startDate=2017-01-01&endDate=' + encodeURIComponent(today()) + '&types=1,2');
            $('#sideData').textContent = d.lastDate || '—';
            $('#sideDataset').textContent = d.exists ? `${d.stocks} / ${d.days} 天` : '未构建';
            $('#topGates').textContent = d.exists ? 'gates ✓' : 'gates ✕';
            $('#topGates').className = 'chip ' + (d.exists ? 'ok' : '');
        } catch (e) { /* 忽略侧栏状态错误 */
        }
    }

    function hero(t, s, actions = '') {
        return `<div class="hero"><div><h1>${t}</h1><p>${s}</p></div><div>${actions}</div></div>`;
    }

    async function renderCreate() {
        $('#screen').innerHTML = hero('新建个股回测', 'V2 数据集 + 867 组合 · 参数、数据集和 gates 必须先通过校验', '<button class="btn primary" id="btnCreate">校验并创建 →</button>') + `
    <div class="layout">
      <div>
        <div class="card"><div class="card-hd"><span>01 · 基础信息</span><span class="chip" id="dsChip">数据集检查中</span></div><div class="card-bd">
          <div class="grid3">
            <label class="field"><span>任务名称</span><input id="taskName" value="个股回测 · 867组合 · 2017-2026"></label>
            <label class="field"><span>股票类型</span><select id="btStockType"><option value="1">1 · A股</option><option value="2">2 · ETF</option><option value="3">3 · 板块</option></select></label>
            <label class="field"><span>初始资金</span><input id="initialCapital" type="number" min="10000" max="1000000000000" step="10000" value="1000000"></label>
            <label class="field"><span>开始日期</span><input id="startDate" type="date" value="2017-01-01"></label>
            <label class="field"><span>结束日期</span><input id="endDate" type="date" value="${today()}"></label>
            <label class="field"><span>批次号（可空）</span><input id="batchNo" type="number" min="1" step="1" placeholder="自动生成"></label>
            <label class="field"><span>TOP N 明细</span><input id="topN" type="number" value="10" min="1" max="100"></label>
            <label class="field"><span>创建人</span><input id="creator" value="bebopze"></label>
            <label class="field"><span>标签（逗号分隔）</span><input id="tags" value="研究,基线"></label>
          </div>
          <div class="alert good" id="datasetInfo" style="margin-top:10px">检查数据集中…</div>
          <div class="alert" style="margin-top:8px">执行前必须存在完全匹配的 <span class="mono">gates.bin</span>；日期/类型不同即视为不同数据集。</div>
        </div></div>
        <div class="card" style="margin-top:12px"><div class="card-hd"><span>02 · 策略组合</span><span class="muted small">BacktestCompareDTO</span></div><div class="card-bd">
          <div class="grid3">
            <label class="field"><span>B 策略 Key</span><select id="buyStrategyKey"><option>D</option><option>C</option><option>Random</option></select></label>
            <label class="field"><span>S 策略 Key</span><select id="sellStrategyKey"><option>A</option><option>B</option><option>C</option></select></label>
            <label class="field"><span>主线策略</span><select id="topBlockStrategy"><option>LV3</option><option>TOP1</option></select></label>
          </div>
          <div class="section-title" style="margin-top:12px">B 条件（留空 = 867 组合）</div>
          <input id="buyConSet" class="mono" style="width:100%;background:var(--panel-2);border:1px solid var(--border);color:var(--text);padding:7px;border-radius:6px" value="" placeholder="留空 = 867 组合；或 XZZB,SSF多,MA200多">
          <div class="section-title" style="margin-top:12px">S 条件</div>
          <input id="sellConSet" class="mono" style="width:100%;background:var(--panel-2);border:1px solid var(--border);color:var(--text);padding:7px;border-radius:6px" value="个股S,板块S,主线S">
        </div></div>
        <div class="card" style="margin-top:12px"><div class="card-hd"><span>03 · 执行参数</span><span class="muted small">全部写入 config_json</span></div><div class="card-bd"><div class="alert" style="margin-bottom:10px">仓位口径：总持仓上限、单次买入下限按「账户总资金」比例；单次买入上限按「剩余可用资金」比例；B策略持仓占比按「账户总资金」比例（0~100%）。</div>
          <div class="grid3">
            <label class="field"><span>买入前 N 支</span><input id="scoreSortN" type="number" min="1" max="10000" step="1" value="100"></label>
            <label class="field"><span>单一个股总持仓上限%（占账户总资金比例）</span><input id="singleStockMaxPosPct" type="number" min="0.01" max="100" step="0.01" value="5"></label>
            <label class="field"><span>单一个股单次买入下限%（占账户总资金比例）</span><input id="singleStockMinBuyPosPct" type="number" min="0" max="100" step="0.01" value="0.5"></label>
            <label class="field"><span>单一个股单次买入上限%（占剩余资金比例）</span><input id="singleStockMaxBuyAvlPct" type="number" min="0.01" max="100" step="0.01" value="100"></label>
            <label class="field"><span>B 策略持仓占比（占账户总资金比例，0~100%）</span><input id="strategyPosPct" type="number" min="0" max="100" step="0.01" value="100"></label>
            <label class="field"><span>C_SSF 偏离率%</span><input id="cSsfDeviationPct" type="number" min="0" max="100" step="0.1" value="5.0"></label>
            <label class="field"><span>涨停口径</span><select id="ztFlag"><option value="">null · 不限</option><option value="false">false · 只买非涨停</option><option value="true">true · 只买涨停</option></select></label>
            <label class="field"><span>大盘仓位限制</span><select id="marketPosLimitFlag"><option value="true">true</option><option value="false">false</option></select></label>
            <label class="field"><span>TOP1 主线板块</span><select id="top1TopBlockFlag"><option value="false">false</option><option value="true">true</option></select></label>
            <label class="field"><span>快速失败</span><select id="failFastFlag"><option value="false">false</option><option value="true">true</option></select></label>
            <label class="field"><span>逐日交易检查</span><select id="checkTradeFlag"><option value="false">false</option><option value="true">true</option></select></label>
            <label class="field"><span>参数扫描</span><select id="taskListFlag"><option value="false">false · 单任务</option><option value="true">true · 展开</option></select></label>
          </div>
        </div></div>
      </div>
      <aside>
        <div class="card"><div class="card-hd"><span>执行摘要</span><span class="chip ok">READY</span></div><div class="card-bd">
          <div style="font-family:var(--mono);font-size:28px;font-weight:800;color:var(--accent)">867</div><div class="muted small">B 组合 · 10 年 · 全市场</div>
          <div style="margin-top:10px"><div class="kv"><span>数据集</span><b id="sumDataset">—</b></div><div class="kv"><span>数据最后日</span><b id="sumLast">—</b></div><div class="kv"><span>gates</span><b id="sumGates">—</b></div><div class="kv"><span>扫描</span><b>V1 语义</b></div><div class="kv"><span>明细</span><b>TOP 10</b></div></div>
          <div class="alert" style="margin-top:10px">创建后异步执行；可在执行监控中查看进度、取消。</div>
          <div style="display:flex;gap:8px;margin-top:10px"><button class="btn primary" id="btnCreate2">创建并执行</button><button class="btn" id="btnPlan">刷新数据状态</button></div>
        </div></div>
        <div class="card" style="margin-top:12px"><div class="card-hd"><span>数据健康</span></div><div class="card-bd"><div id="health" class="muted small">—</div></div></div>
      </aside>
    </div>`;
        $('#btnCreate').onclick = createTask;
        $('#btnCreate2').onclick = createTask;
        $('#btnPlan').onclick = () => refreshPlan(true);
        const t = today();
        $('#startDate').max = t;
        $('#endDate').max = t;
        if ($('#endDate').value > t) $('#endDate').value = t;
        ['#startDate', '#endDate', '#btStockType'].forEach(id => {
            const el = $(id);
            if (el) el.onchange = () => {
                clearTimeout(planTimer);
                planTimer = setTimeout(() => refreshPlan(true), 250);
            };
        });
        await refreshPlan();
    }

    async function refreshPlan(showToast) {
        $('#datasetInfo').className = 'alert';
        $('#datasetInfo').textContent = '数据状态检查中…';
        try {
            const st = $('#btStockType') ? $('#btStockType').value : '1';
            const types = st === '2' ? '2' : st === '3' ? '3' : '1,2';
            const d = await call(`/dataset/plan?startDate=${$('#startDate').value}&endDate=${$('#endDate').value}&types=${types}`);
            const ok = d.exists;
            $('#dsChip').textContent = ok ? '数据集就绪' : '数据集缺失';
            $('#dsChip').className = 'chip ' + (ok ? 'ok' : '');
            const warn = d.warning || (!d.dataCoversEnd && ok ? `实际行情最后日 ${d.lastDate} 早于请求结束日，任务将按实际行情日截断` : '');
            $('#datasetInfo').className = 'alert ' + (ok ? (warn ? '' : 'good') : 'bad');
            $('#datasetInfo').textContent = ok ? `数据集 ${d.dir.split('/').pop()} · ${d.stocks} 只 / ${d.days} 天 · lastDate ${d.lastDate}${warn ? ' · ' + warn : ''}` : '数据集不存在，请先到「数据集 / ZST」构建并生成 gates。';
            $('#sumDataset').textContent = ok ? `${d.stocks} / ${d.days}` : '缺失';
            $('#sumLast').textContent = d.lastDate || '—';
            $('#sumGates').textContent = d.gates ? '存在 · 已校验' : '缺失';
            $('#health').innerHTML = `<div class="kv"><span>schema</span><b>v${d.schemaVersion || '—'}</b></div><div class="kv"><span>recordBytes</span><b>${d.recordBytes || '—'}</b></div><div class="kv"><span>chunkDays</span><b>${d.chunkDays || '—'}</b></div><div class="kv"><span>buildDate</span><b>${d.buildDate || '—'}</b></div>`;
            if (showToast) toast(ok ? '数据状态已刷新' : '数据状态已刷新：数据集缺失', !ok);
        } catch (e) {
            fail('数据状态查询失败', e);
        }
    }

    async function createTask() {
        const btns = [$('#btnCreate'), $('#btnCreate2')];
        btns.forEach(b => b.disabled = true);
        const nums = id => Number($(id).value);
        const bool = id => $(id).value === 'true';
        const split = id => $(id).value.split(',').map(s => s.trim()).filter(Boolean);
        const req = {
            taskName: $('#taskName').value.trim(),
            tags: split('#tags'),
            startDate: $('#startDate').value,
            endDate: $('#endDate').value,
            initialCapital: nums('#initialCapital'),
            btStockType: nums('#btStockType'),
            buyStrategyKey: $('#buyStrategyKey').value,
            sellStrategyKey: $('#sellStrategyKey').value,
            topBlockStrategy: $('#topBlockStrategy').value,
            buyConSet: split('#buyConSet'),
            sellConSet: split('#sellConSet'),
            scoreSortN: nums('#scoreSortN'),
            singleStockMaxPosPct: nums('#singleStockMaxPosPct'),
            singleStockMinBuyPosPct: nums('#singleStockMinBuyPosPct'),
            singleStockMaxBuyAvlPct: nums('#singleStockMaxBuyAvlPct'),
            ztFlag: $('#ztFlag').value === '' ? null : bool('#ztFlag'),
            marketPosLimitFlag: bool('#marketPosLimitFlag'),
            top1TopBlockFlag: bool('#top1TopBlockFlag'),
            strategyPosPct: nums('#strategyPosPct'),
            cSsfDeviationPct: nums('#cSsfDeviationPct'),
            failFastFlag: bool('#failFastFlag'),
            checkTradeFlag: bool('#checkTradeFlag'),
            taskListFlag: bool('#taskListFlag'),
            topN: nums('#topN'),
            batchNo: $('#batchNo').value ? nums('#batchNo') : null,
            creator: $('#creator').value.trim() || 'system'
        };
        const rules = [
            ['买入前 N 支', req.scoreSortN, 1, 10000],
            ['单一个股总持仓上限（占账户总资金比例）', req.singleStockMaxPosPct, 0.01, 100],
            ['单一个股单次买入下限（占账户总资金比例）', req.singleStockMinBuyPosPct, 0, 100],
            ['单一个股单次买入上限（占剩余资金比例）', req.singleStockMaxBuyAvlPct, 0.01, 100],
            ['B 策略持仓占比（占账户总资金比例，0~100%）', req.strategyPosPct, 0, 100],
            ['C_SSF 偏离率', req.cSsfDeviationPct, 0, 100],
            ['初始资金', req.initialCapital, 10000, 1000000000000],
            ['TOP N 明细', req.topN, 1, 100]
        ];
        const bad = rules.find(([n, v, min, max]) => !Number.isFinite(v) || v < min || v > max);
        try {
            if (bad) throw new Error(`${bad[0]} 必须在 ${bad[2]} ~ ${bad[3]} 之间`);
            if (req.endDate > today()) throw new Error('结束日期不能晚于今日 ' + today());
            if (req.startDate > today()) throw new Error('开始日期不能晚于今日 ' + today());
            const job = await call('/task/create', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify(req)
            });
            location.href = `job.html?id=${job.id}`;
        } catch (e) {
            fail('创建任务失败', e);
        } finally {
            btns.forEach(b => b.disabled = false);
        }
    }

    async function renderJob() {
        let id = new URLSearchParams(location.search).get('id');
        if (!id) {
            try {
                const cur = await call('/job/current');
                if (cur && cur.id) id = String(cur.id);
            } catch (e) {
                console.warn('查询当前 Job 失败', e);
            }
            if (!id) id = localStorage.getItem('bt-v2-last-job');
            if (id) history.replaceState(null, '', `job.html?id=${id}`);
        }
        if (!id) {
            $('#screen').innerHTML = hero('执行监控', '当前没有执行中的任务', '<a class="btn primary" href="create.html">新建回测</a>');
            return;
        }
        localStorage.setItem('bt-v2-last-job', String(id));
        $('#screen').innerHTML = hero('执行监控', `Job #${esc(id)} · 等待任务状态…`, '<button class="btn danger" id="btnCancel">取消任务</button><a class="btn" href="list.html">结果列表</a>') + `
      <div class="card"><div class="card-bd"><div class="stepper" id="steps"></div><div class="progress"><i id="bar"></i></div><div class="grid4" style="margin-top:12px"><div class="kpi"><div class="k">状态</div><div class="v" id="jStatus">—</div></div><div class="kpi"><div class="k">阶段</div><div class="v" id="jPhase">—</div></div><div class="kpi"><div class="k">进度</div><div class="v" id="jProgress">0%</div></div><div class="kpi"><div class="k">批次</div><div class="v" id="jBatch">—</div></div></div><div class="alert" id="jError" style="display:none;margin-top:10px"></div></div></div>
      <div class="layout" style="margin-top:12px"><div class="card"><div class="card-hd">实时日志</div><div class="card-bd"><div class="log" id="jLog">加载中…</div></div></div><div class="card"><div class="card-hd">任务信息</div><div class="card-bd" id="jInfo">—</div></div></div>`;
        $('#btnCancel').onclick = async () => {
            try {
                await call(`/job/${id}/cancel`, {method: 'POST'});
                toast('取消请求已提交');
            } catch (e) {
                fail('取消失败', e);
            }
        };
        const poll = async () => {
            try {
                const j = await call(`/job/${id}`);
                const pct = j.progress || 0;
                $('#jStatus').textContent = j.status;
                $('#jPhase').textContent = j.phase || '—';
                $('#jProgress').textContent = pct + '%';
                $('#jBatch').textContent = j.batchNo || '—';
                $('#bar').style.width = pct + '%';
                $('#jError').style.display = j.errorMsg ? 'block' : 'none';
                $('#jError').textContent = j.errorMsg || '';
                $('#jInfo').innerHTML = `<div class="kv"><span>Job</span><b>${esc(j.jobNo)}</b></div><div class="kv"><span>任务</span><b>${esc(j.taskName)}</b></div><div class="kv"><span>数据集</span><b>${esc(j.datasetKey)}</b></div><div class="kv"><span>组合 / 已处理</span><b>${j.totalCombos || 0} / ${j.processedCombos || 0}</b></div><div class="kv"><span>开始</span><b>${j.startedAt ? esc(j.startedAt) : '—'}</b></div><div class="kv"><span>结束</span><b>${j.finishedAt ? esc(j.finishedAt) : '—'}</b></div>`;
                const phase = j.phase;
                const idx = ['PREPARING', 'SWEEPING', 'PERSIST_TASK', 'REPLAY', 'DONE'].indexOf(phase);
                $('#steps').innerHTML = ['数据集/gates', '867 扫描', 'bt_task', 'TOP N 重放', '完成'].map((x, i) => `<div class="step ${i < idx || j.status === 'SUCCESS' ? 'done' : i === idx ? 'active' : ''}"><b>${i + 1} · ${x}</b>${i < idx || j.status === 'SUCCESS' ? '完成' : i === idx ? '进行中' : '等待'}</div>`).join('');
                if (j.status === 'SUCCESS' || j.status === 'FAILED' || j.status === 'CANCELED') return;
                setTimeout(poll, 2000);
            } catch (e) {
                fail('查询执行状态失败', e);
            }
        };
        const logs = async () => {
            try {
                const list = await call(`/job/${id}/logs?limit=200`);
                $('#jLog').innerHTML = (list || []).map(x => `<div><span class="muted">${esc(x.logTime)}</span> <b>${esc(x.level)}</b> <span class="muted">${esc(x.phase)}</span> ${esc(x.message)}</div>`).join('') || '暂无日志';
            } catch (e) { /* ignore */
            }
        };
        await poll();
        await logs();
        setInterval(logs, 3000);
    }

    async function renderJobs() {
        $('#screen').innerHTML = hero('执行历史', '全部 V2 Job · 点击行查看执行详情', '<button class="btn" id="btnCurrentJob">当前执行</button><a class="btn primary" href="create.html">新建回测</a>') + `
          <div class="card"><div class="card-bd">
            <div style="display:flex;gap:7px;flex-wrap:wrap;margin-bottom:10px">
              <input id="jobKeyword" placeholder="Job号 / 任务名 / 创建人" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px;min-width:240px">
              <select id="jobStatus" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
                <option value="">全部状态</option><option>QUEUED</option><option>RUNNING</option><option>SUCCESS</option><option>FAILED</option><option>CANCELED</option>
              </select>
              <button class="btn primary" id="jobSearch">查询</button><button class="btn" id="jobReset">重置</button>
              <span class="sp"></span><span class="muted small" id="jobTotal"></span>
            </div>
            <div class="tbl-wrap"><table><thead><tr><th>Job ID</th><th>Job 编号</th><th>任务名称</th><th>状态</th><th>阶段</th><th>进度</th><th class="num">组合</th><th class="num">已处理</th><th class="num">批次</th><th>数据集</th><th>创建人</th><th>开始</th><th>结束</th><th class="num">耗时</th></tr></thead><tbody id="jobBody"></tbody></table></div>
            <div style="display:flex;justify-content:space-between;align-items:center;padding-top:9px"><span class="muted small" id="jobPageInfo"></span><div style="display:flex;gap:4px"><button class="btn" id="jobPrev">‹</button><span id="jobPageNum" class="muted small" style="padding:6px"></span><button class="btn" id="jobNext">›</button></div></div>
          </div></div>`;
        let page = 1, size = 20, pages = 1;
        const load = async () => {
            const q = new URLSearchParams({page: String(page), size: String(size)});
            const kw = $('#jobKeyword').value.trim(), st = $('#jobStatus').value;
            if (kw) q.set('keyword', kw);
            if (st) q.set('status', st);
            try {
                const d = await call('/job/page?' + q.toString());
                pages = Math.max(1, d.pages || 1);
                $('#jobTotal').textContent = `共 ${d.total} 个 Job`;
                $('#jobPageInfo').textContent = `第 ${d.page} / ${pages} 页`;
                $('#jobPageNum').textContent = `${page} / ${pages}`;
                $('#jobBody').innerHTML = (d.list || []).map(j => {
                    const color = j.status === 'SUCCESS' ? 'ok' : j.status === 'FAILED' ? 'err' : j.status === 'RUNNING' || j.status === 'QUEUED' ? 'warn' : '';
                    return `<tr data-id="${j.id}"><td class="num">${j.id}</td><td class="mono small">${esc(j.jobNo)}</td><td>${esc(j.taskName)}</td><td><span class="badge ${color}">${esc(j.status)}</span></td><td>${esc(j.phase || '—')}</td><td><div class="progress" style="width:80px;display:inline-block;vertical-align:middle"><i style="width:${j.progress || 0}%"></i></div> <span class="mono small">${j.progress || 0}%</span></td><td class="num">${j.totalCombos || 0}</td><td class="num">${j.processedCombos || 0}</td><td class="num">${j.batchNo || '—'}</td><td class="mono small">${esc(j.datasetKey || '—')}</td><td>${esc(j.creator || '—')}</td><td class="small">${j.startedAt ? esc(j.startedAt) : '—'}</td><td class="small">${j.finishedAt ? esc(j.finishedAt) : '—'}</td><td class="num">${j.durationMs ? (j.durationMs / 1000).toFixed(1) + 's' : '—'}</td></tr>`;
                }).join('') || '<tr><td colspan="14" class="muted">暂无 Job</td></tr>';
                $$('#jobBody tr[data-id]').forEach(tr => tr.onclick = () => location.href = 'job.html?id=' + tr.dataset.id);
            } catch (e) {
                fail('查询 Job 列表失败', e);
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
        $('#btnCurrentJob').onclick = async () => {
            try {
                const j = await call('/job/current');
                if (j && j.id) location.href = 'job.html?id=' + j.id; else toast('当前没有 Job', true);
            } catch (e) {
                fail('查询当前 Job 失败', e);
            }
        };
        await load();
    }

    const COLS = [['id', 'taskId'], ['batchNo', '批次'], ['status', '状态'], ['buyStrategy', 'B策略'], ['sellStrategy', 'S策略'], ['topBlockStrategy', '主线'], ['startDate', '开始日'], ['endDate', '结束日'], ['initialCapital', '初始资金'], ['finalCapital', '期末资金'], ['initialNav', '初始净值'], ['finalNav', '净值'], ['totalDays', '天数'], ['totalReturnPct', '总收益%'], ['annualReturnPct', '年化%'], ['winPct', '胜率%'], ['profitFactor', '盈亏比'], ['maxDrawdownPct', '最大回撤%'], ['profitDaysPct', '盈利天%'], ['drawDaysPct', '平局天%'], ['lossDaysPct', '亏损天%'], ['holdPosDaysPct', '持仓天%'], ['clearPosDaysPct', '空仓天%'], ['avgPosWhenHoldPct', '持仓均仓%'], ['avgPosPct', '平均仓位%'], ['sharpeRatio', '夏普'], ['totalTrades', '成交笔数'], ['totalTradeAmount', '成交额'], ['failFastFlag', '淘汰'], ['favoriteFlag', '收藏'], ['tradeStatResult', '胜率JSON'], ['drawdownResult', '回撤JSON'], ['extDataJson', '扩展JSON'], ['gmtCreate', '创建时间'], ['gmtModify', '更新时间']];

    async function renderList() {
        $('#screen').innerHTML = hero('回测结果列表', 'V2 全字段 · 服务端分页/排序/筛选', '<button class="btn" id="btnExport">导出 CSV</button>') + `
      <div class="card"><div class="card-bd">
        <div style="display:flex;gap:7px;flex-wrap:wrap;margin-bottom:10px">
          <input id="fKeyword" placeholder="B / S / 主线关键字" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
          <input id="fBatch" placeholder="批次" type="number" style="width:90px;background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
          <select id="fStatus" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px"><option value="">全部状态</option><option value="1">进行中</option><option value="2">完成</option><option value="3">待更新</option></select>
          <select id="fFail" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px"><option value="">全部</option><option value="1">已淘汰</option><option value="0">未淘汰</option></select>
          <button class="btn primary" id="btnSearch">查询</button><button class="btn" id="btnReset">重置</button><span class="sp"></span><span class="muted small" id="total"></span>
        </div>
        <div class="tbl-wrap"><table class="sortable-table"><thead><tr>${COLS.map(([k, l]) => `<th class="${['id', 'batchNo', 'initialCapital', 'finalCapital', 'finalNav', 'totalReturnPct', 'annualReturnPct', 'winPct', 'profitFactor', 'maxDrawdownPct', 'sharpeRatio', 'totalTrades', 'totalTradeAmount', 'profitDaysPct', 'drawDaysPct', 'lossDaysPct', 'holdPosDaysPct', 'clearPosDaysPct', 'avgPosWhenHoldPct', 'avgPosPct'].includes(k) ? 'num' : ''}">${l}</th>`).join('')}</tr></thead><tbody id="listBody"></tbody></table></div>
        <div style="display:flex;justify-content:space-between;align-items:center;padding-top:9px"><span class="muted small" id="pageInfo"></span><div style="display:flex;gap:4px"><button class="btn" id="prev">‹</button><span id="pageNum" class="muted small" style="padding:6px"></span><button class="btn" id="next">›</button></div></div>
      </div></div>`;
        let page = 1, size = 50, totalPages = 1, sortBy = 'totalReturn', sortDir = 'desc', lastRows = [];
        const load = async () => {
            const q = new URLSearchParams({page: String(page), size: String(size), sortBy: sortBy, sortDir: sortDir});
            const kw = $('#fKeyword').value.trim(), batch = $('#fBatch').value, status = $('#fStatus').value,
                fail = $('#fFail').value;
            if (kw) q.set('keyword', kw);
            if (batch) q.set('batchNo', batch);
            if (status) q.set('status', status);
            if (fail) q.set('failFastFlag', fail);
            try {
                const d = await call('/task/page?' + q.toString());
                lastRows = d.list || [];
                totalPages = Math.max(1, d.pages || 1);
                $('#pageInfo').textContent = `共 ${d.total} 条 · 第 ${d.page} / ${d.pages || 1} 页`;
                $('#total').textContent = `共 ${d.total} 条`;
                $('#pageNum').textContent = `${page} / ${totalPages}`;
                $('#listBody').innerHTML = (d.list || []).map(t => `<tr data-id="${t.id}">${COLS.map(([k]) => {
                    let v = t[k], c = '';
                    if (['id', 'batchNo', 'initialCapital', 'finalCapital', 'finalNav', 'totalReturnPct', 'annualReturnPct', 'winPct', 'profitFactor', 'maxDrawdownPct', 'sharpeRatio', 'totalTrades', 'totalTradeAmount', 'profitDaysPct', 'drawDaysPct', 'lossDaysPct', 'holdPosDaysPct', 'clearPosDaysPct', 'avgPosWhenHoldPct', 'avgPosPct'].includes(k)) c = 'num';
                    if (['totalReturnPct', 'annualReturnPct', 'winPct', 'profitFactor', 'maxDrawdownPct', 'sharpeRatio'].includes(k)) c += ' ' + cls(v);
                    if (k === 'status') v = `<span class="badge ${t.status === 2 ? 'ok' : t.status === 1 ? 'warn' : ''}">${t.status === 1 ? '进行中' : t.status === 2 ? '完成' : t.status === 3 ? '待更新' : t.status}</span>`;
                    if (k === 'failFastFlag') v = t.failFastFlag ? '<span class="badge warn">是</span>' : '—';
                    if (k === 'favoriteFlag') v = t.favoriteFlag ? '★' : '—';
                    if (k === 'extDataJson' && v) {
                        const sj = JSON.stringify(v);
                        v = '<span class="mono small" title="' + esc(sj) + '">' + esc(sj.slice(0, 38)) + '…</span>';
                    } else if (['tradeStatResult', 'drawdownResult'].includes(k) && v) v = '<span class="mono small" title="' + esc(String(v)) + '">' + esc(String(v).slice(0, 38)) + '…</span>';
                    if (['initialCapital', 'finalCapital', 'totalTradeAmount'].includes(k) && v !== null && v !== undefined) v = '¥' + Number(v).toLocaleString();
                    if (['totalReturnPct', 'annualReturnPct', 'winPct', 'profitFactor', 'maxDrawdownPct', 'sharpeRatio'].includes(k) && v !== null && v !== undefined) v = fmt(v, ['sharpeRatio', 'profitFactor'].includes(k) ? 3 : 2);
                    return `<td class="${c}">${v === null || v === undefined ? '—' : v}</td>`;
                }).join('')}</tr>`).join('') || '<tr><td colspan="' + COLS.length + '" class="muted">暂无数据</td></tr>';
                $$('#listBody tr[data-id]').forEach(tr => tr.onclick = () => location.href = 'detail.html?id=' + tr.dataset.id);
                const map = {
                    id: 'id',
                    batchNo: 'batchNo',
                    finalNav: 'finalNav',
                    finalCapital: 'finalCapital',
                    totalReturnPct: 'totalReturn',
                    annualReturnPct: 'annualReturn',
                    maxDrawdownPct: 'maxDrawdown',
                    sharpeRatio: 'sharpe',
                    winPct: 'winPct',
                    profitFactor: 'profitFactor',
                    totalTrades: 'totalTrades',
                    gmtCreate: 'gmtCreate'
                };
                $$('#screen table thead th').forEach((th, i) => {
                    const k = COLS[i]?.[0];
                    const apiKey = map[k];
                    if (!apiKey) {
                        th.classList.remove('sortable', 'active', 'asc', 'desc');
                        th.style.cursor = '';
                        th.onclick = null;
                        return;
                    }
                    const active = sortBy === apiKey;
                    th.classList.add('sortable');
                    th.classList.toggle('active', active);
                    th.classList.toggle('asc', active && sortDir === 'asc');
                    th.classList.toggle('desc', active && sortDir === 'desc');
                    th.innerHTML = `${COLS[i][1]}<span class="sort-arrow">${active ? (sortDir === 'asc' ? ' ▲' : ' ▼') : ' ⇅'}</span>`;
                    th.title = '点击排序';
                    th.style.cursor = 'pointer';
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
                fail('查询结果失败', e);
            }
        };
        $('#btnSearch').onclick = () => {
            page = 1;
            load();
        };
        $('#btnReset').onclick = () => {
            ['fKeyword', 'fBatch', 'fStatus', 'fFail'].forEach(id => $('#' + id).value = '');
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
            if (!lastRows.length) {
                toast('当前页没有可导出的数据', true);
                return;
            }
            const head = COLS.map(x => x[1]);
            const esc = v => '"' + String(v === null || v === undefined ? '' : v).replace(/"/g, '""') + '"';
            const lines = [head.map(esc).join(',')].concat(lastRows.map(r => COLS.map(([k]) => esc(r[k])).join(',')));
            const blob = new Blob(['\ufeff' + lines.join('\n')], {type: 'text/csv;charset=utf-8'});
            const a = document.createElement('a');
            a.href = URL.createObjectURL(blob);
            a.download = 'bt-v2-tasks-' + new Date().toISOString().slice(0, 10) + '.csv';
            a.click();
            URL.revokeObjectURL(a.href);
            toast('已导出当前页 CSV');
        };
        await load();
    }

    async function renderDetail() {
        const id = new URLSearchParams(location.search).get('id');
        if (!id) {
            $('#screen').innerHTML = hero('结果详情', '缺少 taskId', '<a class="btn" href="list.html">返回列表</a>');
            return;
        }
        $('#screen').innerHTML = hero('结果详情', `任务 #${esc(id)} · 加载中…`, '<a class="btn" href="list.html">返回列表</a>') + '<div id="detailBody" class="card"><div class="card-bd muted">加载中…</div></div>';
        try {
            const summary = await call(`/api/backtest/v2/analysis/summary?taskId=${id}`);
            const task = summary.task;
            if (!task) throw new Error('任务不存在');
            refreshV3Links(taskV3JobId(task) || V3_JOB_ID);
            const series = await call(`/api/backtest/v2/analysis/series?taskId=${id}&startDate=${task.startDate}&endDate=${task.endDate}`);
            const daily = buildDailyRows(series);
            let marketPhaseRows = [];
            try {
                marketPhaseRows = await call(`/api/market/marketMidCycle/phases?startDate=${task.startDate}&endDate=${task.endDate}`);
            } catch (e) {
                console.warn('加载大盘中期顶底失败', e);
            }
            window.__detail = {task, summary};
            window.__detailStock = null;
            renderDetailBody(task, summary, daily, buildMarketPhases(marketPhaseRows, daily));
            loadDetailJob(task);
            await loadStockDefault(id);
        } catch (e) {
            window.__detailError = e;
            $('#detailBody').innerHTML = `<div class="alert bad">加载详情失败：${esc(e.message || e)}</div>`;
        }
    }

    function buildDailyRows(series) {
        const n = (series.tradeDate || []).length;
        const rows = [];
        for (let i = 0; i < n; i++) {
            rows.push({
                tradeDate: series.tradeDate[i],
                nav: series.nav[i],
                marginNav: series.marginNav[i],
                dailyReturn: series.dailyReturn[i],
                marginDailyReturn: series.marginDailyReturn[i],
                profitLossAmount: series.profitLossAmount[i],
                marginProfitLossAmount: series.marginProfitLossAmount[i],
                capital: series.capital[i],
                marginCapital: series.marginCapital ? series.marginCapital[i] : 0,
                marketValue: series.marketValue[i],
                marginMarketValue: series.marginMarketValue ? series.marginMarketValue[i] : 0,
                avlCapital: series.avlCapital[i],
                marginAvlCapital: series.marginAvlCapital ? series.marginAvlCapital[i] : 0,
                buyCapital: series.buyCapital[i],
                marginBuyCapital: series.marginBuyCapital ? series.marginBuyCapital[i] : 0,
                sellCapital: series.sellCapital[i],
                marginSellCapital: series.marginSellCapital ? series.marginSellCapital[i] : 0,
                positionPct: series.positionPct[i],
                positionLimitPct: series.positionLimitPct[i],
                posCount: series.posCount[i]
            });
        }
        return rows;
    }

    function dstr(v) {
        return v ? String(v).slice(0, 10) : '';
    }

    function buildPhases(daily, thresholdPct) {
        const n = daily.length;
        if (n < 3) return [];
        const th = Math.max(0.01, thresholdPct / 100);
        const nav = daily.map(x => Number(x.nav));
        let dir = 1, ext = 0;
        const piv = [];
        for (let i = 1; i < n; i++) {
            if (dir === 1) {
                if (nav[i] >= nav[ext]) ext = i;
                else if (nav[i] <= nav[ext] * (1 - th)) {
                    piv.push({idx: ext, type: 'HIGH'});
                    ext = i;
                    dir = -1;
                }
            } else {
                if (nav[i] <= nav[ext]) ext = i;
                else if (nav[i] >= nav[ext] * (1 + th)) {
                    piv.push({idx: ext, type: 'LOW'});
                    ext = i;
                    dir = 1;
                }
            }
        }
        if (ext > 0 && ext < n - 1) piv.push({idx: ext, type: dir === 1 ? 'HIGH' : 'LOW'});
        const pts = [{idx: 0, type: 'START'}];
        piv.forEach(p => {
            if (p.idx > 0 && (!pts.length || p.idx > pts[pts.length - 1].idx)) pts.push(p);
        });
        if (pts[pts.length - 1].idx !== n - 1) pts.push({idx: n - 1, type: 'END'});
        const phases = [];
        for (let i = 0; i < pts.length - 1; i++) {
            const a = pts[i], b = pts[i + 1];
            let type = b.type === 'HIGH' ? 'UP' : b.type === 'LOW' ? 'DOWN'
                : (a.type === 'HIGH' ? 'DOWN' : 'UP');
            phases.push({
                key: `${a.idx}-${b.idx}`,
                startIdx: a.idx,
                endIdx: b.idx,
                start: dstr(daily[a.idx].tradeDate),
                end: dstr(daily[b.idx].tradeDate),
                type,
                label: type === 'UP' ? '底 → 顶' : '顶 → 底',
                startNav: Number(daily[a.idx].nav),
                endNav: Number(daily[b.idx].nav),
                endType: b.type
            });
        }
        return phases;
    }

    function buildMarketPhases(rows, daily) {
        const navByDate = new Map(daily.map(x => [dstr(x.tradeDate), Number(x.nav)]));
        return (rows || []).map((r, i) => {
            const start = dstr(r.startDate), end = dstr(r.endDate);
            const startType = r.startStatus === 1 ? 'LOW' : (r.startStatus === 3 ? 'HIGH' : null);
            const endType = r.open ? 'END' : (r.endStatus === 3 ? 'HIGH' : (r.endStatus === 1 ? 'LOW' : null));
            return {
                key: `market-${start}-${end}-${i}`,
                start,
                end,
                startIdx: -1,
                endIdx: -1,
                type: r.type,
                label: `${r.startLabel || '—'} → ${r.open ? '当前' : (r.endLabel || '—')}`,
                startLabel: r.startLabel,
                endLabel: r.endLabel,
                startNav: navByDate.get(start) ?? null,
                endNav: navByDate.get(end) ?? null,
                startType,
                endType,
                open: !!r.open,
                // 大盘枢轴在区间起点确认；净值拐点在区间终点确认。
                eventDate: start,
                eventType: startType
            };
        });
    }

    function phaseMetrics(rows, start, end) {
        const list = rows.filter(x => dstr(x.tradeDate) >= start && dstr(x.tradeDate) <= end);
        if (!list.length) return null;
        let peak = Number(list[0].nav), maxDd = 0, ddDays = 0, maxDdDays = 0;
        list.forEach(x => {
            const v = Number(x.nav);
            if (v > peak) {
                peak = v;
                ddDays = 0;
            } else {
                maxDd = Math.max(maxDd, 1 - v / peak);
                ddDays++;
                maxDdDays = Math.max(maxDdDays, ddDays);
            }
        });
        const rr = list.map(x => Number(x.dailyReturn) || 0);
        const mean = rr.reduce((a, b) => a + b, 0) / Math.max(1, rr.length);
        const variance = rr.reduce((a, b) => a + (b - mean) * (b - mean), 0) / Math.max(1, rr.length - 1);
        const std = Math.sqrt(Math.max(0, variance));
        const first = Number(list[0].nav), last = Number(list[list.length - 1].nav);
        const days = Math.max(1, list.length);
        const ret = last / first - 1;
        const annual = Math.pow(1 + ret, 252 / days) - 1;
        const wins = rr.filter(x => x > 0).length;
        const gains = rr.filter(x => x > 0).reduce((a, b) => a + b, 0);
        const losses = rr.filter(x => x < 0).reduce((a, b) => a + b, 0);
        const sorted = rr.slice().sort((a, b) => a - b);
        const var95 = sorted[Math.max(0, Math.floor(sorted.length * 0.05) - 1)] || 0;
        const result = {
            start, end, days,
            startNav: first, endNav: last,
            ret: ret * 100,
            annual: annual * 100,
            maxDd: maxDd * 100,
            maxDdDays,
            vol: std * Math.sqrt(252) * 100,
            sharpe: std > 0 ? mean / std * Math.sqrt(252) : 0,
            calmar: maxDd > 0 ? annual / maxDd : 0,
            win: wins / Math.max(1, rr.length) * 100,
            profitFactor: Math.abs(losses) > 1e-12 ? gains / Math.abs(losses) : (gains > 0 ? 99.99 : 0),
            var95: var95 * 100,
            avgPos: list.reduce((a, x) => a + (Number(x.positionPct) || 0), 0) / list.length
        };
        return result;
    }

    function renderDetailBody(t, a, daily, marketPhases) {
        const navPhases = buildPhases(daily, 8);
        // 净值源的确认信号在阶段终点（HIGH/LOW），大盘源在枢轴起点（1/3 状态块首日）。
        const navSignals = navPhases.filter(p => p.endType === 'HIGH' || p.endType === 'LOW')
            .map(p => Object.assign({}, p, {eventDate: p.end, eventType: p.endType}));
        const marketSignals = (marketPhases || []).filter(p => p.startType)
            .map(p => Object.assign({}, p));
        const phaseSources = {
            market: {phases: marketPhases || [], signals: marketSignals},
            nav: {phases: navPhases, signals: navSignals}
        };
        // 默认：qa_market_mid_cycle 大盘中期顶底
        const signalSource = 'market';
        const phases = phaseSources[signalSource].phases;
        const signals = phaseSources[signalSource].signals;
        const detail = {
            task: t,
            analysis: a,
            daily,
            phases,
            signals,
            phaseSources,
            signalSource,
            rows: {equity: daily, signals: phases},
            tableRows: [], tableTotal: 0, counts: {},
            sort: {
                positions: {by: 'positionPct', dir: 'desc'},
                clears: {by: 'positionPct', dir: 'desc'},
                trades: {by: 'positionPct', dir: 'desc'}
            },
            active: null,
            range: {
                start: daily.length ? dstr(daily[0].tradeDate) : dstr(t.startDate),
                end: daily.length ? dstr(daily[daily.length - 1].tradeDate) : dstr(t.endDate)
            },
            chartMode: 'equity',
            legendSelected: {},
            selectedDate: daily.length ? dstr(daily[daily.length - 1].tradeDate) : '',
            rangeTradeCounts: {},
            aggCache: {},
            aggBasis: 'normal',
            tab: 'positions',
            page: 1,
            pageSize: 100,
            search: '',
            date: '',
            job: null,
            logs: []
        };
        window.__detailPage = detail;
        window.__renderDetailTable = renderDetailTable;
        const backHref = FROM_V3 ? v3ListHref(currentV3JobId() || taskV3JobId(t)) : 'list.html';
        const backLabel = FROM_V3 ? '返回 V3 结果列表' : '返回列表';
        $('#screen').innerHTML = hero(`任务详情 #${t.id}`, `batch ${t.batchNo || '—'} · ${esc(t.buyStrategy)}`, `<button class="btn" id="btnStock">个股 K 线</button><a class="btn" id="v3Back" href="${backHref}">${backLabel}</a>`)
            + `<div id="detailBody">
              <div class="card"><div class="card-bd"><div class="grid4">
                <div class="kv"><span>B 策略</span><b>${esc(t.buyStrategy)}</b></div>
                <div class="kv"><span>S / 主线</span><b>${esc(t.sellStrategy)} / ${esc(t.topBlockStrategy)}</b></div>
                <div class="kv"><span>回测区间</span><b>${date(t.startDate)} ~ ${date(t.endDate)}</b></div>
                <div class="kv"><span>资金</span><b>¥${Number(t.initialCapital || 0).toLocaleString()} → ¥${Number((daily.length ? daily[daily.length - 1].capital : t.finalCapital) || 0).toLocaleString()}</b></div>
              </div>
              <div class="kpis" style="margin-top:12px">${[
                ['期末净值', fmt(t.finalNav, 4), ''],
                ['总收益', fmt(t.totalReturnPct, 2) + '%', cls(t.totalReturnPct)],
                ['年化收益', fmt(t.annualReturnPct, 2) + '%', cls(t.annualReturnPct)],
                ['最大回撤', '-' + fmt(Math.abs(Number(t.maxDrawdownPct || 0)), 2) + '%', 'neg'],
                ['夏普', fmt(t.sharpeRatio, 3), cls(t.sharpeRatio)],
                ['盈亏比', fmt(t.profitFactor, 3), cls(t.profitFactor)]
            ].map(([k, v, c]) => `<div class="kpi"><div class="k">${k}</div><div class="v ${c}">${v}</div></div>`).join('')}</div></div></div>
              <div class="layout" style="margin-top:12px">
                <div class="card"><div class="card-hd"><span>净值 K 线图</span><div class="tabs" id="chartTabs" style="border:0"><button data-mode="equity" class="on">净值</button><button data-mode="drawdown">回撤</button><button data-mode="daily">日收益</button></div></div>
                  <div class="card-bd"><div id="phaseBar" class="phase-strip">全区间 · ${detail.range.start} ~ ${detail.range.end}</div><div id="detailChart" class="chart" style="height:330px"></div><div class="muted small" style="margin-top:6px">点击日期定位区间 · 滚轮 / +/- 缩放 · ←/→ 平移 · 0 重置</div></div>
                </div>
                <div class="card"><div class="card-hd"><span>核心风险指标</span><span class="muted small" id="riskRangeLabel">全区间</span></div><div class="card-bd" id="riskGrid"></div></div>
              </div>
              <div class="card" style="margin-top:12px"><div class="card-hd"><span>区间统计</span><span class="muted small">底→顶 / 顶→底 · 任意区间</span></div><div class="card-bd">
                <div class="grid4" style="align-items:end"><label class="field"><span>开始日期</span><input id="rangeStart" type="date" value="${detail.range.start}"></label><label class="field"><span>结束日期</span><input id="rangeEnd" type="date" value="${detail.range.end}"></label><div style="display:flex;gap:6px;align-items:flex-end"><button class="btn primary" id="btnRange">统计区间</button><button class="btn" id="btnRangeFull">全区间</button></div><div class="muted small" id="rangeType">FULL</div></div>
                <div class="kpis" id="rangeKpis" style="margin-top:10px;grid-template-columns:repeat(7,minmax(0,1fr))"></div>
              </div></div>
              <div class="card" style="margin-top:12px"><div class="card-hd"><span>信号事件</span><span class="muted small" id="signalSourceTitle">大盘中期顶底 · ${signals.length} 个</span><span class="sp"></span><div class="phase-source" id="signalSourceTabs"><button data-source="market" class="on">大盘中期顶底</button><button data-source="nav">净值中期顶底</button></div></div><div class="card-bd"><div id="signalList" class="signal-list"></div></div></div>
              <div class="agg-basis"><span>统计基准</span><button data-basis="normal" class="on">普通账户</button><button data-basis="margin">融资账户</button></div>
              <div class="agg-grid">
                <div class="card"><div class="card-hd"><span>月度收益热力图</span><span class="muted small">红涨绿跌</span></div><div class="card-bd"><div id="monthlyChart" class="agg-chart"></div></div></div>
                <div class="card"><div class="card-hd"><span>卖出原因分布</span><span class="muted small">触发笔数</span></div><div class="card-bd"><div id="sellChart" class="agg-chart"></div></div></div>
                <div class="card" style="grid-column:1/-1"><div class="card-hd"><span>标的收益贡献</span><span class="muted small">盈利 Top10 + 其他 / 亏损 Top10 + 其他</span></div><div class="card-bd">
                  <div class="contrib-split">
                    <div class="contrib-pane">
                      <div class="contrib-title"><b>盈利贡献</b><span>区间总盈利：<strong class="pos" id="profitTotal">—</strong></span></div>
                      <div id="profitChart" class="agg-chart" style="height:190px"></div>
                      <div id="profitList" class="contrib-list"></div>
                    </div>
                    <div class="contrib-pane">
                      <div class="contrib-title"><b>亏损贡献</b><span>区间总亏损：<strong class="neg" id="lossTotal">—</strong></span></div>
                      <div id="lossChart" class="agg-chart" style="height:190px"></div>
                      <div id="lossList" class="contrib-list"></div>
                    </div>
                  </div>
                </div></div>
              </div>
              <section class="card table-card" style="margin-top:12px">
                <div class="detail-table-head">
                  <div class="tabs" id="detailTabs"><button data-tab="positions" class="on">每日持仓 <span class="badge" data-count="positions">—</span></button><button data-tab="clears">每日清仓 <span class="badge" data-count="clears">—</span></button><button data-tab="trades">每日交易 <span class="badge" data-count="trades">—</span></button><button data-tab="equity">每日净值 <span class="badge" data-count="equity">${daily.length}</span></button><button data-tab="signals">信号事件 <span class="badge" data-count="signals">${phases.length}</span></button><button data-tab="params">参数与日志</button><button data-tab="stock">个股 K 线 / B/S</button></div>
                  <div id="tableDateWrap" class="table-date-wrap"><span>交易日</span><input class="date-input" id="dDate" type="date"><button class="mini-btn date-clear" id="dClear" type="button">清除</button></div>
                  <div id="tableActions" class="table-actions"><input id="dSearch" placeholder="筛选当前表…"><button class="btn" id="dExport">导出当前</button><span class="muted small" id="dCount"></span></div>
                </div>
                <div class="card-bd"><div id="detailTable"></div><div id="dPager" class="pager"></div></div>
              </section>
            </div>`;
        const firstDay = daily.length ? dstr(daily[0].tradeDate) : dstr(t.startDate);
        const lastDay = daily.length ? dstr(daily[daily.length - 1].tradeDate) : dstr(t.endDate);
        ['#rangeStart', '#rangeEnd', '#dDate'].forEach(id => {
            const el = $(id);
            if (!el) return;
            el.min = firstDay;
            el.max = lastDay;
        });
        $('#dDate').value = detail.date;
        setRange(detail.range.start, detail.range.end, 'FULL');
        bindDetailTabs();
        $$('#signalSourceTabs button').forEach(b => b.onclick = () => switchPhaseSource(b.dataset.source));
        bindRangeControls();
        bindAggBasis();
        renderDetailTable();
        renderSignals();
        renderSignalSourceUI();
        renderChart();
        $('#btnStock').onclick = () => switchDetailTab('stock');
    }

    function bindDetailTabs() {
        $$('#detailTabs button').forEach(b => b.onclick = () => switchDetailTab(b.dataset.tab));
        $$('#chartTabs button').forEach(b => b.onclick = () => {
            $$('#chartTabs button').forEach(x => x.classList.remove('on'));
            b.classList.add('on');
            window.__detailPage.chartMode = b.dataset.mode;
            renderChart();
        });
    }

    function renderSignalSourceUI() {
        const d = window.__detailPage;
        if (!d) return;
        const title = d.signalSource === 'market' ? '大盘中期顶底' : '净值顶底确认';
        const titleEl = document.querySelector('#signalSourceTitle');
        if (titleEl) titleEl.textContent = title + ' · ' + (d.signals || []).length + ' 个';
        $$('#signalSourceTabs button').forEach(b => b.classList.toggle('on', b.dataset.source === d.signalSource));
        const badge = document.querySelector('#detailTabs [data-count="signals"]');
        if (badge) badge.textContent = (d.phases || []).length;
    }

    function switchPhaseSource(source) {
        const d = window.__detailPage;
        if (!d || !d.phaseSources || !d.phaseSources[source]) return;
        d.signalSource = source;
        d.phases = d.phaseSources[source].phases;
        d.signals = d.phaseSources[source].signals;
        d.rows.signals = d.phases;
        const phase = d.phases.find(p => p.start === d.range.start && p.end === d.range.end);
        const kind = d.range.kind === 'PHASE' && !phase ? 'MANUAL' : d.range.kind;
        renderSignals();
        setRange(d.range.start, d.range.end, kind);
        renderSignalSourceUI();
        if (d.tab === 'signals') renderDetailTable();
    }

    function switchDetailTab(tab) {
        const d = window.__detailPage;
        d.tab = tab;
        d.page = 1;
        $$('#detailTabs button').forEach(x => x.classList.toggle('on', x.dataset.tab === tab));
        const dateEnabled = tab === 'positions' || tab === 'clears' || tab === 'trades';
        $('#tableDateWrap').style.display = dateEnabled ? 'flex' : 'none';
        $('#tableActions').style.display = (tab === 'params' || tab === 'stock') ? 'none' : 'flex';
        if (tab === 'stock') {
            renderStockTab();
            return;
        }
        if (tab === 'params') {
            renderParams();
            return;
        }
        renderDetailTable();
    }

    function setRange(start, end, kind) {
        const d = window.__detailPage;
        if (!d) return;
        if (!start || !end) return;
        if (start > end) {
            const x = start;
            start = end;
            end = x;
        }
        const rows = d.daily.filter(x => dstr(x.tradeDate) >= start && dstr(x.tradeDate) <= end);
        if (!rows.length) {
            toast('区间内没有净值数据', true);
            return;
        }
        d.range = {start, end, kind};
        if (!d.selectedDate || d.selectedDate < start || d.selectedDate > end) d.selectedDate = start;
        const m = phaseMetrics(d.daily, start, end);
        d.metrics = m;
        $('#rangeStart').value = start;
        $('#rangeEnd').value = end;
        const phase = d.phases.find(p => p.start === start && p.end === end);
        const rangeLabel = kind === 'FULL' ? '全区间' : (phase ? phase.label : '自定义区间');
        $('#rangeType').textContent = rangeLabel;
        renderPhaseBar(d, start, end, kind, phase, m);
        renderRangeKpis(d);
        renderRisk(d);
        renderChart();
        loadAggregates(d, start, end);
    }

    function renderPhaseBar(d, start, end, kind, phase, m) {
        const type = kind === 'FULL' ? 'FULL' : (phase ? phase.type : 'MANUAL');
        const typeLabel = kind === 'FULL' ? '全区间' : phase ? (phase.type === 'UP' ? '中期底 → 顶' : '中期顶 → 底') : '自定义区间';
        const signalCount = (d.signals || []).filter(p => p.eventDate >= start && p.eventDate <= end).length;
        const cls = type === 'UP' ? 'phase-bull' : type === 'DOWN' ? 'phase-bear' : 'phase-full';
        const retCls = m.ret >= 0 ? 'pos' : 'neg';
        const cached = d.rangeTradeCounts[start + '~' + end];
        $('#phaseBar').className = 'phase-bar ' + cls;
        $('#phaseBar').innerHTML = `<b>${start} ~ ${end}</b>
            <span class="ph-type">${typeLabel}</span>
            <span class="ph-item">阶段收益 <strong class="${retCls}">${fmt(m.ret, 2)}%</strong></span>
            <span class="ph-item">最大回撤 <strong style="color:var(--up)">-${fmt(Math.abs(m.maxDd), 2)}%</strong></span>
            <span class="ph-item">交易 <strong id="phaseTradeCount">${cached === undefined ? '…' : fmt(cached, 0)}</strong></span>
            <span class="ph-item">信号 <strong>${signalCount}</strong></span>
            ${kind === 'FULL' ? '' : '<span class="ph-close" id="phaseClear">清除联动 ×</span>'}`;
        const clear = $('#phaseClear');
        if (clear) clear.onclick = () => setRange(d.daily[0] ? dstr(d.daily[0].tradeDate) : d.range.start, d.daily[d.daily.length - 1] ? dstr(d.daily[d.daily.length - 1].tradeDate) : d.range.end, 'FULL');
        if (cached === undefined) {
            const seq = (d.rangeCountSeq = (d.rangeCountSeq || 0) + 1);
            call(`/api/backtest/v2/analysis/trades?taskId=${d.task.id}&startDate=${start}&endDate=${end}&page=1&size=1`)
                .then(p => {
                    const total = p.total || 0;
                    d.rangeTradeCounts[start + '~' + end] = total;
                    if (seq === d.rangeCountSeq && d.range.start === start && d.range.end === end) {
                        const el = document.getElementById('phaseTradeCount');
                        if (el) el.textContent = fmt(total, 0);
                    }
                }).catch(() => {
                const el = document.getElementById('phaseTradeCount');
                if (el) el.textContent = '—';
            });
        }
    }

    function setTableDate(date) {
        const d = window.__detailPage;
        if (!d || !date) return;
        d.date = date;
        d.selectedDate = date;
        const input = $('#dDate');
        if (input) input.value = date;
        d.page = 1;
        // 图表点击联动列表：当前在持仓/清仓/交易时立即刷新；其他 tab 保留日期供切换后使用
        if (d.tab === 'positions' || d.tab === 'clears' || d.tab === 'trades') {
            renderDetailTable();
        }
    }

    function bindRangeControls() {
        $('#btnRange').onclick = () => setRange($('#rangeStart').value, $('#rangeEnd').value, 'MANUAL');
        ['#rangeStart', '#rangeEnd'].forEach(id => {
            const el = $(id);
            if (!el) return;
            el.onchange = () => {
                clearTimeout(rangeTimer);
                rangeTimer = setTimeout(() => {
                    const d = window.__detailPage;
                    if (!d || !$('#rangeStart').value || !$('#rangeEnd').value) return;
                    setRange($('#rangeStart').value, $('#rangeEnd').value, 'MANUAL');
                }, 150);
            };
        });
        $('#btnRangeFull').onclick = () => {
            const d = window.__detailPage;
            setRange(dstr(d.daily[0]?.tradeDate || d.task.startDate), dstr(d.daily[d.daily.length - 1]?.tradeDate || d.task.endDate), 'FULL');
        };
        $('#dSearch').oninput = e => {
            const d = window.__detailPage;
            d.search = e.target.value;
            d.page = 1;
            renderDetailTable();
        };
        $('#dDate').onchange = e => {
            const d = window.__detailPage;
            d.date = e.target.value;
            d.page = 1;
            renderDetailTable();
        };
        $('#dClear').onclick = () => {
            const d = window.__detailPage;
            d.search = '';
            d.date = '';
            $('#dSearch').value = '';
            $('#dDate').value = '';
            d.page = 1;
            renderDetailTable();
        };
        $('#dExport').onclick = exportDetailTable;
    }

    function renderRangeKpis(d) {
        const m = d.metrics;
        if (!m) return;
        $('#rangeKpis').innerHTML = [
            ['区间收益', fmt(m.ret, 2) + '%', cls(m.ret)],
            ['年化', fmt(m.annual, 2) + '%', cls(m.annual)],
            ['最大回撤', '-' + fmt(Math.abs(m.maxDd), 2) + '%', 'neg'],
            ['波动率', fmt(m.vol, 2) + '%', ''],
            ['夏普', fmt(m.sharpe, 3), cls(m.sharpe)],
            ['日胜率', fmt(m.win, 2) + '%', ''],
            ['区间天数', m.days + ' 天', '']
        ].map(([k, v, c]) => `<div class="range-kpi"><div class="k">${k}</div><div class="v ${c}">${v}</div></div>`).join('');
    }

    function renderRisk(d) {
        const m = d.metrics;
        if (!m) return;
        $('#riskRangeLabel').textContent = d.range.start + ' ~ ' + d.range.end;
        $('#riskGrid').innerHTML = [
            ['最大回撤', '-' + fmt(Math.abs(m.maxDd), 2) + '%', 'neg'],
            ['最长回撤天数', m.maxDdDays + ' 天', ''],
            ['年化波动率', fmt(m.vol, 2) + '%', ''],
            ['夏普比率', fmt(m.sharpe, 3), cls(m.sharpe)],
            ['Calmar', fmt(m.calmar, 3), cls(m.calmar)],
            ['日胜率', fmt(m.win, 2) + '%', m.win >= 50 ? 'pos' : 'neg'],
            ['日盈亏比', fmt(m.profitFactor, 3), m.profitFactor >= 1 ? 'pos' : 'neg'],
            ['95% VaR', fmt(m.var95, 2) + '%', 'neg'],
            ['平均仓位', fmt(m.avgPos, 2) + '%', ''],
            ['区间天数', m.days + ' 天', '']
        ].map(([k, v, c]) => `<div class="risk-item"><span>${k}</span><b class="${c}">${v}</b></div>`).join('');
    }

    function renderSignals() {
        const d = window.__detailPage;
        const events = (d.signals || []).slice().reverse().slice(0, 12);
        $('#signalList').innerHTML = events.map(p => {
            const isTop = (p.eventType || p.endType) === 'HIGH';
            const evDate = p.eventDate || p.end;
            return `<div class="signal-item" data-phase="${p.key}"><span class="sig-date">${evDate}</span><span class="badge ${isTop ? 'warn' : 'ok'}">${isTop ? '顶部确认' : '底部确认'}</span><span class="muted small">${p.start} → ${p.end}</span><b class="${Number(p.endNav) >= Number(p.startNav) ? 'pos' : 'neg'}">${fmt((Number(p.endNav) / Number(p.startNav) - 1) * 100, 2)}%</b></div>`;
        }).join('') || '<div class="muted">暂无顶底信号</div>';
        $$('#signalList .signal-item').forEach(el => el.onclick = () => {
            const p = d.phases.find(x => x.key === el.dataset.phase);
            if (p) setRange(p.start, p.end, 'PHASE');
        });
    }

    const DETAIL_COLS = {
        positions: [
            ['stockCode', '股票代码'], ['tradeDate', '交易日'], ['stockName', '股票名称'],
            ['topBlockSet', '主线板块'], ['industryLv2', '普通行业（LV2）'],
            ['avgCostPrice', '成本'], ['closePrice', '收盘价'], ['quantity', '持仓数量'],
            ['avlQuantity', '可用数量'], ['marketValue', '市值'], ['positionPct', '仓位占比(%)'],
            ['capTotalPnl', '累计盈亏'], ['capTotalPnlPct', '累计盈亏率(%)'],
            ['capTodayPnl', '当日盈亏'], ['capTodayPnlPct', '当日盈亏率(%)'],
            ['changePct', '当日涨跌(%)'], ['buyDate', '买入日期'], ['holdingDays', '持仓天数']
        ],
        clears: [
            ['stockCode', '股票代码'], ['tradeDate', '交易日'], ['stockName', '股票名称'],
            ['topBlockSet', '主线板块'], ['industryLv2', '普通行业（LV2）'],
            ['avgCostPrice', '成本'], ['closePrice', '收盘价'], ['quantity', '清仓数量'],
            ['avlQuantity', '可用数量'], ['marketValue', '市值'], ['positionPct', '仓位占比(%)'],
            ['capTotalPnl', '累计盈亏'], ['capTotalPnlPct', '累计盈亏率(%)'],
            ['capTodayPnl', '当日盈亏'], ['capTodayPnlPct', '当日盈亏率(%)'],
            ['changePct', '当日涨跌(%)'], ['buyDate', '买入日期'], ['holdingDays', '持仓天数']
        ],
        trades: [
            ['tradeDate', '交易日期'], ['tradeType', 'B/S类型'], ['tradeSignalDesc', '交易信号'],
            ['stockCode', '股票代码'], ['stockName', '股票名称'], ['price', '交易价格'],
            ['quantity', '交易数量'], ['amount', '交易金额'], ['positionPct', '仓位占比(%)'],
            ['fee', '交易费用']
        ],
        equity: [['tradeDate', '日期'], ['nav', '单位净值'], ['dailyReturn', '日收益率'], ['capital', '资金'], ['marketValue', '持仓市值'], ['positionPct', '仓位%'], ['posCount', '持仓数']],
        signals: [['start', '起始日'], ['end', '结束日'], ['label', '类型'], ['startNav', '起始净值'], ['endNav', '结束净值']]
    };

    async function renderDetailTable() {
        const d = window.__detailPage;
        if (!d) return;
        if (d.tab === 'params') {
            renderParams();
            return;
        }
        if (d.tab === 'stock') {
            renderStockTab();
            return;
        }
        const cols = DETAIL_COLS[d.tab];
        if (!cols) return;
        const seq = (d.reqSeq = (d.reqSeq || 0) + 1);
        $('#dCount').textContent = '查询中…';
        // 保留旧表格高度，避免请求期间表格塌陷造成整页滚动/闪烁
        if (d.tableRows && d.tableRows.length) {
            $('#detailTable').classList.add('table-loading');
        } else {
            $('#detailTable').innerHTML = '<div class="muted" style="padding:16px">加载中…</div>';
        }
        let rows = [], total = 0, serverPage = d.page;
        try {
            if (d.tab === 'equity') {
                d.tableSummary = null;
                let all = d.daily.slice();
                total = all.length;
                const from = (d.page - 1) * d.pageSize;
                rows = all.slice(from, from + d.pageSize);
            } else if (d.tab === 'signals') {
                d.tableSummary = null;
                let all = (d.phases || []).slice();
                total = all.length;
                const from = (d.page - 1) * d.pageSize;
                rows = all.slice(from, from + d.pageSize);
            } else {
                const q = new URLSearchParams({
                    taskId: String(d.task.id),
                    page: String(d.page),
                    size: String(d.pageSize)
                });
                const sort = d.sort[d.tab];
                if (sort) {
                    q.set('sortBy', sort.by);
                    q.set('sortDir', sort.dir);
                }
                if (d.date) {
                    if (d.tab === 'trades') {
                        q.set('startDate', d.date);
                        q.set('endDate', d.date);
                    } else q.set('tradeDate', d.date);
                } else {
                    q.set('startDate', dstr(d.task.startDate));
                    q.set('endDate', dstr(d.task.endDate));
                }
                const api = d.tab === 'trades' ? '/api/backtest/v2/analysis/trades'
                    : d.tab === 'positions' ? '/api/backtest/v2/analysis/positions'
                        : '/api/backtest/v2/analysis/clears';
                const p = await call(api + '?' + q.toString());
                if (seq !== d.reqSeq) return;
                rows = p.list || [];
                total = p.total || 0;
                d.tableSummary = p.summary || null;
                serverPage = p.page || d.page;
                d.page = serverPage;
            }
            if (seq !== d.reqSeq) return;
            if (d.search) {
                const kw = d.search.toLowerCase();
                rows = rows.filter(x => JSON.stringify(x).toLowerCase().includes(kw));
            }
            d.tableRows = rows;
            d.tableTotal = total;
            $('#detailTable').classList.remove('table-loading');
            const pages = Math.max(1, Math.ceil(total / d.pageSize));
            if (d.page > pages) d.page = pages;
            const pageRows = rows;
            $('#dCount').textContent = `共 ${total} 条` + (d.search ? ` · 当前页筛选 ${pageRows.length} 条` : '');
            const badge = document.querySelector(`#detailTabs [data-count="${d.tab}"]`);
            if (badge) badge.textContent = total;
            const sort = d.sort[d.tab] || {by: '', dir: 'asc'};
            const sortable = d.tab === 'positions' || d.tab === 'clears' || d.tab === 'trades';
            const summary = d.tableSummary;
            const money = v => v === null || v === undefined ? '—' : (Number(v) < 0 ? '-¥' : '¥') + Math.abs(Number(v)).toLocaleString('zh-CN', {
                minimumFractionDigits: 2,
                maximumFractionDigits: 2
            });
            const pct = v => v === null || v === undefined ? '—' : fmt(v, 2) + '%';
            const totalFor = (k) => {
                if (!summary) return '';
                switch (k) {
                    case 'stockCode':
                        return `${summary.count || 0} 条`;
                    case 'quantity':
                        return fmt(summary.quantity, 0);
                    case 'avlQuantity':
                        return fmt(summary.avlQuantity, 0);
                    case 'marketValue':
                        return money(summary.marketValue);
                    case 'amount':
                        return money(summary.amount);
                    case 'fee':
                        return money(summary.fee);
                    case 'positionPct':
                        return pct(summary.positionPct);
                    case 'capTotalPnl':
                        return money(summary.capTotalPnl);
                    case 'capTotalPnlPct':
                        return pct(summary.capTotalPnlPct);
                    case 'capTodayPnl':
                        return money(summary.capTodayPnl);
                    case 'capTodayPnlPct':
                        return pct(summary.capTodayPnlPct);
                    case 'changePct':
                        return pct(summary.changePct);
                    case 'holdingDays':
                        return fmt(summary.avgHoldingDays, 2);
                    default:
                        return '';
                }
            };
            const totalClass = k => ['capTotalPnl', 'capTotalPnlPct', 'capTodayPnl', 'capTodayPnlPct', 'changePct'].includes(k) && summary && Number(summary[k]) !== 0 ? cls(Number(summary[k])) : '';
            const totalRow = summary && d.date ? `<tr class="total-row"><td>合计</td>${cols.map(([k]) => `<td class="${totalClass(k)}">${totalFor(k)}</td>`).join('')}</tr>` : '';
            $('#detailTable').innerHTML = `<div class="tbl-wrap"><table><thead><tr><th>#</th>${cols.map(([k, l]) => {
                const canSort = sortable && k !== 'industryLv2';
                const arrow = canSort && sort.by === k ? (sort.dir === 'asc' ? ' ▲' : ' ▼') : '';
                return `<th class="${canSort ? 'sortable' : ''}" ${canSort ? `data-sort-key="${k}"` : ''}>${l}${arrow}</th>`;
            }).join('')}</tr></thead><tbody>${totalRow}${pageRows.map((r, ri) => `<tr><td class="num muted">${(d.page - 1) * d.pageSize + ri + 1}</td>${cols.map(([k]) => {
                const raw = r[k];
                let v = raw;
                if (k === 'tradeType') v = v === 1 ? '<b class="pos">买入</b>' : v === 2 ? '<b class="neg">卖出</b>' : v;
                if (k === 'dailyReturn' && v !== null && v !== undefined) v = fmt(Number(v) * 100, 2) + '%';
                if (k === 'label') v = v === 'UP' ? '底 → 顶' : v === 'DOWN' ? '顶 → 底' : v;
                if (k === 'topBlockSet') {
                    v = v === null || v === undefined || v === '' || (Array.isArray(v) && !v.length)
                        ? '—' : esc(Array.isArray(v) ? v.join('、') : v);
                } else if (k === 'industryLv2') {
                    v = v === null || v === undefined || v === '' ? '—' : esc(v);
                }
                if (typeof v === 'number') {
                    if (['quantity', 'avlQuantity', 'holdingDays', 'posCount'].includes(k)) v = fmt(v, 0);
                    else if (['avgCostPrice', 'closePrice', 'price'].includes(k)) v = Number(v).toFixed(3).replace(/\.?0+$/, '');
                    else if (['nav'].includes(k)) v = fmt(v, 4);
                    else if (['positionPct', 'capTotalPnlPct', 'capTodayPnlPct', 'changePct', 'fee', 'amount', 'marketValue', 'capTotalPnl', 'capTodayPnl', 'capital'].includes(k)) v = fmt(v, 2);
                }
                if (['startNav', 'endNav'].includes(k) && v !== null && v !== undefined) v = fmt(v, 4);
                const pnlKeys = ['capTotalPnl', 'capTotalPnlPct', 'capTodayPnl', 'capTodayPnlPct', 'changePct', 'dailyReturn'];
                const tdClass = pnlKeys.includes(k) && raw !== null && raw !== undefined && Number.isFinite(Number(raw)) ? cls(Number(raw)) : '';
                return `<td class="${tdClass}">${v === null || v === undefined ? '—' : v}</td>`;
            }).join('')}</tr>`).join('') || `<tr><td colspan="${cols.length + 1}" class="muted">${d.date ? d.date + ' 无数据' : '暂无数据'}</td></tr>`}</tbody></table></div>`;
            const first = total ? (d.page - 1) * d.pageSize + 1 : 0;
            const last = Math.min(d.page * d.pageSize, total);
            $('#dPager').innerHTML = `<span class="muted small">共 ${total} 条 · 当前 ${first}–${last}</span>
                <span class="pager-right">每页 <select id="dPageSize" class="page-select"><option>10</option><option>20</option><option>50</option><option>100</option></select> 条
                <button class="btn pager-btn" id="dFirst" ${d.page <= 1 ? 'disabled' : ''}>«</button>
                <button class="btn pager-btn" id="dPrev" ${d.page <= 1 ? 'disabled' : ''}>‹</button>
                <input id="dJump" class="page-jump" type="number" min="1" max="${pages}" value="${d.page}">
                <span class="muted small">/ ${pages}</span>
                <button class="btn pager-btn" id="dNext" ${d.page >= pages ? 'disabled' : ''}>›</button>
                <button class="btn pager-btn" id="dLast" ${d.page >= pages ? 'disabled' : ''}>»</button></span>`;
            $('#dPageSize').value = String(d.pageSize);
            $('#dPageSize').onchange = e => {
                d.pageSize = Number(e.target.value) || 100;
                d.page = 1;
                renderDetailTable();
            };
            $('#dFirst').onclick = () => {
                if (d.page > 1) {
                    d.page = 1;
                    renderDetailTable();
                }
            };
            $('#dPrev').onclick = () => {
                if (d.page > 1) {
                    d.page--;
                    renderDetailTable();
                }
            };
            $('#dNext').onclick = () => {
                if (d.page < pages) {
                    d.page++;
                    renderDetailTable();
                }
            };
            $('#dLast').onclick = () => {
                if (d.page < pages) {
                    d.page = pages;
                    renderDetailTable();
                }
            };
            $('#dJump').onchange = e => {
                const p = Math.max(1, Math.min(pages, Number(e.target.value) || 1));
                d.page = p;
                renderDetailTable();
            };
            $$('#detailTable thead th[data-sort-key]').forEach(th => {
                th.onclick = () => {
                    const key = th.dataset.sortKey;
                    const s = d.sort[d.tab];
                    if (s.by === key) s.dir = s.dir === 'asc' ? 'desc' : 'asc'; else {
                        s.by = key;
                        s.dir = 'desc';
                    }
                    d.page = 1;
                    renderDetailTable();
                };
            });
        } catch (e) {
            if (seq !== d.reqSeq) return;
            $('#detailTable').classList.remove('table-loading');
            $('#dCount').textContent = '';
            $('#detailTable').innerHTML = `<div class="alert bad">查询失败：${esc(e.message || e)}</div>`;
        }
    }

    function exportDetailTable() {
        const d = window.__detailPage;
        if (!d || !DETAIL_COLS[d.tab]) {
            toast('当前页不支持导出', true);
            return;
        }
        const cols = DETAIL_COLS[d.tab];
        let rows = (d.tableRows || []).slice();
        if (d.search) rows = rows.filter(x => JSON.stringify(x).toLowerCase().includes(d.search.toLowerCase()));
        if (!rows.length) {
            toast('当前页没有可导出的数据', true);
            return;
        }
        const esc = v => '"' + String(v === null || v === undefined ? '' : v).replace(/"/g, '""') + '"';
        const lines = [cols.map(x => esc(x[1])).join(',')].concat(rows.map(r => cols.map(([k]) => esc(r[k])).join(',')));
        const blob = new Blob(['\ufeff' + lines.join('\n')], {type: 'text/csv;charset=utf-8'});
        const a = document.createElement('a');
        a.href = URL.createObjectURL(blob);
        a.download = `bt-v2-${d.tab}.csv`;
        a.click();
        URL.revokeObjectURL(a.href);
        toast('已导出当前页');
    }

    function renderParams() {
        const d = window.__detailPage;
        const t = d.task;
        const taskStatus = {1: '进行中', 2: '完成', 3: '待更新'};
        const stockType = {
            1: 'A股',
            2: 'ETF',
            3: '板块',
            11: '港股',
            12: '美股',
            22: '股指期货',
            101: 'ETF期权',
            102: '股指期权'
        };
        const base = [
            ['任务ID', t.id], ['批次', t.batchNo == null ? '—' : t.batchNo], ['股票类型', stockType[t.stockType] || t.stockType], ['状态', taskStatus[t.status] || t.status],
            ['开始日期', t.startDate], ['结束日期', t.endDate], ['初始资金', t.initialCapital],
            ['B策略', t.buyStrategy], ['S策略', t.sellStrategy], ['主线策略', t.topBlockStrategy],
            ['淘汰', t.failFastFlag], ['收藏', t.favoriteFlag], ['成交笔数', t.totalTrades]
        ];
        let ext = t.extDataJson;
        if (typeof ext === 'string') {
            try {
                ext = JSON.parse(ext);
            } catch (e) {
                ext = {raw: ext};
            }
        }
        const extLabels = {
            singleStockMaxPosPct: '单一个股总持仓上限（占账户总资金比例，%）',
            singleStockMinBuyPosPct: '单一个股单次买入下限（占账户总资金比例，%）',
            singleStockMaxBuyAvlPct: '单一个股单次买入上限（占剩余资金比例，%）',
            strategyPosPct: 'B 策略持仓占比（占账户总资金比例，0~100%）',
            cSsfDeviationPct: 'C_SSF 偏离率%'
        };
        const extRows = ext && typeof ext === 'object' ? Object.entries(ext).map(([k, v]) => [extLabels[k] || k, typeof v === 'object' ? JSON.stringify(v) : v]) : [];
        if (ext && ext.engineVersion === 'v3') {
            extRows.push(['费用/手数口径', 'V3 兼容口径：零佣金、1股/手（compat=true）']);
        }
        const jobLink = d.job
            ? (d.job.source === 'V3'
                ? `<a href="../v3/job.html?id=${d.job.id}" target="_blank">V3 Job #${d.job.id}${d.job.status ? ' · ' + d.job.status : ''}</a>`
                : `Job #${d.job.id}`)
            : '无关联 Job';
        $('#detailTable').innerHTML = `<div class="param-grid">${base.concat(extRows).map(([k, v]) => `<div class="kv"><span>${esc(k)}</span><b>${esc(v)}</b></div>`).join('')}</div>
          <div class="card-hd" style="border-bottom:0;padding:12px 0 6px"><span>运行日志</span><span class="muted small">${jobLink}</span></div>
          <div class="log" id="detailLog">${d.logs.length ? d.logs.map(x => `<div><span class="muted">${esc(x.logTime)}</span> <b>${esc(x.level)}</b> ${esc(x.message)}</div>`).join('') : '暂无日志'}</div>`;
        $('#dCount').textContent = '';
        $('#dPager').innerHTML = '';
    }

    async function loadDetailJob(task) {
        const d = window.__detailPage;
        if (!d) return;
        try {
            let ext = task.extDataJson;
            if (typeof ext === 'string') {
                try {
                    ext = JSON.parse(ext);
                } catch (e) {
                    ext = null;
                }
            }
            if (task.batchNo) {
                const job = await call(`/job/by-batch/${task.batchNo}`);
                if (!job) return;
                d.job = Object.assign({source: 'V2'}, job);
                d.logs = await call(`/job/${job.id}/logs?limit=200`);
            } else if (ext && ext.jobId) {
                // V3 TOP 明细写入 bt_task 时 batchNo 为空，但 extDataJson 保存来源 jobId。
                const jobId = ext.jobId;
                const job = await call(`/api/backtest/v3/job/${jobId}`);
                d.job = Object.assign({source: 'V3'}, job);
                const incidents = await call(`/api/backtest/v3/job/${jobId}/incidents`).catch(() => []);
                d.logs = (incidents || []).map(x => ({
                    logTime: x.startTime,
                    level: x.typeLabel || x.type,
                    message: [x.reason, x.detail].filter(Boolean).join(' · ')
                }));
            } else {
                return;
            }
            if (d.tab === 'params') renderParams();
        } catch (e) {
            console.warn('加载 Job 日志失败', e);
        }
    }

    function chartZoomWindow(c, d) {
        const n = d.daily.length;
        const dz = (c.getOption().dataZoom || [])[0] || {start: 0, end: 100};
        let s = Math.round((Number(dz.start) || 0) / 100 * (n - 1));
        let e = Math.round((Number(dz.end) === undefined ? 100 : Number(dz.end)) / 100 * (n - 1));
        s = Math.max(0, Math.min(n - 1, s));
        e = Math.max(s, Math.min(n - 1, e));
        return {s, e, n};
    }

    function selectedChartIndex(d) {
        const i = d.daily.findIndex(x => dstr(x.tradeDate) === d.selectedDate);
        return i >= 0 ? i : Math.max(0, d.daily.length - 1);
    }

    function chartZoomAtSelection(c, d, factor) {
        const w = chartZoomWindow(c, d);
        const n = w.n;
        if (!n) return;
        const oldSpan = w.e - w.s + 1;
        const span = Math.max(20, Math.min(n, Math.round(oldSpan * factor)));
        const center = selectedChartIndex(d);
        let s = Math.round(center - (span - 1) / 2);
        s = Math.max(0, Math.min(n - span, s));
        const e = s + span - 1;
        c.dispatchAction({type: 'dataZoom', start: s / Math.max(1, n - 1) * 100, end: e / Math.max(1, n - 1) * 100});
    }

    function chartPan(c, d, dir) {
        const w = chartZoomWindow(c, d);
        const n = w.n;
        if (!n) return;
        const span = w.e - w.s + 1;
        if (span >= n) return;
        const shift = Math.max(5, Math.round(span * 0.15));
        let s = Math.max(0, Math.min(n - span, w.s + dir * shift));
        c.dispatchAction({
            type: 'dataZoom',
            start: s / Math.max(1, n - 1) * 100,
            end: (s + span - 1) / Math.max(1, n - 1) * 100
        });
    }

    function bindChartZoom(el, c, d) {
        if (el._v2Wheel) el.removeEventListener('wheel', el._v2Wheel, true);
        if (el._v2Key) el.removeEventListener('keydown', el._v2Key);
        if (el._v2Focus) el.removeEventListener('mousedown', el._v2Focus);
        el.tabIndex = 0;
        el._v2Wheel = e => {
            e.preventDefault();
            chartZoomAtSelection(c, d, e.deltaY > 0 ? 1.18 : 0.85);
        };
        el._v2Key = e => {
            if (e.key === '+' || e.key === '=' || e.key === 'Add') {
                e.preventDefault();
                chartZoomAtSelection(c, d, 0.85);
            } else if (e.key === '-' || e.key === '_' || e.key === 'Subtract') {
                e.preventDefault();
                chartZoomAtSelection(c, d, 1.18);
            } else if (e.key === 'ArrowLeft') {
                e.preventDefault();
                chartPan(c, d, -1);
            } else if (e.key === 'ArrowRight') {
                e.preventDefault();
                chartPan(c, d, 1);
            } else if (e.key === '0' || e.key === 'Home') {
                e.preventDefault();
                c.dispatchAction({type: 'dataZoom', start: 0, end: 100});
            }
        };
        el._v2Focus = () => el.focus();
        el.addEventListener('wheel', el._v2Wheel, {passive: false, capture: true});
        el.addEventListener('keydown', el._v2Key);
        el.addEventListener('mousedown', el._v2Focus);
    }

    function bindAggBasis() {
        const d = window.__detailPage;
        if (!d) return;
        $$('.agg-basis button').forEach(btn => {
            btn.classList.toggle('on', btn.dataset.basis === d.aggBasis);
            btn.onclick = () => {
                if (d.aggBasis === btn.dataset.basis) return;
                d.aggBasis = btn.dataset.basis;
                $$('.agg-basis button').forEach(x => x.classList.toggle('on', x === btn));
                loadAggregates(d, d.range.start, d.range.end);
            };
        });
    }

    async function loadAggregates(d, start, end) {
        const key = start + '~' + end + '~' + d.aggBasis;
        if (d.aggCache[key]) {
            renderAggregateCharts(d.aggCache[key]);
            return;
        }
        try {
            const [monthly, reasons, contrib] = await Promise.all([
                call(`/api/backtest/v2/analysis/monthly-returns?taskId=${d.task.id}&startDate=${start}&endDate=${end}&accountType=${d.aggBasis}`),
                call(`/api/backtest/v2/analysis/sell-reasons?taskId=${d.task.id}&startDate=${start}&endDate=${end}&accountType=${d.aggBasis}`),
                call(`/api/backtest/v2/analysis/contribution?taskId=${d.task.id}&startDate=${start}&endDate=${end}&accountType=${d.aggBasis}`)
            ]);
            const data = {monthly: monthly || [], reasons: reasons || [], contrib: contrib || []};
            d.aggCache[key] = data;
            if (d.range.start === start && d.range.end === end) renderAggregateCharts(data);
        } catch (e) {
            console.warn('聚合数据加载失败', e);
        }
    }

    function renderAggregateCharts(data) {
        aggCharts.forEach(c => {
            try {
                c.dispose();
            } catch (e) {
            }
        });
        aggCharts = [];
        if (!window.echarts) return;
        const css = getComputedStyle(document.documentElement), muted = css.getPropertyValue('--muted').trim(),
            border = css.getPropertyValue('--border').trim(), accent = css.getPropertyValue('--accent').trim(),
            up = css.getPropertyValue('--up').trim(), down = css.getPropertyValue('--down').trim();
        const text = css.getPropertyValue('--text').trim();

        // 1) 月度收益热力图
        const mEl = document.getElementById('monthlyChart');
        if (mEl) {
            const years = [...new Set(data.monthly.map(x => x.year))].sort((a, b) => a - b);
            const monthVals = {};
            data.monthly.forEach(x => {
                monthVals[x.year + '-' + x.month] = Number(x.returnPct) || 0;
            });
            const cells = [];
            years.forEach((y, yi) => {
                for (let m = 1; m <= 12; m++) {
                    const v = monthVals[y + '-' + m];
                    if (v !== undefined) cells.push({
                        value: [m - 1, yi, v],
                        itemStyle: {color: v >= 0 ? 'rgba(220,38,38,' + Math.min(.75, .18 + Math.abs(v) / 20) + ')' : 'rgba(5,150,105,' + Math.min(.75, .18 + Math.abs(v) / 20) + ')'}
                    });
                }
            });
            const c = echarts.init(mEl);
            c.setOption({
                grid: {left: 42, right: 10, top: 8, bottom: 24},
                tooltip: {formatter: p => `${years[p.value[1]]}-${String(p.value[0] + 1).padStart(2, '0')}<br/><b>${fmt(p.value[2], 2)}%</b>`},
                xAxis: {
                    type: 'category',
                    data: ['01', '02', '03', '04', '05', '06', '07', '08', '09', '10', '11', '12'],
                    axisLabel: {color: muted, fontSize: 8},
                    axisLine: {lineStyle: {color: border}},
                    splitArea: {show: false}
                },
                yAxis: {
                    type: 'category',
                    data: years,
                    axisLabel: {color: muted, fontSize: 8},
                    axisLine: {lineStyle: {color: border}}
                },
                series: [{
                    type: 'heatmap',
                    data: cells,
                    label: {show: true, color: '#fff', fontSize: 7, formatter: p => fmt(p.value[2], 1)},
                    emphasis: {itemStyle: {shadowBlur: 6, shadowColor: 'rgba(0,0,0,.2)'}}
                }]
            });
            aggCharts.push(c);
        }

        // 2) 卖出原因分布
        const sEl = document.getElementById('sellChart');
        if (sEl) {
            const rows = data.reasons.slice(0, 10).reverse();
            const c = echarts.init(sEl);
            c.setOption({
                grid: {left: 92, right: 20, top: 6, bottom: 10},
                tooltip: {trigger: 'axis', axisPointer: {type: 'shadow'}},
                xAxis: {
                    type: 'value',
                    axisLabel: {color: muted, fontSize: 8},
                    splitLine: {lineStyle: {color: border, opacity: .4}}
                },
                yAxis: {
                    type: 'category',
                    data: rows.map(x => x.reason),
                    axisLabel: {color: text, fontSize: 8, width: 86, overflow: 'truncate'},
                    axisLine: {lineStyle: {color: border}}
                },
                series: [{
                    type: 'bar',
                    data: rows.map(x => x.count),
                    barWidth: 9,
                    itemStyle: {color: accent, borderRadius: [0, 3, 3, 0]},
                    label: {show: true, position: 'right', color: text, fontSize: 8}
                }]
            });
            aggCharts.push(c);
        }

        // 3) 标的盈利 / 亏损贡献
        const report = data.contrib || {profits: [], losses: [], totalProfit: 0, totalLoss: 0};
        renderContributionPane('profit', report.profits || [], report.totalProfit || 0, true, text, border);
        renderContributionPane('loss', report.losses || [], report.totalLoss || 0, false, text, border);
    }

    function renderContributionPane(prefix, rows, total, profit, text, border) {
        const totalEl = document.getElementById(prefix + 'Total');
        if (totalEl) totalEl.textContent = (profit ? '' : '-') + '¥' + Math.abs(Number(total) || 0).toLocaleString('zh-CN', {
            minimumFractionDigits: 2,
            maximumFractionDigits: 2
        });
        const chartEl = document.getElementById(prefix + 'Chart');
        const listEl = document.getElementById(prefix + 'List');
        const palette = profit
            ? ['#d94b4b', '#e15759', '#f28e2b', '#edc948', '#b07aa1', '#9c755f', '#e07b39', '#c44e52', '#e17c7c', '#a94b4b', '#8c8c8c']
            : ['#2f8f68', '#17c964', '#59a14f', '#76b7b2', '#4e79a7', '#6b8e23', '#3a7d5c', '#2e8b57', '#5f9ea0', '#4f7942', '#8c8c8c'];
        if (chartEl && rows.length) {
            const c = echarts.init(chartEl);
            c.setOption({
                tooltip: {
                    formatter: p => {
                        const x = p.data.raw;
                        return `<b>${p.name}</b><br/>${profit ? '已实现盈利' : '已实现亏损'}：<span style="color:${x.pnl >= 0 ? '#dc2626' : '#059669'}"><b>${x.pnl >= 0 ? '+' : ''}${fmt(x.pnl, 2)}</b></span><br/>`
                            + `${profit ? '已实现盈利' : '已实现亏损'}占比：${fmt(x.sharePct, 2)}%<br/>`
                            + `标的净值贡献：<span style="color:${x.navContribution >= 0 ? '#dc2626' : '#059669'}">${x.navContribution >= 0 ? '+' : ''}${fmt(x.navContribution, 4)}</span>`;
                    }
                },
                series: [{
                    type: 'pie', radius: ['42%', '70%'], center: ['50%', '52%'], avoidLabelOverlap: true,
                    itemStyle: {borderColor: 'var(--panel)', borderWidth: 1},
                    label: {show: false}, data: rows.map((x, i) => ({
                        name: x.stockName || x.stockCode || '其他', value: Math.abs(x.pnl), raw: x,
                        itemStyle: {color: palette[i % palette.length]}
                    }))
                }]
            });
            aggCharts.push(c);
        } else if (chartEl) {
            chartEl.innerHTML = '<div class="muted small" style="padding:20px">暂无数据</div>';
        }
        if (listEl) {
            listEl.innerHTML = rows.length ? rows.map(x => `<div class="contrib-row">
                <span class="contrib-name">${esc(x.stockName || x.stockCode || '其他')}</span>
                <b class="${x.pnl >= 0 ? 'pos' : 'neg'}">${x.pnl >= 0 ? '+' : ''}${fmt(x.pnl, 2)}</b>
                <span>${profit ? '盈利' : '亏损'}占比 <b>${fmt(x.sharePct, 2)}%</b></span>
                <span>净值贡献 <b class="${x.navContribution >= 0 ? 'pos' : 'neg'}">${x.navContribution >= 0 ? '+' : ''}${fmt(x.navContribution, 4)}</b></span>
            </div>`).join('') : '';
        }
    }

    function renderChart() {
        const d = window.__detailPage;
        const el = document.getElementById('detailChart');
        if (!el || !window.echarts || !d.daily.length) return;
        charts.forEach(c => {
            try {
                c.dispose();
            } catch (e) {
            }
        });
        charts = [];
        const css = getComputedStyle(document.documentElement), muted = css.getPropertyValue('--muted').trim(),
            border = css.getPropertyValue('--border').trim(), accent = css.getPropertyValue('--accent').trim(),
            up = css.getPropertyValue('--up').trim(), down = css.getPropertyValue('--down').trim();
        const dates = d.daily.map(x => dstr(x.tradeDate));
        const navs = d.daily.map(x => Number(x.nav));
        const marginNavs = d.daily.map(x => Number(x.marginNav || 0));
        const dd = [], marginDd = [];
        let peak = -Infinity, marginPeak = -Infinity;
        navs.forEach(v => {
            peak = Math.max(peak, v);
            dd.push(-(1 - v / peak) * 100);
        });
        marginNavs.forEach(v => {
            marginPeak = Math.max(marginPeak, v);
            marginDd.push(-(1 - v / marginPeak) * 100);
        });
        const rr = d.daily.map(x => (Number(x.dailyReturn) || 0) * 100);
        const marginRr = d.daily.map(x => (Number(x.marginDailyReturn) || 0) * 100);
        const mode = d.chartMode;
        const ordinaryData = mode === 'equity' ? navs : mode === 'drawdown' ? dd : rr;
        const marginData = mode === 'equity' ? marginNavs : mode === 'drawdown' ? marginDd : marginRr;
        const names = mode === 'equity' ? ['普通账户净值', '融资账户净值']
            : mode === 'drawdown' ? ['普通账户回撤', '融资账户回撤']
                : ['普通账户日收益', '融资账户日收益'];
        const isDd = mode === 'drawdown';
        const mkSeries = (name, data, color, isMargin) => {
            const lineColor = isDd && !isMargin ? '#ff4d4f' : color;
            const seriesData = mode === 'daily'
                ? data.map(v => ({value: v, itemStyle: {color: v >= 0 ? up : down}}))
                : data;
            const s = {
                name, type: mode === 'daily' ? 'bar' : 'line', data: seriesData,
                color: lineColor,
                symbol: mode === 'daily' ? undefined : 'circle', symbolSize: mode === 'daily' ? undefined : 2,
                showSymbol: false, triggerLineEvent: mode !== 'daily',
                lineStyle: {color: lineColor, width: isMargin ? 1.4 : 1.6},
                itemStyle: mode === 'daily' ? {color: lineColor} : {color: lineColor},
                areaStyle: mode === 'equity' && !isMargin ? {color, opacity: .05}
                    : (isDd && !isMargin ? {color: 'rgba(255,77,79,.12)', opacity: 1} : undefined),
                barGap: mode === 'daily' ? '15%' : undefined
            };
            if (d.range.kind !== 'FULL') {
                const p = d.phases.find(x => x.start === d.range.start && x.end === d.range.end);
                const areaLine = p && p.type === 'UP' ? '#ff4d4f' : p && p.type === 'DOWN' ? '#17c964' : accent;
                const areaFill = p && p.type === 'UP' ? 'rgba(255,77,79,.14)' : p && p.type === 'DOWN' ? 'rgba(23,201,100,.14)' : 'rgba(59,130,246,.08)';
                s.markArea = {
                    silent: true, itemStyle: {color: areaFill},
                    label: !isMargin && p ? {
                        show: true, position: 'insideTop', color: areaLine, fontSize: 9,
                        formatter: p.type === 'UP' ? '底→顶' : '顶→底'
                    } : {show: false},
                    data: [[{xAxis: d.range.start}, {xAxis: d.range.end}]]
                };
            }
            return s;
        };
        const c = echarts.init(el);
        const fmtMoney = v => (Number(v) < 0 ? '-¥' : '¥') + Math.abs(Number(v) || 0).toLocaleString('zh-CN', {
            minimumFractionDigits: 2,
            maximumFractionDigits: 2
        });
        const fmtPct = v => (Number(v) >= 0 ? '+' : '') + fmt(Number(v) || 0, 2) + '%';
        const pnl = (v, text) => {
            const n = Number(v);
            const color = n > 0 ? '#dc2626' : n < 0 ? '#059669' : '#1f2d3d';
            return `<span style="color:${color}">${text}</span>`;
        };
        c.setOption({
            grid: {left: 48, right: 18, top: 34, bottom: 58},
            legend: {
                top: 0,
                right: 0,
                textStyle: {color: muted, fontSize: 10},
                data: names,
                selected: d.legendSelected[mode] || {}
            },
            tooltip: {
                trigger: 'axis', backgroundColor: 'rgba(255,255,255,.98)', borderColor: border,
                textStyle: {color: '#1f2d3d', fontSize: 10}, extraCssText: 'box-shadow:0 4px 14px rgba(0,0,0,.1)',
                formatter: params => {
                    if (!params || !params.length) return '';
                    const idx = params[0].dataIndex;
                    const x = d.daily[idx];
                    if (!x) return '';
                    if (mode === 'drawdown') {
                        return `<b>${dstr(x.tradeDate)}</b><br/>
                        <span style="color:#ff4d4f">●</span> 普通账户回撤：<span style="color:#ff4d4f">${fmt(dd[idx], 2)}%</span><br/>
                        <span style="color:#4e79a7">●</span> 融资账户回撤：<span style="color:#4e79a7">${fmt(marginDd[idx], 2)}%</span>`;
                    }
                    if (mode === 'daily') {
                        const r = Number(x.dailyReturn) * 100;
                        const mr = Number(x.marginDailyReturn) * 100;
                        return `<b>${dstr(x.tradeDate)}</b><br/>
                        <span style="color:#e15759">●</span> 普通账户日收益：<span style="color:${r > 0 ? '#dc2626' : r < 0 ? '#059669' : '#1f2d3d'}">${fmtPct(r)}</span><br/>
                        <span style="color:#4e79a7">●</span> 融资账户日收益：<span style="color:${mr > 0 ? '#dc2626' : mr < 0 ? '#059669' : '#1f2d3d'}">${fmtPct(mr)}</span>`;
                    }
                    return `<b>${dstr(x.tradeDate)}</b><br/>
                    <span style="color:#e15759">●</span> 普通账户净值：${fmt(x.nav, 4)}<br/>
                    <span style="color:#4e79a7">●</span> 融资账户净值：${fmt(x.marginNav, 4)}<br/>
                    - <br/>
                    日收益率：${pnl(Number(x.dailyReturn), fmtPct(Number(x.dailyReturn) * 100))} / ${pnl(Number(x.marginDailyReturn), fmtPct(Number(x.marginDailyReturn) * 100))}<br/>
                    盈亏额：${pnl(x.profitLossAmount, fmtMoney(x.profitLossAmount))} / ${pnl(x.marginProfitLossAmount, fmtMoney(x.marginProfitLossAmount))}<br/>
                    总资金：${fmtMoney(x.capital)} / ${fmtMoney(x.marginCapital)}<br/>
                    市值：${fmtMoney(x.marketValue)} / ${fmtMoney(x.marginMarketValue)}<br/>
                    仓位：${fmt(x.positionPct, 2)}% / ${fmt(x.positionPct, 2)}%<br/>
                    上限：${fmt(x.positionLimitPct, 2)}% / ${fmt(x.positionLimitPct, 2)}%<br/>
                    可用：${fmtMoney(x.avlCapital)} / ${fmtMoney(x.marginAvlCapital)}<br/>
                    买入：${fmtMoney(x.buyCapital)} / ${fmtMoney(x.marginBuyCapital)}<br/>
                    卖出：${fmtMoney(x.sellCapital)} / ${fmtMoney(x.marginSellCapital)}`;
                }
            },
            xAxis: {
                type: 'category',
                data: dates,
                axisLabel: {color: muted, fontSize: 9, formatter: v => String(v).slice(5)},
                axisLine: {lineStyle: {color: border}}
            },
            yAxis: {
                scale: true,
                axisLabel: {color: muted, fontSize: 9, formatter: mode === 'equity' ? undefined : '{value}%'},
                splitLine: {lineStyle: {color: border, opacity: .5}}
            },
            dataZoom: [
                {
                    type: 'inside', xAxisIndex: 0, start: 0, end: 100,
                    zoomOnMouseWheel: false, moveOnMouseWheel: false, moveOnMouseMove: true, filterMode: 'none'
                },
                {
                    type: 'slider', xAxisIndex: 0, start: 0, end: 100, height: 18, bottom: 6,
                    brushSelect: false, showDetail: false, borderColor: border, fillerColor: 'rgba(37,99,235,.12)',
                    handleStyle: {color: '#2563eb'}, textStyle: {color: muted, fontSize: 8}
                }
            ],
            series: [mkSeries(names[0], ordinaryData, '#e15759', false), mkSeries(names[1], marginData, '#4e79a7', true)]
        });
        c.on('legendselectchanged', p => {
            d.legendSelected[mode] = p.selected;
        });
        bindChartZoom(el, c, d);
        c.getZr().on('click', e => {
            // 点击顶部图例只做显示/隐藏，不触发日期区间联动
            if (e.offsetY < 34) return;
            const point = c.convertFromPixel({seriesIndex: 0}, [e.offsetX, e.offsetY]);
            if (!point || point[0] === undefined || point[0] === null) return;
            const idx = Math.max(0, Math.min(d.daily.length - 1, Math.round(Number(point[0]))));
            const day = d.daily[idx];
            if (!day) return;
            const ds = dstr(day.tradeDate);
            d.selectedDate = ds;
            const phase = d.phases.find(x => ds >= x.start && ds <= x.end);
            // 延后到当前点击事件派发完成后重绘，避免在 ECharts 事件回调里 dispose 图表
            setTimeout(() => {
                if (phase) setRange(phase.start, phase.end, 'PHASE');
                setTableDate(ds);
            }, 0);
        });
        charts.push(c);
    }

    async function loadStockDefault(taskId) {
        const d = window.__detailPage;
        if (!d || !d.daily.length) return;
        try {
            // 默认定位最近一笔真实成交，而不是最后一个自然交易日；
            // 很多任务最后一个交易日已清仓/无交易，会导致个股K线默认空白。
            const page = await call(`/api/backtest/v2/analysis/trades?taskId=${taskId}&page=1&size=1&sortBy=tradeDate&sortDir=desc`);
            const t = (page.list || [])[0];
            if (!t) return;
            const data = await call(`/task/${taskId}/stock-kline?stockCode=${encodeURIComponent(t.stockCode)}`);
            window.__detailStock = data;
            if (document.querySelector('#detailTabs button.on')?.dataset.tab === 'stock') renderStockTab();
        } catch (e) {
            console.warn(e);
        }
    }

    function renderStockTab() {
        const d = window.__detailStock;
        const taskId = window.__detail?.task?.id;
        $('#detailTable').innerHTML = `<div class="grid4"><label class="field"><span>股票代码</span><input id="stockInput" value="${d ? esc(d.stockCode) : ''}" placeholder="600519"></label><div style="display:flex;align-items:flex-end"><button class="btn primary" id="btnLoadStock">加载 K 线</button></div></div><div id="stockChart" class="chart" style="height:300px;margin-top:8px"></div><div id="stockTrades" class="muted small" style="margin-top:6px">${d ? `${esc(d.stockName)} · K线 ${d.klineList?.length || 0} 条 · 交易 ${d.tradeList?.length || 0} 条` : '输入代码加载'}</div>`;
        $('#btnLoadStock').onclick = async () => {
            const code = $('#stockInput').value.trim();
            if (!code) return;
            try {
                window.__detailStock = await call(`/task/${taskId}/stock-kline?stockCode=${encodeURIComponent(code)}`);
                renderStockTab();
            } catch (e) {
                fail('加载个股K线失败', e);
            }
        };
        if (d) setTimeout(() => initStockChart(d), 40);
    }

    function initDetailCharts(daily) {
        charts.forEach(c => {
            try {
                c.dispose()
            } catch (e) {
            }
        });
        charts = [];
        if (!window.echarts) return;
        const css = getComputedStyle(document.documentElement), muted = css.getPropertyValue('--muted').trim(),
            border = css.getPropertyValue('--border').trim(), accent = css.getPropertyValue('--accent').trim(),
            up = css.getPropertyValue('--up').trim(), down = css.getPropertyValue('--down').trim();
        const nav = document.getElementById('navChart'), ret = document.getElementById('retChart');
        const dates = daily.map(x => String(x.tradeDate).slice(5));
        const navs = daily.map(x => Number(x.nav));
        const rr = daily.map(x => Number(x.dailyReturn) * 100);
        if (nav) {
            const c = echarts.init(nav);
            c.setOption({
                grid: {left: 45, right: 12, top: 16, bottom: 25},
                tooltip: {trigger: 'axis'},
                xAxis: {
                    type: 'category',
                    data: dates,
                    axisLabel: {color: muted, fontSize: 9},
                    axisLine: {lineStyle: {color: border}}
                },
                yAxis: {
                    scale: true,
                    axisLabel: {color: muted, fontSize: 9},
                    splitLine: {lineStyle: {color: border, opacity: .5}}
                },
                series: [{
                    type: 'line',
                    data: navs,
                    symbol: 'none',
                    lineStyle: {color: accent, width: 1.6},
                    areaStyle: {color: accent, opacity: .07}
                }]
            });
            charts.push(c);
        }
        if (ret) {
            const c = echarts.init(ret);
            c.setOption({
                grid: {left: 45, right: 12, top: 16, bottom: 25},
                tooltip: {trigger: 'axis'},
                xAxis: {
                    type: 'category',
                    data: dates,
                    axisLabel: {color: muted, fontSize: 9},
                    axisLine: {lineStyle: {color: border}}
                },
                yAxis: {axisLabel: {color: muted, fontSize: 9}, splitLine: {lineStyle: {color: border, opacity: .5}}},
                series: [{type: 'bar', data: rr, itemStyle: {color: p => p.value >= 0 ? up : down}}]
            });
            charts.push(c);
        }
    }

    function initStockChart(d) {
        const el = document.getElementById('stockChart');
        if (!el || !window.echarts) return;
        charts = charts.filter(c => {
            try {
                return c.getDom() !== el
            } catch (e) {
                return false
            }
        });
        const css = getComputedStyle(document.documentElement), muted = css.getPropertyValue('--muted').trim(),
            border = css.getPropertyValue('--border').trim(), up = css.getPropertyValue('--up').trim(),
            down = css.getPropertyValue('--down').trim();
        const ks = (d.klineList || []).filter(k => k.close > 0);
        if (!ks.length) {
            el.innerHTML = '<div class="muted" style="padding:20px">无K线数据</div>';
            return;
        }
        const dates = ks.map(k => String(k.date).slice(5));
        const vals = ks.map(k => [k.open, k.close, k.low, k.high]);
        const marks = (d.tradeList || []).map(t => {
            const idx = ks.findIndex(k => String(k.date).slice(0, 10) === String(t.tradeDate).slice(0, 10));
            return idx >= 0 ? {
                name: t.tradeType === 1 ? 'B' : 'S',
                coord: [idx, t.price],
                value: t.tradeType === 1 ? 'B' : 'S',
                itemStyle: {color: t.tradeType === 1 ? up : down}
            } : null
        }).filter(Boolean);
        const c = echarts.init(el);
        c.setOption({
            grid: {left: 55, right: 12, top: 18, bottom: 35},
            tooltip: {trigger: 'axis'},
            xAxis: {
                type: 'category',
                data: dates,
                axisLabel: {color: muted, fontSize: 9},
                axisLine: {lineStyle: {color: border}}
            },
            yAxis: {
                scale: true,
                axisLabel: {color: muted, fontSize: 9},
                splitLine: {lineStyle: {color: border, opacity: .5}}
            },
            dataZoom: [{type: 'inside', start: 60, end: 100}],
            series: [{
                type: 'candlestick',
                data: vals,
                itemStyle: {color: up, color0: down, borderColor: up, borderColor0: down},
                markPoint: {symbolSize: 22, label: {fontSize: 9, color: '#fff'}, data: marks}
            }]
        });
        charts.push(c);
    }

    async function renderDataset() {
        $('#screen').innerHTML = hero('ZST 数据集管理', '构建、校验 gates、更新到目标交易日；更新期间请勿关闭页面', '<button class="btn" id="btnPlan">查询状态</button><button class="btn" id="btnLatest">使用最新交易日</button><button class="btn" id="btnBuild">构建 / 更新</button><button class="btn primary" id="btnGates">构建 gates</button>') + `
      <div class="grid3" style="margin-bottom:12px"><label class="field"><span>开始日期</span><input id="dsStart" type="date" value="2017-01-01"></label><label class="field"><span>目标结束日</span><input id="dsEnd" type="date" value="${today()}"></label><label class="field"><span>类型</span><input id="dsTypes" value="1,2"></label></div>
      <div id="dsStatus" class="alert">查询中…</div><div id="dsBody" class="dataset-grid" style="margin-top:12px"></div>`;
        const t = today();
        $('#dsStart').max = t;
        $('#dsEnd').max = t;
        if ($('#dsEnd').value > t) $('#dsEnd').value = t;
        $('#btnPlan').onclick = () => refreshDataset(true);
        $('#btnLatest').onclick = useLatest;
        $('#btnBuild').onclick = buildDataset;
        $('#btnGates').onclick = buildGates;
        ['#dsStart', '#dsEnd', '#dsTypes'].forEach(id => {
            const el = $(id);
            if (el) el.onchange = () => {
                clearTimeout(dsTimer);
                dsTimer = setTimeout(() => refreshDataset(true), 300);
            };
        });
        await refreshDataset();
    }

    async function refreshDataset(showToast) {
        try {
            const d = await call(`/dataset/plan?startDate=${$('#dsStart').value}&endDate=${$('#dsEnd').value}&types=${$('#dsTypes').value}`);
            const warn = d.warning ? ' · ' + d.warning : '';
            const stale = d.exists && d.latestTradeDate && d.lastDate && d.lastDate < d.latestTradeDate;
            const staleMsg = stale ? ` · 数据集落后数据库最新交易日 ${d.latestTradeDate}（当前 ${d.lastDate}），请点击「构建 / 更新」` : '';
            $('#dsStatus').className = 'alert ' + (!d.exists ? 'bad' : (d.warning || stale ? 'bad' : 'good'));
            $('#dsStatus').textContent = d.exists ? `数据集已存在 · ${d.stocks} 只 / ${d.days} 天 · ${d.lastDate} · ${(d.diskBytes / 1024 / 1024 / 1024).toFixed(2)} GB${warn}${staleMsg}` : '数据集不存在，请点击「构建 / 更新」';
            if (showToast) toast(d.exists ? '数据集状态已刷新' : '数据集不存在', !d.exists);
            $('#dsBody').innerHTML = `<div class="dataset-card"><h4>数据集 <span class="badge ${d.exists ? 'ok' : 'err'}">${d.exists ? 'READY' : 'MISSING'}</span></h4><div class="mono small">${esc(d.dir)}</div><div class="kv"><span>schema</span><b>v${d.schemaVersion || '—'}</b></div><div class="kv"><span>recordBytes</span><b>${d.recordBytes || '—'}</b></div><div class="kv"><span>chunkDays</span><b>${d.chunkDays || '—'}</b></div></div><div class="dataset-card"><h4>分区 <span class="badge">${d.days || 0} 天</span></h4><div class="kv"><span>首日</span><b>${d.firstDate || '—'}</b></div><div class="kv"><span>最后日</span><b>${d.lastDate || '—'}</b></div><div class="kv"><span>DB 最新行情</span><b>${d.latestTradeDate || '—'}</b></div><div class="kv"><span>构建日</span><b>${d.buildDate || '—'}</b></div></div><div class="dataset-card"><h4>操作顺序</h4><div class="small muted" style="line-height:1.8">1. 构建 ZST<br>2. 构建 gates<br>3. 创建任务<br><br>同目录存在 meta/gates 后才能执行。</div></div>`;
        } catch (e) {
            fail('查询数据集失败', e);
        }
    }

    async function useLatest() {
        try {
            const d = await call('/dataset/latest');
            if (d.latestTradeDate) {
                $('#dsEnd').value = String(d.latestTradeDate).slice(0, 10);
                toast('已填入最新交易日 ' + $('#dsEnd').value);
                await refreshDataset();
            }
        } catch (e) {
            fail('查询最新交易日失败', e);
        }
    }

    async function buildDataset() {
        if (!confirm('构建/更新数据集可能耗时 1~3 分钟，继续？')) return;
        $('#dsStatus').className = 'alert';
        $('#dsStatus').textContent = '数据集构建中，请等待…';
        $('#btnBuild').disabled = true;
        try {
            const r = await call(`/dataset/build?startDate=${$('#dsStart').value}&endDate=${$('#dsEnd').value}&types=${$('#dsTypes').value}&force=false`, {method: 'POST'});
            toast(`数据集构建完成：${r.stockCount} 只 / ${r.dayCount} 天`);
            await refreshDataset();
        } catch (e) {
            fail('数据集构建失败', e);
        } finally {
            $('#btnBuild').disabled = false;
        }
    }

    async function buildGates() {
        $('#dsStatus').className = 'alert';
        $('#dsStatus').textContent = 'gates 构建中，请等待…';
        $('#btnGates').disabled = true;
        try {
            await call(`/dataset/gates?startDate=${$('#dsStart').value}&endDate=${$('#dsEnd').value}&types=${$('#dsTypes').value}`, {method: 'POST'});
            toast('gates 构建完成');
            await refreshDataset();
        } catch (e) {
            fail('gates 构建失败', e);
        } finally {
            $('#btnGates').disabled = false;
        }
    }

    function boot() {
        if (FROM_V3) document.title = '结果详情 · 个股回测 V3';
        document.body.insertAdjacentHTML('afterbegin', ''); // no-op
        document.body.innerHTML = shell();
        initTheme();
        updateSide();
        const render = {
            create: renderCreate,
            job: renderJob,
            jobs: renderJobs,
            list: renderList,
            detail: renderDetail,
            dataset: renderDataset
        }[PAGE] || renderCreate;
        render().catch(e => {
            $('#screen').innerHTML = `<div class="alert bad">${esc(e.message || e)}</div>`;
            console.error(e);
        });
    }

    window.addEventListener('resize', () => {
        aggCharts.forEach(c => {
            try {
                c.resize()
            } catch (e) {
            }
        });
        charts.forEach(c => {
            try {
                c.resize()
            } catch (e) {
            }
        });
    });
    boot();
})();

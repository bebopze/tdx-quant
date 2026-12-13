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
    let toastTimer = 0;
    let planTimer = 0;
    let dsTimer = 0;

    const NAV = [
        ['create', 'create.html', '新建回测'],
        ['job', 'job.html', '执行监控'],
        ['jobs', 'jobs.html', '执行历史'],
        ['list', 'list.html', '结果列表'],
        ['detail', 'detail.html', '结果详情'],
        ['dataset', 'dataset.html', '数据集 / ZST']
    ];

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
        const url = path.startsWith('/api/') ? path : APP + path;
        const res = await fetch(url, Object.assign({headers: {'Accept': 'application/json'}}, opt));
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
        return `<div class="shell">
      <aside class="side">
        <div class="brand"><div class="logo">V2</div><div><b>TDX QUANT</b><small>回测中心 · V2 ENGINE</small></div></div>
        <nav class="nav">${NAV.map(([id, href, label]) => `<a href="${href}" class="${PAGE === id ? 'active' : ''}">${label}</a>`).join('')}</nav>
        <div class="side-foot"><div><span class="dot"></span>服务正常 · 7001</div><div>数据：<span id="sideData">检查中…</span></div><div>数据集：<span id="sideDataset">检查中…</span></div></div>
      </aside>
      <main class="main">
        <div class="top">
          <div class="crumb">回测中心 / <b>${NAV.find(x => x[0] === PAGE)?.[2] || ''}</b></div>
          <span class="chip" id="topGates">gates —</span><span class="chip" id="topBatch">batch —</span>
          <span class="sp"></span>
          <select id="theme" class="theme" title="主题">
            <option value="light">明亮</option><option value="dark">暗黑</option><option value="midnight">午夜蓝</option><option value="eye">护眼</option><option value="system">跟随系统</option>
          </select>
          <a class="btn" href="list.html">结果列表</a><a class="btn primary" href="create.html">＋ 新建回测</a>
        </div>
        <div id="screen"><div class="card"><div class="card-bd muted">加载中…</div></div></div>
      </main>
      <div id="toast" class="toast"></div>
    </div>`;
    }

    async function updateSide() {
        try {
            const d = await call('/dataset/plan?startDate=2017-01-01&endDate=2026-12-13&types=1,2');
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
            <label class="field"><span>结束日期</span><input id="endDate" type="date" value="2026-12-13"></label>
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
        <div class="card" style="margin-top:12px"><div class="card-hd"><span>03 · 执行参数</span><span class="muted small">全部写入 config_json</span></div><div class="card-bd">
          <div class="grid3">
            <label class="field"><span>买入前 N 支</span><input id="scoreSortN" type="number" min="1" max="10000" step="1" value="100"></label>
            <label class="field"><span>单票最大仓位%</span><input id="singleStockMaxPosPct" type="number" min="0.01" max="100" step="0.01" value="20"></label>
            <label class="field"><span>单票单次买入下限%</span><input id="singleStockMinBuyPosPct" type="number" min="0" max="100" step="0.01" value="0.5"></label>
            <label class="field"><span>单票单次买入上限%</span><input id="singleStockMaxBuyAvlPct" type="number" min="0.01" max="100" step="0.01" value="100"></label>
            <label class="field"><span>B 策略仓位占比</span><input id="strategyPosRatio" type="number" min="0" max="1" step="0.01" value="1.0"></label>
            <label class="field"><span>C_SSF 偏离率</span><input id="cSsfDeviationPct" type="number" min="0" max="100" step="0.1" value="5.0"></label>
            <label class="field"><span>涨停口径</span><select id="ztFlag"><option value="false">false · 只买非涨停</option><option value="">null · 不限</option><option value="true">true · 只买涨停</option></select></label>
            <label class="field"><span>大盘仓位限制</span><select id="marketPosLimitFlag"><option value="true">true</option><option value="false">false</option></select></label>
            <label class="field"><span>TOP1 主线板块</span><select id="top1TopBlockFlag"><option value="false">false</option><option value="true">true</option></select></label>
            <label class="field"><span>快速失败</span><select id="failFastFlag"><option value="true">true</option><option value="false">false</option></select></label>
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
            strategyPosRatio: nums('#strategyPosRatio'),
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
            ['单票最大仓位%', req.singleStockMaxPosPct, 0.01, 100],
            ['单票单次买入下限%', req.singleStockMinBuyPosPct, 0, 100],
            ['单票单次买入上限%', req.singleStockMaxBuyAvlPct, 0.01, 100],
            ['B 策略仓位占比', req.strategyPosRatio, 0, 1],
            ['C_SSF 偏离率', req.cSsfDeviationPct, 0, 100],
            ['初始资金', req.initialCapital, 10000, 1000000000000],
            ['TOP N 明细', req.topN, 1, 100]
        ];
        const bad = rules.find(([n, v, min, max]) => !Number.isFinite(v) || v < min || v > max);
        try {
            if (bad) throw new Error(`${bad[0]} 必须在 ${bad[2]} ~ ${bad[3]} 之间`);
            if (req.endDate > today()) throw new Error('结束日期不能晚于今日 ' + today());
            if (req.startDate > today()) throw new Error('开始日期不能晚于今日 ' + today());
            if (req.singleStockMinBuyPosPct > req.singleStockMaxBuyAvlPct) {
                throw new Error('单票单次买入下限不能大于单次买入上限');
            }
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

    const COLS = [['id', 'taskId'], ['batchNo', '批次'], ['status', '状态'], ['buyStrategy', 'B策略'], ['sellStrategy', 'S策略'], ['topBlockStrategy', '主线'], ['startDate', '开始日'], ['endDate', '结束日'], ['initialCapital', '初始资金'], ['finalCapital', '期末资金'], ['initialNav', '初始净值'], ['finalNav', '净值'], ['totalDays', '天数'], ['totalReturnPct', '总收益%'], ['annualReturnPct', '年化%'], ['winPct', '胜率%'], ['profitFactor', '盈亏比'], ['maxDrawdownPct', '最大回撤%'], ['profitDaysPct', '盈利天%'], ['drawDaysPct', '平局天%'], ['lossDaysPct', '亏损天%'], ['holdPosDaysPct', '持仓天%'], ['clearPosDaysPct', '空仓天%'], ['avgPosWhenHoldPct', '持仓均仓%'], ['avgPosPct', '平均仓位%'], ['sharpeRatio', '夏普'], ['totalTrades', '成交笔数'], ['totalTradeAmount', '成交额'], ['failFastFlag', '淘汰'], ['favoriteFlag', '收藏'], ['tradeStatResult', '胜率JSON'], ['drawdownResult', '回撤JSON'], ['extData', '扩展JSON'], ['gmtCreate', '创建时间'], ['gmtModify', '更新时间']];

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
        <div class="tbl-wrap"><table><thead><tr>${COLS.map(([k, l]) => `<th class="${['id', 'batchNo', 'initialCapital', 'finalCapital', 'finalNav', 'totalReturnPct', 'annualReturnPct', 'winPct', 'profitFactor', 'maxDrawdownPct', 'sharpeRatio', 'totalTrades', 'totalTradeAmount', 'profitDaysPct', 'drawDaysPct', 'lossDaysPct', 'holdPosDaysPct', 'clearPosDaysPct', 'avgPosWhenHoldPct', 'avgPosPct'].includes(k) ? 'num' : ''}">${l}</th>`).join('')}</tr></thead><tbody id="listBody"></tbody></table></div>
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
                    if (['tradeStatResult', 'drawdownResult', 'extData'].includes(k) && v) v = '<span class="mono small" title="' + esc(String(v)) + '">' + esc(String(v).slice(0, 38)) + '…</span>';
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
                    th.style.cursor = 'pointer';
                    th.onclick = () => {
                        const k = COLS[i]?.[0];
                        if (!map[k]) return;
                        if (sortBy === map[k]) sortDir = sortDir === 'asc' ? 'desc' : 'asc'; else {
                            sortBy = map[k];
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
            $('#screen').innerHTML = '<div class="alert bad">缺少 taskId</div>';
            return;
        }
        $('#screen').innerHTML = hero('结果详情', `任务 #${esc(id)} · 加载中…`, '<button class="btn" id="btnStock">刷新个股K线</button><a class="btn" href="list.html">返回列表</a>') + '<div id="detailBody" class="card"><div class="card-bd muted">加载中…</div></div>';
        try {
            const d = await call(`/task/page?page=1&size=1&taskId=${id}`);
            const task = (d.list || [])[0];
            if (!task) throw new Error('任务不存在');
            $('#screen').querySelector('.hero').outerHTML = hero(`任务详情 #${task.id}`, `batch ${task.batchNo} · ${esc(task.buyStrategy)}`, '<button class="btn" id="btnStock">个股 K 线</button><a class="btn" href="list.html">返回列表</a>');
            const a = await call(`/api/backtest/analysis?taskId=${id}&startDate=${task.startDate}&endDate=${task.endDate}`);
            window.__detail = {task, analysis: a};
            window.__detailStock = null;
            renderDetailBody(task, a);
            await loadStockDefault(id);
        } catch (e) {
            $('#detailBody').innerHTML = `<div class="alert bad">加载详情失败：${esc(e.message)}</div>`;
        }
    }

    function renderDetailBody(t, a) {
        const daily = a.dailyReturnList || [];
        const positionsAll = a.positionRecordList || [];
        const clearsAll = a.clearPositionRecordList || [];
        const tradesAll = a.tradeRecordList || [];
        const dt = x => String(x.tradeDate || x.closeDate || '');
        const latest = arr => arr.reduce((m, x) => dt(x) > m ? dt(x) : m, '');
        const latestDate = [latest(positionsAll), latest(clearsAll), latest(tradesAll)].sort().pop();
        const positions = positionsAll.filter(x => !latestDate || dt(x) === latestDate);
        const clears = clearsAll.filter(x => !latestDate || dt(x) === latestDate);
        const trades = tradesAll.filter(x => !latestDate || dt(x) === latestDate);
        $('#detailBody').innerHTML = `<div class="card-bd"><div class="grid4"><div class="kv"><span>B 策略</span><b>${esc(t.buyStrategy)}</b></div><div class="kv"><span>S / 主线</span><b>${esc(t.sellStrategy)} / ${esc(t.topBlockStrategy)}</b></div><div class="kv"><span>区间</span><b>${date(t.startDate)} ~ ${date(t.endDate)}</b></div><div class="kv"><span>资金</span><b>¥${Number(t.initialCapital || 0).toLocaleString()} → ¥${Number(t.finalCapital || 0).toLocaleString()}</b></div></div>
      <div class="kpis" style="margin-top:12px">${[['期末净值', fmt(t.finalNav, 4), ''], ['总收益', fmt(t.totalReturnPct, 2) + '%', cls(t.totalReturnPct)], ['年化', fmt(t.annualReturnPct, 2) + '%', cls(t.annualReturnPct)], ['最大回撤', '-' + fmt(Math.abs(Number(t.maxDrawdownPct || 0)), 2) + '%', 'neg'], ['夏普', fmt(t.sharpeRatio, 3), cls(t.sharpeRatio)], ['盈亏比', fmt(t.profitFactor, 3), cls(t.profitFactor)]].map(([k, v, c]) => `<div class="kpi"><div class="k">${k}</div><div class="v ${c}">${v}</div></div>`).join('')}</div>
      </div><div class="card-bd" style="border-top:1px solid var(--border)"><div class="charts"><div><div class="card-hd" style="padding:0 0 8px;border:0">净值 / 回撤</div><div id="navChart" class="chart"></div></div><div><div class="card-hd" style="padding:0 0 8px;border:0">日收益率</div><div id="retChart" class="chart"></div></div></div></div>
      <div class="card-bd" style="border-top:1px solid var(--border)"><div class="tabs" id="detailTabs"><button data-tab="positions" class="on">当日持仓</button><button data-tab="clears">当日清仓</button><button data-tab="trades">当日交易</button><button data-tab="stock">个股 K 线 / B/S</button></div><div id="detailTable" style="margin-top:8px"></div></div>`;
        const renderTab = (tab) => {
            if (tab === 'stock') {
                renderStockTab();
                return;
            }
            const rows = tab === 'positions' ? positions : tab === 'clears' ? clears : trades;
            const cols = tab === 'positions' ? [['tradeDate', '日期'], ['stockCode', '代码'], ['stockName', '名称'], ['quantity', '数量'], ['avgCostPrice', '成本'], ['closePrice', '现价'], ['marketValue', '市值'], ['capTotalPnl', '浮动盈亏'], ['capTotalPnlPct', '收益率%'], ['positionPct', '仓位%'], ['topBlockSet', '主线']] :
                tab === 'clears' ? [['tradeDate', '平仓日'], ['stockCode', '代码'], ['stockName', '名称'], ['quantity', '数量'], ['avgCostPrice', '成本'], ['closePrice', '卖价'], ['capTotalPnl', '盈亏'], ['capTotalPnlPct', '收益率%'], ['holdingDays', '持有天']] :
                    [['tradeDate', '日期'], ['tradeType', 'B/S'], ['stockCode', '代码'], ['stockName', '名称'], ['price', '价格'], ['quantity', '数量'], ['amount', '金额'], ['positionPct', '仓位%'], ['tradeSignalDesc', '信号']];
            $('#detailTable').innerHTML = `<div class="tbl-wrap"><table><thead><tr>${cols.map(x => `<th>${x[1]}</th>`).join('')}</tr></thead><tbody>${rows.slice(0, 200).map(r => `<tr>${cols.map(([k]) => {
                let v = r[k];
                if (k === 'tradeType') v = v === 1 ? '<b class="pos">B</b>' : v === 2 ? '<b class="neg">S</b>' : v;
                if (typeof v === 'number' && ['quantity', 'price', 'amount', 'marketValue', 'capTotalPnl', 'capTotalPnlPct', 'positionPct', 'holdingDays'].includes(k)) v = fmt(v, k === 'quantity' || k === 'holdingDays' ? 0 : 2);
                return `<td>${v === null || v === undefined ? '—' : v}</td>`;
            }).join('')}</tr>`).join('') || '<tr><td colspan="' + cols.length + '" class="muted">暂无数据</td></tr>'}</tbody></table></div>`;
            $$('#detailTabs button').forEach(b => b.classList.toggle('on', b.dataset.tab === tab));
        };
        $$('#detailTabs button').forEach(b => b.onclick = () => {
            if (b.dataset.tab === 'stock') {
                renderStockTab();
            } else {
                b.parentElement.querySelectorAll('button').forEach(x => x.classList.remove('on'));
                b.classList.add('on');
                renderTableTab(b.dataset.tab);
            }
        });
        // bind via named fresh render
        $('#detailTabs').querySelectorAll('button').forEach(b => b.onclick = () => {
            $$('#detailTabs button').forEach(x => x.classList.remove('on'));
            b.classList.add('on');
            if (b.dataset.tab === 'stock') renderStockTab(); else renderTableTab(b.dataset.tab);
        });

        function renderTableTab(tab) {
            renderTabFor(tab);
        }

        function renderTabFor(tab) {
            const rows = tab === 'positions' ? positions : tab === 'clears' ? clears : trades;
            const cols = tab === 'positions' ? [['tradeDate', '日期'], ['stockCode', '代码'], ['stockName', '名称'], ['quantity', '数量'], ['avgCostPrice', '成本'], ['closePrice', '现价'], ['marketValue', '市值'], ['capTotalPnl', '浮动盈亏'], ['capTotalPnlPct', '收益率%'], ['positionPct', '仓位%'], ['topBlockSet', '主线']] : tab === 'clears' ? [['tradeDate', '平仓日'], ['stockCode', '代码'], ['stockName', '名称'], ['quantity', '数量'], ['avgCostPrice', '成本'], ['closePrice', '卖价'], ['capTotalPnl', '盈亏'], ['capTotalPnlPct', '收益率%'], ['holdingDays', '持有天']] : [['tradeDate', '日期'], ['tradeType', 'B/S'], ['stockCode', '代码'], ['stockName', '名称'], ['price', '价格'], ['quantity', '数量'], ['amount', '金额'], ['positionPct', '仓位%'], ['tradeSignalDesc', '信号']];
            $('#detailTable').innerHTML = `<div class="tbl-wrap"><table><thead><tr>${cols.map(x => `<th>${x[1]}</th>`).join('')}</tr></thead><tbody>${rows.slice(0, 200).map(r => `<tr>${cols.map(([k]) => {
                let v = r[k];
                if (k === 'tradeType') v = v === 1 ? '<b class="pos">B</b>' : v === 2 ? '<b class="neg">S</b>' : v;
                if (typeof v === 'number' && ['quantity', 'price', 'amount', 'marketValue', 'capTotalPnl', 'capTotalPnlPct', 'positionPct', 'holdingDays'].includes(k)) v = fmt(v, k === 'quantity' || k === 'holdingDays' ? 0 : 2);
                return `<td>${v === null || v === undefined ? '—' : v}</td>`;
            }).join('')}</tr>`).join('') || '<tr><td colspan="' + cols.length + '" class="muted">暂无数据</td></tr>'}</tbody></table></div>`;
        }

        renderTableTab('positions');
        window.__renderDetailCharts = () => initDetailCharts(daily);
        setTimeout(() => initDetailCharts(daily), 60);
        $('#btnStock').onclick = () => {
            renderStockTab();
        };
        // stock default will be loaded separately
        window.__renderStockTab = renderStockTab;
    }

    async function loadStockDefault(taskId) {
        const a = window.__detail?.analysis;
        const t = (a?.tradeRecordList || [])[0];
        if (!t) return;
        try {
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
      <div class="grid3" style="margin-bottom:12px"><label class="field"><span>开始日期</span><input id="dsStart" type="date" value="2017-01-01"></label><label class="field"><span>目标结束日</span><input id="dsEnd" type="date" value="2026-12-13"></label><label class="field"><span>类型</span><input id="dsTypes" value="1,2"></label></div>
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
            $('#dsStatus').className = 'alert ' + (d.exists ? (d.warning ? '' : 'good') : 'bad');
            $('#dsStatus').textContent = d.exists ? `数据集已存在 · ${d.stocks} 只 / ${d.days} 天 · ${d.lastDate} · ${(d.diskBytes / 1024 / 1024 / 1024).toFixed(2)} GB${warn}` : '数据集不存在，请点击「构建 / 更新」';
            if (showToast) toast(d.exists ? '数据集状态已刷新' : '数据集不存在', !d.exists);
            $('#dsBody').innerHTML = `<div class="dataset-card"><h4>数据集 <span class="badge ${d.exists ? 'ok' : 'err'}">${d.exists ? 'READY' : 'MISSING'}</span></h4><div class="mono small">${esc(d.dir)}</div><div class="kv"><span>schema</span><b>v${d.schemaVersion || '—'}</b></div><div class="kv"><span>recordBytes</span><b>${d.recordBytes || '—'}</b></div><div class="kv"><span>chunkDays</span><b>${d.chunkDays || '—'}</b></div></div><div class="dataset-card"><h4>分区 <span class="badge">${d.days || 0} 天</span></h4><div class="kv"><span>首日</span><b>${d.firstDate || '—'}</b></div><div class="kv"><span>最后日</span><b>${d.lastDate || '—'}</b></div><div class="kv"><span>构建日</span><b>${d.buildDate || '—'}</b></div></div><div class="dataset-card"><h4>操作顺序</h4><div class="small muted" style="line-height:1.8">1. 构建 ZST<br>2. 构建 gates<br>3. 创建任务<br><br>同目录存在 meta/gates 后才能执行。</div></div>`;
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

    window.addEventListener('resize', () => charts.forEach(c => {
        try {
            c.resize()
        } catch (e) {
        }
    }));
    boot();
})();
/* 个股回测 V3：全量组合分块执行、断点恢复、进度监控 */
(function () {
    'use strict';
    const API = '/api/backtest/v3/job';
    const PAGE = document.body.dataset.page || 'create';
    const $ = s => document.querySelector(s);
    const $$ = s => Array.from(document.querySelectorAll(s));
    const api = () => window.ApiUtils;
    let timer = 0;

    const NAV = [
        ['create', 'create.html', '新建全量回测'],
        ['job', 'job.html', '执行监控'],
        ['jobs', 'jobs.html', '执行历史'],
        ['results', 'list.html', '结果列表'],
        ['dataset', '../v2/dataset.html', '数据集 / ZST']
    ];

    function esc(s) {
        return String(s === null || s === undefined ? '' : s).replace(/[&<>"']/g, c => ({
            '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
        }[c]));
    }

    function fmtInt(v) {
        if (v === null || v === undefined || Number.isNaN(Number(v))) return '—';
        return Number(v).toLocaleString('zh-CN');
    }

    function fmt(v, d = 2) {
        if (v === null || v === undefined || Number.isNaN(Number(v))) return '—';
        return Number(v).toFixed(d);
    }

    function fmtTime(v) {
        if (!v) return '—';
        const s = String(v).replace('T', ' ');
        return s.length > 19 ? s.slice(0, 19) : s;
    }

    function fmtDuration(ms) {
        if (!ms || ms <= 0) return '—';
        const sec = Math.round(ms / 1000);
        if (sec < 60) return sec + ' 秒';
        const min = Math.floor(sec / 60);
        if (min < 60) return min + ' 分 ' + (sec % 60) + ' 秒';
        const h = Math.floor(min / 60);
        if (h < 24) return h + ' 小时 ' + (min % 60) + ' 分';
        return Math.floor(h / 24) + ' 天 ' + (h % 24) + ' 小时';
    }

    function minusYears(dateStr, years) {
        const d = new Date(dateStr + 'T00:00:00');
        d.setFullYear(d.getFullYear() - years);
        return d.toLocaleDateString('en-CA');
    }

    function today() {
        return new Date().toLocaleDateString('en-CA');
    }

    function applyTheme(theme) {
        const t = theme === 'system' ? (matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light') : theme;
        document.documentElement.setAttribute('data-theme', t || 'light');
        const sel = $('#theme');
        if (sel) sel.value = theme || 'light';
    }

    function initTheme() {
        const saved = localStorage.getItem('bt-v3-theme') || 'light';
        applyTheme(saved);
        const sel = $('#theme');
        if (sel) sel.onchange = () => {
            localStorage.setItem('bt-v3-theme', sel.value);
            applyTheme(sel.value);
        };
        matchMedia('(prefers-color-scheme: dark)').addEventListener?.('change', () => {
            if ((localStorage.getItem('bt-v3-theme') || 'light') === 'system') applyTheme('system');
        });
    }

    async function fetchJson(url, opt) {
        if (!api()) throw new Error('ApiUtils 未加载，请检查 ../../js/config.js');
        const res = await api().fetch(url, Object.assign({headers: {Accept: 'application/json'}}, opt));
        let body;
        try {
            body = await res.json();
        } catch (e) {
            throw new Error('HTTP ' + res.status + '：后端未返回 JSON');
        }
        if (!res.ok || !body || body.success !== true) throw new Error((body && body.msg) || ('HTTP ' + res.status));
        return body.data;
    }

    async function call(path, opt) {
        return fetchJson(path.startsWith('/api/') ? path : API + path, opt);
    }

    async function datasetPlan() {
        const end = today();
        const first = await fetchJson('/api/backtest/v2/dataset/plan?startDate=2017-01-01&endDate=' + encodeURIComponent(end) + '&types=1,2');
        // 若最新目录的 gates 尚未构建，则按实际最后交易日寻找带 gates 的覆盖数据集。
        if (first && first.lastDate && !first.gates) {
            const second = await fetchJson('/api/backtest/v2/dataset/plan?startDate=2017-01-01&endDate=' + encodeURIComponent(first.lastDate) + '&types=1,2');
            if (second && second.exists && second.gates) return second;
        }
        return first;
    }

    function toast(msg, bad) {
        const el = $('#toast');
        if (!el) return;
        el.textContent = msg;
        el.style.display = 'block';
        el.style.borderColor = bad ? 'var(--up)' : 'var(--accent)';
        clearTimeout(timer);
        timer = setTimeout(() => el.style.display = 'none', 4200);
    }

    function shell() {
        return `<div class="shell v3-shell">
      <aside class="side">
        <div class="brand"><div class="logo">V3</div><div><b>TDX QUANT</b><small>回测中心 · V3 ENGINE</small></div></div>
        <nav class="nav">${NAV.map(([id, href, label]) =>
            `<a href="${href}" class="${PAGE === id ? 'active' : ''}">${label}</a>`).join('')}</nav>
        <div class="side-foot">
          <div><span class="dot"></span>服务正常 · 7001</div>
          <div>模式：<span>14,695,199 组合</span></div>
          <div>分块：<span>50,000 / chunk</span></div>
          <div>进度：<span id="sideJob">检查中…</span></div>
        </div>
      </aside>
      <main class="main">
        <div class="top">
          <div class="crumb">回测中心 / <b>${NAV.find(x => x[0] === PAGE)?.[2] || ''}</b></div>
          <span class="chip" id="topDataset">dataset —</span>
          <span class="sp"></span>
          <select id="theme" class="theme" title="主题">
            <option value="light">明亮</option><option value="dark">暗黑</option><option value="midnight">午夜蓝</option>
            <option value="eye">护眼</option><option value="system">跟随系统</option>
          </select>
          <a class="btn" href="jobs.html">执行历史</a>
          <a class="btn primary" href="create.html">＋ 新建全量回测</a>
        </div>
        <div id="screen"><div class="card"><div class="card-bd muted">加载中…</div></div></div>
      </main>
      <div id="toast" class="toast"></div>
    </div>`;
    }

    function hero(title, sub, actions = '') {
        return `<div class="hero"><div><h1>${title}</h1><p>${sub}</p></div><div>${actions}</div></div>`;
    }

    const STATUS_META = {
        QUEUED: {label: '排队中', cls: 'queued', desc: '任务已创建，等待 worker 接管'},
        RUNNING: {label: '运行中', cls: 'running', desc: 'worker 正在推进当前 chunk'},
        PAUSING: {label: '暂停中', cls: 'pausing', desc: '已收到暂停请求，正在等待当前 chunk 完成'},
        PAUSED: {label: '已暂停', cls: 'paused', desc: '已暂停，已完成 chunk 已保存'},
        INTERRUPTED: {label: '已中断', cls: 'interrupted', desc: 'worker 已中断，断点已保留'},
        RESUMING: {label: '恢复中', cls: 'resuming', desc: '正在读取断点并恢复执行'},
        TOP_DETAILS: {label: '生成明细', cls: 'topdetails', desc: '主指标完成，正在批量重放 TOP N 明细'},
        COMPLETED: {label: '已完成', cls: 'completed', desc: '全部组合指标与 TOP 明细完成'},
        FAILED: {label: '执行失败', cls: 'failed', desc: '任务失败，可查看错误并恢复'}
    };

    function statusInfo(status) {
        return STATUS_META[status] || {label: String(status || '—'), cls: 'unknown', desc: '未知状态'};
    }

    function statusChip(status) {
        const st = statusInfo(status);
        return `<span class="v3-status ${st.cls}" title="${esc(st.desc)}">${esc(st.label)} <span class="mono muted" style="font-size:9px;font-weight:400">${esc(status || '')}</span></span>`;
    }

    function agoText(ts) {
        if (!ts) return '—';
        const t = new Date(ts).getTime();
        if (Number.isNaN(t)) return '—';
        const sec = Math.max(0, Math.floor((Date.now() - t) / 1000));
        if (sec < 60) return sec + ' 秒前';
        if (sec < 3600) return Math.floor(sec / 60) + ' 分钟前';
        return Math.floor(sec / 3600) + ' 小时 ' + Math.floor((sec % 3600) / 60) + ' 分钟前';
    }

    function panel(title, body, extra = '') {
        return `<div class="card"><div class="card-hd"><b>${title}</b>${extra}</div><div class="card-bd">${body}</div></div>`;
    }

    function initShell() {
        document.body.innerHTML = shell();
        initTheme();
    }

    function setupSide() {
        datasetPlan().then(p => {
            const el = $('#topDataset');
            if (el) el.textContent = `dataset ${p && p.lastDate ? p.lastDate : '—'} · ${p && p.gates ? 'gates 就绪' : 'gates 缺失'}`;
        }).catch(() => {
        });
        call('/?limit=1').then(list => {
            const j = list && list[0];
            const el = $('#sideJob');
            if (el) el.textContent = j ? `${statusInfo(j.status).label} · ${fmtInt(j.completedCombos)}/${fmtInt(j.totalCombos)}` : '无';
        }).catch(() => {
        });
    }

    // ---------------------------------------------------------------- create
    async function initCreate() {
        initShell();
        setupSide();
        let plan = null;
        try {
            plan = await datasetPlan();
        } catch (e) { /* 允许手动输入日期 */
        }
        const last = plan && plan.lastDate ? plan.lastDate : '2026-12-02';
        const end = last;
        const start = minusYears(end, 3);
        const initial = plan || {};
        const gatesText = initial.gates === true ? 'gates 已就绪' : 'gates 缺失（创建前请先构建）';

        $('#topDataset').textContent = `dataset ${initial.lastDate || '—'} · ${gatesText}`;
        $('#screen').innerHTML = hero('新建 V3 全量回测',
                '9 组 58 条件 · N=1 · 14,695,199 组合 · 默认偏离率绝对值模式',
                '<span class="chip">不兼容 V1/V2</span>') +
            panel('01 · 回测区间', `
        <div class="v3-note">近 3 年默认区间：<b>${start} ~ ${end}</b>。全量组合只保存指标，TOP N 保存完整明细。</div>
        <div class="v3-form-grid" style="margin-top:12px">
          <label class="field"><span>任务名称</span><input id="taskName" value="V3 全量组合回测 · 近3年"></label>
          <label class="field"><span>开始日期</span><input id="startDate" type="date" value="${start}"></label>
          <label class="field"><span>结束日期</span><input id="endDate" type="date" value="${end}"></label>
          <label class="field"><span>初始资金</span><input id="initialCapital" type="number" value="1000000" step="10000"></label>
          <label class="field"><span>股票类型</span><select id="btStockType"><option value="1" selected>1 · A股</option></select></label>
          <label class="field"><span>TOP 明细数量</span><input id="topN" type="number" value="1000" min="0" max="1000"></label>
        </div>
        <div class="alert" style="margin-top:10px">数据健康：${esc(gatesText)} · 当前数据最后日 ${esc(last)}。V3 会复用现有 zst 数据集和 gates，不重新计算 ext 指标。</div>
        <div id="submitMsg" class="alert bad" style="display:none;margin-top:10px"></div>
        <div class="v3-actions"><button class="btn primary" id="btnCreate">校验并创建</button><a class="btn" href="jobs.html">查看执行历史</a></div>
      `) +
            panel('02 · V3 执行参数', `
        <div class="v3-form-grid">
          <label class="field"><span>chunkSize（组合/块）</span><input id="chunkSize" type="number" value="50000" min="1000"></label>
          <label class="field"><span>线程数（Mac Air 建议 8）</span><input id="threads" type="number" value="8" min="1" max="32"></label>
          <label class="field"><span>偏离率阈值 PLL_PCT</span><input id="pllPct" type="number" value="3" step="0.1" min="0.01"></label>
          <label class="field"><span>偏离率模式</span><select id="pllMode">
            <option value="1" selected>1 · 绝对值 (-3, 3)</option>
            <option value="2">2 · 原值 [0, 3)</option>
          </select></label>
        </div>
        <div class="v3-meta" style="margin-top:10px">
          <span>组合总数 <b>14,695,199</b></span>
          <span>预计块数 <b id="chunkPreview">294</b></span>
          <span>每块组合 <b id="chunkSizePreview">50,000</b></span>
        </div>
        <div class="v3-note" style="margin-top:10px">
          <b>操作口径</b>：默认 N=1、不保留 V1 mandatory、偏离率默认 <code>abs(dev) &lt; abs(3)</code>。暂停会等待当前 chunk 完成后生效；恢复从 manifest 的未完成 chunk 继续。
        </div>
      `);

        const totalCombos = 14695199;
        const updatePreview = () => {
            const k = Math.max(1000, Number($('#chunkSize').value || 50000));
            $('#chunkPreview').textContent = Math.ceil(totalCombos / k).toLocaleString('zh-CN');
            $('#chunkSizePreview').textContent = Number(k).toLocaleString('zh-CN');
        };
        $('#chunkSize').oninput = updatePreview;
        updatePreview();

        $('#btnCreate').onclick = async () => {
            const msg = $('#submitMsg');
            msg.style.display = 'none';
            const req = {
                taskName: $('#taskName').value.trim() || 'V3 全量组合回测',
                startDate: $('#startDate').value,
                endDate: $('#endDate').value,
                initialCapital: Number($('#initialCapital').value),
                btStockType: Number($('#btStockType').value),
                chunkSize: Number($('#chunkSize').value),
                threads: Number($('#threads').value),
                topN: Number($('#topN').value),
                pllPct: Number($('#pllPct').value),
                pllMode: Number($('#pllMode').value),
                marketPosLimitFlag: true,
                failFastFlag: false
            };
            try {
                const job = await call('', {
                    method: 'POST',
                    headers: {Accept: 'application/json', 'Content-Type': 'application/json'},
                    body: JSON.stringify(req)
                });
                location.href = 'job.html?id=' + job.id;
            } catch (e) {
                msg.textContent = e.message || e;
                msg.style.display = 'block';
            }
        };
    }

    // ---------------------------------------------------------------- job
    async function resolveJobId() {
        const id = new URLSearchParams(location.search).get('id');
        if (id) return Number(id);
        const list = await call('?limit=1');
        if (list && list.length) {
            history.replaceState(null, '', 'job.html?id=' + list[0].id);
            return list[0].id;
        }
        return null;
    }

    function incidentHtml(job, incidents) {
        if (!incidents || !incidents.length) {
            return `<div class="v3-banner info">暂无中断或暂停记录。<br>当应用重启导致 worker 丢失、用户暂停或任务失败时，这里会记录时间、原因、断点位置和持续时长。</div>`;
        }
        return incidents.slice(0, 8).map(x => {
            const open = !x.resolvedAt;
            const cls = String(x.type || '').toLowerCase();
            return `<div class="v3-incident ${esc(cls)}">
        <div class="title">${esc(x.typeLabel || x.type)} ${open ? '<span class="badge warn">进行中</span>' : '<span class="badge ok">已恢复/结束</span>'}</div>
        <div class="reason">${esc(x.reason || '—')}</div>
        <div class="detail">${esc(x.detail || '')}</div>
        <div class="meta">
          开始：${fmtTime(x.startTime)} · 检测/结束：${fmtTime(x.endTime)} · 恢复：${fmtTime(x.resolvedAt)} · 持续：${x.durationMs === null || x.durationMs === undefined ? '—' : fmtDuration(x.durationMs)}
        </div>
      </div>`;
        }).join('');
    }

    function renderJob(job, chunks, tops, incidents) {
        const total = Number(job.totalCombos) || 0;
        const done = Number(job.completedCombos) || 0;
        const pct = total > 0 ? Math.min(100, done / total * 100) : 0;
        const elapsed = job.startedAt ? Math.max(0, Date.now() - new Date(job.startedAt).getTime()) : 0;
        const speed = elapsed > 0 && done > 0 ? done / (elapsed / 1000) : 0;
        const eta = speed > 0 ? (total - done) / speed * 1000 : null;
        const st = statusInfo(job.status);
        const isActiveStatus = ['QUEUED', 'RUNNING', 'PAUSING', 'TOP_DETAILS', 'RESUMING'].includes(job.status);
        const workerActive = !!job.workerActive;
        const stale = !!job.stale || (job.status === 'RUNNING' && !workerActive);
        const hbAgo = agoText(job.heartbeatAt);
        const canPause = (job.status === 'RUNNING' || job.status === 'TOP_DETAILS') && workerActive && !job.pauseRequested && !stale;
        const canResume = ['PAUSED', 'INTERRUPTED', 'FAILED'].includes(job.status) || (job.status === 'RUNNING' && stale);
        const resumableLabel = job.status === 'PAUSED' ? '继续执行' : (job.status === 'INTERRUPTED' ? '恢复中断任务' : (job.status === 'FAILED' ? '重试失败任务' : '恢复（中断后）'));
        const pauseText = job.pauseRequested ? '已接收暂停请求，等待当前 chunk 完成…' : (job.status === 'PAUSED' ? '已暂停，断点已保存' : (job.status === 'INTERRUPTED' ? '进程中断，断点已保存' : ''));

        const banner = stale
            ? `<div class="v3-banner bad"><b>状态异常：数据库显示 RUNNING，但当前没有 worker 心跳。</b><br>任务已中断。最后心跳 ${esc(hbAgo)}（${fmtTime(job.heartbeatAt)}），最后落盘 chunk #${job.currentChunk}；点击“恢复（中断后）”继续。</div>`
            : (job.status === 'RUNNING' ? `<div class="v3-banner good"><b>运行中。</b> worker 心跳 ${esc(hbAgo)}；当前 chunk #${job.currentChunk}；每 2 秒自动刷新。</div>`
                : (job.status === 'PAUSING' ? `<div class="v3-banner warn"><b>暂停中。</b> 已收到暂停请求，等待当前 chunk 完成后进入 PAUSED；不会丢弃已完成数据。</div>`
                    : (job.status === 'PAUSED' ? `<div class="v3-banner warn"><b>已暂停。</b> 已完成 ${fmtInt(job.completedChunks)} / ${fmtInt(job.totalChunks)} 个 chunk，可直接继续。</div>`
                        : (job.status === 'INTERRUPTED' ? `<div class="v3-banner bad"><b>已中断。</b> worker 心跳丢失或应用重启；断点保留，点击“恢复中断任务”。</div>`
                            : (job.status === 'FAILED' ? `<div class="v3-banner bad"><b>执行失败。</b> ${esc(job.errorMessage || '请查看事件与日志')}；修复后可重试。</div>`
                                : (job.status === 'COMPLETED' ? `<div class="v3-banner good"><b>已完成。</b> 主指标与 TOP N 明细均已处理，可查看结果列表与明细。</div>`
                                    : ''))))));

        const controls = `<div class="v3-actions">
      ${canPause ? '<button class="btn danger" id="btnPause">暂停（当前 chunk 完成后生效）</button>' : ''}
      ${job.status === 'PAUSING' ? '<button class="btn" disabled>暂停中，等待当前块…</button>' : ''}
      ${canResume ? `<button class="btn primary" id="btnResume">${resumableLabel}</button>` : ''}
      <button class="btn" id="btnRefresh">刷新</button>
      <a class="btn" href="list.html?id=${job.id}">查看全量指标</a>
      <span class="v3-action-note">${esc(pauseText)}</span>
    </div>`;

        let chunkRows = '';
        (chunks || []).forEach(c => {
            const cls = 'v3-chunk-' + String(c.status || 'pending').toLowerCase();
            chunkRows += `<tr class="${c.status === 'RUNNING' ? 'is-selected' : ''}">
        <td class="mono">#${c.chunkId}</td>
        <td class="mono">${fmtInt(c.comboStart)} ~ ${fmtInt(c.comboEnd)}</td>
        <td class="${cls}">${esc(c.status)}</td>
        <td class="num">${fmtInt(c.processedCombos)}</td>
        <td>${fmtTime(c.startedAt)}</td>
        <td>${fmtTime(c.finishedAt)}</td>
        <td>${esc(c.errorMessage || '')}</td>
      </tr>`;
        });
        if (!chunkRows) chunkRows = '<tr><td colspan="7" class="v3-empty">暂无 chunk 数据</td></tr>';

        let topRows = '';
        (tops || []).forEach(t => {
            topRows += `<tr>
        <td class="mono">${t.taskId}</td>
        <td class="mono">${t.comboId}</td>
        <td class="v3-top-table"><a href="detail.html?id=${t.taskId}&from=v3&jobId=${job.id}" target="_blank">${esc(t.conditions || '查看明细')}</a></td>
        <td class="num pos">${fmt(t.totalReturnPct)}%</td>
        <td class="num">${fmt(t.maxDrawdownPct)}%</td>
        <td class="num">${fmtInt(t.trades)}</td>
        <td>${esc(t.status)}</td>
      </tr>`;
        });
        if (!topRows) topRows = '<tr><td colspan="7" class="v3-empty">主指标完成后按收益率选 TOP，明细逐步生成</td></tr>';

        const dsel = $('#topDataset');
        if (dsel) dsel.textContent = `dataset ${job.datasetKey}`;
        $('#screen').innerHTML = hero('执行监控',
                `Job #${job.id} · ${esc(job.taskName)} · ${esc(job.datasetKey)}`,
                statusChip(job.status) + ` <span class="chip">${job.threads} threads</span> <span class="chip">刷新于 ${new Date().toLocaleTimeString('zh-CN')}</span>`) +
            `<div class="v3-job-statebar"><span class="label">状态说明</span><span class="value" style="color:var(--text)">${esc(st.desc)}</span><span class="v3-live" style="margin-left:auto"><span class="dot ${workerActive ? 'on' : 'off'}"></span>${workerActive ? 'worker 在线' : 'worker 离线'} · 心跳 ${esc(hbAgo)}</span></div>` +
            (banner || '') +
            `<div class="v3-job-grid">
        ${panel('进度总览', `
          <div class="progress"><i style="width:${pct.toFixed(2)}%"></i></div>
          <div class="v3-meta">
            <span>完成 <b>${fmtInt(done)}</b> / <b>${fmtInt(total)}</b></span>
            <span>进度 <b>${pct.toFixed(2)}%</b></span>
            <span>chunk <b>${fmtInt(job.completedChunks)}</b> / <b>${fmtInt(job.totalChunks)}</b></span>
            <span>当前 chunk <b>${job.currentChunk >= 0 ? '#' + job.currentChunk : '—'}</b></span>
            <span>当前阶段 <b>${esc(job.phase)}</b></span>
            <span>已用 <b>${fmtDuration(elapsed)}</b></span>
            <span>速度 <b>${speed ? fmt(speed, 1) + ' 组合/秒' : '—'}</b></span>
            <span>预计剩余 <b>${eta ? fmtDuration(eta) : '—'}</b></span>
          </div>
          <div class="v3-kpis" style="margin-top:12px">
            <div class="v3-kpi total"><div class="k">总组合</div><div class="v">${fmtInt(total)}</div></div>
            <div class="v3-kpi done"><div class="k">已完成</div><div class="v">${fmtInt(done)}</div></div>
            <div class="v3-kpi remaining"><div class="k">剩余</div><div class="v">${fmtInt(total - done)}</div></div>
            <div class="v3-kpi top"><div class="k">TOP 明细</div><div class="v">${fmtInt(job.topN)}</div></div>
          </div>
          ${controls}
        `)}
        ${panel('参数与断点', `
          <div class="kv"><span>任务</span><b>${esc(job.taskName)}</b></div>
          <div class="kv"><span>区间</span><b>${esc(job.startDate)} ~ ${esc(job.endDate)}</b></div>
          <div class="kv"><span>chunkSize</span><b>${fmtInt(job.chunkSize)}</b></div>
          <div class="kv"><span>线程</span><b>${fmtInt(job.threads)}</b></div>
          <div class="kv"><span>偏离率</span><b>${esc(job.pllMode)} · ${fmt(job.pllPct)}</b></div>
          <div class="kv"><span>worker</span><b style="color:${workerActive ? '#0b7a53' : '#b42318'}">${workerActive ? '在线' : '离线'}</b></div>
          <div class="kv"><span>最后心跳</span><b>${fmtTime(job.heartbeatAt)} (${esc(hbAgo)})</b></div>
          <div class="kv"><span>最后更新</span><b>${fmtTime(job.updatedAt)}</b></div>
          <div class="kv"><span>创建</span><b>${fmtTime(job.createdAt)}</b></div>
          <div class="kv"><span>开始</span><b>${fmtTime(job.startedAt)}</b></div>
          <div class="kv"><span>暂停</span><b>${fmtTime(job.pausedAt)}</b></div>
          <div class="kv"><span>完成</span><b>${fmtTime(job.finishedAt)}</b></div>
          <div class="v3-note" style="margin-top:10px"><b>断点</b>：每个 chunk 结果原子写入后更新 manifest。暂停/恢复不重新计算已完成 chunk；崩溃会重跑未完成 chunk。</div>
        `)}
      </div>` +
            panel('中断 / 暂停 / 失败记录', incidentHtml(job, incidents)) +
            panel(`TOP ${fmtInt(job.topN)} 完整明细`, `
        <div class="hint" style="margin-bottom:8px">仅 TOP N 组合写 bt_daily_return / bt_trade_record / bt_position_record；点击条件查看 V2 详情页。</div>
        <div class="tbl-wrap"><table class="v3-top-table"><thead><tr>
          <th>Task</th><th>Combo</th><th>条件</th><th class="num">收益</th><th class="num">回撤</th><th class="num">交易</th><th>明细</th>
        </tr></thead><tbody>${topRows}</tbody></table></div>
      `) +
            panel('Chunk 进度明细', `
        <div class="tbl-wrap" style="max-height:420px"><table><thead><tr>
          <th>Chunk</th><th>组合范围</th><th>状态</th><th class="num">已处理</th><th>开始</th><th>完成</th><th>错误</th>
        </tr></thead><tbody>${chunkRows}</tbody></table></div>
      `) +
            panel('操作说明', `
        <div class="v3-note">
          <b>1. 新建</b>：默认近 3 年，全量 14,695,199 组合；仅 TOP 1,000 保存完整明细。<br>
          <b>2. 执行</b>：每个 chunk 50,000 组合，8 线程并行；一个 chunk 完成后才进入下一个。<br>
          <b>3. 暂停</b>：点击暂停后当前 chunk 跑完；状态显示“暂停中”后变为“已暂停”，不会丢弃已完成记录。<br>
          <b>4. 恢复</b>：PAUSED / INTERRUPTED / FAILED 都可恢复；读取未完成 chunk 继续；每个 chunk 幂等重跑。<br>
          <b>5. 崩溃</b>：应用重启后旧 RUNNING 会自动标记为“已中断”，并记录中断时间、原因、持续时长；点击恢复。<br>
          <b>6. 明细</b>：主指标完整后生成 TOP N 明细；点击条件进入详情页；全量指标保存在 V3 结果表。
        </div>
      `);

        if (canPause) $('#btnPause').onclick = async () => {
            if (!confirm('确认暂停？当前 chunk 会继续跑完，然后进入 PAUSED。')) return;
            try {
                await call('/' + job.id + '/pause', {method: 'POST'});
                await refreshJob(job.id);
            } catch (e) {
                toast(e.message || e, true);
            }
        };
        if (canResume) $('#btnResume').onclick = async () => {
            try {
                await call('/' + job.id + '/resume', {method: 'POST'});
                await refreshJob(job.id);
            } catch (e) {
                toast(e.message || e, true);
            }
        };
        $('#btnRefresh').onclick = () => refreshJob(job.id);
    }

    async function refreshJob(id) {
        try {
            const [job, chunks, tops, incidents] = await Promise.all([
                call('/' + id),
                call('/' + id + '/chunks'),
                call('/' + id + '/top-tasks'),
                call('/' + id + '/incidents')
            ]);
            renderJob(job, chunks, tops, incidents);
            const side = $('#sideJob');
            if (side) side.textContent = `${statusInfo(job.status).label} · ${fmtInt(job.completedCombos)}/${fmtInt(job.totalCombos)}`;
            clearTimeout(timer);
            if (['QUEUED', 'RUNNING', 'PAUSING', 'TOP_DETAILS', 'RESUMING'].includes(job.status)) {
                timer = setTimeout(() => refreshJob(id), 2000);
            }
        } catch (e) {
            $('#screen').innerHTML = hero('执行监控', '读取失败：' + esc(e.message || e), '<a class="btn" href="jobs.html">返回执行历史</a>');
        }
    }

    async function initJob() {
        initShell();
        setupSide();
        try {
            const id = await resolveJobId();
            if (!id) {
                $('#screen').innerHTML = hero('执行监控', '当前没有 V3 任务', '<a class="btn primary" href="create.html">新建全量回测</a>');
                return;
            }
            await refreshJob(id);
        } catch (e) {
            $('#screen').innerHTML = hero('执行监控', '读取失败：' + esc(e.message || e), '<a class="btn" href="jobs.html">返回执行历史</a>');
        }
    }

    // ---------------------------------------------------------------- jobs
    async function initJobs() {
        initShell();
        setupSide();
        $('#screen').innerHTML = hero('执行历史', 'V3 全量组合任务 · 50,000 / chunk · 可暂停恢复',
                '<button class="btn" id="btnRefreshJobs">刷新</button><a class="btn primary" href="create.html">＋ 新建全量回测</a>') +
            `<div class="card"><div class="card-bd"><div class="tbl-wrap"><table><thead><tr>
        <th>ID</th><th>任务</th><th>状态</th><th>进度</th><th class="num">完成 / 总数</th><th>阶段</th><th>创建时间</th><th>操作</th>
      </tr></thead><tbody id="jobBody"><tr><td colspan="8" class="v3-empty">加载中…</td></tr></tbody></table></div></div></div>`;

        async function load() {
            try {
                const list = await call('?limit=50');
                $('#jobBody').innerHTML = list.length ? list.map(j => {
                    const pct = j.totalCombos ? (j.completedCombos / j.totalCombos * 100).toFixed(2) : '0.00';
                    return `<tr data-id="${j.id}">
            <td class="mono">#${j.id}</td>
            <td>${esc(j.taskName)}</td>
            <td>${statusChip(j.status)}</td>
            <td><div class="progress" style="min-width:120px"><i style="width:${pct}%"></i></div></td>
            <td class="num">${fmtInt(j.completedCombos)} / ${fmtInt(j.totalCombos)}</td>
            <td>${esc(j.phase)}</td>
            <td>${fmtTime(j.createdAt)}</td>
            <td><a class="btn btn-xs" href="job.html?id=${j.id}">查看</a></td>
          </tr>`;
                }).join('') : '<tr><td colspan="8" class="v3-empty">暂无任务</td></tr>';
                $$('#jobBody tr[data-id]').forEach(tr => tr.onclick = e => {
                    if (e.target.closest('a')) return;
                    location.href = 'job.html?id=' + tr.dataset.id;
                });
            } catch (e) {
                $('#jobBody').innerHTML = `<tr><td colspan="8" class="v3-empty">加载失败：${esc(e.message || e)}</td></tr>`;
            }
        }

        $('#btnRefreshJobs').onclick = load;
        await load();
    }

    // ---------------------------------------------------------------- results
    async function initResults() {
        initShell();
        setupSide();
        let id = Number(new URLSearchParams(location.search).get('id') || 0);
        if (!id) {
            try {
                const list = await call('?limit=1');
                if (list && list.length) {
                    id = list[0].id;
                    history.replaceState(null, '', 'list.html?id=' + id);
                }
            } catch (e) { /* ignore */
            }
        }
        if (!id) {
            $('#screen').innerHTML = hero('回测结果列表', '当前没有 V3 任务', '<a class="btn primary" href="create.html">新建全量回测</a>');
            return;
        }
        let jobInfo = null;
        try {
            jobInfo = await call('/' + id);
        } catch (e) { /* 结果页仍可查询 */
        }
        const topN = jobInfo ? Number(jobInfo.topN || 0) : 0;

        // 以 V2 结果列表字段为准；V3 的 Combo / 条件 / 持仓天数 / 明细 额外保留。
        const COLS = [
            ['taskId', 'taskId'], ['comboId', 'Combo'], ['conditions', '条件'],
            ['batchNo', '批次'], ['status', '状态'], ['buyStrategy', 'B策略'],
            ['sellStrategy', 'S策略'], ['topBlockStrategy', '主线'],
            ['startDate', '开始日'], ['endDate', '结束日'],
            ['initialCapital', '初始资金'], ['finalCapital', '期末资金'],
            ['initialNav', '初始净值'], ['finalNav', '净值'], ['totalDays', '天数'],
            ['holdingDays', '持仓天数'],
            ['totalReturnPct', '总收益%'], ['annualReturnPct', '年化%'],
            ['winPct', '胜率%'], ['profitFactor', '盈亏比'], ['maxDrawdownPct', '最大回撤%'],
            ['profitDaysPct', '盈利天%'], ['drawDaysPct', '平局天%'], ['lossDaysPct', '亏损天%'],
            ['holdPosDaysPct', '持仓天%'], ['clearPosDaysPct', '空仓天%'],
            ['avgPosWhenHoldPct', '持仓均仓%'], ['avgPosPct', '平均仓位%'],
            ['sharpeRatio', '夏普'], ['totalTrades', '成交笔数'], ['totalTradeAmount', '成交额'],
            ['failFastFlag', '淘汰'], ['favoriteFlag', '收藏'],
            ['tradeStatResult', '胜率JSON'], ['drawdownResult', '回撤JSON'],
            ['extDataJson', '扩展JSON'], ['gmtCreate', '创建时间'], ['gmtModify', '更新时间'],
            ['detail', '明细']
        ];
        const NUM = new Set(['taskId', 'batchNo', 'comboId', 'initialCapital', 'finalCapital', 'initialNav',
            'finalNav', 'totalDays', 'holdingDays', 'totalReturnPct', 'annualReturnPct', 'winPct',
            'profitFactor', 'maxDrawdownPct', 'profitDaysPct', 'drawDaysPct', 'lossDaysPct',
            'holdPosDaysPct', 'clearPosDaysPct', 'avgPosWhenHoldPct', 'avgPosPct', 'sharpeRatio',
            'totalTrades', 'totalTradeAmount']);
        const PCT = new Set(['totalReturnPct', 'annualReturnPct', 'winPct', 'profitFactor', 'maxDrawdownPct',
            'profitDaysPct', 'drawDaysPct', 'lossDaysPct', 'holdPosDaysPct', 'clearPosDaysPct',
            'avgPosWhenHoldPct', 'avgPosPct']);
        const SORT = {
            taskId: 'id', batchNo: 'batchNo', startDate: null, endDate: null,
            finalNav: 'finalNav', finalCapital: 'finalCapital', annualReturnPct: 'annualReturn',
            maxDrawdownPct: 'maxDrawdown', sharpeRatio: 'sharpe', winPct: 'winPct',
            profitFactor: 'profitFactor', totalTrades: 'totalTrades', gmtCreate: 'gmtCreate',
            totalReturnPct: 'totalReturn', comboId: 'comboId', holdingDays: 'holdingDays',
            totalDays: 'days', totalTradeAmount: 'totalTradeAmount', failFastFlag: 'failFastFlag',
            avgPosPct: 'avgPosPct', avgPosWhenHoldPct: 'avgPosWhenHoldPct',
            profitDaysPct: 'profitDaysPct', drawDaysPct: 'drawDaysPct', lossDaysPct: 'lossDaysPct',
            holdPosDaysPct: 'holdPosDaysPct', clearPosDaysPct: 'clearPosDaysPct'
        };
        const SORT_OPTIONS = [
            ['totalReturn', '总收益%'], ['annualReturn', '年化%'], ['maxDrawdown', '最大回撤%'],
            ['sharpe', '夏普'], ['winPct', '胜率%'], ['profitFactor', '盈亏比'],
            ['totalTrades', '成交笔数'], ['finalNav', '净值'], ['finalCapital', '期末资金'],
            ['id', 'taskId'], ['batchNo', '批次'], ['gmtCreate', '创建时间'],
            ['comboId', 'Combo'], ['holdingDays', '持仓天数'], ['totalDays', '天数'],
            ['totalTradeAmount', '成交额'], ['failFastFlag', '淘汰'],
            ['avgPosPct', '平均仓位%'], ['avgPosWhenHoldPct', '持仓均仓%'],
            ['profitDaysPct', '盈利天%'], ['drawDaysPct', '平局天%'], ['lossDaysPct', '亏损天%'],
            ['holdPosDaysPct', '持仓天%'], ['clearPosDaysPct', '空仓天%']
        ];
        let page = 1, size = 50, sort = 'totalReturn', asc = false, totalPages = 1, lastRows = [];

        $('#screen').innerHTML = hero('回测结果列表',
                `Job #${id} · ${jobInfo ? fmtInt(jobInfo.totalCombos) : '—'} 组合指标 · TOP ${fmtInt(topN)} 可查看完整明细`,
                '<a class="btn" href="job.html?id=' + id + '">执行监控</a><button class="btn" id="resExport">导出当前页 CSV</button>') +
            `${topN === 0 ? '<div class="alert bad" style="margin-bottom:10px">当前 Job 创建时 TOP N=0，没有生成完整明细。请返回执行监控确认；如需明细请新建任务并设置 TOP N=1000。</div>' : ''}
      <div class="card"><div class="card-hd"><b>查询与分页</b><span class="sp"></span>
        <button class="btn" id="resRefresh">刷新</button></div><div class="card-bd">
        <div style="display:flex;gap:7px;flex-wrap:wrap;margin-bottom:10px">
          <input id="resKeyword" placeholder="B 条件 / 完整策略串，如 MA20 或 C_MA5_偏离率<3,XZZB,..." style="min-width:210px;background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
          <input id="resBatch" type="number" placeholder="批次" style="width:90px;background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
          <select id="resStatus" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px"><option value="">全部状态</option><option value="1">进行中</option><option value="2">完成</option><option value="3">待更新</option></select>
          <select id="resFail" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px"><option value="">全部</option><option value="1">已淘汰</option><option value="0">未淘汰</option></select>
          <input id="resMin" type="number" placeholder="总收益 ≥ %" style="width:120px;background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
          <input id="resMax" type="number" placeholder="总收益 ≤ %" style="width:120px;background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">
          <select id="resSort" style="background:var(--panel-2);border:1px solid var(--border);color:var(--text);border-radius:6px;padding:6px 8px;font-size:11px">${SORT_OPTIONS.map(([k, v]) => `<option value="${k}" ${k === sort ? 'selected' : ''}>${v}</option>`).join('')}</select>
          <button class="btn primary" id="resSearch">查询</button>
          <button class="btn" id="resReset">重置</button>
          <button class="btn" id="resDir">降序</button>
          <span class="sp"></span>
          <label class="field" style="margin:0;min-width:100px"><span>每页</span><select id="resSize"><option>20</option><option selected>50</option><option>100</option><option>200</option></select></label>
        </div>
        <div class="v3-meta"><span>总组合 <b id="resTotal">—</b></span><span>页 <b id="resPage">—</b></span><span>每页 <b id="resSizeLabel">—</b></span><span class="hint" id="resHint"></span></div>
        <div id="resMessage" class="alert bad" style="display:none;margin:8px 0"></div>
        <div class="tbl-wrap"><table class="sortable-table"><thead><tr>${COLS.map(([k, l]) => `<th class="${NUM.has(k) ? 'num' : ''}">${l}</th>`).join('')}</tr></thead><tbody id="resBody"><tr><td colspan="${COLS.length}" class="v3-empty">加载中…</td></tr></tbody></table></div>
        <div class="v3-actions">
          <button class="btn" id="resPrev">上一页</button>
          <button class="btn" id="resNext">下一页</button>
          <span class="hint">V2 对齐字段 + V3 Combo/条件/持仓天数</span>
        </div>
      </div></div>`;

        function showCell(k, r) {
            let v = r[k];
            if (k === 'detail') {
                return r.taskId ? `<a class="btn btn-xs" href="detail.html?id=${r.taskId}&from=v3&jobId=${id}" style="background:transparent;border:0;color:var(--accent);padding:0">查看明细</a>` : '<span class="muted">—</span>';
            }
            if (k === 'comboId') return `<span class="mono">${esc(v)}</span>`;
            if (k === 'conditions') return `<span style="white-space:normal;display:block;max-width:520px">${esc(v)}</span>`;
            if (k === 'status') {
                if (v === null || v === undefined) return '—';
                return `<span class="badge ${v === 2 ? 'ok' : v === 1 ? 'warn' : ''}">${v === 1 ? '进行中' : v === 2 ? '完成' : v === 3 ? '待更新' : v}</span>`;
            }
            if (k === 'failFastFlag') return v ? '<span class="badge warn">是</span>' : '—';
            if (k === 'favoriteFlag') return v ? '★' : '—';
            if (k === 'extDataJson' && v) {
                const sj = JSON.stringify(v);
                return `<span class="mono small" title="${esc(sj)}">${esc(sj.slice(0, 38))}…</span>`;
            }
            if (['tradeStatResult', 'drawdownResult'].includes(k) && v) {
                return `<span class="mono small" title="${esc(String(v))}">${esc(String(v).slice(0, 38))}…</span>`;
            }
            if (k === 'startDate' || k === 'endDate') return v ? String(v).slice(0, 10) : '—';
            if (k === 'gmtCreate' || k === 'gmtModify') return v ? fmtTime(v) : '—';
            if (v === null || v === undefined) return '—';
            if (['initialCapital', 'finalCapital', 'totalTradeAmount'].includes(k)) return '¥' + Number(v).toLocaleString();
            if (['totalReturnPct', 'annualReturnPct', 'winPct', 'maxDrawdownPct', 'profitDaysPct',
                'drawDaysPct', 'lossDaysPct', 'holdPosDaysPct', 'clearPosDaysPct', 'avgPosWhenHoldPct',
                'avgPosPct'].includes(k)) return fmt(v, 2);
            if (['profitFactor', 'sharpeRatio'].includes(k)) return fmt(v, 3);
            if (['finalNav', 'initialNav'].includes(k)) return fmt(v, 4);
            if (['taskId', 'batchNo', 'totalDays', 'totalTrades'].includes(k)) return esc(v);
            if (k === 'holdingDays') return fmtInt(v);
            return esc(v);
        }

        function cellClass(k, v) {
            let c = NUM.has(k) ? 'num' : '';
            if (PCT.has(k)) c += ' ' + (Number(v) > 0 ? 'pos' : Number(v) < 0 ? 'neg' : '');
            return c;
        }

        function updateSortHeaders() {
            $$('#screen table thead th').forEach((th, i) => {
                const k = COLS[i]?.[0];
                const apiKey = SORT[k];
                const label = COLS[i]?.[1] || '';
                if (!apiKey) {
                    th.classList.remove('sortable', 'active', 'asc', 'desc');
                    th.innerHTML = label;
                    th.style.cursor = '';
                    th.title = '';
                    return;
                }
                const active = sort === apiKey;
                th.classList.add('sortable');
                th.classList.toggle('active', active);
                th.classList.toggle('asc', active && asc);
                th.classList.toggle('desc', active && !asc);
                th.innerHTML = `${label}<span class="sort-arrow">${active ? (asc ? ' ▲' : ' ▼') : ' ⇅'}</span>`;
                th.style.cursor = 'pointer';
                th.title = '点击排序';
            });
        }

        async function load() {
            const keyword = ($('#resKeyword').value || '').trim();
            const batch = $('#resBatch').value;
            const status = $('#resStatus').value;
            const fail = $('#resFail').value;
            const min = $('#resMin').value;
            const max = $('#resMax').value;
            try {
                const p = new URLSearchParams({page: String(page), size: String(size), sort, asc: String(asc)});
                if (keyword) p.set('keyword', keyword);
                if (batch) p.set('batchNo', batch);
                if (status) p.set('status', status);
                if (fail !== '') p.set('failFastFlag', fail);
                if (min !== '') p.set('minReturn', min);
                if (max !== '') p.set('maxReturn', max);
                const d = await call('/' + id + '/results?' + p.toString());
                lastRows = d.list || [];
                totalPages = Math.max(1, d.pages || 1);
                $('#resTotal').textContent = fmtInt(d.total);
                $('#resPage').textContent = d.page + ' / ' + (d.pages || 1);
                $('#resSizeLabel').textContent = d.size;
                $('#resBody').innerHTML = lastRows.length ? lastRows.map(r => `<tr ${r.taskId ? `data-task-id="${r.taskId}"` : ''}>${COLS.map(([k]) => `<td class="${cellClass(k, r[k])}">${showCell(k, r)}</td>`).join('')}</tr>`).join('') : `<tr><td colspan="${COLS.length}" class="v3-empty">暂无结果</td></tr>`;
                $$('#resBody tr[data-task-id]').forEach(tr => tr.onclick = e => {
                    if (e.target.closest('a')) return;
                    location.href = 'detail.html?id=' + tr.dataset.taskId + '&from=v3&jobId=' + id;
                });
                $('#resHint').textContent = d.total ? `共 ${fmtInt(d.total)} 行，每页 ${d.size} 行` : '任务还没有写入指标';
                $('#resPrev').disabled = page <= 1;
                $('#resNext').disabled = page >= totalPages;
                $('#resDir').textContent = asc ? '升序' : '降序';
                $('#resSort').value = sort;
                const msg = d.message;
                $('#resMessage').style.display = msg ? 'block' : 'none';
                $('#resMessage').textContent = msg || '';
                updateSortHeaders();
            } catch (e) {
                $('#resBody').innerHTML = `<tr><td colspan="${COLS.length}" class="v3-empty">加载失败：${esc(e.message || e)}</td></tr>`;
            }
        }

        const applyFilters = () => {
            page = 1;
            load();
        };
        $('#resSearch').onclick = applyFilters;
        $('#resReset').onclick = () => {
            ['resKeyword', 'resBatch', 'resStatus', 'resFail', 'resMin', 'resMax'].forEach(k => $('#' + k).value = '');
            page = 1;
            load();
        };
        $('#resSort').onchange = () => {
            sort = $('#resSort').value;
            page = 1;
            load();
        };
        $('#resDir').onclick = () => {
            asc = !asc;
            page = 1;
            load();
        };
        $('#resSize').onchange = () => {
            size = Number($('#resSize').value);
            page = 1;
            load();
        };
        $('#resPrev').onclick = () => {
            if (page > 1) {
                page--;
                load();
            }
        };
        $('#resNext').onclick = () => {
            if (page < totalPages) {
                page++;
                load();
            }
        };
        $('#resRefresh').onclick = load;
        $('#resExport').onclick = () => {
            if (!lastRows.length) {
                toast('当前页没有可导出的数据', true);
                return;
            }
            const exportCols = COLS.filter(([k]) => k !== 'detail');
            const head = exportCols.map(x => x[1]);
            const q = v => '"' + String(v === null || v === undefined ? '' : v).replace(/"/g, '""') + '"';
            const lines = [head.map(q).join(',')].concat(lastRows.map(r => exportCols.map(([k]) => q(r[k])).join(',')));
            const blob = new Blob(['\ufeff' + lines.join('\n')], {type: 'text/csv;charset=utf-8'});
            const a = document.createElement('a');
            a.href = URL.createObjectURL(blob);
            a.download = 'bt-v3-combos-' + id + '-p' + page + '.csv';
            a.click();
            URL.revokeObjectURL(a.href);
            toast('已导出当前页 CSV');
        };

        // 与 V2 一致：点击表头排序；V3 额外保留的 Combo/持仓天数等也支持。
        $$('#screen table thead th').forEach((th, i) => {
            const apiKey = SORT[COLS[i]?.[0]];
            if (!apiKey) return;
            th.style.cursor = 'pointer';
            th.title = '点击排序';
            th.onclick = () => {
                if (sort === apiKey) asc = !asc;
                else {
                    sort = apiKey;
                    asc = false;
                }
                page = 1;
                load();
            };
        });
        await load();
    }

    // ---------------------------------------------------------------- boot
    if (PAGE === 'create') initCreate();
    else if (PAGE === 'job') initJob();
    else if (PAGE === 'jobs') initJobs();
    else if (PAGE === 'results') initResults();
})();

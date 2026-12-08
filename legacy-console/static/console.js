(function () {
  'use strict';
  const $ = (id) => document.getElementById(id);
  const results = $('results');
  const msg = $('message');
  const PROMPTS = {
    customer: 'ENTER A CUSTOMER NUMBER AND PRESS ENTER.',
    account: 'ENTER AN ACCOUNT NUMBER AND PRESS ENTER.',
    transfer: 'ENTER FROM / TO ACCOUNT AND AMOUNT, THEN PRESS ENTER.',
    dbcr: 'ENTER ACCOUNT AND SIGNED AMOUNT (-DEBIT / +CREDIT), THEN PRESS ENTER.'
  };
  const MODE_LABEL = { link: 'EXEC CICS LINK', term: '3270 TERMINAL (SEND MAP)' };

  function esc(s) {
    return String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
  }

  function flatten(obj, out) {
    out = out || [];
    Object.keys(obj).forEach((k) => {
      const v = obj[k];
      if (v && typeof v === 'object' && !Array.isArray(v)) flatten(v, out);
      else if (!Array.isArray(v)) out.push([k, v]);
    });
    return out;
  }

  function fmt(v) {
    if (v === null || v === undefined) return '(null)';
    if (typeof v === 'number' && !Number.isInteger(v)) return v.toFixed(2);
    return v === '' ? "''" : String(v);
  }

  function money(v) {
    return (v < 0 ? '-' : ' ') + Math.abs(v).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  }

  function fieldList(obj) {
    return '<pre class="line fieldlist">' + flatten(obj).map(([k, v]) =>
      '<span class="k">' + esc((k + ' ').padEnd(26, '.')) + '</span> ' + esc(fmt(v))).join('\n') + '</pre>';
  }

  function accountsTable(details) {
    if (!details || !details.length) return '<pre class="line fieldlist">NO ACCOUNTS</pre>';
    const rows = details.map((a) =>
      '<tr><td><a href="#" class="acclink" data-acc="' + a['COMM-ACCNO'] + '" id="acc-' + a['COMM-ACCNO'] + '">' +
      String(a['COMM-ACCNO']).padStart(8, '0') + '</a></td><td>' + esc(a['COMM-ACC-TYPE']) + '</td><td class="num">' +
      money(a['COMM-AVAIL-BAL']) + '</td><td class="num">' + money(a['COMM-ACTUAL-BAL']) + '</td><td class="num">' +
      a['COMM-OVERDRAFT'] + '</td></tr>').join('');
    return '<table class="acc" id="accounts-table"><tr><th>ACCOUNT</th><th>TYPE</th><th>AVAILABLE</th><th>ACTUAL</th>' +
      '<th>OVERDRAFT</th></tr>' + rows + '</table>';
  }

  function screen(s) {
    if (!s) return '<pre class="line bad">NO SEND MAP</pre>';
    const cells = s.fields.filter((f) => f.text).map((f) =>
      '<span class="c-' + esc(f.color) + (f.input ? ' in' : '') + '" style="grid-row:' + f.row + ';grid-column:' +
      f.col + ' / span ' + Math.min(f.len, 81 - f.col) + '">' + esc(f.text) + '</span>').join('');
    return '<div class="screen" title="' + esc(s.mapset + ' / ' + s.map) + '">' + cells + '</div>';
  }

  function rcLine(st) {
    if (st.mode === 'term') return '<span class="ok">MAP ' + esc(st.screen ? st.screen.mapset + '/' + st.screen.map : '-') + '</span>';
    const ok = st.success === 'Y' && !st.abend;
    let s = '<span class="' + (ok ? 'ok' : 'bad') + '">' + esc(st.success_field) + '=' + esc(fmt(st.success));
    if (st.fail_field) s += '  ' + esc(st.fail_field) + '=' + esc(fmt(st.fail_code));
    if (st.abend) s += '  ABEND ' + esc(st.abend.code);
    return s + '  ' + (ok ? 'SUCCESS' : 'FAILED') + '</span>';
  }

  function renderStep(st, i) {
    const label = st.label ? ' (' + st.label.toUpperCase() + ')' : '';
    let body = '';
    if (st.mode === 'term') {
      body = screen(st.screen);
    } else {
      const out = Object.assign({}, st.commarea_out);
      const details = out['ACCOUNT-DETAILS'];
      delete out['ACCOUNT-DETAILS'];
      body = fieldList(out);
      if (details) body += accountsTable(details);
    }
    if (st.db_delta && Object.keys(st.db_delta).length) {
      body += '<pre class="line fieldlist"><span class="k">DB CHANGES:</span> ' + Object.keys(st.db_delta).map((t) => {
        const d = st.db_delta[t];
        return t + ' +' + d.inserted.length + ' ~' + d.updated.length + ' -' + d.deleted.length;
      }).join('   ') + '</pre>';
    }
    if (st.runtime_stderr) body += '<pre class="line bad">' + esc(st.runtime_stderr) + '</pre>';
    const raw = { program: st.program, mode: st.mode, env: st.env, commarea_in: st.commarea_in,
      transid: st.transid, commarea_out: st.commarea_out, commarea_out_bytes_reencoded: st.commarea_raw, abend: st.abend,
      db_delta: st.db_delta, trace: st.trace };
    return '<div class="step" data-program="' + esc(st.program) + '" id="step-' + i + '">' +
      '<pre class="line"><span class="prog">PROGRAM: ' + esc(st.program) + label + '</span>   ' + MODE_LABEL[st.mode] +
      '   ' + rcLine(st) + '</pre>' + body +
      '<details><summary>RAW COMMAREA (RE-ENCODED) / HARNESS OUTPUT</summary><pre>' + esc(JSON.stringify(raw, null, 2)) +
      '</pre></details></div>';
  }

  function renderTransferSummary(steps) {
    const before = steps.filter((s) => s.label === 'before');
    const after = steps.filter((s) => s.label === 'after');
    if (before.length !== 2 || after.length !== 2) return '';
    const rows = [0, 1].map((i) => {
      const b = before[i].commarea_out, a = after[i].commarea_out;
      const want = String(before[i].commarea_in['INQACC-ACCNO']).padStart(8, '0');
      if (before[i].success !== 'Y' || String(b['INQACC-ACCNO']).padStart(8, '0') !== want) {
        return '<tr><td>' + (i ? 'TO  ' : 'FROM') + '</td><td>' + want + '</td><td colspan="4">ACCOUNT NOT FOUND</td></tr>';
      }
      return '<tr><td>' + (i ? 'TO  ' : 'FROM') + '</td><td>' + want + '</td><td>' +
        esc(b['INQACC-ACC-TYPE']) + '</td><td class="num">' + money(b['INQACC-AVAIL-BAL']) + '</td><td class="num">' +
        money(a['INQACC-AVAIL-BAL']) + '</td><td class="num">' + money(a['INQACC-ACTUAL-BAL']) + '</td></tr>';
    }).join('');
    return '<div class="step" id="balances"><pre class="line"><span class="prog">BALANCES (INQACC before / after XFRFUN)</span></pre>' +
      '<table class="acc" id="balances-table"><tr><th></th><th>ACCOUNT</th><th>TYPE</th><th>AVAIL BEFORE</th>' +
      '<th>AVAIL AFTER</th><th>ACTUAL AFTER</th></tr>' + rows + '</table></div>';
  }

  function summary(action, steps) {
    const main = steps.find((s) => s.mode === 'link' && !s.label) || steps.find((s) => s.mode === 'link');
    if (action === 'reset') return ['DATABASE RESET FROM baseline/seed/seed.sql.', false];
    if (!main) return ['DONE.', false];
    const ok = main.success === 'Y' && !main.abend;
    const fc = main.fail_field ? ' ' + main.fail_field + '=' + fmt(main.fail_code) : '';
    return [main.program + (ok ? ' COMPLETED NORMALLY.' : ' FAILED.' + fc + (main.abend ? ' ABEND ' + main.abend.code : '')), !ok];
  }

  function setStatus(st) {
    if (!st) return;
    $('statusline').textContent = 'DB ' + st.db + '  CUSTOMER=' + st.counts.CUSTOMER + ' ACCOUNT=' + st.counts.ACCOUNT +
      ' PROCTRAN=' + st.counts.PROCTRAN + '  SORTCODE=' + st.sortcode;
    $('sub').textContent = 'CLOCK ' + st.env.CBSA_FIXED_TIME + ' (COB_CURRENT_DATE)  EIBTASKN=' + st.env.CBSA_TASKN +
      '  RANDOM SEED=' + st.env.CBSA_RANDOM_SEED;
    $('meta').textContent = 'GnuCOBOL · CICS/DB2/VSAM stubs · ' + st.env.CBSA_FIXED_TIME;
  }

  let busy = false;

  async function call(action, body) {
    if (busy) return;
    busy = true;
    document.body.classList.add('busy');
    msg.className = 'line msg';
    msg.textContent = 'X SYSTEM - RUNNING ' + action.toUpperCase() + ' ...';
    let res, data;
    try {
      res = await fetch('/api/' + action, { method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(body || {}) });
      data = await res.json();
    } catch (err) {
      res = { ok: false, status: 'NO RESPONSE' };
      data = { errorMessage: 'NO RESPONSE FROM LEGACY CONSOLE (' + err.message + ')' };
    } finally {
      busy = false;
      document.body.classList.remove('busy');
    }
    if (!res.ok) {
      msg.className = 'line msg err';
      msg.textContent = (res.status === 400 ? 'INPUT ERROR: ' : 'SYSTEM ERROR: ') + (data.errorMessage || res.status);
      return;
    }
    const [text, bad] = summary(action, data.steps);
    msg.className = 'line msg' + (bad ? ' err' : '');
    msg.textContent = text;
    results.innerHTML = (action === 'transfer' ? renderTransferSummary(data.steps) : '') + data.steps.map(renderStep).join('');
    setStatus(data.status);
  }

  function showTab(tab) {
    if (busy) return;
    document.querySelectorAll('.menu .pf[data-tab]').forEach((b) => b.classList.toggle('active', b.dataset.tab === tab));
    document.querySelectorAll('form.panel').forEach((f) => f.classList.toggle('hidden', f.dataset.form !== tab));
    const first = document.querySelector('form[data-form="' + tab + '"] input');
    if (first) first.focus();
    msg.className = 'line msg';
    msg.textContent = PROMPTS[tab];
    results.innerHTML = '';
  }

  document.querySelectorAll('.menu .pf[data-tab]').forEach((b) => b.addEventListener('click', () => showTab(b.dataset.tab)));
  document.querySelectorAll('form.panel').forEach((f) => f.addEventListener('submit', (e) => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(f).entries());
    body.bms = $('bms').checked;
    call(f.dataset.form, body);
  }));
  $('pf5').addEventListener('click', () => {
    if (window.confirm('Reset the legacy database to baseline/seed/seed.sql?')) call('reset', {});
  });
  results.addEventListener('click', (e) => {
    const a = e.target.closest('a.acclink');
    if (!a) return;
    e.preventDefault();
    showTab('account');
    $('account-number').value = String(a.dataset.acc).padStart(8, '0');
    call('account', { account: a.dataset.acc, bms: $('bms').checked });
  });
  document.addEventListener('keydown', (e) => {
    const map = { F1: 'customer', F2: 'account', F3: 'transfer', F4: 'dbcr' };
    if (map[e.key]) { e.preventDefault(); showTab(map[e.key]); }
    else if (e.key === 'F5') { e.preventDefault(); $('pf5').click(); }
    else if (e.key === 'F6') { e.preventDefault(); $('bms').checked = !$('bms').checked; }
  });
  fetch('/api/status').then((r) => r.json()).then(setStatus);
  showTab('customer');
}());

'use strict';
// Kestrel Bank teller UI: plain JS over the Liberty-compatible REST API.
(function () {
  const views = ['customer', 'account', 'transfer', 'payments'];
  const money = new Intl.NumberFormat('en-GB', { style: 'currency', currency: 'GBP' });
  const $ = (id) => document.getElementById(id);

  async function api(method, path, body) {
    const res = await fetch(path, {
      method,
      headers: body ? { 'Content-Type': 'application/json' } : {},
      body: body ? JSON.stringify(body) : undefined,
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      throw new Error(data.errorMessage || ('Request failed with HTTP ' + res.status));
    }
    return data;
  }

  function showError(id, err) {
    const box = $(id);
    box.textContent = err ? err.message : '';
    box.hidden = !err;
  }

  function digits(value, width, label) {
    const v = String(value || '').trim();
    if (!/^\d+$/.test(v) || v.length > width) {
      throw new Error(label + ' must be up to ' + width + ' digits.');
    }
    return v.padStart(width, '0');
  }

  function amount(value) {
    const v = String(value || '').replace(/[£\s]/g, '');
    if (!/^(\d+|\d{1,3}(,\d{3})+)(\.\d{1,2})?$/.test(v)) {
      throw new Error('Amount must be a number with up to two decimal places, e.g. 250.00 or 1,250.00.');
    }
    return Number(v.replace(/,/g, ''));
  }

  function cell(row, text, cls) {
    const td = document.createElement('td');
    td.textContent = text;
    if (cls) td.className = cls;
    row.appendChild(td);
    return td;
  }

  function moneyCell(row, value) {
    cell(row, money.format(value), 'num' + (value < 0 ? ' negative' : ''));
  }

  function setAmount(id, value) {
    $(id).textContent = money.format(value);
    $(id).classList.toggle('negative', value < 0);
  }

  function fillDetails(dl, pairs) {
    dl.replaceChildren();
    pairs.forEach(([k, v]) => {
      const dt = document.createElement('dt');
      dt.textContent = k;
      const dd = document.createElement('dd');
      dd.textContent = v;
      dl.append(dt, dd);
    });
  }

  let customerLookupSeq = 0;
  let accountLookupSeq = 0;

  async function lookupCustomer(number) {
    const seq = ++customerLookupSeq;
    showError('customer-error', null);
    $('customer-result').hidden = true;
    try {
      const id = digits(number, 10, 'Customer number');
      const customer = await api('GET', '/customer/' + Number(id));
      if (seq !== customerLookupSeq) return;
      let accounts = null;
      try {
        accounts = await api('GET', '/account/retrieveByCustomerNumber/' + Number(customer.id));
      } catch (e) {
        if (seq !== customerLookupSeq) return;
        showError('customer-error', e);
      }
      if (seq !== customerLookupSeq) return;
      fillDetails($('customer-details'), [
        ['Customer number', customer.id], ['Name', customer.customerName], ['Address', customer.customerAddress],
        ['Date of birth', customer.dateOfBirth], ['Credit score', customer.customerCreditScore],
        ['Credit score review date', customer.customerCreditScoreReviewDate], ['Sort code', customer.sortCode],
      ]);
      const body = $('customer-accounts');
      body.replaceChildren();
      (accounts ? accounts.accounts : []).forEach((a) => {
        const row = document.createElement('tr');
        cell(row, a.id);
        cell(row, a.accountType);
        moneyCell(row, a.availableBalance);
        moneyCell(row, a.actualBalance);
        cell(row, money.format(a.overdraft), 'num');
        const link = document.createElement('a');
        link.href = '#/account/' + a.id;
        link.textContent = 'View account';
        link.setAttribute('aria-label', 'View account ' + a.id);
        cell(row, '').appendChild(link);
        body.appendChild(row);
      });
      $('customer-no-accounts').hidden = !accounts || accounts.accounts.length > 0;
      $('customer-result').hidden = false;
    } catch (e) {
      if (seq !== customerLookupSeq) return;
      showError('customer-error', e);
    }
  }

  async function viewAccount(number) {
    const seq = ++accountLookupSeq;
    showError('account-error', null);
    $('account-result').hidden = true;
    try {
      const id = digits(number, 8, 'Account number');
      const a = await api('GET', '/account/' + Number(id));
      if (seq !== accountLookupSeq) return;
      $('account-heading-number').textContent = a.id;
      setAmount('account-available', a.availableBalance);
      setAmount('account-actual', a.actualBalance);
      fillDetails($('account-details'), [
        ['Account type', a.accountType], ['Customer number', a.customerNumber], ['Overdraft limit', money.format(a.overdraft)],
        ['Interest rate', a.interestRate + '%'], ['Opened', a.dateOpened], ['Last statement', a.lastStatementDate],
        ['Next statement', a.nextStatementDate], ['Sort code', a.sortCode],
      ]);
      $('account-transfer-link').href = '#/transfer/' + a.id;
      $('account-payments-link').href = '#/payments/' + a.id;
      $('account-result').hidden = false;
      const body = $('account-proctran');
      body.replaceChildren();
      const tx = await api('GET', '/processedTransaction?accountNumber=' + a.id);
      if (seq !== accountLookupSeq) return;
      const recent = tx.processedTransactions.slice(-10).reverse();
      recent.forEach((t) => {
        const row = document.createElement('tr');
        cell(row, t.timestamp);
        cell(row, t.type);
        const incoming = t.targetAccount === a.id;
        cell(row, t.description + (t.targetAccount ? (incoming ? ' ← ' + t.accountNumber : ' → ' + t.targetAccount) : ''));
        cell(row, t.reference);
        moneyCell(row, t.amount);
        body.appendChild(row);
      });
      $('account-no-proctran').hidden = recent.length > 0;
    } catch (e) {
      if (seq !== accountLookupSeq) return;
      showError('account-error', e);
    }
  }

  async function transfer(form) {
    const submit = form.querySelector('button[type="submit"]');
    if (submit.disabled) return;
    submit.disabled = true;
    form.dataset.busy = 'true';
    showError('transfer-error', null);
    $('transfer-result').hidden = true;
    try {
      const from = digits(form.from.value, 8, 'From account');
      const to = digits(form.to.value, 8, 'To account');
      const r = await api('PUT', '/account/transfer/' + Number(from), { targetAccount: Number(to), amount: amount(form.amount.value) });
      const body = $('transfer-balances');
      body.replaceChildren();
      [[r.sourceAccount.id + ' (from)', r.sourceAccount], [r.id + ' (to)', r]].forEach(([label, b]) => {
        const row = document.createElement('tr');
        cell(row, label);
        moneyCell(row, b.availableBalance);
        moneyCell(row, b.actualBalance);
        body.appendChild(row);
      });
      $('transfer-result').hidden = false;
      return;
    } catch (e) {
      showError('transfer-error', e);
    } finally {
      delete form.dataset.busy;
    }
    submit.disabled = false;
  }

  async function post(form) {
    const submit = form.querySelector('button[type="submit"]');
    if (submit.disabled) return;
    submit.disabled = true;
    form.dataset.busy = 'true';
    showError('payments-error', null);
    $('payments-result').hidden = true;
    try {
      const id = digits(form.account.value, 8, 'Account number');
      const op = form.operation.value;
      const r = await api('PUT', '/account/' + op + '/' + Number(id), { amount: amount(form.amount.value), origin: form.origin.value });
      $('payments-result-title').textContent = (op === 'debit' ? 'Debited' : 'Credited') + ' account ' + r.id;
      setAmount('payments-available', r.availableBalance);
      setAmount('payments-actual', r.actualBalance);
      $('payments-result').hidden = false;
      return;
    } catch (e) {
      showError('payments-error', e);
    } finally {
      delete form.dataset.busy;
    }
    submit.disabled = false;
  }

  function route() {
    const [, name, arg] = (location.hash || '#/customer').split('/');
    const view = views.includes(name) ? name : 'customer';
    document.querySelectorAll('#transfer-form:not([data-busy]) button, #payments-form:not([data-busy]) button').forEach((b) => { b.disabled = false; });
    views.forEach((v) => {
      $('view-' + v).hidden = v !== view;
      const link = document.querySelector('[data-nav="' + v + '"]');
      if (v === view) link.setAttribute('aria-current', 'page'); else link.removeAttribute('aria-current');
    });
    document.title = $(view + '-title').textContent + ' · Kestrel Bank — Core Banking (Java 21)';
    if (view === 'account' && arg) {
      $('account-number').value = arg;
      viewAccount(arg);
    }
    if (view === 'transfer' && arg) $('transfer-from').value = arg;
    if (view === 'payments' && arg) $('payment-account').value = arg;
  }

  $('customer-form').addEventListener('submit', (e) => { e.preventDefault(); lookupCustomer($('customer-number').value); });
  $('account-form').addEventListener('submit', (e) => {
    e.preventDefault();
    const target = '#/account/' + $('account-number').value.trim();
    if (location.hash === target) viewAccount($('account-number').value); else location.hash = target;
  });
  $('transfer-form').addEventListener('submit', (e) => { e.preventDefault(); transfer(e.target); });
  $('payments-form').addEventListener('submit', (e) => { e.preventDefault(); post(e.target); });
  ['transfer-form', 'payments-form'].forEach((id) => $(id).addEventListener('input', () => {
    if (!$(id).dataset.busy) $(id).querySelector('button[type="submit"]').disabled = false;
  }));
  window.addEventListener('hashchange', route);
  api('GET', '/sortCode').then((s) => { $('sort-code').textContent = s.sortCode; }).catch(() => {});
  route();
})();

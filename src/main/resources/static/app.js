(() => {
  const $ = (selector, root = document) => root.querySelector(selector);
  const $$ = (selector, root = document) => [...root.querySelectorAll(selector)];
  const tokenKey = 'fincore.accessToken';
  const tokenStore = window.sessionStorage;
  const state = { token: tokenStore.getItem(tokenKey), user: null, accounts: [], transactions: [], currentView: 'dashboard', modalAction: 'deposit', idempotencyKey: null, toastTimer: null };
  const money = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', minimumFractionDigits: 2 });
  const shortDate = new Intl.DateTimeFormat('en-IN', { day: '2-digit', month: 'short', year: 'numeric' });
  const fullDate = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit' });
  const key = () => (window.crypto?.randomUUID?.() || `${Date.now()}-${Math.random().toString(16).slice(2)}`);
  const safe = value => String(value ?? '').replace(/[&<>"']/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[char]);

  async function api(path, options = {}) {
    const headers = new Headers(options.headers || {});
    if (state.token) headers.set('Authorization', `Bearer ${state.token}`);
    if (options.body && !(options.body instanceof FormData) && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json');
    let response;
    try { response = await fetch(path, { ...options, headers }); }
    catch { throw new Error('Can’t reach FinCore right now. Check your connection and try again.'); }
    const type = response.headers.get('content-type') || '';
    const body = type.includes('application/json') ? await response.json().catch(() => ({})) : await response.text();
    if (response.status === 401 && state.token) { signOut(); throw new Error('Your session expired. Sign in again to keep going.'); }
    if (!response.ok) throw new Error(body?.message || body?.error || `That didn’t go through (${response.status}). Try again.`);
    return body;
  }

  async function allPages(path) {
    const items = []; let page = 0; let last = false;
    while (!last) {
      const result = await api(`${path}${path.includes('?') ? '&' : '?'}page=${page}&size=100`);
      if (Array.isArray(result)) return result;
      items.push(...(result.content || [])); last = Boolean(result.last); page += 1;
    }
    return items;
  }

  function toast(message, error = false) {
    const node = $('#toast'); node.textContent = message; node.classList.toggle('error', error); node.classList.add('show');
    clearTimeout(state.toastTimer); state.toastTimer = setTimeout(() => node.classList.remove('show'), 3400);
  }

  function showAuth(register = false) {
    $('#auth-view').classList.remove('hidden'); $('#app-view').classList.add('hidden');
    $('#name-field').classList.toggle('hidden', !register);
    $('#auth-eyebrow').textContent = register ? 'YOUR NEXT CHAPTER STARTS HERE' : 'WELCOME BACK';
    $('#auth-title').textContent = register ? 'Let’s get you set up.' : 'Good to see you.';
    $('#auth-subtitle').textContent = register ? 'Create your space and make your money moves.' : 'Sign in and get right back to your money space.';
    $('#auth-submit').innerHTML = register ? 'Create my space <span aria-hidden="true">→</span>' : 'Sign in <span aria-hidden="true">→</span>';
    $('#switch-copy').textContent = register ? 'Already on FinCore?' : 'New to FinCore?';
    $('#auth-switch').textContent = register ? 'Sign in' : 'Create an account';
    $('#auth-form [name="password"]').setAttribute('autocomplete', register ? 'new-password' : 'current-password');
  }

  function signOut() {
    state.token = null; state.user = null; state.accounts = []; state.transactions = []; tokenStore.removeItem(tokenKey); showAuth();
  }

  async function authenticate(event) {
    event.preventDefault(); const form = new FormData(event.currentTarget); const register = !$('#name-field').classList.contains('hidden');
    const button = $('#auth-submit'); button.disabled = true;
    try {
      if (register) await api('/api/v1/auth/register', { method: 'POST', body: JSON.stringify({ email: form.get('email'), password: form.get('password'), fullName: form.get('fullName') }) });
      const result = await api('/api/v1/auth/login', { method: 'POST', body: JSON.stringify({ email: form.get('email'), password: form.get('password') }) });
      state.token = result.accessToken; tokenStore.setItem(tokenKey, state.token); await loadApp(); toast(register ? 'You’re in. Let’s make this space yours ✨' : 'Welcome back. Your money space is ready.');
    } catch (error) { toast(error.message, true); }
    finally { button.disabled = false; }
  }

  async function loadApp() {
    try {
      const [user, accounts] = await Promise.all([api('/api/v1/auth/me'), allPages('/api/v1/accounts')]);
      state.user = user; state.accounts = accounts;
      const activity = await Promise.all(accounts.map(async account => {
        try { return (await allPages(`/api/v1/transactions/account/${encodeURIComponent(account.accountNumber)}`)).map(tx => ({ ...tx, accountNumber: account.accountNumber })); }
        catch { return []; }
      }));
      const unique = new Map(); activity.flat().forEach(tx => { if (!unique.has(tx.transactionId)) unique.set(tx.transactionId, tx); });
      state.transactions = [...unique.values()].sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt));
      renderApp(); $('#auth-view').classList.add('hidden'); $('#app-view').classList.remove('hidden');
    } catch (error) { if (state.token) toast(error.message, true); signOut(); }
  }

  function renderApp() {
    const first = (state.user?.fullName || 'there').trim().split(/\s+/)[0];
    $('#greeting').innerHTML = `Hey, ${safe(first)} <span class="wave">✳</span>`;
    $('#profile-name').textContent = state.user?.fullName || state.user?.email || 'Your profile';
    $('#profile-role').textContent = state.user?.role || 'CUSTOMER'; $('#avatar').textContent = (first[0] || 'F').toUpperCase();
    $('#recon-nav').classList.toggle('hidden', !['ADMIN', 'OPERATIONS'].includes(state.user?.role));
    const total = state.accounts.filter(account => account.status === 'ACTIVE').reduce((sum, account) => sum + Number(account.balance), 0);
    $('#total-balance').textContent = money.format(total); $('#account-count').textContent = `${state.accounts.length} ${state.accounts.length === 1 ? 'account' : 'accounts'}`;
    $('#today-label').textContent = new Intl.DateTimeFormat('en-IN', { weekday: 'long', day: 'numeric', month: 'long' }).format(new Date()).toUpperCase();
    renderAccounts(); renderTransactions();
    if (state.currentView === 'reconciliation' && ['ADMIN', 'OPERATIONS'].includes(state.user?.role)) loadBatches();
  }

  function renderAccounts() {
    const cards = state.accounts.map(account => `
      <article class="account-card">
        <div class="account-top"><span class="account-icon">${account.accountType === 'SAVINGS' ? '◒' : '▤'}</span><span class="account-type">${safe(account.accountType)} ACCOUNT</span><span class="account-status">${safe(account.status)}</span></div>
        <div class="account-balance">${money.format(Number(account.balance))}</div><div class="account-number">•••• ${safe(account.accountNumber.slice(-4))} <span>· ${safe(account.currency)}</span></div>
        <div class="account-foot"><span>${safe(account.accountNumber)}</span><span>Available balance</span></div>
      </article>`).join('');
    const create = `<button class="account-card account-card-cta" data-action="account"><span class="account-icon">＋</span><div class="account-balance">Add a new account</div><div class="account-number">Give your money another space.</div></button>`;
    $('#dashboard-accounts').innerHTML = cards.slice(0, 2) || `<div class="empty-state"><span class="empty-spark">✳</span><strong>Your first account is one tap away</strong><p>Open a savings or current account and start building your money space.</p><button class="button button-primary" data-action="account">Open an account</button></div>`;
    $('#all-accounts').innerHTML = cards ? cards + create : `<button class="account-card account-card-cta" data-action="account"><span class="account-icon">＋</span><div class="account-balance">Your first account</div><div class="account-number">Start with savings or current.</div></button>`;
  }

  function renderTransactions() {
    const recent = state.transactions.slice(0, 5);
    $('#recent-body').innerHTML = recent.map(transactionRow).join('');
    $('#activity-body').innerHTML = state.transactions.map(transactionRow).join('');
    $('#activity-empty').classList.toggle('hidden', recent.length > 0);
    $('#activity-full-empty').classList.toggle('hidden', state.transactions.length > 0);
  }

  function transactionRow(tx) {
    const type = String(tx.type || 'TRANSACTION'); const icon = type === 'DEPOSIT' ? '↓' : type === 'WITHDRAWAL' ? '↑' : type === 'REVERSAL' ? '↩' : '⇄';
    const title = type === 'DEPOSIT' ? 'Money added' : type === 'WITHDRAWAL' ? 'Money out' : type === 'REVERSAL' ? 'Money reversed' : 'Money moved';
    const amountClass = type === 'DEPOSIT' ? 'amount-positive' : 'amount-neutral';
    return `<tr data-tx="${safe(tx.transactionId)}"><td><div class="tx-cell"><span class="tx-bubble">${icon}</span><span class="tx-type">${title}<small>${safe(type)}</small></span></div></td><td>•••• ${safe((tx.accountNumber || '—').slice(-4))}</td><td>${safe(shortDate.format(new Date(tx.createdAt)))}</td><td><span class="status-pill">${safe(tx.status)}</span></td><td class="align-right ${amountClass}">${type === 'DEPOSIT' ? '+' : type === 'WITHDRAWAL' ? '−' : ''}${money.format(Number(tx.amount))}</td></tr>`;
  }

  function navigate(view) {
    if (view === 'reconciliation' && !['ADMIN', 'OPERATIONS'].includes(state.user?.role)) return;
    state.currentView = view; $$('.view-section').forEach(section => section.classList.toggle('hidden', section.id !== `view-${view}`));
    $$('.nav-link').forEach(link => link.classList.toggle('active', link.dataset.view === view));
    const labels = { dashboard: 'Overview', accounts: 'My accounts', activity: 'Activity', learn: 'Money decoded', reconciliation: 'Statement match' };
    $('#crumb-current').textContent = labels[view] || 'Overview'; $('#sidebar').classList.remove('open');
    if (view === 'reconciliation') loadBatches(); window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  function showModal(action) {
    state.modalAction = action; state.idempotencyKey = null;
    const form = $('#transaction-form'); form.reset();
    const accountCreation = action === 'account'; const transfer = action === 'transfer';
    const labels = { deposit: ['ADD MONEY', 'Add money', 'A deposit adds money to the account you choose.', '↓'], withdraw: ['CASH OUT', 'Take money out', 'Withdraw from an account with enough available balance.', '↑'], transfer: ['MOVE BETWEEN ACCOUNTS', 'Move money', 'Shift money between two of your active accounts.', '⇄'], account: ['NEW MONEY SPACE', 'Open an account', 'Pick the kind of account you want to open.', '＋'] };
    const [eyebrow, title, description, icon] = labels[action] || labels.deposit;
    $('#modal-eyebrow').textContent = eyebrow; $('#modal-title').textContent = title; $('#modal-description').textContent = description; $('#modal-icon').textContent = icon;
    $('#account-type-field').classList.toggle('hidden', !accountCreation); $('#amount-field').classList.toggle('hidden', accountCreation);
    $('#source-account').parentElement.classList.toggle('hidden', accountCreation); $('#destination-field').classList.toggle('hidden', !transfer);
    $('#modal-hint').classList.toggle('hidden', accountCreation); $('#transaction-submit').innerHTML = accountCreation ? 'Create account <span>→</span>' : 'Confirm move <span>→</span>';
    const active = state.accounts.filter(account => account.status === 'ACTIVE');
    const options = active.map(account => `<option value="${safe(account.accountNumber)}">${safe(account.accountType)} · •••• ${safe(account.accountNumber.slice(-4))} · ${money.format(Number(account.balance))}</option>`).join('');
    $('#source-account').innerHTML = options || '<option value="">No active accounts yet</option>';
    $('#destination-account').innerHTML = options; filterDestination();
    $('#modal-backdrop').classList.remove('hidden'); document.body.style.overflow = 'hidden';
  }

  function closeModal() { $('#modal-backdrop').classList.add('hidden'); document.body.style.overflow = ''; }

  function filterDestination() {
    const source = $('#source-account').value; const destination = $('#destination-account');
    [...destination.options].forEach(option => { option.disabled = option.value === source; });
    if (destination.value === source) destination.value = [...destination.options].find(option => option.value !== source)?.value || '';
  }

  async function submitMoneyMove(event) {
    event.preventDefault(); const form = new FormData(event.currentTarget); const amount = Number(form.get('amount'));
    const button = $('#transaction-submit'); button.disabled = true;
    try {
      if (state.modalAction === 'account') {
        const account = await api('/api/v1/accounts', { method: 'POST', body: JSON.stringify({ accountType: form.get('accountType') }) });
        state.accounts.push(account); renderApp(); closeModal(); toast('New account unlocked ✨'); return;
      }
      if (!(amount > 0) || !Number.isFinite(amount)) throw new Error('Add a valid amount to keep this move going.');
      if (!state.idempotencyKey) state.idempotencyKey = key();
      const headers = { 'X-Idempotency-Key': state.idempotencyKey };
      let path, payload;
      if (state.modalAction === 'transfer') {
        if (form.get('sourceAccountNumber') === form.get('destinationAccountNumber')) throw new Error('Choose two different accounts for this move.');
        path = '/api/v1/transactions/transfer'; payload = { sourceAccountNumber: form.get('sourceAccountNumber'), destinationAccountNumber: form.get('destinationAccountNumber'), amount };
      } else { path = `/api/v1/transactions/${state.modalAction}`; payload = { accountNumber: form.get('sourceAccountNumber'), amount }; }
      await api(path, { method: 'POST', headers, body: JSON.stringify(payload) });
      closeModal(); await loadApp(); toast('Money move posted. Ledger’s looking good.');
    } catch (error) { toast(error.message, true); }
    finally { button.disabled = false; }
  }

  async function showLedger(transactionId) {
    try {
      const [tx, entries] = await Promise.all([api(`/api/v1/transactions/${transactionId}`), api(`/api/v1/transactions/${transactionId}/ledger`)]);
      $('#ledger-title').textContent = tx.type === 'TRANSFER' ? 'Transfer trail' : tx.type === 'DEPOSIT' ? 'Deposit trail' : tx.type === 'REVERSAL' ? 'Reversal trail' : 'Withdrawal trail';
      $('#ledger-description').textContent = `${money.format(Number(tx.amount))} · ${fullDate.format(new Date(tx.createdAt))} · ${tx.status}`;
      $('#ledger-list').innerHTML = entries.map(entry => `<div class="ledger-row"><span><strong>${safe(entry.entryType === 'DEBIT' ? 'Debit' : 'Credit')}</strong><small>${safe(entry.accountReference)}</small></span><b class="ledger-amount">${money.format(Number(entry.amount))}</b></div>`).join('');
      const debit = entries.filter(entry => entry.entryType === 'DEBIT').reduce((sum, entry) => sum + Number(entry.amount), 0);
      const credit = entries.filter(entry => entry.entryType === 'CREDIT').reduce((sum, entry) => sum + Number(entry.amount), 0);
      $('#ledger-total').textContent = debit === credit ? `${money.format(debit)} = ${money.format(credit)} · balanced` : 'Needs review';
      $('#ledger-backdrop').classList.remove('hidden'); document.body.style.overflow = 'hidden';
    } catch (error) { toast(error.message, true); }
  }

  function closeLedger() { $('#ledger-backdrop').classList.add('hidden'); document.body.style.overflow = ''; }

  async function uploadStatement(event) {
    event.preventDefault(); const file = $('#recon-file').files[0]; if (!file) return;
    if (!file.name.toLowerCase().endsWith('.csv') || file.size > 5 * 1024 * 1024) { toast('Choose a CSV under 5 MB.', true); return; }
    const button = $('#recon-form button'); button.disabled = true; const data = new FormData(); data.append('file', file);
    try {
      const batch = await api('/api/v1/reconciliation/upload', { method: 'POST', body: data }); const report = await api(`/api/v1/reconciliation/batches/${batch.id}/report`);
      $('#recon-results').innerHTML = `<div class="recon-result"><div><span class="eyebrow muted">MATCH CHECK COMPLETE</span><strong>${Number(report.countsByStatus?.MATCHED || 0)} matched</strong></div><span>${Number(report.recordCount || 0)} rows scanned</span>${Object.entries(report.countsByStatus || {}).map(([status, count]) => `<span class="result-chip">${safe(status.replaceAll('_', ' '))} · ${count}</span>`).join('')}</div>`;
      $('#recon-results').classList.remove('hidden'); await loadBatches(); toast('Statement checked. Your balances stayed untouched.');
    } catch (error) { toast(error.message, true); }
    finally { button.disabled = false; }
  }

  async function loadBatches() {
    try {
      const batches = await allPages('/api/v1/reconciliation/batches');
      $('#recon-batches').innerHTML = batches.length ? batches.map(batch => `<button class="batch-row" data-batch="${safe(batch.id)}"><span><strong>${safe(batch.originalFilename)}</strong><small>${safe(fullDate.format(new Date(batch.createdAt)))}</small></span><span class="batch-status">${safe(batch.status)}</span></button>`).join('') : '<div class="empty-state"><span class="empty-spark">✳</span><strong>No statement checks yet</strong><p>Your recent batches will live here.</p></div>';
    } catch (error) { toast(error.message, true); }
  }

  async function showBatch(batchId) {
    try {
      const [batch, report, rows] = await Promise.all([api(`/api/v1/reconciliation/batches/${batchId}`), api(`/api/v1/reconciliation/batches/${batchId}/report`), api(`/api/v1/reconciliation/batches/${batchId}/results`)]);
      const details = rows.map(row => `<div class="ledger-row"><span><strong>${safe(row.status.replaceAll('_', ' '))}</strong><small>${safe(row.detail || row.externalTransactionId)}</small></span><b class="ledger-amount">${row.internalTransactionId ? 'Matched' : '—'}</b></div>`).join('');
      $('#ledger-title').textContent = batch.originalFilename; $('#ledger-description').textContent = `${report.recordCount} rows · ${batch.status} · ${fullDate.format(new Date(batch.createdAt))}`; $('#ledger-list').innerHTML = details || '<p>No rows in this batch.</p>';
      $('#ledger-total').textContent = Object.entries(report.countsByStatus || {}).map(([status, count]) => `${status.replaceAll('_', ' ')} ${count}`).join(' · '); $('#ledger-backdrop').classList.remove('hidden'); document.body.style.overflow = 'hidden';
    } catch (error) { toast(error.message, true); }
  }

  $('#auth-form').addEventListener('submit', authenticate);
  $('#auth-switch').addEventListener('click', () => showAuth($('#name-field').classList.contains('hidden')));
  $('#logout-button').addEventListener('click', signOut);
  $('#menu-button').addEventListener('click', () => $('#sidebar').classList.toggle('open'));
  $('#modal-close').addEventListener('click', closeModal); $('#modal-backdrop').addEventListener('click', event => { if (event.target === $('#modal-backdrop')) closeModal(); });
  $$('[data-close-ledger]').forEach(button => button.addEventListener('click', closeLedger)); $('#ledger-backdrop').addEventListener('click', event => { if (event.target === $('#ledger-backdrop')) closeLedger(); });
  $('#transaction-form').addEventListener('submit', submitMoneyMove); $('#source-account').addEventListener('change', filterDestination); $('#recon-form').addEventListener('submit', uploadStatement);
  $('#recon-file').addEventListener('change', event => { $('#file-label').textContent = event.target.files[0]?.name || 'Choose a CSV file'; });
  document.addEventListener('click', event => {
    const nav = event.target.closest('[data-view]'); if (nav) navigate(nav.dataset.view);
    const goto = event.target.closest('[data-goto]'); if (goto) navigate(goto.dataset.goto);
    const action = event.target.closest('[data-action]'); if (action) showModal(action.dataset.action);
    const transaction = event.target.closest('[data-tx]'); if (transaction) showLedger(transaction.dataset.tx);
    const batch = event.target.closest('[data-batch]'); if (batch) showBatch(batch.dataset.batch);
  });
  document.addEventListener('keydown', event => { if (event.key === 'Escape') { closeModal(); closeLedger(); $('#sidebar').classList.remove('open'); } });
  if (state.token) loadApp(); else showAuth();
})();

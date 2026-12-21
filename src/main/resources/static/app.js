'use strict';

const $ = (selector) => document.querySelector(selector);
const modes = { OSU: 'osu!', TAIKO: 'osu!taiko', CATCH: 'osu!catch', MANIA: 'osu!mania' };
let tournaments = [];
let selectedId = null;
let selectionVersion = 0;
let mutationPending = false;

async function api(path, options = {}) {
  let response;
  try {
    response = await fetch(path, { ...options, headers: { 'Content-Type': 'application/json', ...options.headers } });
  } catch {
    throw new Error('无法连接服务，请检查服务是否运行后重试。若刚提交过操作，请先刷新确认结果。');
  }
  if (!response.ok) {
    const body = await response.json().catch(() => ({}));
    throw new Error(body.message || `请求失败（${response.status}），请重试。`);
  }
  return response.status === 204 ? null : response.json();
}

function notify(message, error = false) {
  const notice = $('#notice');
  notice.textContent = message;
  notice.classList.toggle('error', error);
  notice.hidden = false;
}

function element(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

function renderList() {
  const list = $('#tournament-list');
  list.replaceChildren();
  $('#tournament-count').textContent = tournaments.length;
  if (!tournaments.length) {
    list.append(element('p', 'list-message', '还没有赛事。点击「新建赛事」开始。'));
    return;
  }
  for (const tournament of tournaments) {
    const button = element('button', 'tournament-card');
    button.type = 'button';
    button.setAttribute('aria-pressed', String(tournament.id === selectedId));
    button.append(element('span', 'card-name', tournament.name));
    const meta = element('span', 'card-meta');
    meta.append(element('span', 'card-mode', modes[tournament.ruleset]), element('span', '', `${tournament.participantCount} 位选手`));
    button.append(meta);
    button.addEventListener('click', () => selectTournament(tournament.id));
    list.append(button);
  }
}

async function refreshList() {
  tournaments = await api('/api/tournaments');
  renderList();
}

async function selectTournament(id) {
  selectedId = id;
  const version = ++selectionVersion;
  renderList();
  $('#tournament-detail').hidden = true;
  $('#empty-detail').hidden = false;
  $('#empty-detail h2').textContent = '正在加载赛事…';
  $('#empty-detail p').textContent = '请稍候';
  $('#empty-create').hidden = true;
  try {
    const [tournament, participants] = await Promise.all([
      api(`/api/tournaments/${id}`), api(`/api/tournaments/${id}/participants`)
    ]);
    if (version !== selectionVersion) return;
    $('#detail-name').textContent = tournament.name;
    $('#detail-ruleset').textContent = modes[tournament.ruleset];
    $('#detail-date').textContent = tournament.startDate ? `${tournament.startDate} 开始` : '日期待定';
    $('#detail-description').textContent = tournament.description || '暂无赛事简介。';
    $('#participant-count').textContent = participants.length;
    const list = $('#participant-list');
    list.replaceChildren();
    for (const player of participants) {
      const row = element('tr');
      row.append(element('td', '', player.username));
      const idCell = element('td');
      const link = element('a', 'player-link', String(player.osuUserId));
      link.href = `https://osu.ppy.sh/users/${player.osuUserId}`;
      link.target = '_blank';
      link.rel = 'noopener noreferrer';
      link.setAttribute('aria-label', `查看 ${player.username} 的 osu! 主页（新窗口）`);
      idCell.append(link);
      row.append(idCell);
      const actions = element('td');
      const remove = element('button', 'remove-button', '移除');
      remove.type = 'button';
      remove.setAttribute('aria-label', `移除选手 ${player.username}`);
      remove.addEventListener('click', () => removeParticipant(id, player, remove));
      actions.append(remove);
      row.append(actions);
      list.append(row);
    }
    $('#empty-roster').hidden = participants.length > 0;
    $('#empty-detail').hidden = true;
    $('#tournament-detail').hidden = false;
    return true;
  } catch (error) {
    if (version !== selectionVersion) return;
    $('#empty-detail h2').textContent = '暂时无法加载赛事';
    $('#empty-detail p').textContent = '请重新选择左侧赛事以重试。';
    notify(error.message, true);
  }
}

function openForm(id) {
  if (mutationPending) return;
  const dialog = $(id);
  dialog.querySelector('form').reset();
  dialog.querySelector('.form-error').hidden = true;
  dialog.showModal();
}

async function submitForm(event, path, payload, afterSuccess) {
  event.preventDefault();
  if (mutationPending) return;
  mutationPending = true;
  const form = event.currentTarget;
  const controls = [...form.querySelectorAll('button, input, select, textarea')];
  const errorBox = form.querySelector('.form-error');
  controls.forEach((control) => { control.disabled = true; });
  errorBox.hidden = true;
  try {
    const result = await api(path, { method: 'POST', body: JSON.stringify(payload) });
    form.closest('dialog').close();
    form.reset();
    try {
      await afterSuccess(result);
    } catch {
      notify('已保存，但页面刷新失败。请刷新页面查看最新数据。', true);
    }
  } catch (error) {
    errorBox.textContent = error.message;
    errorBox.hidden = false;
  } finally {
    mutationPending = false;
    controls.forEach((control) => { control.disabled = false; });
  }
}

async function removeParticipant(tournamentId, player, button) {
  if (mutationPending || !window.confirm(`将 ${player.username} 从本赛事名单中移除？`)) return;
  mutationPending = true;
  button.disabled = true;
  try {
    await api(`/api/tournaments/${tournamentId}/participants/${player.id}`, { method: 'DELETE' });
    notify('已移除选手。');
    try {
      await refreshList();
      if (selectedId === tournamentId) await selectTournament(tournamentId);
    } catch {
      notify('已移除选手，但页面刷新失败。请刷新页面查看最新数据。', true);
    }
  } catch (error) {
    notify(error.message, true);
  } finally {
    mutationPending = false;
    button.disabled = false;
  }
}

$('#new-tournament').addEventListener('click', () => openForm('#tournament-dialog'));
$('#empty-create').addEventListener('click', () => openForm('#tournament-dialog'));
$('#new-participant').addEventListener('click', () => openForm('#participant-dialog'));
document.querySelectorAll('[data-close]').forEach((button) => {
  button.addEventListener('click', () => { if (!mutationPending) button.closest('dialog').close(); });
});
document.querySelectorAll('dialog').forEach((dialog) => {
  dialog.addEventListener('cancel', (event) => { if (mutationPending) event.preventDefault(); });
});
$('#tournament-form').addEventListener('submit', (event) => {
  const data = new FormData(event.currentTarget);
  submitForm(event, '/api/tournaments', {
    name: data.get('name'), ruleset: data.get('ruleset'),
    startDate: data.get('startDate') || null, description: data.get('description')
  }, async (tournament) => {
    await refreshList();
    if (await selectTournament(tournament.id)) notify('赛事已创建，可以开始添加选手。');
  });
});
$('#participant-form').addEventListener('submit', (event) => {
  const data = new FormData(event.currentTarget);
  const tournamentId = selectedId;
  submitForm(event, `/api/tournaments/${tournamentId}/participants`, {
    osuUserId: Number(data.get('osuUserId')), username: data.get('username')
  }, async () => {
    await refreshList();
    if (await selectTournament(tournamentId)) notify('选手已添加。');
  });
});

async function initialize() {
  $('#retry').hidden = true;
  $('#notice').hidden = true;
  try {
    await refreshList();
    if (tournaments.length) await selectTournament(tournaments[0].id);
  } catch (error) {
    $('#tournament-list').replaceChildren(element('p', 'list-message', '赛事列表加载失败。'));
    $('#retry').hidden = false;
    notify(error.message, true);
  }
}
$('#retry').addEventListener('click', initialize);
initialize();

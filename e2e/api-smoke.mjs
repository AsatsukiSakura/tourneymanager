// API smoke test against a running dev backend on a freshly seeded database.
// Usage: node api-smoke.mjs http://127.0.0.1:8080   (finalizes the seeded live match, so run it once per fresh seed)
const BASE = process.argv[2] || 'http://127.0.0.1:18080';
let failures = 0;
const ok = (cond, msg) => { console.log((cond ? 'PASS ' : 'FAIL ') + msg); if (!cond) failures++; };

async function call(method, path, { token, body } = {}) {
  const headers = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.satoken = token;
  const res = await fetch(BASE + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { json = text; }
  return { status: res.status, json, headers: res.headers };
}

async function login(osuUserId) {
  const r = await call('POST', '/api/auth/dev/login', { body: { osuUserId } });
  const cookie = r.headers.get('set-cookie') || '';
  const m = cookie.match(/satoken=([^;]+)/);
  if (!m) throw new Error('no token for ' + osuUserId + ' status ' + r.status);
  return m[1];
}

const list = await call('GET', '/api/tournaments?size=20');
const solo = list.json.items.find((t) => t.name === 'Winter Star Cup 2026');
const team = list.json.items.find((t) => t.name === 'Spring Team Clash');
ok(!!solo && !!team, 'demo tournaments listed: solo=' + solo?.id + ' team=' + team?.id);
const T = solo.id;

const host = await login(1001);
const referee = await login(1004);
const mappooler = await login(1003);
const streamer = await login(1005);
const player = await login(2003);

// RBAC boundaries
ok((await call('POST', `/api/tournaments/${T}/status`, { body: { status: 'COMPLETED' } })).status === 401, 'anonymous write -> 401');
ok((await call('POST', `/api/tournaments/${T}/status`, { token: player, body: { status: 'COMPLETED' } })).status === 403, 'player lifecycle change -> 403');
ok((await call('POST', `/api/tournaments/${T}/status`, { token: referee, body: { status: 'COMPLETED' } })).status === 403, 'referee lifecycle change -> 403');
ok((await call('POST', `/api/tournaments/${T}/staff`, { token: mappooler, body: { osuUserId: 3001, role: 'ADMIN' } })).status === 403, 'mappooler grant staff -> 403');
ok((await call('GET', `/api/tournaments/${T}/registrations`, { token: streamer })).status === 403, 'streamer review queue -> 403');

const bracket = await call('GET', `/api/tournaments/${T}/bracket`);
ok(bracket.status === 200 && bracket.json.bracketType === 'DOUBLE_ELIMINATION', 'public bracket is double elimination');
const all = bracket.json.rounds.flatMap((r) => r.matches);
ok(all.length === 14, 'DE 8-player bracket has 14 matches (7 WB + 6 LB + GF), got ' + all.length);
const live = all.find((m) => m.status === 'LIVE');
ok(!!live && live.pendingReviewCount === 1, 'seeded live match has 1 disconnect game pending review');

const seeding = await call('GET', `/api/tournaments/${T}/seeding`);
ok(seeding.status === 200 && seeding.json.standings.length === 8 && seeding.json.method === 'Z_SCORE', 'Z_SCORE standings for 8 entrants');

// Public match view hides review notes; referee sees them
const pub = await call('GET', `/api/matches/${live.id}`);
ok(pub.json.games.every((g) => g.reviewNote === null), 'public match detail hides review notes');
const ref = await call('GET', `/api/matches/${live.id}`, { token: referee });
ok(ref.json.games.some((g) => g.reviewNote && g.reviewNote.length > 0), 'referee sees review notes');

// Finalize blocked by pending review
const blocked = await call('POST', `/api/matches/${live.id}/finalize`, { token: referee });
ok(blocked.status === 409 && blocked.json.code === 'MATCH_HAS_PENDING_REVIEW', 'finalize blocked while disconnect pending');

// Player cannot review games
const dc = ref.json.games.find((g) => g.status === 'DISCONNECT_REVIEW');
ok((await call('PATCH', `/api/matches/${live.id}/games/${dc.id}/review`, { token: player, body: { status: 'VOID' } })).status === 403, 'player game review -> 403');

// Referee rules the disconnect as VOID, then adds two decisive games and finalizes 3-1
let r = await call('PATCH', `/api/matches/${live.id}/games/${dc.id}/review`, { token: referee, body: { status: 'VOID', reviewNote: '掉线裁定：本局作废重赛' } });
ok(r.status === 200 && r.json.pendingReviewCount === 0, 'disconnect voided, no pending reviews');
const slots = r.json.mappool.slots;
const e1 = r.json.entrant1.entrantId;
for (const label of ['HD1', 'DT2']) {
  const slot = slots.find((s) => s.label === label);
  r = await call('POST', `/api/matches/${live.id}/games`, { token: referee, body: { slotId: slot.id, entrant1Score: 900000, entrant2Score: 800000, mods: label.slice(0, 2) } });
  ok(r.status === 201, 'referee added game on ' + label);
}
ok(r.json.entrant1Score === 3 && r.json.entrant2Score === 1, 'series score counts ACTIVE games only: ' + r.json.entrant1Score + ':' + r.json.entrant2Score);
const fin = await call('POST', `/api/matches/${live.id}/finalize`, { token: referee });
ok(fin.status === 200 && fin.json.status === 'COMPLETED' && fin.json.winnerEntrantId === e1, 'finalize completes match with correct winner');
ok((await call('POST', `/api/matches/${live.id}/start`, { token: referee })).status === 409, 'terminal match cannot restart (409)');

// Advancement: winner placed into WB round 2, loser into LB round 1
const after = (await call('GET', `/api/tournaments/${T}/bracket`)).json.rounds.flatMap((x) => x.matches);
const next = after.find((m) => m.id === fin.json.nextMatchId);
const loserNext = after.find((m) => m.id === fin.json.loserNextMatchId);
const loserId = fin.json.entrant2.entrantId;
ok([next.entrant1?.entrantId, next.entrant2?.entrantId].includes(e1), 'winner advanced to WB next match');
ok([loserNext.entrant1?.entrantId, loserNext.entrant2?.entrantId].includes(loserId), 'loser dropped to losers bracket');

// OBS snapshot is public and leak-free
const obs = await call('GET', `/api/obs/tournaments/${T}`);
ok(obs.status === 200 && obs.json.tournament.id === T, 'OBS snapshot public');
ok(JSON.stringify(obs.json).indexOf('掉线裁定') === -1, 'OBS snapshot leaks no review notes');

// Unpublished mappool hidden from public, visible to mappooler
const stages = (await call('GET', `/api/tournaments/${T}/stages`)).json;
const hidden = stages.find((s) => s.mappool && !s.mappool.published);
if (hidden) {
  ok((await call('GET', `/api/stages/${hidden.id}/mappool`)).status === 403, 'anonymous unpublished mappool -> 403');
  ok((await call('GET', `/api/stages/${hidden.id}/mappool`, { token: mappooler })).status === 200, 'mappooler sees unpublished mappool');
  ok((await call('GET', `/api/stages/${hidden.id}/mappool`, { token: referee })).status === 403, 'referee unpublished mappool -> 403');
}

// Team tournament: public teams list only shows approved
const teams = await call('GET', `/api/tournaments/${team.id}/teams`);
ok(teams.status === 200 && teams.json.items.every((t) => t.status === 'APPROVED'), 'public team list shows approved teams only');
ok((await call('GET', `/api/tournaments/${team.id}/teams?all=true`)).status === 403, 'anonymous all-teams view -> 403');
const hostTeams = await call('GET', `/api/tournaments/${team.id}/teams?all=true`, { token: host });
ok(hostTeams.status === 200 && hostTeams.json.total === 3, 'host sees all 3 teams');

// Logout invalidates the token
await call('POST', '/api/auth/logout', { token: player });
const me = await call('GET', '/api/auth/me', { token: player });
ok(me.json.authenticated === false, 'logout invalidates session');

console.log(failures === 0 ? '\nALL SMOKE CHECKS PASSED' : `\n${failures} SMOKE CHECK(S) FAILED`);
process.exit(failures === 0 ? 0 : 1);

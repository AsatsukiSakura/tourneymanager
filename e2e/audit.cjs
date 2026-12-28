// Run with the Vite development server and a dev-profile seeded backend.
// Browser writes to competition records are intercepted; only demo login reaches the server.
const assert = require('node:assert/strict');
const { chromium } = require('playwright-core');
const { BASE, newSession, devLogin, findTournamentId, hasFailures } = require('./accept.cjs');

async function run(browser) {
  const { page, context, log } = await newSession(browser, 'desktop', 'light');
  const goto = path => page.goto(BASE + path, { waitUntil: 'networkidle' });
  const get = async path => {
    const res = await page.request.get(BASE + '/api' + path);
    assert.equal(res.status(), 200, path);
    return res.json();
  };
  const button = name => page.getByRole('button', { name, exact: true });
  const input = async (locator, value) => {
    await locator.fill(value);
    await locator.press('Tab');
  };
  page.setDefaultTimeout(8000);
  try {
    await devLogin(page, 'DemoHost');
    await page.route('**/api/**', route => {
      if (route.request().method() === 'GET') return route.continue();
      return route.abort('blockedbyclient');
    });
    const solo = await findTournamentId(page, 'Winter Star Cup 2026');
    const root = '/console/tournaments/' + solo;
    const sessions = await get('/tournaments/' + solo + '/qualifier-sessions');
    const session = sessions.find(s => s.status !== 'VOID');
    const writes = [];
    const first = Promise.withResolvers();
    await page.route('**/api/qualifier-sessions/*/scores/*/*', async route => {
      const request = route.request();
      writes.push({ path: new URL(request.url()).pathname, body: request.postDataJSON() });
      if (writes.length === 1) await first.promise;
      await route.fulfill({ json: { source: 'MANUAL' } });
    });
    await goto(root + '/qualifiers/' + session.id);
    await page.locator('.qs-cell:enabled').first().click();
    const scores = page.locator('.qs-ed__row input[placeholder="1000000"]');
    await input(scores.nth(0), '101');
    await input(scores.nth(1), '202');
    await button('保存全部修改').click();
    await page.waitForFunction(() => document.querySelector('.dialog-foot button')?.disabled);
    await input(scores.nth(0), '888');
    await input(scores.nth(1), '999');
    first.resolve();
    await page.waitForFunction(() => !document.querySelector('.dialog-foot button')?.disabled);
    assert.deepEqual(writes.map(x => x.body.score), [101, 202]);
    assert.equal(writes[0].path.split('/').slice(0, -1).join('/'), writes[1].path.split('/').slice(0, -1).join('/'));
    assert.equal(await page.locator('.qs-ed__row.is-dirty').count(), 2);
    assert.equal(await scores.nth(0).inputValue(), '888');
    console.log('PASS qualifier snapshot, editor lock and unsaved input');

    const poolId = (await get('/tournaments/' + solo + '/stages')).find(s => s.type === 'QUALIFIERS').mappool.id;
    const pool = await get('/mappools/' + poolId);
    await page.route('**/api/mappools/' + poolId, route => route.fulfill({ json: { ...pool, description: 'Preserve this description' } }));
    await goto(root + '/mappools/' + poolId);
    assert.equal(await page.locator('.mpe-info textarea').inputValue(), 'Preserve this description');
    assert(await button('保存信息').isDisabled());
    await page.locator('.mpe-info textarea').fill('My unsaved changes');
    await button('刷新').first().click();
    await page.waitForLoadState('networkidle');
    assert.equal(await page.locator('.mpe-info textarea').inputValue(), 'My unsaved changes');
    console.log('PASS mappool initial load and draft preservation');

    const tournaments = (await get('/tournaments?size=50')).items;
    const br = tournaments.find(t => t.format === 'BATTLE_ROYALE').id;
    const path = '/tournaments/' + br + '/battle-royale';
    const rooms = (await get(path)).rooms;
    const room = await get(path + '/rooms/' + rooms[0].id);
    const pending = room.games.find(g => g.status === 'PENDING');
    assert(pending, 'requires the seeded live BR room');
    let sent;
    await page.route('**/battle-royale/rooms/*/games/*/scores', route => {
      sent = route.request().postDataJSON().scores;
      return route.fulfill({ json: { ...room, games: room.games.map(g => g.id === pending.id
        ? { ...g, id: g.id + 1000, gameIndex: g.gameIndex + 1 } : g) } });
    });
    await goto('/console' + path);
    const raw = page.locator('.sb__in-score input');
    const submit = button('计分并保存');
    assert(await submit.isDisabled());
    assert.equal(await raw.count(), pending.aliveCount);
    for (let i = 0; i < pending.aliveCount; i++) await input(raw.nth(i), String(i * 100));
    await input(page.locator('.sb__in-mods input').first(), 'NFHD');
    await page.locator('.sb__live-desk .el-checkbox').first().click();
    await submit.click();
    await page.locator('.sb__live-desk').getByText('G' + (pending.gameIndex + 1), { exact: true }).waitFor();
    assert.equal(sent[0].rawScore, 0);
    assert.equal(sent[0].disconnected, true);
    assert.equal(await raw.first().inputValue(), '');
    assert.equal(await page.locator('.sb__in-mods input').first().inputValue(), 'NF');
    assert.equal(await page.locator('.sb__live-desk input:checked').count(), 0);
    assert(await submit.isDisabled());
    const next = Promise.withResolvers();
    await page.route('**/battle-royale/rooms/' + rooms[1].id, async route => {
      await next.promise;
      return route.continue();
    });
    await page.locator('.sb__roomtab').nth(1).click();
    assert.equal(await page.locator('.sb__live-desk').count(), 0);
    next.resolve();
    await page.locator('.sb__card h2').filter({ hasText: rooms[1].name }).waitFor();
    console.log('PASS BR explicit zero, blank next game, delayed room switch');

    const groups = tournaments.find(t => t.prelimFormat === 'GROUP_STAGE').id;
    const base = '/tournaments/' + groups;
    const bracket = await get(base + '/bracket');
    const matches = await get(base + '/matches');
    const preliminary = matches.find(m => m.section === 'GROUP' && m.status === 'COMPLETED');
    assert(preliminary);
    await page.route('**/api' + base + '/bracket', route => route.fulfill({ json: { ...bracket, rounds: [], totalMatches: 0, championEntrantId: null } }));
    for (const section of ['GROUP', 'SWISS', 'WINNERS']) {
      await page.route('**/api' + base + '/matches', route => route.fulfill({ json: [{ ...preliminary, section }] }));
      await goto('/console' + base + '/bracket');
      if (section === 'WINNERS') assert(await button('重建对阵').isDisabled());
      else assert(await button('生成对阵').isEnabled());
    }
    console.log('PASS initial knockout generation and rebuild protection');
    const board = await get(base + '/groups');
    board.bracketExists = false;
    board.readyForBracket = false;
    board.hasUnresolvedTies = true;
    const tied = board.groups[0].standings.slice(0, 2);
    tied.forEach((r, i) => Object.assign(r, { tied: true, tieGroup: 123, zone: i ? 'OUT' : 'WB' }));
    const other = board.groups[1].standings.slice(0, 2);
    other.forEach(r => Object.assign(r, { tied: true, tieGroup: 456 }));
    const changed = board.groups[0].standings.slice(2, 5);
    changed.slice(0, 2).forEach(r => Object.assign(r, { tied: true, tieGroup: 789 }));
    const tiebreaks = [];
    await page.route('**/api' + base + '/groups', route => route.fulfill({ json: board }));
    await page.route('**/api' + base + '/groups/tiebreak', route => {
      tiebreaks.push(route.request().postDataJSON());
      if (tiebreaks.length === 1) {
        tied.forEach(r => Object.assign(r, { tied: false, tieGroup: null }));
        Object.assign(changed[1], { tied: false, tieGroup: null });
        Object.assign(changed[2], { tied: true, tieGroup: 789 });
        return route.fulfill({ json: board });
      }
      return route.fulfill({ json: { ...board, bracketExists: true, readyForBracket: true } });
    });
    await goto('/console' + base + '/groups');
    const panels = page.locator('section.panel').filter({ hasText: '设置破平顺位' });
    const panelFor = row => panels.filter({ hasText: row.displayName });
    const tiePanel = panelFor(tied[0]);
    const otherPanel = panelFor(other[0]);
    const changedPanel = panelFor(changed[0]);
    for (const panel of [otherPanel, changedPanel]) {
      await input(panel.locator('input').first(), '2');
      await input(panel.locator('input').nth(1), '1');
    }
    const tieInputs = tiePanel.locator('input');
    const saveTie = tiePanel.getByRole('button', { name: '保存' });
    await input(tieInputs.first(), '2');
    assert(await saveTie.isDisabled());
    await input(tieInputs.nth(1), '1');
    await saveTie.click();
    await tiePanel.waitFor({ state: 'hidden' });
    const expectedOrder = rows => rows.map((r, i) => ({ entrantId: r.entrantId, tiebreakOrder: 2 - i }));
    assert.deepEqual(tiebreaks[0].items, expectedOrder(tied));
    const orderValues = panel => panel.locator('input').evaluateAll(inputs => inputs.map(el => el.value));
    assert.deepEqual(await orderValues(otherPanel), ['2', '1']);
    assert.deepEqual(await orderValues(changedPanel), ['1', '2']);
    await otherPanel.getByRole('button', { name: '保存' }).click();
    await panels.first().waitFor({ state: 'hidden' });
    assert.deepEqual(tiebreaks[1].items, expectedOrder(other));
    console.log('PASS independent tiebreak drafts, changed roster, duplicates and bracket lock');

    const matchId = preliminary.id;
    const match = await get('/matches/' + matchId);
    const resume = Promise.withResolvers();
    let posts = 0;
    await page.route('**/api/matches/' + matchId, async route => {
      if (posts) await resume.promise;
      return route.fulfill({ json: { ...match, status: 'LIVE' } });
    });
    await page.route('**/api/matches/' + matchId + '/games', route => {
      posts++;
      return route.fulfill({ json: {} });
    });
    await goto('/console' + base + '/matches/' + matchId);
    await button('添加对局').first().click();
    const dialog = page.locator('.el-dialog:visible').last();
    await dialog.getByRole('radio', { name: '谱面 ID' }).click();
    await dialog.locator('label.ref-field', { hasText: '谱面 ID' }).locator('input').fill('990001');
    const values = dialog.locator('.el-input-number input');
    await input(values.nth(0), '105');
    await input(values.nth(1), '103');
    const send = dialog.getByRole('button', { name: '添加对局' });
    const refresh = page.waitForRequest('**/api/matches/' + matchId);
    await send.click();
    await refresh;
    assert(await send.isDisabled());
    await send.dispatchEvent('click');
    resume.resolve();
    await dialog.waitFor({ state: 'hidden' });
    assert.equal(posts, 1);
    console.log('PASS referee lock during slow post-save refresh');

    const navigate = path => page.evaluate(async path => {
      const router = document.querySelector('#app').__vue_app__.config.globalProperties.$router;
      await router.push(path);
    }, path);
    const matchB = matchId + 100000;
    const waitB = Promise.withResolvers();
    await page.route('**/api/matches/' + matchB, async route => {
      await waitB.promise;
      await route.fulfill({ json: { ...match, id: matchB, stageName: 'Late B' } });
    });
    await button('添加对局').first().click();
    await dialog.waitFor();
    const requestB = page.waitForRequest('**/api/matches/' + matchB);
    await navigate('/console' + base + '/matches/' + matchB);
    await requestB;
    await dialog.waitFor({ state: 'hidden' });
    assert.equal(await page.locator('.ref-head').count(), 0);
    await navigate('/console' + base + '/matches/' + matchId);
    await button('添加对局').first().waitFor();
    const lateB = page.waitForResponse('**/api/matches/' + matchB);
    waitB.resolve();
    await (await lateB).finished();
    await page.waitForLoadState('networkidle');
    assert(!(await page.locator('.ref-head').innerText()).includes('Late B'));
    assert.equal(posts, 1);
    console.log('PASS referee A to B to A, old dialog and late response');

    await page.evaluate(path => {
      const original = window.fetch;
      window.fetch = async (url, options) => {
        if (url === path) {
          window.fetch = original;
          return Response.json({ code: 'FORBIDDEN' }, { status: 403 });
        }
        return original(url, options);
      };
    }, '/api' + base);
    await button('刷新').first().click();
    await button('重试').first().waitFor();
    assert(await button('添加对局').first().isDisabled());
    const retry = Promise.withResolvers();
    await page.route('**/api' + base, async route => {
      await retry.promise;
      return route.continue();
    }, { times: 1 });
    const rechecking = page.waitForRequest('**/api' + base);
    await button('重试').first().click();
    await rechecking;
    assert(await button('添加对局').first().isDisabled());
    retry.resolve();
    await page.waitForSelector('.ref-head');
    await page.locator('.ref-note').waitFor({ state: 'hidden' });
    assert(await button('添加对局').first().isEnabled());
    console.log('PASS failed access refresh and delayed permission retry');

    const draftId = tournaments.find(t => t.name === 'Summer Snake Draft 2026').id;
    const draftPath = '/tournaments/' + draftId + '/draft';
    const draft = await get(draftPath);
    assert(draft.canPickNow && draft.currentTurn);
    const turn = { ...draft.currentTurn, pickNumber: draft.currentTurn.pickNumber + 1, teamName: 'Updated turn' };
    const updated = { ...draft, currentTurn: turn, currentPickNumber: turn.pickNumber };
    const picks = [];
    await page.route('**/api' + draftPath + '/picks', route => {
      picks.push(route.request().postDataJSON());
      return route.fulfill({ json: { ...updated, currentTurn: { ...turn, teamName: 'After pick' } } });
    });
    await goto(draftPath);
    const pick = page.locator('table').getByRole('button', { name: '选择', exact: true }).first();
    const confirm = page.locator('.el-message-box:visible').getByRole('button', { name: '选择' });
    await pick.click();
    await confirm.waitFor();
    await page.route('**/api' + draftPath, route => route.fulfill({ json: updated }));
    const refreshDraft = page.locator('.dr__hero-btn');
    await refreshDraft.dispatchEvent('click');
    await page.locator('.dr__clock-name').filter({ hasText: 'Updated turn' }).waitFor();
    await confirm.click();
    await page.getByText('选秀顺位或记录已变化，请刷新并重新确认。').waitFor();
    assert.equal(picks.length, 0);
    await pick.click();
    await confirm.waitFor();
    // Model an old poll whose transport ignores AbortSignal.
    await page.evaluate(path => {
      const original = window.fetch;
      window.fetch = (url, options) => {
        if (url !== path) return original(url, options);
        window.fetch = original;
        return original(url, { ...options, signal: undefined });
      };
    }, '/api' + draftPath);
    const delayed = Promise.withResolvers();
    await page.route('**/api' + draftPath, async route => {
      await delayed.promise;
      return route.fulfill({ json: updated });
    }, { times: 1 });
    const poll = page.waitForRequest('**/api' + draftPath);
    await refreshDraft.dispatchEvent('click');
    await poll;
    await confirm.click();
    const clockName = page.locator('.dr__clock-name');
    await clockName.filter({ hasText: 'After pick' }).waitFor();
    const late = page.waitForResponse('**/api' + draftPath);
    delayed.resolve();
    await (await late).finished();
    await page.waitForLoadState('networkidle');
    assert.equal(await clockName.innerText(), 'After pick');
    assert.equal(picks.length, 1);
    assert(draft.availablePlayers.some(p => p.registrationId === picks[0].registrationId));
    assert.deepEqual(picks[0], { registrationId: picks[0].registrationId, sessionId: draft.sessionId,
      captainId: turn.captainId, pickNumber: turn.pickNumber });
    console.log('PASS draft changed turn, confirmed pick target and late poll');

    const teamEvent = tournaments.find(t => t.name === 'Spring Team Clash').id;
    const teamPath = '/tournaments/' + teamEvent;
    const teamEventDetail = await get(teamPath);
    await page.route('**/api' + teamPath, route => route.fulfill({ json: { ...teamEventDetail, status: 'REGISTRATION' } }));
    await page.route('**/api/teams/90001', route => route.fulfill({ json: {
      id: 90001, tournamentId: teamEvent, name: 'Team A', status: 'DRAFT', members: [],
    } }));
    const joins = [];
    await page.route('**/api/teams/*/join-requests', route => {
      joins.push([new URL(route.request().url()).pathname, route.request().postDataJSON()]);
      return route.fulfill({ json: {} });
    });
    await goto(teamPath + '/teams?team=90001');
    const note = page.locator('.td__join textarea');
    await note.fill('Only for A');
    await page.evaluate(() => {
      const original = window.fetch;
      window.fetch = (url, options) => {
        if (url !== '/api/teams/90002') return original(url, options);
        window.fetch = original;
        return new Promise(resolve => {
          window.finishTeamLookup = () => resolve(Response.json({ code: 'NOT_FOUND' }, { status: 404 }));
        });
      };
    });
    await navigate(teamPath + '/teams?team=90002');
    await page.waitForFunction(() => !!window.finishTeamLookup);
    assert.equal(await note.count(), 0);
    await page.evaluate(() => window.finishTeamLookup());
    await page.locator('.td__limited-title').filter({ hasText: '90002' }).waitFor();
    assert.equal(await note.inputValue(), '');
    await note.fill('Only for B');
    const joined = page.waitForResponse('**/api/teams/90002/join-requests');
    await page.locator('.td__join button[type=submit]').click();
    await joined;
    assert.deepEqual(joins, [['/api/teams/90002/join-requests', { tournamentId: teamEvent, message: 'Only for B' }]]);
    console.log('PASS team drawer delayed 404, message reset and join target');

    await goto('/');
    for (const lang of ['ja', 'en', 'zh-TW', 'zh-CN']) {
      await page.evaluate(lang => window.dispatchEvent(new StorageEvent('storage', { key: 'tm-locale', newValue: lang })), lang);
      await page.waitForFunction(lang => document.documentElement.lang === lang, lang);
      assert(!(await page.locator('body').innerText()).includes('common.login'));
    }
    console.log('PASS four locale switches');
    assert(!hasFailures(log), JSON.stringify(log));

    // Exercise the real request wrapper, with a response that stalls after headers.
    const codes = await page.evaluate(async () => {
      const { request } = await import('/src/api/client.ts');
      const original = window.fetch;
      const errors = [];
      try {
        for (const type of ['slow', 'html', 'invalid', 'aborted']) {
          const external = new AbortController();
          window.fetch = async (_, { signal }) => {
            if (type === 'html') return new Response('<html>', { headers: { 'Content-Type': 'text/html' } });
            if (type === 'invalid') return new Response('{', { headers: { 'Content-Type': 'application/json' } });
            return new Response(new ReadableStream({
              start(controller) {
                signal.addEventListener('abort', () => controller.error(signal.reason));
                if (type === 'aborted') setTimeout(() => external.abort(), 5);
                setTimeout(() => { if (!signal.aborted) controller.close(); }, 150);
              },
            }), { headers: { 'Content-Type': 'application/json' } });
          };
          try { await request('/api/test', { timeout: 40, signal: external.signal }); }
          catch (e) { errors.push(e.code); }
        }
      } finally { window.fetch = original; }
      return errors;
    });
    assert.deepEqual(codes, ['TIMEOUT', 'INVALID_RESPONSE', 'INVALID_RESPONSE', 'ABORTED']);
    console.log('PASS response timeout, HTML, invalid JSON and cancellation');

    const recovery = await page.evaluate(async () => {
      const { request } = await import('/src/api/client.ts');
      const { useAuthStore } = await import('/src/stores/auth.ts');
      const auth = useAuthStore();
      const original = window.fetch;
      const me = JSON.parse(JSON.stringify(auth.me));
      let calls = 0;
      const credentials = [];
      try {
        window.fetch = async (path, options) => {
          if (path.endsWith('/auth/me')) {
            calls++;
            if (calls === 1) return Response.json({}, { status: 503 });
            if (calls === 2) return Response.json({}, { status: 502 });
            if (calls === 3) throw new TypeError('offline');
            return Response.json(me);
          }
          if (path === '/api/test') {
            credentials.push(options.credentials);
            return Response.json({});
          }
          return original(path, options);
        };
        await auth.refresh();
        await request('/api/test');
        // A second failure during navigation must not cancel the scheduled retry.
        const router = document.querySelector('#app').__vue_app__.config.globalProperties.$router;
        await router.push({ query: { retry: '1' } });
        const afterNavigation = calls;
        await new Promise(resolve => setTimeout(resolve, 1800));
        const afterRetry = [calls, auth.loaded, auth.isAuthenticated];
        await request('/api/test');
        await Promise.all(Array.from({ length: 10 }, () => auth.ensureLoaded()));
        await auth.ensureLoaded();
        return { afterNavigation, afterRetry, calls, credentials, restored: auth.isAuthenticated };
      } finally { window.fetch = original; }
    });
    assert.deepEqual(recovery, {
      afterNavigation: 2, afterRetry: [3, true, false], calls: 4, credentials: ['include', 'include'], restored: true,
    });
    console.log('PASS transient auth failure, automatic retry and single-flight recovery');

    const privateTitle = 'Private self-pick fixture';
    await page.route('**/api' + path + '/rooms/' + rooms[0].id, async route => {
      if (!await route.request().headerValue('cookie')) return route.continue();
      return route.fulfill({ json: { ...room, canEditSelfPick: false,
        mySelfPick: { artist: 'Private', title: privateTitle, version: 'Private', fixedMod: 'NM' } } });
    });
    await goto(path);
    await page.getByText(privateTitle, { exact: false }).waitFor();
    const authChecks = await page.evaluate(async () => {
      const { request } = await import('/src/api/client.ts');
      const { useAuthStore } = await import('/src/stores/auth.ts');
      const auth = useAuthStore();
      const original = window.fetch;
      let checks = 0;
      const oldUser = JSON.parse(JSON.stringify(auth.me));
      const delay = Promise.withResolvers();
      const contacted = Promise.withResolvers();
      try {
        window.fetch = async (path, options) => {
          if (path.endsWith('/auth/me')) {
            checks++;
            contacted.resolve();
            await delay.promise;
            return Response.json(oldUser);
          }
          if (path.endsWith('/auth/logout')) throw new TypeError('offline');
          if (path === '/api/test') return Response.json({ code: 'UNAUTHORIZED' }, { status: 401 });
          return original(path, options);
        };
        await Promise.allSettled(Array.from({ length: 10 }, () => request('/api/test')));
        const refresh = auth.refresh();
        await contacted.promise;
        const confirmed = await auth.logout();
        delay.resolve();
        await refresh;
        await auth.ensureLoaded();
        return [checks, confirmed, auth.isAuthenticated, auth.user];
      } finally { window.fetch = original; }
    });
    assert.deepEqual(authChecks, [1, false, false, null]);
    await page.getByText(privateTitle, { exact: false }).waitFor({ state: 'hidden' });
    await page.locator('.br__pool-head').first().waitFor();
    assert(!(await page.locator('body').innerText()).includes(privateTitle));
    console.log('PASS concurrent 401, failed logout and stale identity response');

    await page.clock.install({ time: new Date('2030-01-01T00:00:00+08:00') });
    for (const [id, tab, selector] of [
      [solo, 'registration', '.reg__form'],
      [tournaments.find(t => t.coachEnabled && t.format === 'TEAM_DRAFT').id, 'coaches', '.co__form'],
    ]) {
      const target = '/tournaments/' + id;
      const detail = await get(target);
      const day = tab === 'registration' ? '01' : '02';
      await page.clock.pauseAt(new Date('2030-01-' + day + 'T00:01:00+08:00'));
      await page.route('**/api' + target, route => route.fulfill({ json: {
        ...detail, status: 'REGISTRATION', registrationOpensAt: '2030-01-' + day + 'T00:02:00',
        registrationClosesAt: '2030-01-' + day + 'T00:03:00',
      } }));
      await goto(target + '/' + tab);
      assert.equal(await page.locator(selector).count(), 0);
      await page.clock.fastForward(60000);
      await page.locator(selector).waitFor({ state: 'attached' });
      await page.clock.fastForward(60000);
      assert.equal(await page.locator(selector).count(), 1);
      await page.clock.fastForward(1);
      await page.locator(selector).waitFor({ state: 'detached' });
      await page.clock.resume();
    }
    console.log('PASS player and coach registration opening and deadline');
    assert(!hasFailures(log), JSON.stringify(log));
  } finally {
    await context.close();
  }
}

(async () => {
  const browser = await chromium.launch({
    headless: true,
    executablePath: process.env.PW_EXECUTABLE || 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe',
  });
  try { await run(browser); } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });

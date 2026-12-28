// Interactive acceptance flows (Staff management, referee entry). Loaded by accept.cjs.
module.exports = ({ newSession, checkPage, step, devLogin, findTournamentId, BASE }) => {
  const suites = {};

  async function api(page, method, path, body, expectedStatus) {
    const res = await page.request.fetch(BASE + path, {
      method, data: body === undefined ? undefined : body,
      headers: body === undefined ? {} : { 'Content-Type': 'application/json' },
    });
    let json = null;
    try { json = await res.json(); } catch (e) {}
    if (expectedStatus == null ? !res.ok() : res.status() !== expectedStatus) {
      throw new Error(method + ' ' + path + ' -> ' + res.status());
    }
    return { status: res.status(), json };
  }

  async function visibleDialog(page, titleText) {
    const dialog = page.locator('.el-dialog').filter({ hasText: titleText }).last();
    await dialog.waitFor({ state: 'visible', timeout: 10000 });
    return dialog;
  }

  async function clickVisible(page, locator) {
    const count = await locator.count();
    for (let i = 0; i < count; i++) {
      const el = locator.nth(i);
      if (await el.isVisible() && await el.isEnabled()) {
        await el.click();
        return;
      }
    }
    throw new Error('no visible enabled element for ' + locator);
  }

  async function confirmBox(page) {
    const box = page.locator('.el-message-box');
    await box.waitFor({ state: 'visible', timeout: 10000 });
    await box.locator('.el-message-box__btns .el-button--primary').click();
    await box.waitFor({ state: 'hidden', timeout: 10000 });
  }

  /** Polls the API from Node (not the page) until the match reaches the wanted status. */
  async function waitForStatus(page, mid, status) {
    for (let i = 0; i < 40; i++) {
      const res = await api(page, 'GET', `/api/matches/${mid}`);
      if (res.json && res.json.status === status) return res.json;
      await page.waitForTimeout(250);
    }
    throw new Error('match ' + mid + ' never reached ' + status);
  }

  /** Picks the LIVE match with a pending review (desktop) or a ready SCHEDULED match (mobile). */
  async function pickMatch(page, tournamentId, preferLive) {
    const { json } = await api(page, 'GET', `/api/tournaments/${tournamentId}/matches`);
    const ready = (m) => m.entrant1 && m.entrant2;
    const live = json.find((m) => m.status === 'LIVE' && ready(m));
    const scheduled = json.find((m) => m.status === 'SCHEDULED' && ready(m));
    const chosen = preferLive ? (live || scheduled) : (scheduled || live);
    if (!chosen) throw new Error('no playable match left');
    return chosen;
  }

  suites.referee = async (browser, vp, theme, dir) => {
    const { context, page, log } = await newSession(browser, vp, theme);
    const results = [];
    const pages = [];
    try {
      await step(results, 'referee logs in via dev quick login UI', () => devLogin(page, 'DemoReferee'));
      const tid = await step(results, 'resolve tournament', () => findTournamentId(page, 'Winter Star Cup 2026'));
      const match = await step(results, 'pick a playable match', () => pickMatch(page, tid, vp === 'desktop'));
      const mid = match && match.id;
      await step(results, 'open referee workbench', async () => {
        await page.goto(`${BASE}/console/tournaments/${tid}/matches/${mid}`, { waitUntil: 'networkidle' });
        await page.getByText('对局与复核').first().waitFor({ timeout: 10000 });
        pages.push(await checkPage(page, `${vp}-${theme}-referee-before`, dir));
      });
      await step(results, 'start scheduled match from UI', async () => {
        const current = (await api(page, 'GET', `/api/matches/${mid}`)).json;
        if (current.status !== 'SCHEDULED') return;
        await clickVisible(page, page.getByRole('button', { name: '开始比赛' }));
        await confirmBox(page);
        await waitForStatus(page, mid, 'LIVE');
        await page.waitForLoadState('networkidle').catch(() => {});
      });
      await step(results, 'record a BAN through the B/P board', async () => {
        const slotSelect = page.locator('.ref-bp__form label.ref-field', { hasText: '槽位' }).locator('.el-select');
        await slotSelect.click();
        const option = page.locator('.el-select-dropdown__item:not(.is-disabled)').filter({ hasText: /NM|HD|HR|DT|FM/ });
        await option.first().waitFor({ state: 'visible', timeout: 10000 });
        await clickVisible(page, option);
        await clickVisible(page, page.locator('.ref-bp__form button[type="submit"]'));
        await page.locator('.ref-bp__step').first().waitFor({ timeout: 10000 });
      });
      await step(results, 'rule every pending game (disconnect → VOID)', async () => {
        for (let guard = 0; guard < 5; guard++) {
          const detail = (await api(page, 'GET', `/api/matches/${mid}`)).json;
          if (!detail.pendingReviewCount) return;
          await clickVisible(page, page.getByRole('button', { name: '裁定' }));
          const dialog = await visibleDialog(page, '复核');
          await dialog.locator('input[type="radio"][value="VOID"]').check({ force: true });
          const note = dialog.locator('textarea');
          if (await note.count()) await note.first().fill('验收：掉线局作废重赛');
          await dialog.getByRole('button', { name: '保存裁定' }).click();
          await dialog.waitFor({ state: 'hidden', timeout: 10000 });
          await page.waitForLoadState('networkidle').catch(() => {});
        }
        throw new Error('pending reviews did not clear');
      });
      await step(results, 'add games via dialog until side A reaches match point', async () => {
        for (let guard = 0; guard < 8; guard++) {
          const detail = (await api(page, 'GET', `/api/matches/${mid}`)).json;
          const needed = Math.floor(detail.bestOf / 2) + 1;
          if ((detail.entrant1Score || 0) >= needed) return;
          await clickVisible(page, page.getByRole('button', { name: '添加对局' }));
          const dialog = await visibleDialog(page, '手动添加对局');
          await dialog.getByRole('radio', { name: '谱面 ID' }).click();
          await dialog.locator('label.ref-field', { hasText: '谱面 ID' }).locator('input').fill(String(990000 + guard));
          const scores = dialog.locator('.el-input-number input');
          await scores.nth(0).fill('950000');
          await scores.nth(1).fill('720000');
          await scores.nth(1).press('Tab');
          await dialog.getByRole('button', { name: '添加对局' }).click();
          await dialog.waitFor({ state: 'hidden', timeout: 10000 });
          await page.waitForLoadState('networkidle').catch(() => {});
        }
        throw new Error('side A never reached match point');
      });
      await step(results, 'finalize from UI and verify advancement', async () => {
        pages.push(await checkPage(page, `${vp}-${theme}-referee-ready`, dir));
        await clickVisible(page, page.getByRole('button', { name: '结束比赛' }));
        await confirmBox(page);
        await waitForStatus(page, mid, 'COMPLETED');
        const done = (await api(page, 'GET', `/api/matches/${mid}`)).json;
        if (done.winnerEntrantId !== done.entrant1.entrantId) throw new Error('unexpected winner');
        const next = (await api(page, 'GET', `/api/matches/${done.nextMatchId}`)).json;
        const ids = [next.entrant1 && next.entrant1.entrantId, next.entrant2 && next.entrant2.entrantId];
        if (!ids.includes(done.winnerEntrantId)) throw new Error('winner not advanced');
        await page.waitForLoadState('networkidle').catch(() => {});
        pages.push(await checkPage(page, `${vp}-${theme}-referee-finished`, dir));
      });
      await step(results, 'public bracket reflects the result', async () => {
        await page.goto(`${BASE}/tournaments/${tid}/bracket`, { waitUntil: 'networkidle' });
        await page.getByText('淘汰赛对阵').first().waitFor({ timeout: 10000 });
      });
      await step(results, 'referee cannot open lifecycle-only staff pages', async () => {
        const res = await api(page, 'POST', `/api/tournaments/${tid}/status`, { status: 'COMPLETED' }, 403);
        if (res.status !== 403) throw new Error('expected 403, got ' + res.status);
      });
    } finally {
      await context.close();
    }
    return { results, pages, log };
  };


  async function logout(page) {
    await api(page, 'POST', '/api/auth/logout');
  }

  async function as(page, username) {
    await logout(page);
    await devLogin(page, username);
  }

  async function teamOf(page, tid, name) {
    const res = await api(page, 'GET', '/api/tournaments/' + tid + '/teams?all=true&size=50');
    if (res.status !== 200) throw new Error('team list ' + res.status);
    return res.json.items.find((t) => t.name === name);
  }

  async function poll(page, fn, label) {
    for (let i = 0; i < 40; i++) {
      if (await fn()) return;
      await page.waitForTimeout(250);
    }
    throw new Error('timed out waiting for ' + label);
  }

  suites.staff = async (browser, vp, theme, dir) => {
    const { context, page, log } = await newSession(browser, vp, theme);
    const results = [];
    const pages = [];
    const shot = async (label) => pages.push(await checkPage(page, vp + '-' + theme + '-' + label, dir));
    try {
      const solo = await step(results, 'resolve solo tournament', () => findTournamentId(page, 'Winter Star Cup 2026'));
      const teamT = await step(results, 'resolve team tournament', () => findTournamentId(page, 'Spring Team Clash'));

      if (vp === 'mobile') {
        // Read-only rendering pass over every console page and the player hub.
        await step(results, 'host logs in', () => as(page, 'DemoHost'));
        for (const [t, sub] of [[solo, 'overview'], [solo, 'registrations'], [solo, 'stages'], [solo, 'qualifiers'],
          [solo, 'bracket'], [solo, 'roles'], [solo, 'obs'], [teamT, 'teams']]) {
          await step(results, 'console ' + sub + ' (#' + t + ')', async () => {
            await page.goto(BASE + '/console/tournaments/' + t + '/' + sub, { waitUntil: 'networkidle' });
            await page.locator('main, #main, .console').first().waitFor({ timeout: 10000 });
            await shot('console-' + t + '-' + sub);
          });
        }
        await step(results, 'mappool editor page', async () => {
          const stages = (await api(page, 'GET', '/api/tournaments/' + solo + '/stages')).json;
          const q = stages.find((x) => x.type === 'QUALIFIERS');
          await page.goto(BASE + '/console/tournaments/' + solo + '/mappools/' + q.mappool.id, { waitUntil: 'networkidle' });
          await page.getByText('Paper Lanterns').first().waitFor({ timeout: 10000 });
          await shot('mappool-editor');
        });
        await step(results, 'qualifier score entry page', async () => {
          const sessions = (await api(page, 'GET', '/api/tournaments/' + solo + '/qualifier-sessions')).json;
          await page.goto(BASE + '/console/tournaments/' + solo + '/qualifiers/' + sessions[0].id, { waitUntil: 'networkidle' });
          await page.getByText('Qualifier Lobby A').first().waitFor({ timeout: 10000 });
          await shot('qualifier-session');
        });
        await step(results, 'player hub (/me)', async () => {
          await as(page, 'Kaito');
          await page.goto(BASE + '/me', { waitUntil: 'networkidle' });
          await page.getByText('PLAYER CARD').first().waitFor({ timeout: 10000 });
          const text = await page.evaluate(() => document.body.innerText);
          if (!text.includes('Kaito') || !text.includes('2007')) throw new Error('player card missing identity');
          await shot('player-hub');
        });
        await step(results, 'team hub as applicant', async () => {
          await page.goto(BASE + '/tournaments/' + teamT + '/teams', { waitUntil: 'networkidle' });
          await page.getByText('我的入队申请').first().waitFor({ timeout: 10000 });
          await shot('team-hub-applicant');
        });
        return { results, pages, log };
      }

      // ---------------- desktop: real write flows through the UI ----------------
      await step(results, 'invitee accepts invitation in team hub', async () => {
        await as(page, 'Yuki');
        await page.goto(BASE + '/tournaments/' + teamT + '/teams', { waitUntil: 'networkidle' });
        await clickVisible(page, page.getByRole('button', { name: '接受', exact: true }));
        await confirmBox(page);
        await poll(page, async () => {
          const mine = (await api(page, 'GET', '/api/tournaments/' + teamT + '/teams/mine')).json;
          return mine.team && mine.team.name === 'Nightfall';
        }, 'invitation accepted');
        await page.waitForLoadState('networkidle').catch(() => {});
        await shot('team-hub-member');
      });
      await step(results, 'player finds recruiting team, applies, then withdraws the request', async () => {
        await as(page, 'Nagi');
        await page.goto(BASE + '/tournaments/' + teamT + '/teams', { waitUntil: 'networkidle' });
        await page.getByText('招募中的队伍').first().waitFor({ timeout: 10000 });
        await clickVisible(page, page.locator('button.th__card', { hasText: 'Nightfall' }));
        const drawer = page.locator('.el-drawer').last();
        await drawer.waitFor({ state: 'visible', timeout: 10000 });
        const msg = drawer.locator('textarea');
        if (await msg.count()) await msg.first().fill('验收：周末可以打');
        await drawer.getByRole('button', { name: '发送申请' }).click();
        await poll(page, async () => {
          const mine = (await api(page, 'GET', '/api/tournaments/' + teamT + '/teams/mine')).json;
          return mine.joinRequests.some((r) => r.teamName === 'Nightfall' && r.status === 'PENDING');
        }, 'join request pending');
        await page.keyboard.press('Escape');
        await drawer.waitFor({ state: 'hidden', timeout: 10000 }).catch(() => {});
        await page.waitForLoadState('networkidle').catch(() => {});
        await clickVisible(page, page.getByRole('button', { name: '撤回', exact: true }));
        await confirmBox(page);
        await poll(page, async () => {
          const mine = (await api(page, 'GET', '/api/tournaments/' + teamT + '/teams/mine')).json;
          return mine.joinRequests.some((r) => r.teamName === 'Nightfall' && r.status === 'CANCELLED');
        }, 'join request cancelled');
        await shot('team-hub-applicant');
      });
      await step(results, 'captain submits team for review', async () => {
        await as(page, 'KuroHane');
        await page.goto(BASE + '/tournaments/' + teamT + '/teams', { waitUntil: 'networkidle' });
        await clickVisible(page, page.getByRole('button', { name: '提交审核', exact: true }));
        await confirmBox(page);
        await poll(page, async () => {
          const mine = (await api(page, 'GET', '/api/tournaments/' + teamT + '/teams/mine')).json;
          return mine.team && mine.team.status === 'PENDING';
        }, 'team pending');
        await shot('team-hub-captain');
      });
      await step(results, 'host approves the team in the console', async () => {
        await as(page, 'DemoHost');
        await page.goto(BASE + '/console/tournaments/' + teamT + '/teams', { waitUntil: 'networkidle' });
        const row = page.locator('article, li, .tv__row, .panel').filter({ hasText: 'Nightfall' }).filter({ has: page.getByRole('button', { name: '通过', exact: true }) });
        await clickVisible(page, row.getByRole('button', { name: '通过', exact: true }));
        const dialog = await visibleDialog(page, '通过审核');
        await dialog.getByRole('button', { name: '确认通过' }).click();
        await poll(page, async () => (await teamOf(page, teamT, 'Nightfall')).status === 'APPROVED', 'team approved');
        await page.waitForLoadState('networkidle').catch(() => {});
        await shot('console-team-approved');
        await page.goto(BASE + '/tournaments/' + teamT + '/roster', { waitUntil: 'networkidle' });
        await page.getByText('Nightfall').first().waitFor({ timeout: 10000 });
      });
      const created = await step(results, 'host creates a tournament from the lobby', async () => {
        await page.goto(BASE + '/', { waitUntil: 'networkidle' });
        await clickVisible(page, page.getByRole('button', { name: '创建赛事' }));
        const dialog = await visibleDialog(page, '创建赛事');
        await dialog.locator('.el-form-item', { hasText: '赛事名称' }).locator('input').fill('Acceptance Cup');
        await dialog.getByRole('button', { name: '创建赛事' }).click();
        await page.waitForURL(/\/tournaments\/\d+/, { timeout: 10000 });
        return Number(page.url().match(/\/tournaments\/(\d+)/)[1]);
      });
      await step(results, 'host opens registration via lifecycle panel', async () => {
        await page.goto(BASE + '/console/tournaments/' + created + '/overview', { waitUntil: 'networkidle' });
        await clickVisible(page, page.getByRole('button', { name: /变更为/ }));
        await confirmBox(page);
        await poll(page, async () => (await api(page, 'GET', '/api/tournaments/' + created)).json.status === 'REGISTRATION', 'registration open');
        await page.waitForLoadState('networkidle').catch(() => {});
        await shot('console-overview-registration');
      });
      await step(results, 'host grants REFEREE role', async () => {
        await page.goto(BASE + '/console/tournaments/' + created + '/roles', { waitUntil: 'networkidle' });
        await page.locator('input[placeholder="例如 2001"]').fill('1004');
        await page.locator('input[placeholder="osu! 用户名"]').fill('DemoReferee');
        await clickVisible(page, page.getByRole('button', { name: '添加', exact: true }));
        await poll(page, async () => (await api(page, 'GET', '/api/tournaments/' + created + '/staff')).json
          .some((r) => r.osuUserId === 1004 && r.role === 'REFEREE'), 'referee granted');
        await shot('console-roles');
      });
      await step(results, 'host adds a qualifier stage and a manual mappool slot', async () => {
        await page.goto(BASE + '/console/tournaments/' + created + '/stages', { waitUntil: 'networkidle' });
        await clickVisible(page, page.getByRole('button', { name: '添加赛段' }));
        const dialog = await visibleDialog(page, '添加赛段');
        await dialog.locator('.el-form-item', { hasText: '赛段类型' }).locator('.el-select').click();
        const qOption = page.locator('.el-select-dropdown__item:visible', { hasText: 'QUALIFIERS' });
        await qOption.first().waitFor({ state: 'visible', timeout: 10000 });
        await qOption.first().click();
        await dialog.locator('.el-form-item', { hasText: '名称' }).locator('input').fill('Qualifiers');
        await dialog.getByRole('button', { name: '创建赛段' }).click();
        let stage = null;
        await poll(page, async () => {
          stage = (await api(page, 'GET', '/api/tournaments/' + created + '/stages')).json.find((x) => x.type === 'QUALIFIERS');
          return !!stage;
        }, 'stage created');
        await page.goto(BASE + '/console/tournaments/' + created + '/mappools/' + stage.mappool.id, { waitUntil: 'networkidle' });
        await clickVisible(page, page.getByRole('button', { name: /添加/ }));
        const slot = await visibleDialog(page, '添加槽位');
        await slot.locator('label', { hasText: '谱面 ID' }).locator('input').first().fill('4242001');
        await slot.locator('label', { hasText: '艺术家' }).locator('input').fill('Acceptance Artist');
        await slot.locator('label', { hasText: '标题' }).locator('input').fill('Acceptance Song');
        await slot.locator('label', { hasText: '难度名' }).locator('input').fill('Insane');
        await slot.getByRole('button', { name: /^添加 / }).click();
        await poll(page, async () => (await api(page, 'GET', '/api/mappools/' + stage.mappool.id)).json.slots.length === 1, 'slot saved');
        await page.waitForLoadState('networkidle').catch(() => {});
        await shot('mappool-editor-slot');
      });
      await step(results, 'player submits solo registration', async () => {
        await as(page, 'Sora');
        await page.goto(BASE + '/tournaments/' + created + '/registration', { waitUntil: 'networkidle' });
        const rank = page.locator('.el-form-item', { hasText: '全球排名' }).locator('input');
        await rank.fill('6730');
        await rank.press('Tab');
        await clickVisible(page, page.getByRole('button', { name: '提交报名' }));
        await poll(page, async () => {
          const r = (await api(page, 'GET', '/api/tournaments/' + created + '/registrations/me')).json;
          return r.registration && r.registration.status === 'PENDING';
        }, 'registration pending');
        await page.waitForLoadState('networkidle').catch(() => {});
        await shot('registration-pending');
      });
      await step(results, 'host approves the registration; roster updates', async () => {
        await as(page, 'DemoHost');
        await page.goto(BASE + '/console/tournaments/' + created + '/registrations', { waitUntil: 'networkidle' });
        await clickVisible(page, page.getByRole('button', { name: '通过', exact: true }));
        const dialog = await visibleDialog(page, '通过审核');
        await dialog.getByRole('button', { name: '确认通过' }).click();
        await poll(page, async () => (await api(page, 'GET', '/api/tournaments/' + created + '/roster')).json.entrants.length === 1, 'roster updated');
        await shot('console-registrations');
        await page.goto(BASE + '/tournaments/' + created + '/roster', { waitUntil: 'networkidle' });
        await page.getByText('Sora').first().waitFor({ timeout: 10000 });
      });
      await step(results, 'non-staff player is refused by the console', async () => {
        await as(page, 'Mikan');
        await page.goto(BASE + '/console/tournaments/' + created + '/overview', { waitUntil: 'networkidle' });
        await page.getByText(/403|没有|无权|权限/).first().waitFor({ timeout: 10000 });
        const res = await api(page, 'POST', '/api/tournaments/' + created + '/status', { status: 'QUALIFIERS' }, 403);
        if (res.status !== 403) throw new Error('expected 403, got ' + res.status);
      });
    } finally {
      await context.close();
    }
    return { results, pages, log };
  };

  return suites;
};

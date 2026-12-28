// Tourney Manager browser acceptance (playwright-core driving a locally installed Chrome/Edge).
// Usage: node accept.cjs <baseUrl> <outDir> [suite...]   suites: public staff referee (default: all)
// Requires the backend running with --spring.profiles.active=dev on a freshly seeded database:
// the referee and staff suites change data (start/finish matches, approve teams, create a tournament).
// Env: PW_EXECUTABLE=<path to chrome.exe / msedge.exe> (defaults to the standard Chrome install path).
// Each suite runs at desktop (1440x900) and mobile (375x812, touch) in light and/or dark theme and records:
//   console errors/warnings, uncaught page errors, failed requests, /api responses >= 400, horizontal overflow.
const path = require('path');
const fs = require('fs');
const { chromium } = require('playwright-core');

const BASE = process.argv[2] || 'http://127.0.0.1:5173';
const OUT = process.argv[3] || path.join(__dirname, 'out');
const SUITES = process.argv.slice(4).length ? process.argv.slice(4) : ['public', 'staff', 'referee'];
const CHROME = process.env.PW_EXECUTABLE || (process.platform === 'win32'
  ? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
  : '/usr/bin/google-chrome');

const VIEWPORTS = {
  desktop: { viewport: { width: 1440, height: 900 } },
  mobile: { viewport: { width: 375, height: 812 }, isMobile: true, hasTouch: true, deviceScaleFactor: 2 },
};

const report = { base: BASE, suites: {}, problems: [] };
let stepFailures = 0;

function slug(s) {
  return s.replace(/[^a-z0-9]+/gi, '-').replace(/^-|-$/g, '').toLowerCase();
}

function observeRequests(page, log) {
  page.on('requestfailed', req => {
    const reason = req.failure()?.errorText || '';
    if (/ERR_ABORTED/.test(reason)) return;
    const path = new URL(req.url()).pathname;
    if (path.startsWith('/api/') || ['script', 'document', 'stylesheet', 'xhr', 'fetch'].includes(req.resourceType())) {
      log.failedRequests.push([req.method(), path, reason].join(' '));
    }
  });
  // Record synchronously. A response body can still be pending when the page closes.
  page.on('response', res => {
    const path = new URL(res.url()).pathname;
    if (path.startsWith('/api/') && res.status() >= 400) {
      log.apiErrors.push([res.request().method(), path, '->', res.status()].join(' '));
    }
  });
}

function hasFailures(log) {
  return !!(log.pageErrors.length || log.failedRequests.length || log.apiErrors.length
    || log.console.some(c => c.startsWith('[error]') || c.includes('[app] unhandled component error') || c.includes('Failed to resolve component')));
}

async function newSession(browser, vpName, theme) {
  const context = await browser.newContext({
    ...VIEWPORTS[vpName], locale: 'zh-CN', timezoneId: 'Asia/Shanghai', colorScheme: theme,
  });
  // Force the app theme deterministically (the app persists its choice in localStorage 'tm-theme').
  await context.addInitScript((t) => { try { localStorage.setItem('tm-theme', t); } catch (e) {} }, theme);
  const page = await context.newPage();
  const log = { console: [], pageErrors: [], failedRequests: [], apiErrors: [] };
  page.on('console', (msg) => {
    if (msg.type() === 'error' || msg.type() === 'warning') {
      log.console.push(`[${msg.type()}] ${msg.text()}`.slice(0, 400));
    }
  });
  page.on('pageerror', (err) => log.pageErrors.push(String(err && err.stack || err).slice(0, 600)));
  observeRequests(page, log);
  return { context, page, log };
}

async function checkPage(page, label, dir) {
  await page.waitForLoadState('networkidle', { timeout: 15000 }).catch(() => {});
  await page.waitForTimeout(400);
  const overflow = await page.evaluate(() => {
    const doc = document.documentElement;
    return doc.scrollWidth - doc.clientWidth;
  });
  const text = await page.evaluate(() => document.body.innerText);
  const bad = [];
  if (overflow > 2) bad.push(`horizontal overflow ${overflow}px`);
  for (const token of ['undefined', 'NaN', '[object Object]']) {
    if (new RegExp(`(^|[^A-Za-z])${token.replace(/[[\]]/g, '\\$&')}([^A-Za-z]|$)`).test(text)) bad.push(`renders "${token}"`);
  }
  const file = path.join(dir, slug(label) + '.png');
  await page.screenshot({ path: file, fullPage: true });
  return { label, url: page.url().replace(BASE, ''), overflow, issues: bad, screenshot: file };
}

async function step(results, label, fn) {
  try {
    const value = await fn();
    results.push({ step: label, ok: true });
    return value;
  } catch (err) {
    stepFailures++;
    results.push({ step: label, ok: false, error: String(err && err.message || err).split('\n')[0] });
    return null;
  }
}

async function devLogin(page, username) {
  // Logs in through the real UI: open /login and click the demo account button.
  await page.goto(BASE + '/login', { waitUntil: 'networkidle' });
  const button = page.locator('button.acct', { hasText: username });
  await button.first().waitFor({ state: 'visible', timeout: 10000 });
  await button.first().click();
  await page.waitForURL((u) => !u.pathname.startsWith('/login'), { timeout: 10000 });
  await page.waitForLoadState('networkidle').catch(() => {});
}

async function checkedGet(page, url) {
  const response = await page.request.get(url);
  if (!response.ok()) throw new Error('GET ' + url + ' -> ' + response.status());
  return response;
}

async function findTournamentId(page, name) {
  const res = await checkedGet(page, BASE + '/api/tournaments?size=50');
  const json = await res.json();
  const t = json.items.find((x) => x.name === name);
  if (!t) throw new Error('tournament not found: ' + name);
  return t.id;
}

// ---------------------------------------------------------------- suites

const suites = {};

suites.public = async (browser, vp, theme, dir) => {
  const { context, page, log } = await newSession(browser, vp, theme);
  const results = [];
  const pages = [];
  try {
    await step(results, 'lobby lists demo tournaments', async () => {
      await page.goto(BASE + '/', { waitUntil: 'networkidle' });
      await page.getByText('Winter Star Cup 2026').first().waitFor({ timeout: 10000 });
      await page.getByText('Spring Team Clash').first().waitFor({ timeout: 10000 });
      pages.push(await checkPage(page, `${vp}-${theme}-lobby`, dir));
    });
    const soloId = await step(results, 'resolve solo tournament id', () => findTournamentId(page, 'Winter Star Cup 2026'));
    const teamId = await step(results, 'resolve team tournament id', () => findTournamentId(page, 'Spring Team Clash'));
    for (const tab of ['overview', 'roster', 'mappools', 'standings', 'bracket']) {
      await step(results, `solo tournament tab ${tab}`, async () => {
        await page.goto(`${BASE}/tournaments/${soloId}/${tab}`, { waitUntil: 'networkidle' });
        await page.getByText('Winter Star Cup 2026').first().waitFor({ timeout: 10000 });
        pages.push(await checkPage(page, `${vp}-${theme}-solo-${tab}`, dir));
      });
    }
    await step(results, 'roster shows approved players', async () => {
      await page.goto(`${BASE}/tournaments/${soloId}/roster`, { waitUntil: 'networkidle' });
      await page.getByText('AoiSora').first().waitFor({ timeout: 10000 });
    });
    await step(results, 'published qualifier mappool visible', async () => {
      await page.goto(`${BASE}/tournaments/${soloId}/mappools`, { waitUntil: 'networkidle' });
      await page.getByText('Paper Lanterns').first().waitFor({ timeout: 10000 });
    });
    await step(results, 'standings show seeded players', async () => {
      await page.goto(`${BASE}/tournaments/${soloId}/standings`, { waitUntil: 'networkidle' });
      await page.getByText('AoiSora').first().waitFor({ timeout: 10000 });
    });
    const matchId = await step(results, 'bracket renders and links to a match', async () => {
      const res = await checkedGet(page, `${BASE}/api/tournaments/${soloId}/matches`);
      const matches = await res.json();
      const done = matches.find((m) => m.status === 'COMPLETED' && !m.slot1Bye && !m.slot2Bye);
      if (!done) throw new Error('no completed match');
      return done.id;
    });
    await step(results, 'public match detail', async () => {
      await page.goto(`${BASE}/tournaments/${soloId}/matches/${matchId}`, { waitUntil: 'networkidle' });
      await page.getByText(/Morning Static|Amber Relay|NM1/).first().waitFor({ timeout: 10000 });
      pages.push(await checkPage(page, `${vp}-${theme}-match-detail`, dir));
    });
    for (const tab of ['overview', 'teams', 'roster']) {
      await step(results, `team tournament tab ${tab}`, async () => {
        await page.goto(`${BASE}/tournaments/${teamId}/${tab}`, { waitUntil: 'networkidle' });
        await page.getByText('Spring Team Clash').first().waitFor({ timeout: 10000 });
        pages.push(await checkPage(page, `${vp}-${theme}-team-${tab}`, dir));
      });
    }
    await step(results, 'team roster shows approved teams only', async () => {
      // State-independent: every approved team is listed, and no recruiting (DRAFT) team leaks in.
      const approved = (await (await checkedGet(page, `${BASE}/api/tournaments/${teamId}/teams?size=50`)).json()).items;
      const recruiting = (await (await checkedGet(page, `${BASE}/api/tournaments/${teamId}/teams?recruiting=true&size=50`)).json()).items;
      if (!approved.length) throw new Error('no approved teams in demo data');
      await page.goto(`${BASE}/tournaments/${teamId}/roster`, { waitUntil: 'networkidle' });
      await page.getByText(approved[0].name).first().waitFor({ timeout: 10000 });
      const text = await page.evaluate(() => document.body.innerText);
      for (const t of approved) if (!text.includes(t.name)) throw new Error('approved team missing: ' + t.name);
      for (const t of recruiting) if (text.includes(t.name)) throw new Error('draft team leaked into public roster: ' + t.name);
    });
    await step(results, 'login page shows dev accounts', async () => {
      await page.goto(BASE + '/login', { waitUntil: 'networkidle' });
      await page.locator('button.acct').first().waitFor({ timeout: 10000 });
      pages.push(await checkPage(page, `${vp}-${theme}-login`, dir));
    });
    await step(results, 'OBS overlay renders live match', async () => {
      await page.goto(`${BASE}/obs/${soloId}?bg=1`, { waitUntil: 'networkidle' });
      await page.waitForTimeout(1500);
      await page.getByText(/Winter Star Cup 2026/i).first().waitFor({ timeout: 10000 });
      pages.push(await checkPage(page, `${vp}-${theme}-obs`, dir));
    });
    await step(results, 'unknown route shows 404 page', async () => {
      await page.goto(`${BASE}/definitely/not/here`, { waitUntil: 'networkidle' });
      await page.getByText(/404|不存在|找不到/).first().waitFor({ timeout: 10000 });
    });
    await step(results, 'console requires login', async () => {
      await page.goto(`${BASE}/console/tournaments/${soloId}/overview`, { waitUntil: 'networkidle' });
      await page.waitForURL(/\/login/, { timeout: 10000 });
    });
    await step(results, 'theme toggle switches theme', async () => {
      await page.goto(BASE + '/', { waitUntil: 'networkidle' });
      const before = await page.evaluate(() => document.documentElement.classList.contains('dark'));
      const toggle = page.getByRole('button', { name: /主题|theme|深色|浅色|切换/i }).first();
      await toggle.click();
      // Some toggles open a menu; pick the opposite mode when offered.
      const option = page.getByRole('menuitem', { name: before ? /浅色|light/i : /深色|dark/i }).first();
      if (await option.count()) await option.click();
      await page.waitForTimeout(300);
      const after = await page.evaluate(() => document.documentElement.classList.contains('dark'));
      if (before === after) throw new Error('theme did not change');
    });
  } finally {
    await context.close();
  }
  return { results, pages, log };
};

module.exports = { observeRequests, hasFailures, suites, newSession, checkPage, step, devLogin, findTournamentId, BASE };

// ---------------------------------------------------------------- runner
if (require.main === module) {
  (async () => {
    // Optional extra suites (staff, referee) live next to this file.
    const extra = path.join(__dirname, 'flows.cjs');
    if (fs.existsSync(extra)) Object.assign(suites, require(extra)(module.exports));
    fs.mkdirSync(OUT, { recursive: true });
    const browser = await chromium.launch({ executablePath: CHROME, headless: true, args: ['--no-sandbox'] });
    try {
      for (const name of SUITES) {
        if (!suites[name]) throw new Error('Unknown suite ' + name);
        for (const vp of ['desktop', 'mobile']) {
          for (const theme of (name === 'public' ? ['light', 'dark'] : [vp === 'desktop' ? 'light' : 'dark'])) {
            const dir = path.join(OUT, name);
            fs.mkdirSync(dir, { recursive: true });
            const key = `${name}/${vp}/${theme}`;
            const run = await suites[name](browser, vp, theme, dir);
            report.suites[key] = run;
            const failed = run.results.filter((r) => !r.ok);
            const pageIssues = run.pages.flatMap((p) => p.issues.map((i) => `${p.label}: ${i}`));
            console.log(`\n== ${key}: ${run.results.length - failed.length}/${run.results.length} steps ok`);
            failed.forEach((f) => console.log(`   FAIL ${f.step}: ${f.error}`));
            pageIssues.forEach((i) => console.log(`   PAGE ${i}`));
            run.log.console.forEach((c) => console.log(`   CONSOLE ${c}`));
            run.log.pageErrors.forEach((c) => console.log(`   PAGEERROR ${c}`));
            run.log.failedRequests.forEach((c) => console.log(`   REQFAIL ${c}`));
            run.log.apiErrors.forEach((c) => console.log(`   API ${c}`));
            if (failed.length || pageIssues.length || hasFailures(run.log)) {
              report.problems.push(key);
            }
          }
        }
      }
    } finally {
      await browser.close();
    }
    fs.writeFileSync(path.join(OUT, 'report.json'), JSON.stringify(report, null, 2));
    console.log(`\nSUMMARY: ${report.problems.length === 0 && stepFailures === 0 ? 'ALL CLEAN' : 'PROBLEMS in ' + report.problems.join(', ')}`);
    process.exit(report.problems.length === 0 && stepFailures === 0 ? 0 : 1);
  })().catch((e) => { console.error(e); process.exit(2); });
}

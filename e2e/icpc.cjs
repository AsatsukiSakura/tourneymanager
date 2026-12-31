// Read-only against the seeded ICPC demo. Run with the same preview URL as audit.cjs.
const assert = require('node:assert/strict');
const { chromium } = require('playwright-core');
const { BASE, devLogin, findTournamentId, newSession } = require('./accept.cjs');

async function run(browser) {
  const { page, context, log } = await newSession(browser, 'desktop', 'light');
  page.setDefaultTimeout(10000);
  try {
    await devLogin(page, 'DemoHost');
    const id = await findTournamentId(page, 'ICPC osu! 3h Marathon 2026');
    const api = '/api/tournaments/' + id + '/icpc';
    const get = async suffix => {
      const response = await page.request.get(BASE + api + suffix);
      assert.equal(response.status(), 200);
      return response.json();
    };
    const preview = await get('/reset-preview');
    const publicData = await get('/console?includeFrozen=false');
    assert(publicData.attempts[0].masked && publicData.attempts[0].score === null);
    assert.equal(publicData.attempts.length, preview.count);
    assert(preview.count > 0);
    let resets = 0;
    await page.route('**' + api + '/reset', route => { resets++; return route.abort(); });
    const url = BASE + '/console/tournaments/' + id + '/icpc';
    await page.goto(url);
    const first = page.locator('.at__score:visible').first();
    await first.waitFor();
    assert.match(await first.innerText(), /492,000/);
    await page.getByRole('button', { name: '重置比赛', exact: true }).click();
    const dialog = page.locator('.el-message-box');
    await dialog.getByText('全部 ' + preview.count + ' 条', { exact: false }).waitFor();
    await dialog.getByRole('button', { name: '取消' }).click();
    await dialog.waitFor({ state: 'hidden' });
    assert.equal(resets, 0);
    console.log('PASS reset uses the database count and cancel sends no write');
    const release = Promise.withResolvers();
    let fail = true;
    await page.route('**' + api + '/console?includeFrozen=false', async route => {
      if (!fail) return route.continue();
      await release.promise;
      fail = false;
      await route.fulfill({ status: 503, json: { code: 'UNAVAILABLE' } });
    });
    const request = page.waitForRequest('**' + api + '/console?includeFrozen=false');
    await page.locator('.lc__truth-row .el-switch').click();
    await request;
    assert.equal(await page.locator('.at__score').count(), 0);
    release.resolve();
    await page.locator('.sj .err').waitFor();
    assert.equal(await page.locator('.at__score').count(), 0);
    assert.equal(await page.getByRole('button', { name: '重置比赛', exact: true }).count(), 0);
    await page.locator('.sj .err button').click();
    await first.locator('.at__masked').waitFor();
    assert.doesNotMatch(await first.innerText(), /492,000/);
    assert.equal(log.pageErrors.length, 0, JSON.stringify(log));
    assert.equal(log.apiErrors.length, 1);
    assert.match(log.apiErrors[0], /icpc\/console -> 503$/);
    console.log('PASS no jury score during a delayed preview, 503 or retry');
  } finally { await context.close(); }
}

(async () => {
  const browser = await chromium.launch({ headless: true,
    executablePath: process.env.PW_EXECUTABLE || (process.platform === 'win32'
      ? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe' : '/usr/bin/google-chrome') });
  try { await run(browser); } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });

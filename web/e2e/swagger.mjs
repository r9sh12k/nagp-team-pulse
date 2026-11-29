// Swagger UI on the local gateway (http://localhost:5173/swagger/): renders under the app's CSP, lists every spec,
// and "Try it out" works with the signed-in browser session (GET) and the CSRF header (write).
import { chromium } from 'playwright-core';
import { APP, PASSWORD, SHOTS, check, summary } from './lib.mjs';

const CHROME = process.env.CHROME_PATH ?? 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const browser = await chromium.launch({ executablePath: CHROME, headless: true });
const page = await (await browser.newContext({ viewport: { width: 1400, height: 900 } })).newPage();
const cspErrors = [];
page.on('console', (m) => /Content Security Policy|Refused to/.test(m.text()) && cspErrors.push(m.text()));
page.on('pageerror', (e) => cspErrors.push(String(e)));
const openOp = async (op) => {
	if (!(await op.getAttribute('class')).includes('is-open')) await op.locator('.opblock-summary').first().click();
	await op.getByRole('button', { name: 'Try it out' }).waitFor({ timeout: 10000 });
};

// 1. Signed out: the UI and the specs load, nothing is blocked by the CSP
await page.goto(APP + '/swagger/');
await page.locator('.opblock').first().waitFor({ timeout: 20000 });
check('swagger: Identity spec renders operations', (await page.locator('.opblock').count()) > 15);
check('swagger: title shows the TeamPulse spec', await page.getByText('TeamPulse Identity API').first().isVisible());
const options = await page.locator('select#select option, .download-url-wrapper select option').allTextContents();
check('swagger: all seven specs in the dropdown', options.length === 7, options.join(', '));

// 2. Sign in to the app in the same browser, then "Try it out" a GET
await page.goto(APP + '/');
await page.waitForURL('**/auth/login**');
await page.fill('input[name=email]', 'admin@teampulse.local');
await page.fill('input[name=password]', PASSWORD);
await page.getByRole('button', { name: 'Sign in' }).click();
await page.waitForURL((u) => !u.pathname.startsWith('/auth/'), { timeout: 30000 });

await page.goto(APP + '/swagger/#/Me/me');
const op = page.locator('#operations-Me-me');
await op.waitFor({ timeout: 20000 });
await openOp(op);
await op.getByRole('button', { name: 'Try it out' }).click();
await op.getByRole('button', { name: 'Execute' }).click();
const status = op.locator('.live-responses-table tbody td.response-col_status').first();
await status.waitFor({ timeout: 15000 });
check('swagger: GET /api/v1/me with the session → 200', (await status.textContent()).trim().startsWith('200'),
	(await status.textContent()).trim());
check('swagger: response is the admin profile',
	(await op.locator('.live-responses-table').textContent()).includes('admin@teampulse.local'));

// 3. A write: the request interceptor adds X-XSRF-TOKEN (without it the BFF answers 403)
await page.goto(APP + '/swagger/?urls.primaryName=Notification#/Inbox/markAllRead');
const write = page.locator('#operations-Inbox-markAllRead');
await write.waitFor({ timeout: 20000 });
await openOp(write);
await write.getByRole('button', { name: 'Try it out' }).click();
await write.getByRole('button', { name: 'Execute' }).click();
const wstatus = write.locator('.live-responses-table tbody td.response-col_status').first();
await wstatus.waitFor({ timeout: 15000 });
const code = (await wstatus.textContent()).trim();
check('swagger: POST with the CSRF header is accepted (2xx)', /^2\d\d/.test(code), code);
await page.screenshot({ path: SHOTS + 'swagger.png', fullPage: false });

check('swagger: no CSP violations or page errors', cspErrors.length === 0, cspErrors.slice(0, 3).join(' | '));
await browser.close();
summary();

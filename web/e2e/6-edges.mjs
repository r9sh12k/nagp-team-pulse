// Phase 6 — resilience and edge cases: outage + recovery, session expiry, foreign ids, unknown routes, mobile.
import { readFileSync } from 'node:fs';
import { execSync } from 'node:child_process';
import { api, attempt, check, close, launch, login, settle, shot, summary, APP } from './lib.mjs';

const state = JSON.parse(readFileSync(new URL('./.state.json', import.meta.url)));
const { sfx, people, challengeId } = state;
const by = (id) => people.find((p) => p.id === id);
// DOCKER: how to reach the docker CLI of the stack, e.g. "wsl -d Ubuntu -e docker" on Windows
// the insight-service container of the local stack (deployment/local/docker-compose.yml)
const INSIGHT = process.env.TP_INSIGHT_CONTAINER ?? 'teampulse-local-insight-1';
const docker = (cmd) => execSync(`${process.env.DOCKER ?? 'docker'} ${cmd}`, { encoding: 'utf8', timeout: 180000 });
const allow404 = [/^404 GET \/api\/v1\/challenges\/[^/]+\/progress\/me/, /^404 GET \/api\/v1\/insights\/team-goals/];
await launch();

// Someone else's habit id (privacy P1)
const a2 = await login(by('atlas2'));
const foreignHabit = (await api(a2, 'GET', '/api/v1/habits?limit=1')).json.items[0].id;
await a2.context().close();

const page = await login(by('atlas1'));
page.allow.push(...allow404, /^404 GET \/api\/v1\/habits\//, /^50[23] GET \/api\/v1\/(me\/insights|insights)/);

await attempt('privacy: another person’s habit by URL → Not found', async () => {
	await page.goto(APP + `/habits/${foreignHabit}`);
	await settle(page, 1200);
	check('privacy: foreign habit shows "Not found" (404, no existence leak)', await page.getByText('Not found').first().isVisible());
});
await attempt('unknown route → error page', async () => {
	await page.goto(APP + '/does-not-exist');
	await settle(page);
	check('unknown route shows "This page doesn’t exist"', await page.getByText('This page doesn’t exist').isVisible());
});

await attempt('outage: insight-service down', async () => {
	docker(`stop ${INSIGHT}`);
	await page.goto(APP + '/analytics');
	await settle(page, 9000); // BFF retries GETs, circuit breaker → 503 Problem Details
	const err = await page.locator('[role=alert]').allInnerTexts();
	check('outage: analytics shows a service-unavailable message', err.some((e) => /unavailable|Couldn’t load/i.test(e)), err);
	await shot(page, '6-outage-analytics');
	await page.goto(APP + '/');
	await settle(page, 2500);
	check('outage: Today still renders habits (other services unaffected)', await page.locator('.pc').first().isVisible());
	docker(`start ${INSIGHT}`);
	let up = false;
	for (let i = 0; i < 40 && !up; i++) {
		await new Promise((r) => setTimeout(r, 3000));
		up = /healthy/.test(docker(`ps --filter name=${INSIGHT} --format "{{.Status}}"`)) && !/starting/.test(docker(`ps --filter name=${INSIGHT} --format "{{.Status}}"`));
	}
	await page.goto(APP + '/analytics');
	let recovered = false;
	for (let i = 0; i < 10 && !recovered; i++) {
		await settle(page, 2000);
		const retry = page.getByRole('button', { name: 'Retry' });
		if (await retry.count()) await retry.first().click();
		recovered = (await page.locator('.chart svg').count()) > 0;
	}
	check('outage: recovers after the service is back (Retry)', recovered);
});

await attempt('session expiry mid-use', async () => {
	await page.goto(APP + '/habits');
	await settle(page);
	await page.context().clearCookies();
	page.allow.push(/^401 /);
	await page.getByRole('button', { name: 'Status' }).click();
	await page.getByRole('option', { name: 'Paused' }).click();
	await page.waitForTimeout(1500);
	check('session expiry: "Session expired" dialog', await page.getByRole('heading', { name: 'Session expired' }).isVisible());
	await shot(page, '6-session-expired');
	await page.getByRole('button', { name: 'Sign in' }).click();
	await page.waitForURL('**/auth/login**', { timeout: 20000 });
	check('session expiry: Sign in returns to the login page', await page.locator('input[name=password]').isVisible());
});
await page.context().close();

// Re-check of the UI fixes
await attempt('fix: alias change shows on the board without a reload', async () => {
	const p = await login(by('atlas6'));
	p.allow.push(...allow404);
	await p.goto(APP + `/challenges/${challengeId}`);
	await settle(p, 1200);
	await p.getByRole('radio', { name: 'People' }).click();
	await p.getByRole('button', { name: 'Visibility' }).click();
	await p.getByRole('switch', { name: /people leaderboard/ }).click();
	await p.fill('#j-alias', `Sixth ${sfx}`);
	await p.getByRole('button', { name: 'Save', exact: true }).click();
	await p.locator('.lb tbody tr', { hasText: `Sixth ${sfx}` }).waitFor({ timeout: 8000 });
	check('fix: alias change shows on the board without a reload', true);
	await p.context().close();
});
await attempt('fix: offboarded filter', async () => {
	const p = await login(state.admin);
	await p.goto(APP + '/admin/people?status=LEAVER');
	await settle(p, 1500);
	check('fix: offboarded filter lists the leaver', await p.locator('tbody tr', { hasText: by('beacon2').name }).isVisible());
	await p.context().close();
});

await attempt('mobile: menu navigation', async () => {
	const p = await login(by('atlas1'), { viewport: { width: 390, height: 844 } });
	p.allow.push(...allow404);
	await p.getByRole('button', { name: 'Open menu' }).click();
	await p.locator('aside nav a', { hasText: 'Challenges' }).click();
	await p.waitForURL('**/challenges');
	await p.waitForTimeout(600);
	const box = await p.locator('aside.sidebar').boundingBox();
	check('mobile: navigating closes the drawer', !box || box.x + box.width <= 1, JSON.stringify(box));
	await settle(p);
	await shot(p, '6-mobile-challenges');
	await p.goto(APP + `/challenges/${challengeId}`);
	await settle(p, 1500);
	const overflow = await p.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
	check('mobile: challenge page has no horizontal overflow', overflow <= 1, overflow);
	await shot(p, '6-mobile-challenge');
	for (const r of ['/', '/habits', '/team', '/analytics', '/activity', '/notifications', '/profile']) {
		await p.goto(APP + r);
		await settle(p, 900);
		const o = await p.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
		if (o > 1) check(`mobile: ${r} has no horizontal overflow`, false, o);
	}
	check('mobile: core pages checked for overflow', true);
	await p.context().close();
});

summary();
await close();

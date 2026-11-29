// UI edge cases through the browser. Needs the local stack and .state.json from a full E2E run.
import { readFileSync } from 'node:fs';
import { api, attempt, check, close, launch, login, settle, shot, summary, toast, APP } from './lib.mjs';

const st = JSON.parse(readFileSync(new URL('./.state.json', import.meta.url)));
const by = (id) => st.people.find((p) => p.id === id);
const allow404 = [/^404 GET \/api\/v1\/challenges\/[^/]+\/progress\/me/, /^404 GET \/api\/v1\/insights\/team-goals/];
const overflow = (page) => page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
await launch();

const p = await login(by('atlas1'));
p.allow.push(...allow404);

// --- Long, unbroken, HTML-looking names: no layout overflow, no markup injection --------------------
const long = 'Supercalifragilistic'.repeat(5); // 100 chars, no spaces
await attempt('long names', async () => {
	for (const name of [long, '<img src=x onerror=alert(1)> <b>bold</b>']) {
		await p.goto(APP + '/habits?new=1');
		await p.fill('#hf-name', name);
		await p.selectOption('#hf-type', 'STEPS');
		await p.fill('#hf-target', '10');
		await p.getByRole('button', { name: 'Create habit' }).click();
		await toast(p, /Habit created/);
	}
	await settle(p, 1200);
	check('XSS: HTML in a habit name is shown as text', await p.getByText('<img src=x onerror=alert(1)> <b>bold</b>').first().isVisible());
	check('XSS: no <img> injected', (await p.locator('a.habit img').count()) === 0);
	for (const [w, h] of [[1440, 900], [390, 844]]) {
		await p.setViewportSize({ width: w, height: h });
		for (const r of ['/', '/habits']) {
			await p.goto(APP + r);
			await settle(p, 1000);
			const o = await overflow(p);
			check(`long name: ${r} @${w}px no horizontal overflow`, o <= 1, o);
		}
		const id = (await api(p, 'GET', `/api/v1/habits?q=Supercali&limit=1`)).json.items[0].id;
		await p.goto(APP + `/habits/${id}`);
		await settle(p, 1000);
		const o = await overflow(p);
		check(`long name: habit detail @${w}px no horizontal overflow`, o <= 1, o);
		if (w === 390) await shot(p, 'ui-long-name-mobile');
	}
	await p.setViewportSize({ width: 1440, height: 900 });
});

// --- Fuzzed URLs never end on an error screen -------------------------------------------------------
for (const url of [
	'/habits?status=BOGUS&from=2026-99-99&to=yesterday&activityType=NOPE&q=a',
	'/activity?from=2030-01-01&to=2020-01-01',
	'/activity?from=2019-01-01',
	'/analytics?granularity=day&from=2020-01-01',
	'/analytics?granularity=century&activityType=NOPE',
	'/challenges?status=WHATEVER&from=nope',
	'/notifications?filter=%3Cscript%3E'
]) {
	await attempt(`url fuzz ${url}`, async () => {
		await p.goto(APP + url);
		await settle(p, 1500);
		const alerts = await p.locator('[role=alert]').allInnerTexts();
		check(`url fuzz: ${url} renders without an error`, alerts.length === 0, alerts);
	});
}

// --- Log dialog ----------------------------------------------------------------------------------------
await attempt('log dialog: empty and future time', async () => {
	await p.goto(APP + '/');
	await p.getByRole('button', { name: /Log activity/ }).first().click();
	await p.waitForTimeout(900);
	check('log dialog: no "Something else" option', (await p.locator('#la-habit option', { hasText: 'Something else' }).count()) === 0);
	await p.fill('#la-qty', '5');
	await p.fill('#la-when', '');
	await p.getByRole('button', { name: 'Log', exact: true }).last().click();
	check('log dialog: empty time → message', await p.getByText('Enter when it happened').isVisible());
	const future = new Date(Date.now() + 3 * 3600_000 - new Date().getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
	await p.fill('#la-when', future);
	await p.getByRole('button', { name: 'Log', exact: true }).last().click();
	check('log dialog: future time → message', await p.getByText('That’s in the future').isVisible());
	await p.keyboard.press('Escape');
});
await attempt('log dialog: double Enter logs once', async () => {
	const before = (await api(p, 'GET', '/api/v1/me/activities?limit=100')).json.items.length;
	await p.getByRole('button', { name: /Log activity/ }).first().click();
	await p.waitForTimeout(900);
	await p.fill('#la-qty', '7');
	await p.locator('#la-qty').press('Enter');
	await p.locator('#la-qty').press('Enter').catch(() => {});
	await p.waitForTimeout(2500);
	const after = (await api(p, 'GET', '/api/v1/me/activities?limit=100')).json.items.length;
	check('log dialog: double Enter creates exactly one entry', after - before === 1, after - before);
});
await attempt('undo for a backdated entry logged just now', async () => {
	await p.getByRole('button', { name: /Log activity/ }).first().click();
	await p.waitForTimeout(900);
	await p.fill('#la-qty', '11');
	const past = new Date(Date.now() - 30 * 3600_000 - new Date().getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
	await p.fill('#la-when', past);
	await p.getByRole('button', { name: 'Log', exact: true }).last().click();
	await toast(p, /Logged 11/);
	await p.goto(APP + '/activity');
	await settle(p, 1500);
	const row = p.locator('li', { hasText: '11 steps' }).first();
	check('undo: offered for an entry that happened 30 h ago but was logged now', await row.getByRole('button', { name: 'Undo' }).isVisible());
	await row.getByRole('button', { name: 'Undo' }).click();
	await toast(p, /Entry removed/);
});

// --- Profile: equal quiet hours ---------------------------------------------------------------------
await attempt('quiet hours equal', async () => {
	await p.goto(APP + '/profile');
	await settle(p, 1200);
	const sw = p.getByRole('switch', { name: 'Quiet hours' });
	if ((await sw.getAttribute('aria-checked')) !== 'true') await sw.click();
	await p.fill('#q-start', '21:00');
	await p.fill('#q-end', '21:00');
	await p.getByRole('button', { name: 'Save', exact: true }).click();
	check('quiet hours: equal times blocked inline', await p.getByText('Start and end must differ').isVisible());
});
await p.context().close();

// --- Alias taken → inline ------------------------------------------------------------------------------
await attempt('alias taken', async () => {
	const q = await login(by('atlas4'));
	q.allow.push(...allow404, /^409 PATCH \/api\/v1\/challenges/);
	await q.goto(APP + `/challenges/${st.challengeId}`);
	await settle(q, 1500);
	await q.getByRole('button', { name: 'Visibility' }).click();
	const sw = q.getByRole('switch', { name: /people leaderboard/ });
	if ((await sw.getAttribute('aria-checked')) !== 'true') await sw.click();
	await q.fill('#j-alias', '');
	await q.getByRole('button', { name: 'Save', exact: true }).click();
	check('alias: required when opting in (inline)', await q.getByText('Choose an alias').isVisible());
	await q.fill('#j-alias', 'runner ATLAS3'); // different case of someone else's alias
	await q.getByRole('button', { name: 'Save', exact: true }).click();
	await q.waitForTimeout(1500);
	check('alias: taken (case-insensitive) shown under the field', await q.locator('dialog[open] .error', { hasText: /taken/ }).isVisible());
	await shot(q, 'ui-alias-taken');
	await q.context().close();
});

// --- Manager: no Edit on a live challenge; no past start -------------------------------------------
await attempt('manager edge cases', async () => {
	const m = await login(by('mark'));
	m.allow.push(...allow404);
	await m.goto(APP + `/challenges/${st.challengeId}`);
	await settle(m, 1500);
	check('challenge: no Edit on a live challenge', (await m.getByRole('button', { name: 'Edit' }).count()) === 0);
	await m.goto(APP + '/challenges/new');
	await settle(m);
	const yesterday = new Date(Date.now() - 2 * 86_400_000).toISOString().slice(0, 10);
	await m.fill('#cf-start', yesterday);
	await m.getByRole('button', { name: 'Save draft' }).click();
	check('challenge form: past start blocked inline', await m.getByText('Can’t start in the past').isVisible());
	await m.context().close();
});

// --- Someone with no habits opens the log dialog ------------------------------------------------------
await attempt('no habits', async () => {
	const w = await login(by('wendy'));
	await w.getByRole('button', { name: /Log activity/ }).first().click();
	await w.waitForTimeout(1200);
	check('log dialog: no habits → "Start with a habit"', await w.getByText('Start with a habit').isVisible());
	await shot(w, 'ui-log-no-habits');
	await w.context().close();
});

summary();
await close();

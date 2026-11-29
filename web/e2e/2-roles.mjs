// Phase 2 — role holders through the UI: wellness admin (catalog, badges), manager (challenge), team lead (team goal).
import { readFileSync, writeFileSync } from 'node:fs';
import { api, attempt, check, close, launch, login, navLabels, selectByText, settle, shot, summary, toast, APP } from './lib.mjs';

const state = JSON.parse(readFileSync(new URL('./.state.json', import.meta.url)));
const { sfx, names, ids, people } = state;
const by = (id) => people.find((p) => p.id === id);
await launch();

// --- Wendy: WELLNESS_ADMIN @ org -----------------------------------------------------------------------
if (!state.wendyDone) {
	const page = await login(by('wendy'));
	check('wendy: first login links the provisioned employee', await page.locator('nav').isVisible());
	const nav = await navLabels(page);
	check('wendy: nav shows Catalog + Badges, hides Organization/People/Access', nav.includes('Activity catalog') && nav.includes('Badges') && !nav.includes('Organization') && !nav.includes('Access'), nav);

	await page.goto(APP + '/admin/catalog');
	await settle(page);
	const code = `YOGA_${sfx}`;
	await attempt('catalog: add a private activity type', async () => {
		await page.getByRole('button', { name: 'Add activity' }).click();
		await page.fill('#at-name', `Yoga ${sfx}`);
		await page.fill('#at-code', code.toLowerCase()); // UI upper-cases
		await page.fill('#at-unit', 'minutes');
		await page.fill('#at-ev', '90');
		await page.fill('#at-day', '180');
		await page.getByRole('switch', { name: 'Private only' }).click();
		await page.getByRole('button', { name: 'Save', exact: true }).click();
		await toast(page, /Activity added/);
		await settle(page);
		const row = await page.locator('tbody tr', { hasText: `Yoga ${sfx}` }).innerText();
		check('catalog: new type listed upper-cased and private', row.includes(code) && /Private only/.test(row), row);
	});
	await attempt('catalog: validation (per-day < per-entry)', async () => {
		await page.getByRole('button', { name: 'Add activity' }).click();
		await page.fill('#at-name', 'Bad');
		await page.fill('#at-code', 'BAD_X');
		await page.fill('#at-unit', 'MIN');
		await page.fill('#at-ev', '100');
		await page.fill('#at-day', '10');
		await page.getByRole('button', { name: 'Save', exact: true }).click();
		check('catalog: shows per-day validation', await page.locator('dialog[open] .error', { hasText: 'per-entry' }).isVisible());
		await page.keyboard.press('Escape');
	});
	await shot(page, '2-catalog');
	state.privateType = code;
	state.wendyDone = true;
	writeFileSync(new URL('./.state.json', import.meta.url), JSON.stringify(state, null, 2));

	await page.goto(APP + '/admin/badges');
	await settle(page);
	await attempt('badges: create + publish', async () => {
		await page.getByRole('button', { name: 'New badge' }).click();
		await page.fill('#b-name', `Step starter ${sfx}`);
		await page.fill('#b-code', `STEP_START_${sfx}`);
		await page.selectOption('#b-rule', 'TOTAL_QUANTITY');
		await page.fill('#b-th', '1000');
		await page.selectOption('#b-act', 'STEPS');
		await page.getByRole('button', { name: 'Save', exact: true }).click();
		await toast(page, /Saved/);
		await settle(page);
		check('badges: card shows rule summary', await page.locator('.badge', { hasText: `Step starter ${sfx}` }).isVisible());
		await page.getByRole('button', { name: 'Publish rules' }).click();
		await page.getByRole('button', { name: 'Publish', exact: true }).click();
		await toast(page, /Version \d+ live/);
	});
	await shot(page, '2-badges');

	await page.goto(APP + '/analytics?tab=team');
	await settle(page);
	check('wendy: analytics offers Team tab', (await page.getByRole('radio', { name: 'Team' }).count()) === 1);
	const typeOpts = await page.locator('select[aria-label=Activity] option').allInnerTexts();
	check('wendy: team analytics excludes private types', !typeOpts.some((t) => t.includes(`Yoga ${sfx}`)), typeOpts);
	await page.context().close();
}

// --- Mark: MANAGER @ BU — challenge lifecycle ----------------------------------------------------------
{
	const page = await login(by('mark'));
	const nav = await navLabels(page);
	check('mark: no admin section', !nav.some((n) => ['Organization', 'People', 'Activity catalog'].includes(n)), nav);
	await page.goto(APP + '/challenges');
	await settle(page);
	check('mark: can create challenges', await page.getByRole('link', { name: 'New challenge' }).first().isVisible());
	await page.goto(APP + '/challenges/new');
	await settle(page);
	const scopeOpts = await page.locator('#cf-scope option:not([disabled])').allInnerTexts();
	check('challenge form: scope limited to manager subtree', scopeOpts.length > 0 && scopeOpts.every((o) => o.includes(sfx)), scopeOpts);
	const chipNames = await page.locator('.chips .chip').allInnerTexts();
	check('challenge form: private types not offered', !chipNames.some((c) => c.includes(`Yoga ${sfx}`)), chipNames);

	await attempt('challenge: validation on empty submit', async () => {
		await page.getByRole('button', { name: 'Save draft' }).click();
		const errs = await page.locator('.cf .error').allInnerTexts();
		check('challenge: shows required-field errors', errs.length >= 2, errs);
	});
	const today = new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
	const end = new Date(Date.now() + 14 * 864e5).toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
	await attempt('challenge: create draft', async () => {
		await page.fill('#cf-name', `Step-up ${sfx}`);
		await page.fill('#cf-desc', 'Two weeks, most steps per person wins.');
		await selectByText(page, '#cf-scope', names.bu);
		await page.selectOption('#cf-level', 'PROJECT');
		await page.locator('.chips').getByRole('button', { name: 'Steps', exact: true }).click();
		await page.fill('#cf-goal', '20000');
		await page.fill('#cf-start', today);
		await page.fill('#cf-end', end);
		await page.getByRole('button', { name: 'Save draft' }).click();
		await page.waitForURL(/\/challenges\/[0-9a-f-]{36}$/, { timeout: 15000 });
		await settle(page);
		check('challenge: draft created and opened', (await page.locator('h1').innerText()).includes(`Step-up ${sfx}`));
		check('challenge: shows Draft status', await page.locator('.pill', { hasText: 'Draft' }).isVisible());
	});
	state.challengeId = page.url().split('/').pop();
	await attempt('challenge: edit draft', async () => {
		await page.getByRole('button', { name: 'Edit' }).click();
		await page.fill('#cf-desc', 'Two weeks. Most steps per person wins.');
		await page.getByRole('button', { name: 'Save changes' }).click();
		await toast(page, /Challenge updated/);
		check('challenge: edit saved', await page.getByText('Two weeks. Most steps').isVisible());
	});
	await attempt('challenge: publish', async () => {
		await page.getByRole('button', { name: 'Publish' }).click();
		await toast(page, /Published/);
		await settle(page);
		const status = await page.locator('.ph .pill').first().innerText();
		check('challenge: live after publishing (starts today)', /Live|Upcoming/.test(status), status);
		state.challengeStatus = status;
	});
	await shot(page, '2-challenge-manager');
	await page.goto(APP + '/challenges?view=managed');
	await settle(page);
	check('challenges: "Managed by me" lists it', await page.locator('a.ch', { hasText: `Step-up ${sfx}` }).isVisible());
	await page.context().close();
}

// --- Tara: TEAM_LEAD @ Atlas — team goal --------------------------------------------------------------
{
	const page = await login(by('tara'));
	await page.goto(APP + '/team');
	await settle(page);
	await attempt('team goal: create for Atlas', async () => {
		await page.getByRole('button', { name: 'New team goal' }).first().click();
		const opts = await page.locator('#tg-node option:not([disabled])').allInnerTexts();
		check('team goal: team lead can only target own project', opts.length === 1 && opts[0].includes(names.atlas), opts);
		await selectByText(page, '#tg-node', names.atlas);
		await page.fill('#tg-name', `Atlas 50k ${sfx}`);
		await page.selectOption('#tg-type', 'STEPS');
		await page.fill('#tg-target', '50000');
		await page.selectOption('#tg-period', 'WEEKLY');
		await page.getByRole('button', { name: 'Create', exact: true }).click();
		await toast(page, /Team goal created/);
		await settle(page);
		check('team goal: listed', await page.locator('.goal', { hasText: `Atlas 50k ${sfx}` }).isVisible());
	});
	const goals = await api(page, 'GET', '/api/v1/team-goals?limit=100');
	state.teamGoalId = goals.json?.items?.find((g) => g.name === `Atlas 50k ${sfx}`)?.id;
	check('team goal: id resolved', !!state.teamGoalId);
	await page.goto(APP + '/challenges/new');
	await settle(page);
	const scopeOpts = await page.locator('#cf-scope option:not([disabled])').allInnerTexts();
	check('tara: challenge scope = own project only', scopeOpts.length === 1 && scopeOpts[0].includes(names.atlas), scopeOpts);
	await page.context().close();
}

writeFileSync(new URL('./.state.json', import.meta.url), JSON.stringify(state, null, 2));
summary();
await close();

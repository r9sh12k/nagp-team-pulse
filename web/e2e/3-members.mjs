// Phase 3 — eight employees through the UI: habit, join challenge (some opt in), join team goal, log activity.
import { readFileSync, writeFileSync } from 'node:fs';
import { api, attempt, check, close, launch, login, navLabels, settle, shot, summary, toast, APP } from './lib.mjs';

const state = JSON.parse(readFileSync(new URL('./.state.json', import.meta.url)));
const { sfx, names, people, challengeId, teamGoalId } = state;
const members = people.filter((p) => /^(atlas|beacon)\d$/.test(p.id));
await launch();

let i = 0;
for (const m of members) {
	i++;
	const steps = 1500 * i;
	m.steps = steps;
	const page = await login(m);
	page.allow.push(/^404 GET \/api\/v1\/challenges\/[^/]+\/progress\/me/, /^404 GET \/api\/v1\/insights\/team-goals/);
	if (i === 1) {
		const nav = await navLabels(page);
		check(`${m.id}: plain employee nav (no admin)`, !nav.some((n) => /Organization|People|Access|catalog|Badges|Audit/.test(n)), nav);
		await shot(page, '3-member-today-first');
	}

	await attempt(`${m.id}: create habit`, async () => {
		await page.goto(APP + '/habits?new=1');
		await page.fill('#hf-name', 'Daily walk');
		await page.selectOption('#hf-type', 'STEPS');
		await page.fill('#hf-target', '8000');
		await page.getByRole('button', { name: 'Create habit' }).click();
		await toast(page, /Habit created/);
	});

	await attempt(`${m.id}: join challenge`, async () => {
		await page.goto(APP + `/challenges/${challengeId}`);
		await settle(page, 1200);
		await page.getByRole('button', { name: 'Join challenge' }).click();
		if (i % 2 === 1) {
			await page.getByRole('switch', { name: /people leaderboard/ }).click();
			await page.fill('#j-alias', `Runner ${m.id}`);
			m.alias = `Runner ${m.id}`;
		}
		await page.getByRole('button', { name: 'Join', exact: true }).click();
		await toast(page, /You’re in/);
		await settle(page, 1200);
		check(`${m.id}: shows "Your contribution" after joining`, await page.getByText('Your contribution').isVisible());
	});

	if (m.id.startsWith('atlas')) {
		await attempt(`${m.id}: join team goal + log for it`, async () => {
			await page.goto(APP + '/team');
			await settle(page);
			const card = page.locator('.goal', { hasText: `Atlas 50k ${sfx}` });
			await card.getByRole('button', { name: 'Join' }).click();
			await toast(page, /Joined/);
			await settle(page);
			await card.getByRole('button', { name: 'Log' }).click();
			await page.fill('#la-qty', String(steps));
			await page.getByRole('button', { name: 'Log', exact: true }).last().click();
			await toast(page, /Logged/);
		});
	} else {
		await attempt(`${m.id}: log from top bar`, async () => {
			await page.getByRole('button', { name: /Log activity/ }).first().click();
			await page.waitForTimeout(800);
			await page.fill('#la-qty', String(steps));
			await page.getByRole('button', { name: 'Log', exact: true }).last().click();
			await toast(page, /Logged/);
		});
	}

	if (i === 1) {
		await attempt('log dialog: per-entry bound enforced in the UI', async () => {
			await page.getByRole('button', { name: /Log activity/ }).first().click();
			await page.waitForTimeout(800);
			await page.fill('#la-qty', '9999999');
			const err = await page.locator('dialog[open] .error').innerText();
			check('log dialog: per-entry bound message', /Max/.test(err), err);
			check('log dialog: Log disabled over bound', await page.getByRole('button', { name: 'Log', exact: true }).last().isDisabled());
			await page.keyboard.press('Escape');
		});
		await attempt('privacy: admin URL guarded for employees', async () => {
			await page.goto(APP + '/admin/people');
			await settle(page);
			check('privacy: /admin/people shows guard', await page.getByText('isn’t available to you').isVisible());
		});
		await attempt('privacy: no team analytics for employees', async () => {
			await page.goto(APP + '/analytics?tab=team');
			await settle(page);
			check('privacy: no Team tab', (await page.getByRole('radio', { name: 'Team' }).count()) === 0);
		});
		await attempt('privacy: cannot create challenges', async () => {
			await page.goto(APP + '/challenges/new');
			await settle(page);
			check('privacy: /challenges/new shows only-leads message', await page.getByText(/Only team leads/).isVisible());
		});
		await attempt('privacy: direct API to another node insights is 404', async () => {
			const r = await api(page, 'GET', `/api/v1/insights/nodes/${state.ids.atlas}/trends`);
			check('privacy: node trends for a plain employee → 404', r.status === 404, r.status);
			page.allow.push(/^404 GET \/api\/v1\/insights\/nodes/);
		});
	}
	await page.context().close();
}

// Someone outside the scope: Mark (homed at the BU) — can he join a PROJECT-level challenge?
{
	const mark = people.find((p) => p.id === 'mark');
	const page = await login(mark);
	page.allow.push(/^(400|403|409|422) POST \/api\/v1\/challenges\/[^/]+\/enrollments/, /^404 GET \/api\/v1\/challenges\/[^/]+\/progress\/me/);
	await page.goto(APP + `/challenges/${challengeId}`);
	await settle(page, 1200);
	const joinBtn = page.getByRole('button', { name: 'Join challenge' });
	if (await joinBtn.count()) {
		await joinBtn.click();
		await page.getByRole('button', { name: 'Join', exact: true }).click();
		await page.waitForTimeout(2000);
		const t = await page.locator('.toast').allInnerTexts();
		state.markJoin = t;
		check('mark (homed at BU) joining a project-team challenge gets a clear message', t.length > 0, t);
		await shot(page, '3-mark-join');
	}
	await page.context().close();
}

writeFileSync(new URL('./.state.json', import.meta.url), JSON.stringify(state, null, 2));
summary();
await close();

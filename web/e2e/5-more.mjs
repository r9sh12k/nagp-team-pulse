// Phase 5 — fixes verified end to end, plus remaining flows: notifications/email, If-Match conflicts,
// preferences, leaving, offboarding, sign-out.
import { readFileSync, writeFileSync } from 'node:fs';
import { api, attempt, check, close, launch, login, selectByText, settle, shot, summary, toast, APP } from './lib.mjs';

const state = JSON.parse(readFileSync(new URL('./.state.json', import.meta.url)));
const { sfx, names, ids, people, challengeId, teamGoalId } = state;
const by = (id) => people.find((p) => p.id === id);
const allow404 = [/^404 GET \/api\/v1\/challenges\/[^/]+\/progress\/me/, /^404 GET \/api\/v1\/insights\/team-goals/];
const today = new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
const end = new Date(Date.now() + 7 * 864e5).toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
async function eventually(fn, ms = 60000) {
	const stop = Date.now() + ms;
	let last;
	while (Date.now() < stop) {
		last = await fn();
		if (last) return last;
		await new Promise((r) => setTimeout(r, 2500));
	}
	return last;
}
await launch();

// --- Manager: second challenge (fresh ChallengePublished event) + not-eligible hint -----------------
{
	const page = await login(by('mark'));
	page.allow.push(...allow404);
	await page.goto(APP + `/challenges/${challengeId}`);
	await settle(page, 1500);
	check('fix: manager homed at BU sees no Join button on a project-team challenge', (await page.getByRole('button', { name: 'Join challenge' }).count()) === 0);
	check('fix: shows who it is open to', await page.getByText('Open to members of project teams').isVisible());
	check('fix: goal per person shown', await page.getByText('Goal 20,000 per person').isVisible());
	await shot(page, '5-challenge-not-eligible');

	await page.goto(APP + '/challenges/new');
	await settle(page);
	await page.fill('#cf-name', `Water week ${sfx}`);
	await selectByText(page, '#cf-scope', names.bu);
	await page.selectOption('#cf-level', 'PROJECT');
	await page.locator('.chips').getByRole('button', { name: 'Water', exact: true }).click();
	await page.fill('#cf-start', today);
	await page.fill('#cf-end', end);
	await page.getByRole('button', { name: 'Save draft' }).click();
	await page.waitForURL(/\/challenges\/[0-9a-f-]{36}$/);
	state.challenge2 = page.url().split('/').pop();
	await settle(page);
	await page.getByRole('button', { name: 'Publish' }).click();
	await toast(page, /Published/);
	await attempt('challenge: cancel a live challenge via confirm', async () => {
		await page.getByRole('button', { name: 'Cancel', exact: true }).first().click();
		await page.getByRole('button', { name: 'Cancel challenge' }).click();
		await toast(page, /cancelled/);
		await settle(page);
		check('challenge: status Cancelled and no lifecycle buttons left', (await page.locator('.ph .pill').first().innerText()) === 'Cancelled' && (await page.getByRole('button', { name: 'Publish' }).count()) === 0);
	});
	await page.context().close();
}

// --- Member: notifications now arrive (fix), email to Mailpit, preferences, conflicts, leaving -------
{
	const m = by('atlas2');
	const page = await login(m);
	page.allow.push(...allow404);
	const inbox = await eventually(async () => {
		const r = await api(page, 'GET', '/api/v1/me/notifications');
		return (r.json?.items ?? []).some((n) => n.type === 'CHALLENGE_PUBLISHED') ? r.json : null;
	}, 90000);
	check('fix: CHALLENGE_PUBLISHED notification reaches the inbox', !!inbox, JSON.stringify(inbox)?.slice(0, 200));
	const mail = await eventually(async () => {
		const r = await page.request.get(`http://localhost:8025/api/v1/search?query=${encodeURIComponent('to:' + m.email)}`).catch(() => null);
		const j = r && r.ok() ? await r.json() : null;
		return j?.messages?.length ? j.messages : null;
	}, 90000);
	check('fix: matching email delivered (Mailpit)', !!mail, mail ? mail[0].Subject : 'none');
	await page.goto(APP + '/');
	await settle(page, 1500);
	check('UI bell shows unread count', /unread/.test((await page.locator('a.bell').getAttribute('aria-label')) ?? ''));
	await page.goto(APP + '/notifications');
	await settle(page);
	await shot(page, '5-notifications');

	await attempt('preferences: save and reload', async () => {
		await page.goto(APP + '/profile');
		await settle(page);
		const quietBefore = (await page.getByRole('switch', { name: 'Quiet hours' }).getAttribute('aria-checked')) === 'true';
		await page.getByRole('switch', { name: 'Quiet hours' }).click();
		await page.getByRole('switch', { name: 'Badges' }).click();
		await page.getByRole('button', { name: 'Save', exact: true }).click();
		await toast(page, /Preferences saved/);
		await page.reload();
		await settle(page, 1200);
		check('preferences: quiet-hours toggle persisted', (await page.getByRole('switch', { name: 'Quiet hours' }).getAttribute('aria-checked')) === String(!quietBefore));
		check('preferences: badge email opt-out persisted', (await page.getByRole('switch', { name: 'Badges' }).getAttribute('aria-checked')) === 'false');
		await shot(page, '5-profile');
	});

	await attempt('habit: concurrent edit gets a clear 412 message', async () => {
		const habit = (await api(page, 'GET', '/api/v1/habits?limit=1')).json.items[0];
		await page.goto(APP + `/habits/${habit.id}`);
		await settle(page);
		// someone else (another tab) changes it first
		const other = await page.evaluate(async ({ h }) => {
			const xsrf = decodeURIComponent(document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='))?.split('=')[1] ?? '');
			const r = await fetch(`/api/v1/habits/${h.id}`, { method: 'PATCH', headers: { 'Content-Type': 'application/json', 'If-Match': `"${h.version}"`, 'X-XSRF-TOKEN': xsrf }, body: JSON.stringify({ name: 'Walk (other tab)', targetValue: h.targetValue, period: h.period }) });
			return r.status;
		}, { h: habit });
		check('habit: other-tab PATCH with If-Match succeeds', other === 200, other);
		page.allow.push(/^412 PATCH \/api\/v1\/habits/);
		await page.getByRole('button', { name: 'Edit' }).click();
		await page.fill('#hf-name', 'Walk (this tab)');
		await page.getByRole('button', { name: 'Save', exact: true }).click();
		await page.waitForTimeout(1500);
		const t = await page.locator('.toast').allInnerTexts();
		check('habit: stale edit refused with a refresh hint', t.some((x) => /changed|refresh|modified|version/i.test(x)), t);
		await page.keyboard.press('Escape');
		await page.reload();
		await settle(page);
		check('habit: other tab’s change shown after refresh', (await page.locator('h1').innerText()).includes('other tab'));
		await page.getByRole('button', { name: 'Edit' }).click();
		await page.fill('#hf-name', 'Walk (this tab)');
		await page.getByRole('button', { name: 'Save', exact: true }).click();
		await toast(page, /Habit updated/);
		await page.getByRole('button', { name: 'Pause' }).click();
		await toast(page, /paused/);
		check('habit: pause shows Paused pill', await page.locator('.ph .pill', { hasText: 'Paused' }).isVisible());
		await page.getByRole('button', { name: 'Resume' }).click();
		await toast(page, /resumed/);
	});

	await attempt('challenge: visibility change + leave', async () => {
		await page.goto(APP + `/challenges/${challengeId}`);
		await settle(page, 1200);
		await page.getByRole('button', { name: 'Visibility' }).click();
		await page.getByRole('switch', { name: /people leaderboard/ }).click();
		await page.fill('#j-alias', `Late joiner ${sfx}`);
		await page.getByRole('button', { name: 'Save', exact: true }).click();
		await toast(page, /Visibility updated/);
		await page.getByRole('radio', { name: 'People' }).click();
		const seen = await page.locator('.lb tbody tr', { hasText: `Late joiner ${sfx}` }).waitFor({ timeout: 8000 }).then(() => true, () => false);
		check('challenge: opted-in alias appears on people board (no reload)', seen);
		await page.getByRole('button', { name: 'Leave' }).click();
		await page.getByRole('button', { name: 'Leave', exact: true }).last().click();
		await toast(page, /left the challenge/);
		await settle(page, 1200);
		check('challenge: Join offered again after leaving', await page.getByRole('button', { name: 'Join challenge' }).isVisible());
	});

	await attempt('team goal: leave via confirm', async () => {
		await page.goto(APP + '/team');
		await settle(page);
		const card = page.locator('.goal', { hasText: `Atlas 50k ${sfx}` });
		await card.getByRole('button', { name: 'Leave' }).click();
		await page.getByRole('button', { name: 'Leave', exact: true }).last().click();
		await toast(page, /left the goal/);
		await settle(page);
		check('team goal: Join offered again', await card.getByRole('button', { name: 'Join' }).isVisible());
	});

	await attempt('analytics: week granularity + table view', async () => {
		await page.goto(APP + '/analytics?granularity=week');
		await settle(page, 1500);
		await page.getByRole('button', { name: 'Show table' }).click();
		const rows = await page.locator('table.table tbody tr').allInnerTexts();
		check('analytics: weekly table rows labelled "Week N"', rows.length > 3 && rows.every((r) => /Week \d+/.test(r)), rows.slice(0, 3));
	});

	await attempt('sign out', async () => {
		await page.locator('header.topbar .menu .trigger').click();
		await page.getByRole('menuitem', { name: 'Sign out' }).click();
		await page.waitForURL('**/auth/login**', { timeout: 20000 });
		await page.locator('input[name=email]').waitFor({ timeout: 20000 });
		check('sign out returns to the login page', true);
		await page.goto(APP + '/favicon.svg'); // any page on the app's origin (the login page is identity's)
		const me = await page.evaluate(async () => (await fetch('/bff/me')).status);
		check('sign out: session is gone (/bff/me → 401)', me === 401, me);
	});
	await page.context().close();
}

// --- Admin: audit readable, own grant not revocable (UI + API), offboarding ---------------------------
{
	const page = await login(state.admin);
	await page.goto(APP + '/admin/audit');
	await settle(page, 2500);
	const rows = await page.locator('tbody tr').allInnerTexts();
	check('fix: audit rows name people, not id prefixes', rows.some((r) => r.includes(by('tara').name)) && rows.some((r) => r.includes('TeamPulse Admin')), rows.slice(0, 3));
	check('fix: role grants read "Team lead for … at …"', rows.some((r) => /Team lead for Tara Lead/.test(r) && r.includes(names.atlas)), rows.find((r) => /Team lead/.test(r)));
	await shot(page, '5-audit');

	await page.goto(APP + '/admin/access');
	await settle(page, 1500);
	const own = page.locator('tbody tr', { hasText: 'TeamPulse Admin' });
	check('fix: no Revoke on your own grant', (await own.getByRole('button', { name: 'Revoke' }).count()) === 0);
	const mine = (await api(page, 'GET', `/api/v1/role-assignments?employeeId=${(await api(page, 'GET', '/bff/me')).json.profile.id}`)).json.items[0];
	page.allow.push(/^403 DELETE \/api\/v1\/role-assignments/);
	const self = await api(page, 'DELETE', `/api/v1/role-assignments/${mine.id}`);
	check('fix: API refuses self-revoke (403)', self.status === 403, `${self.status} ${JSON.stringify(self.json)}`);

	await attempt('access: revoke someone else’s grant', async () => {
		const tara = page.locator('tbody tr', { hasText: by('tara').name });
		await tara.getByRole('button', { name: 'Revoke' }).click();
		await page.getByRole('button', { name: 'Revoke', exact: true }).last().click();
		await toast(page, /revoked/);
		await settle(page);
		check('access: revoked grant leaves the list', (await page.locator('tbody tr', { hasText: by('tara').name }).count()) === 0);
		await page.getByLabel('Include revoked').check();
		await settle(page);
		check('access: shown again with "Include revoked"', await page.locator('tbody tr', { hasText: by('tara').name }).isVisible());
	});

	await attempt('people: offboard via sheet', async () => {
		await page.goto(APP + '/admin/people?q=' + encodeURIComponent(by('beacon2').email));
		await settle(page, 1200);
		await page.locator('tbody tr').first().click();
		await page.getByRole('button', { name: 'Offboard' }).click();
		await page.getByRole('button', { name: 'Offboard', exact: true }).last().click();
		await toast(page, /Offboarded/);
		await page.keyboard.press('Escape');
		await page.goto(APP + '/admin/people?status=LEAVER');
		await settle(page, 1200);
		check('people: offboarded list shows them', await page.locator('tbody tr', { hasText: by('beacon2').name }).isVisible());
	});
	await page.context().close();
}

// --- Tara after revoke: team-lead powers gone at next token refresh / login ---------------------------
{
	const page = await login(by('tara'));
	await page.goto(APP + '/team');
	await settle(page);
	check('revoked team lead: no "New team goal"', (await page.getByRole('button', { name: 'New team goal' }).count()) === 0);
	await page.context().close();
}

// --- Offboarded person cannot sign in -----------------------------------------------------------------
await attempt('offboarded login rejected', async () => {
	const b2 = by('beacon2');
	const page = await login(b2).catch((e) => ({ failed: e }));
	if (page.failed) {
		check('offboarded login rejected on the login page (same message as a wrong password)', page.failed.message === 'invalid', page.failed.message);
		return;
	}
	const signedIn = await page.locator('aside nav').count();
	check('offboarded login rejected (no app shell)', signedIn === 0, page.url());
	await shot(page, '5-offboarded-login');
	state.offboardedUrl = page.url();
	await page.context().close();
});

writeFileSync(new URL('./.state.json', import.meta.url), JSON.stringify(state, null, 2));
summary();
await close();

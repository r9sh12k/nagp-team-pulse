// Phase 4 — event-driven outcomes as each role sees them (Lambdas → DynamoDB → read APIs → UI).
import { readFileSync } from 'node:fs';
import { api, attempt, check, close, launch, login, selectByText, settle, shot, summary, APP } from './lib.mjs';

const state = JSON.parse(readFileSync(new URL('./.state.json', import.meta.url)));
const { sfx, names, ids, people, challengeId, teamGoalId } = state;
const by = (id) => people.find((p) => p.id === id);
const atlas = people.filter((p) => /^atlas\d$/.test(p.id));
const beacon = people.filter((p) => /^beacon\d$/.test(p.id));
const sum = (xs) => xs.reduce((s, p) => s + p.steps, 0);
const atlasTotal = sum(atlas);
const beaconTotal = sum(beacon);
const today = new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
const allow404 = [/^404 GET \/api\/v1\/challenges\/[^/]+\/progress\/me/, /^404 GET \/api\/v1\/insights\/team-goals/];

async function eventually(fn, ms = 60000) {
	const end = Date.now() + ms;
	let last;
	while (Date.now() < end) {
		last = await fn();
		if (last) return last;
		await new Promise((r) => setTimeout(r, 2500));
	}
	return last;
}

await launch();

// --- A member: own progress, leaderboard, badge, notifications ----------------------------------------
{
	const m = by('atlas3');
	const page = await login(m);
	page.allow.push(...allow404);
	const mine = await eventually(async () => {
		const r = await api(page, 'GET', `/api/v1/challenges/${challengeId}/progress/me`);
		return r.status === 200 && Number(r.json.points) === m.steps ? r.json : null;
	});
	check('member: challenge points = own logged steps (challenge-progress Lambda)', !!mine, JSON.stringify(mine));

	const board = await eventually(async () => {
		const r = await api(page, 'GET', `/api/v1/challenges/${challengeId}/leaderboard?type=team`);
		const s = r.json?.team?.standings ?? [];
		return s.find((t) => t.teamNodeId === ids.atlas && t.enoughParticipants) ? r.json : null;
	});
	const standings = board?.team?.standings ?? [];
	const atlasRow = standings.find((t) => t.teamNodeId === ids.atlas);
	const beaconRow = standings.find((t) => t.teamNodeId === ids.beacon);
	check('leaderboard: Atlas (6 ≥ 5) has a score', atlasRow && atlasRow.score !== null && atlasRow.enoughParticipants, JSON.stringify(atlasRow));
	check('leaderboard: Beacon (2 < 5) has no score (k-anonymity)', !beaconRow || (!beaconRow.enoughParticipants && beaconRow.score === null), JSON.stringify(beaconRow));
	check('leaderboard: Atlas score is per person', atlasRow && Math.abs(Number(atlasRow.score) - atlasTotal / 6) < 1, `${atlasRow?.score} vs ${atlasTotal / 6}`);

	await page.goto(APP + `/challenges/${challengeId}`);
	await settle(page, 1500);
	const teamRows = await page.locator('.lb tbody tr').allInnerTexts();
	check('UI leaderboard: Atlas row marked "You"', teamRows.some((r) => r.includes(names.atlas) && /You/i.test(r)), teamRows);
	check('UI leaderboard: Beacon row shows "Too few"', teamRows.some((r) => r.includes('Beacon') && /Too few/.test(r)), teamRows);
	await shot(page, '4-leaderboard-team');
	await page.getByRole('radio', { name: 'People' }).click();
	await settle(page, 1200);
	const indiv = await page.locator('.lb tbody tr').allInnerTexts();
	const optedIn = people.filter((p) => p.alias).map((p) => p.alias);
	const notOpted = people.filter((p) => p.steps && !p.alias);
	check('UI people board: only opted-in aliases', optedIn.every((a) => indiv.some((r) => r.includes(a))) && indiv.length === optedIn.length, indiv);
	check('UI people board: no real names', !indiv.some((r) => people.some((p) => r.includes(p.name))) && notOpted.length > 0, indiv);
	await shot(page, '4-leaderboard-people');

	const badges = await eventually(async () => {
		const r = await api(page, 'GET', '/api/v1/me/badges');
		return (r.json ?? []).find((b) => b.name === `Step starter ${sfx}`) ? r.json : null;
	});
	check('badge awarded (badge-evaluator, TOTAL_QUANTITY ≥ 1000)', !!badges, JSON.stringify(badges));
	await page.goto(APP + '/profile');
	await settle(page);
	check('UI profile shows the badge', await page.locator('.badges li', { hasText: `Step starter ${sfx}` }).isVisible());

	const inbox = await eventually(async () => {
		const r = await api(page, 'GET', '/api/v1/me/notifications');
		return r.json?.items?.length ? r.json : null;
	}, 45000);
	check('notifications: inbox has messages', !!inbox, JSON.stringify(inbox)?.slice(0, 200));
	state.inboxTypes = [...new Set((inbox?.items ?? []).map((n) => n.type))];
	await page.goto(APP + '/');
	await settle(page, 1500);
	const bell = await page.locator('a.bell').getAttribute('aria-label');
	check('UI bell shows unread count', /unread/.test(bell ?? ''), bell);
	await shot(page, '4-member-today');
	await page.goto(APP + '/notifications');
	await settle(page);
	await shot(page, '4-notifications');
	const before = await page.locator('button.unread').count();
	if (before) {
		await page.locator('button.unread').first().click();
		await page.waitForTimeout(800);
		check('UI notification marks read on click', (await page.locator('button.unread').count()) === before - 1);
		await page.getByRole('button', { name: 'Mark all read' }).click();
		await page.waitForTimeout(1200);
		check('UI mark all read', (await page.locator('button.unread').count()) === 0);
	}

	const trend = await api(page, 'GET', `/api/v1/me/insights/trends?from=${today}&to=${today}&activityType=STEPS`);
	check('personal trend = own steps today', Number(trend.json?.[0]?.sum) === m.steps, JSON.stringify(trend.json));
	await page.context().close();
}

// --- Team lead: team goal progress + analytics scope ------------------------------------------------
{
	const page = await login(by('tara'));
	page.allow.push(...allow404);
	const prog = await eventually(async () => {
		const r = await api(page, 'GET', `/api/v1/insights/team-goals/${teamGoalId}/progress`);
		return r.status === 200 && !r.json.value.suppressed ? r.json : null;
	});
	check('team goal progress visible (6 participants)', !!prog, JSON.stringify(prog));
	check('team goal total = Atlas steps', prog && Number(prog.value.sum) === atlasTotal, `${prog?.value?.sum} vs ${atlasTotal}`);
	await page.goto(APP + '/team');
	await settle(page, 1500);
	const card = await page.locator('.goal', { hasText: `Atlas 50k ${sfx}` }).innerText();
	check('UI team goal card shows % and people', /\d+%/.test(card) && /6 people/.test(card), card);
	await shot(page, '4-team-goal');

	await page.goto(APP + '/analytics?tab=team');
	await settle(page, 1500);
	const nodes = await page.locator('select[aria-label=Team] option').allInnerTexts();
	check('team lead analytics: only own project', nodes.length === 1 && nodes[0].includes(names.atlas), nodes);
	await page.context().close();
}

// --- Manager: BU analytics, child breakdown, suppression ---------------------------------------------
{
	const page = await login(by('mark'));
	page.allow.push(...allow404);
	const buTrend = await eventually(async () => {
		const r = await api(page, 'GET', `/api/v1/insights/nodes/${ids.bu}/trends?from=${today}&to=${today}&activityType=STEPS`);
		return r.status === 200 && Number(r.json?.[0]?.sum) === atlasTotal + beaconTotal ? r.json : null;
	});
	check('manager: BU trend = all 8 people (insight-aggregator)', !!buTrend, JSON.stringify(buTrend));
	const beaconTrend = await api(page, 'GET', `/api/v1/insights/nodes/${ids.beacon}/trends?from=${today}&to=${today}&activityType=STEPS`);
	check('manager: Beacon (2 people) trend suppressed', beaconTrend.json?.[0]?.suppressed === true && beaconTrend.json[0].sum === null, JSON.stringify(beaconTrend.json));
	const month = today.slice(0, 7);
	const kids = await api(page, 'GET', `/api/v1/insights/nodes/${ids.account}/children?period=${month}&activityType=STEPS`);
	const kA = kids.json?.find((k) => k.nodeId === ids.atlas);
	const kB = kids.json?.find((k) => k.nodeId === ids.beacon);
	check('manager: children — Beacon suppressed', kB?.value?.suppressed === true, JSON.stringify(kB));
	check('manager: children — Atlas complementary-suppressed (else Beacon = account − Atlas)', kA?.value?.suppressed === true, JSON.stringify(kA));
	const priv = await api(page, 'GET', `/api/v1/insights/nodes/${ids.bu}/trends?activityType=${state.privateType}`);
	check('manager: private activity type never aggregated', priv.status >= 400 || (priv.json ?? []).every((c) => !c.sum), `${priv.status} ${JSON.stringify(priv.json)?.slice(0, 120)}`);
	const other = await api(page, 'GET', `/api/v1/habits?limit=1`);
	check('manager: habits list is only his own (empty)', (other.json?.items ?? []).length === 0, JSON.stringify(other.json)?.slice(0, 120));

	await page.goto(APP + `/analytics?tab=team&node=${ids.account}`);
	await settle(page, 2000);
	const tiles = await page.locator('.tile').allInnerTexts();
	check('UI manager analytics: team total tile', tiles.some((t) => /Team total/.test(t)), tiles);
	const bars = await page.locator('.bars li').allInnerTexts();
	check('UI breakdown: both projects hidden ("Too few people")', bars.length === 2 && bars.every((b) => /Too few/.test(b)), bars);
	await shot(page, '4-manager-analytics-account');
	await page.goto(APP + `/analytics?tab=team&node=${ids.bu}`);
	await settle(page, 2000);
	await shot(page, '4-manager-analytics-bu');
	await page.context().close();
}

console.log('inbox types seen:', state.inboxTypes);
summary();
await close();

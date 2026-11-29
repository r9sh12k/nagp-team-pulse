// API edge-case probe through the BFF session (same path as the SPA). Prints each case with the status it got
// and flags: any 5xx, a 2xx where the input is invalid, and a 4xx where the input is valid.
// Needs the local stack and a state file from a full E2E run (.state.json).
import { readFileSync } from 'node:fs';
import { api, close, launch, login } from './lib.mjs';

const st = JSON.parse(readFileSync(new URL('./.state.json', import.meta.url)));
const by = (id) => st.people.find((p) => p.id === id);
const flags = [];
let n = 0;
async function probe(page, label, method, path, body, expect, headers) {
	const r = headers
		? await page.evaluate(async ({ method, path, body, headers }) => {
				const xsrf = decodeURIComponent(document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='))?.split('=')[1] ?? '');
				const res = await fetch(path, { method, headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': xsrf, ...headers }, body: body === undefined ? undefined : typeof body === 'string' ? body : JSON.stringify(body) });
				let json = null;
				try { json = await res.json(); } catch {}
				return { status: res.status, json };
			}, { method, path, body, headers })
		: await api(page, method, path, body);
	n++;
	const ok = expect === '2xx' ? r.status < 300 : expect === '4xx' ? r.status >= 400 && r.status < 500 : r.status === expect;
	const detail = r.json?.detail ?? r.json?.title ?? (r.json && JSON.stringify(r.json).slice(0, 90)) ?? '';
	const line = `${ok ? '  ok ' : 'FLAG '} ${String(r.status).padEnd(4)} ${label}  ${ok ? '' : '(expected ' + expect + ') ' + String(detail).slice(0, 140)}`;
	console.log(line);
	if (!ok || r.status >= 500) flags.push(line);
	return r;
}

await launch();
const today = new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
const plus = (d) => new Date(Date.now() + d * 864e5).toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
const iso = (ms) => new Date(Date.now() + ms).toISOString();

// ------------------------------------------------------------------ employee: habits, activities
const e = await login(by('atlas1'));
console.log('\n# habits');
const base = { name: 'Edge', activityType: 'STEPS', targetValue: 100, period: 'DAILY' };
await probe(e, 'create: target 0', 'POST', '/api/v1/habits', { ...base, targetValue: 0 }, 400);
await probe(e, 'create: target negative', 'POST', '/api/v1/habits', { ...base, targetValue: -5 }, 400);
await probe(e, 'create: target 1e15', 'POST', '/api/v1/habits', { ...base, targetValue: 1e15 }, '4xx');
await probe(e, 'create: name whitespace only', 'POST', '/api/v1/habits', { ...base, name: '   ' }, 400);
await probe(e, 'create: name 101 chars', 'POST', '/api/v1/habits', { ...base, name: 'x'.repeat(101) }, 400);
await probe(e, 'create: unknown activity type', 'POST', '/api/v1/habits', { ...base, activityType: 'NOPE' }, '4xx');
await probe(e, 'create: reminder 25:00', 'POST', '/api/v1/habits', { ...base, reminderTime: '25:00' }, 400);
await probe(e, 'create: bad period', 'POST', '/api/v1/habits', { ...base, period: 'HOURLY' }, 400);
await probe(e, 'create: malformed JSON', 'POST', '/api/v1/habits', '{"name":', 400, { 'Content-Type': 'application/json' });
await probe(e, 'create: empty scheduleDays', 'POST', '/api/v1/habits', { ...base, name: 'Edge empty days', scheduleDays: [] }, '2xx');
const emoji = await probe(e, 'create: unicode/emoji/HTML name', 'POST', '/api/v1/habits', { ...base, name: '🚶 <b>Walk</b> café' }, '2xx');
const h = emoji.json;
await probe(e, 'list: q 1 char', 'GET', '/api/v1/habits?q=a', undefined, 400);
await probe(e, 'list: from > to', 'GET', `/api/v1/habits?from=${today}&to=${plus(-5)}`, undefined, 400);
await probe(e, 'list: range > 366 days', 'GET', `/api/v1/habits?from=${plus(-400)}&to=${today}`, undefined, 400);
await probe(e, 'list: bad status', 'GET', '/api/v1/habits?status=BOGUS', undefined, 400);
await probe(e, 'list: bad date', 'GET', '/api/v1/habits?from=2026-13-45', undefined, 400);
await probe(e, 'list: limit 0', 'GET', '/api/v1/habits?limit=0', undefined, '4xx');
await probe(e, 'list: limit 1000', 'GET', '/api/v1/habits?limit=1000', undefined, '4xx');
await probe(e, 'list: garbage cursor', 'GET', '/api/v1/habits?cursor=%%%garbage', undefined, 400);
await probe(e, 'get: not a uuid', 'GET', '/api/v1/habits/not-a-uuid', undefined, '4xx');
if (h?.id) {
	await probe(e, 'patch: no If-Match', 'PATCH', `/api/v1/habits/${h.id}`, { name: 'x', targetValue: 1, period: 'DAILY' }, 428);
	await probe(e, 'patch: If-Match garbage', 'PATCH', `/api/v1/habits/${h.id}`, { name: 'x', targetValue: 1, period: 'DAILY' }, '4xx', { 'If-Match': 'abc' });
	await probe(e, 'patch: If-Match stale', 'PATCH', `/api/v1/habits/${h.id}`, { name: 'x', targetValue: 1, period: 'DAILY' }, 412, { 'If-Match': '"999"' });
	await probe(e, 'delete', 'DELETE', `/api/v1/habits/${h.id}`, undefined, 204);
	await probe(e, 'delete again', 'DELETE', `/api/v1/habits/${h.id}`, undefined, '4xx');
	await probe(e, 'patch archived habit', 'PATCH', `/api/v1/habits/${h.id}`, { name: 'x', targetValue: 1, period: 'DAILY', status: 'ACTIVE' }, '4xx', { 'If-Match': `"${(await api(e, 'GET', `/api/v1/habits/${h.id}`)).json?.version ?? 1}"` });
}

console.log('\n# activities');
const myHabit = (await api(e, 'GET', '/api/v1/habits?status=ACTIVE&activityType=STEPS&limit=1')).json.items[0];
const act = (o) => ({ habitId: myHabit.id, activityType: 'STEPS', quantity: 100, unit: 'STEPS', occurredAt: iso(-60_000), ...o });
const key = () => ({ 'Idempotency-Key': crypto.randomUUID() });
await probe(e, 'log: quantity 0', 'POST', '/api/v1/activities', act({ quantity: 0 }), 400, key());
await probe(e, 'log: quantity negative', 'POST', '/api/v1/activities', act({ quantity: -1 }), 400, key());
await probe(e, 'log: 2 days in the future', 'POST', '/api/v1/activities', act({ occurredAt: iso(2 * 864e5) }), '4xx', key());
await probe(e, 'log: 2 years ago', 'POST', '/api/v1/activities', act({ occurredAt: iso(-730 * 864e5) }), '4xx', key());
await probe(e, 'log: unit mismatch', 'POST', '/api/v1/activities', act({ unit: 'LITERS' }), '4xx', key());
await probe(e, 'log: unknown type', 'POST', '/api/v1/activities', act({ activityType: 'NOPE' }), '4xx', key());
await probe(e, 'log: foreign team goal (not joined)', 'POST', '/api/v1/activities', act({ habitId: null, teamGoalId: '00000000-0000-7000-8000-000000000000' }), '4xx', key());
await probe(e, 'log: idempotency key 300 chars', 'POST', '/api/v1/activities', act({}), '4xx', { 'Idempotency-Key': 'k'.repeat(300) });
await probe(e, 'log: neither habit nor team goal', 'POST', '/api/v1/activities', act({ habitId: null }), 400, key());
await probe(e, 'log: both habit and team goal', 'POST', '/api/v1/activities', act({ teamGoalId: st.teamGoalId }), 400, key());
const cap = await probe(e, 'log: valid entry', 'POST', '/api/v1/activities', act({ quantity: 1 }), '2xx', key());
const catalog = (await api(e, 'GET', '/api/v1/activity-types')).json;
const steps = catalog.find((t) => t.code === 'STEPS');
let dayCapStatus = null;
for (let i = 0; i < Math.ceil(steps.maxPerDay / steps.maxPerEvent) + 2; i++) {
	const r = await probe(e, `log: ${steps.maxPerEvent} steps #${i + 1}`, 'POST', '/api/v1/activities', act({ quantity: steps.maxPerEvent }), '2xx', key());
	if (r.status >= 400) { dayCapStatus = r.status; flags.pop(); break; }
}
console.log(`${dayCapStatus ? '  ok ' : 'FLAG '} ${dayCapStatus ?? 'none'} daily max (${steps.maxPerDay}) enforced across entries`);
if (!dayCapStatus) flags.push('FLAG daily max per type not enforced across entries');
await probe(e, 'retract: not a uuid', 'DELETE', '/api/v1/activities/xyz', undefined, '4xx');
await probe(e, 'retract: unknown id', 'DELETE', '/api/v1/activities/00000000-0000-7000-8000-000000000001', undefined, 404);
if (cap.json?.id) {
	await probe(e, 'retract', 'DELETE', `/api/v1/activities/${cap.json.id}`, undefined, 204);
	await probe(e, 'retract twice (idempotent, no second event)', 'DELETE', `/api/v1/activities/${cap.json.id}`, undefined, 204);
}
await probe(e, 'history: from > to', 'GET', `/api/v1/me/activities?from=${today}&to=${plus(-3)}`, undefined, 400);
await probe(e, 'progress: bad date', 'GET', '/api/v1/me/progress?date=yesterday', undefined, 400);
await probe(e, 'progress: future date', 'GET', `/api/v1/me/progress?date=${plus(30)}`, undefined, '2xx');

console.log('\n# challenges (employee)');
await probe(e, 'join: cancelled challenge', 'POST', `/api/v1/challenges/${st.challenge2}/enrollments`, { leaderboardOptIn: false }, '4xx', key());
await probe(e, 'join twice (idempotent)', 'POST', `/api/v1/challenges/${st.challengeId}/enrollments`, { leaderboardOptIn: false }, '2xx', key());
await probe(e, 'join: alias 41 chars', 'PATCH', `/api/v1/challenges/${st.challengeId}/enrollments/me`, { alias: 'a'.repeat(41), leaderboardOptIn: true }, 400);
await probe(e, 'opt in: blank alias', 'PATCH', `/api/v1/challenges/${st.challengeId}/enrollments/me`, { alias: '   ', leaderboardOptIn: true }, '4xx');
await probe(e, 'opt in: null alias', 'PATCH', `/api/v1/challenges/${st.challengeId}/enrollments/me`, { alias: null, leaderboardOptIn: true }, '4xx');
await probe(e, 'opt in: alias taken by someone else', 'PATCH', `/api/v1/challenges/${st.challengeId}/enrollments/me`, { alias: 'runner ATLAS3', leaderboardOptIn: true }, 409);
await api(e, 'PATCH', `/api/v1/challenges/${st.challengeId}/enrollments/me`, { alias: 'Runner atlas1', leaderboardOptIn: true });
await probe(e, 'leaderboard: bad type', 'GET', `/api/v1/challenges/${st.challengeId}/leaderboard?type=x`, undefined, 400);
await probe(e, 'leaderboard: limit -1', 'GET', `/api/v1/challenges/${st.challengeId}/leaderboard?type=individual&limit=-1`, undefined, '4xx');
await probe(e, 'list: bad view', 'GET', '/api/v1/challenges?view=all', undefined, 400);
await probe(e, 'create as employee', 'POST', '/api/v1/challenges', { scopeNodeId: st.ids.atlas, name: 'x', teamLevel: 'PROJECT', activityTypes: ['STEPS'], startDate: today, endDate: plus(3) }, '4xx');

console.log('\n# team goals (employee)');
await probe(e, 'join twice', 'POST', `/api/v1/team-goals/${st.teamGoalId}/participants/me`, undefined, '2xx');
await probe(e, 'leave twice', 'DELETE', `/api/v1/team-goals/${st.teamGoalId}/participants/me`, undefined, '2xx');
await probe(e, 'leave again (not joined)', 'DELETE', `/api/v1/team-goals/${st.teamGoalId}/participants/me`, undefined, '2xx');
await api(e, 'POST', `/api/v1/team-goals/${st.teamGoalId}/participants/me`);

console.log('\n# insights (employee)');
await probe(e, 'mine: granularity hour', 'GET', '/api/v1/me/insights/trends?granularity=hour&activityType=STEPS', undefined, 400);
await probe(e, 'mine: from > to', 'GET', `/api/v1/me/insights/trends?from=${today}&to=${plus(-9)}&activityType=STEPS`, undefined, 400);
await probe(e, 'mine: 3 years by day', 'GET', `/api/v1/me/insights/trends?from=${plus(-1100)}&to=${today}&activityType=STEPS`, undefined, '4xx');
await probe(e, 'mine: no activityType', 'GET', `/api/v1/me/insights/trends?from=${plus(-6)}&to=${today}`, undefined, '2xx');
await probe(e, 'mine: unknown activityType (empty trend)', 'GET', `/api/v1/me/insights/trends?activityType=NOPE`, undefined, '2xx');
await probe(e, 'team goal progress: bad date', 'GET', `/api/v1/insights/team-goals/${st.teamGoalId}/progress?date=xx`, undefined, 400);

console.log('\n# notifications');
await probe(e, 'markRead: unknown id', 'POST', '/api/v1/me/notifications/00000000-0000-7000-8000-000000000002/read', undefined, 404);
await probe(e, 'markRead: not a uuid', 'POST', '/api/v1/me/notifications/zz/read', undefined, '4xx');
await probe(e, 'prefs: quiet start without end', 'PUT', '/api/v1/me/notification-preferences', { emailEnabled: true, quietStart: '22:00', quietEnd: null, emailOptOuts: [] }, 400);
await probe(e, 'prefs: quiet start == end', 'PUT', '/api/v1/me/notification-preferences', { emailEnabled: true, quietStart: '22:00', quietEnd: '22:00', emailOptOuts: [] }, 400);
await probe(e, 'prefs: unknown opt-out type', 'PUT', '/api/v1/me/notification-preferences', { emailEnabled: true, quietStart: null, quietEnd: null, emailOptOuts: ['SPAM'] }, 400);
await probe(e, 'prefs: restore defaults', 'PUT', '/api/v1/me/notification-preferences', { emailEnabled: true, quietStart: '22:00', quietEnd: '07:00', emailOptOuts: [] }, '2xx');
await probe(e, 'inbox: limit 0', 'GET', '/api/v1/me/notifications?limit=0', undefined, '4xx');

console.log('\n# bff');
await probe(e, 'write without CSRF', 'POST', '/api/v1/habits', base, 403, { 'X-XSRF-TOKEN': 'nope' });
await probe(e, 'unknown api path', 'GET', '/api/v1/does-not-exist', undefined, 404);
await probe(e, 'internal path', 'GET', '/internal/v1/habits/00000000-0000-7000-8000-000000000000', undefined, '4xx');
await probe(e, '1 MB body', 'POST', '/api/v1/habits', { ...base, name: 'x'.repeat(1_000_000) }, '4xx');
await e.context().close();

// ------------------------------------------------------------------ manager: challenges, team goals, insights
const m = await login(by('mark'));
console.log('\n# challenges (manager)');
const ch = (o) => ({ scopeNodeId: st.ids.bu, name: 'Edge ch', teamLevel: 'PROJECT', activityTypes: ['STEPS'], metric: 'SUM_QUANTITY', startDate: plus(1), endDate: plus(10), ...o });
await probe(m, 'create: end before start', 'POST', '/api/v1/challenges', ch({ endDate: plus(0), startDate: plus(5) }), 400);
await probe(m, 'create: start in the past', 'POST', '/api/v1/challenges', ch({ startDate: plus(-10) }), '4xx');
await probe(m, 'create: 2-year challenge', 'POST', '/api/v1/challenges', ch({ endDate: plus(730) }), '4xx');
await probe(m, 'create: minTeamSize 4', 'POST', '/api/v1/challenges', ch({ minTeamSize: 4 }), 400);
await probe(m, 'create: no activity types', 'POST', '/api/v1/challenges', ch({ activityTypes: [] }), 400);
await probe(m, 'create: sensitive activity type', 'POST', '/api/v1/challenges', ch({ activityTypes: [st.privateType] }), '4xx');
await probe(m, 'create: unknown activity type', 'POST', '/api/v1/challenges', ch({ activityTypes: ['NOPE'] }), '4xx');
await probe(m, 'create: team level above scope (ORG under BU)', 'POST', '/api/v1/challenges', ch({ teamLevel: 'ORG' }), '4xx');
await probe(m, 'create: scope outside grant (org root)', 'POST', '/api/v1/challenges', ch({ scopeNodeId: st.ids.bu, name: 'ok' }) && ch({ scopeNodeId: (await api(m, 'GET', '/api/v1/org/tree')).json.id }), '4xx');
await probe(m, 'create: dailyCap 0', 'POST', '/api/v1/challenges', ch({ dailyCap: 0 }), 400);
const d = await probe(m, 'create: valid draft', 'POST', '/api/v1/challenges', ch({}), 201);
if (d.json?.id) {
	await probe(m, 'publish', 'POST', `/api/v1/challenges/${d.json.id}/publish`, undefined, '2xx');
	await probe(m, 'publish twice', 'POST', `/api/v1/challenges/${d.json.id}/publish`, undefined, 409);
	const v = (await api(m, 'GET', `/api/v1/challenges/${d.json.id}`)).json.version;
	await probe(m, 'edit published (drafts only)', 'PATCH', `/api/v1/challenges/${d.json.id}`, ch({ metric: 'COUNT_EVENTS' }), 409, { 'If-Match': `"${v}"` });
	await probe(m, 'cancel', 'POST', `/api/v1/challenges/${d.json.id}/cancel`, undefined, '2xx');
	await probe(m, 'cancel twice', 'POST', `/api/v1/challenges/${d.json.id}/cancel`, undefined, 409);
	await probe(m, 'publish cancelled', 'POST', `/api/v1/challenges/${d.json.id}/publish`, undefined, 409);
	const v2 = (await api(m, 'GET', `/api/v1/challenges/${d.json.id}`)).json.version;
	await probe(m, 'edit cancelled', 'PATCH', `/api/v1/challenges/${d.json.id}`, ch({ name: 'renamed' }), 409, { 'If-Match': `"${v2}"` });
}
const live = (await api(m, 'GET', `/api/v1/challenges/${st.challengeId}`)).json;
await probe(m, 'edit live challenge dates', 'PATCH', `/api/v1/challenges/${st.challengeId}`, ch({ startDate: plus(-1), endDate: plus(3), name: live.name }), 409, { 'If-Match': `"${live.version}"` });

console.log('\n# team goals (manager)');
const tg = (o) => ({ nodeId: st.ids.atlas, name: 'Edge goal', activityType: 'STEPS', targetValue: 1000, period: 'WEEKLY', startDate: today, ...o });
await probe(m, 'create: end before start', 'POST', '/api/v1/team-goals', tg({ endDate: plus(-3) }), 400);
await probe(m, 'create: sensitive type', 'POST', '/api/v1/team-goals', tg({ activityType: st.privateType }), '4xx');
await probe(m, 'create: target 0', 'POST', '/api/v1/team-goals', tg({ targetValue: 0 }), 400);
await probe(m, 'create: node outside scope (org root)', 'POST', '/api/v1/team-goals', tg({ nodeId: (await api(m, 'GET', '/api/v1/org/tree')).json.id }), '4xx');

console.log('\n# insights (manager)');
await probe(m, 'children: missing period', 'GET', `/api/v1/insights/nodes/${st.ids.account}/children`, undefined, 400);
await probe(m, 'children: malformed period', 'GET', `/api/v1/insights/nodes/${st.ids.account}/children?period=banana`, undefined, 400);
await probe(m, 'children: day period with month granularity', 'GET', `/api/v1/insights/nodes/${st.ids.account}/children?period=${today}&granularity=month`, undefined, 400);
await probe(m, 'children: of a project (leaf)', 'GET', `/api/v1/insights/nodes/${st.ids.atlas}/children?period=${today.slice(0, 7)}`, undefined, '2xx');
await probe(m, 'node trend: node outside scope', 'GET', `/api/v1/insights/nodes/${(await api(m, 'GET', '/api/v1/org/tree')).json.id}/trends`, undefined, 404);
await probe(m, 'node trend: unknown node', 'GET', `/api/v1/insights/nodes/00000000-0000-7000-8000-000000000003/trends`, undefined, 404);
await m.context().close();

// ------------------------------------------------------------------ admin: identity
const a = await login(st.admin);
console.log('\n# identity (admin)');
const root = (await api(a, 'GET', '/api/v1/org/tree')).json.id;
await probe(a, 'node: code with space', 'POST', '/api/v1/org/nodes', { nodeType: 'BU', parentId: root, code: 'A B', name: 'x' }, 400);
await probe(a, 'node: wrong level (PROJECT under ORG)', 'POST', '/api/v1/org/nodes', { nodeType: 'PROJECT', parentId: root, code: 'P1x', name: 'x' }, '4xx');
await probe(a, 'node: name 201 chars', 'POST', '/api/v1/org/nodes', { nodeType: 'BU', parentId: root, code: 'LONG1', name: 'n'.repeat(201) }, 400);
await probe(a, 'node: unknown parent', 'POST', '/api/v1/org/nodes', { nodeType: 'BU', parentId: '00000000-0000-7000-8000-000000000004', code: 'ZZ1', name: 'x' }, '4xx');
await probe(a, 'node: archive org root', 'POST', `/api/v1/org/nodes/${root}/archive`, undefined, '4xx');
await probe(a, 'node: archive with members, no cascade', 'POST', `/api/v1/org/nodes/${st.ids.atlas}/archive`, undefined, 409);
const acc = (await api(a, 'GET', `/api/v1/org/nodes/${st.ids.account}`)).json;
await probe(a, 'node: move account under its own project', 'POST', `/api/v1/org/nodes/${st.ids.account}/move`, { newParentId: st.ids.atlas }, '4xx', { 'If-Match': `"${acc.version}"` });
await probe(a, 'employee: email different case of existing', 'POST', '/api/v1/employees', { employeeNo: `X-${st.sfx}-CASE`, email: by('atlas1').email.toUpperCase(), displayName: 'Case', timezone: 'UTC' }, '4xx');
await probe(a, 'employee: invalid timezone', 'POST', '/api/v1/employees', { employeeNo: `X-${st.sfx}-TZ`, email: `tz.${st.sfx}@teampulse.local`.toLowerCase(), displayName: 'Tz', timezone: 'Mars/Olympus' }, 400);
await probe(a, 'employee: invalid email', 'POST', '/api/v1/employees', { employeeNo: `X-${st.sfx}-EM`, email: 'not-an-email', displayName: 'Em' }, 400);
await probe(a, 'employee: duplicate number', 'POST', '/api/v1/employees', { employeeNo: `E-${st.sfx}-ATLAS1`.toUpperCase(), email: `dupno.${st.sfx}@teampulse.local`.toLowerCase(), displayName: 'Dup no' }, '4xx');
await probe(a, 'employee: home at archived/unknown node', 'POST', '/api/v1/employees', { employeeNo: `X-${st.sfx}-HN`, email: `hn.${st.sfx}@teampulse.local`.toLowerCase(), displayName: 'Hn', homeNodeId: '00000000-0000-7000-8000-000000000005' }, '4xx');
await probe(a, 'employee: offboard twice', 'POST', `/api/v1/employees/${by('beacon2').employeeId}/offboard`, undefined, '4xx');
await probe(a, 'grant: to a leaver', 'POST', '/api/v1/role-assignments', { employeeId: by('beacon2').employeeId, role: 'TEAM_LEAD', scopeNodeId: st.ids.beacon }, 409);
await probe(a, 'grant: expiry in the past', 'POST', '/api/v1/role-assignments', { employeeId: by('atlas2').employeeId, role: 'TEAM_LEAD', scopeNodeId: st.ids.atlas, expiresAt: iso(-864e5) }, 400);
await probe(a, 'grant: same role twice', 'POST', '/api/v1/role-assignments', { employeeId: by('mark').employeeId, role: 'MANAGER', scopeNodeId: st.ids.bu }, '4xx');
await probe(a, 'grant: EMPLOYEE role', 'POST', '/api/v1/role-assignments', { employeeId: by('atlas2').employeeId, role: 'EMPLOYEE', scopeNodeId: st.ids.atlas }, 400);
const revoked = (await api(a, 'GET', `/api/v1/role-assignments?employeeId=${by('tara').employeeId}&includeRevoked=true`)).json.items.find((x) => x.revokedAt);
if (revoked) await probe(a, 'revoke twice', 'DELETE', `/api/v1/role-assignments/${revoked.id}`, undefined, 409);
await probe(a, 'audit: from > to', 'GET', `/api/v1/audit-events?from=${today}&to=${plus(-5)}`, undefined, 400);
await probe(a, 'employees: bad status', 'GET', '/api/v1/employees?status=OFFBOARDED', undefined, 400);
for (const [label, csv] of [['import: empty file', ''], ['import: header only', 'employeeNo,email,displayName\n'], ['import: garbage', '\u0000\u0001,,,"unterminated\n']]) {
	const r = await a.evaluate(async ({ csv }) => {
		const xsrf = decodeURIComponent(document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='))?.split('=')[1] ?? '');
		const f = new FormData();
		f.append('file', new Blob([csv], { type: 'text/csv' }), 'x.csv');
		const res = await fetch('/api/v1/employee-imports', { method: 'POST', body: f, headers: { 'X-XSRF-TOKEN': xsrf } });
		let job = null;
		try { job = await res.json(); } catch {}
		if (res.status === 202 && job?.id) {
			for (let i = 0; i < 10; i++) {
				await new Promise((r) => setTimeout(r, 800));
				job = await (await fetch('/api/v1/employee-imports/' + job.id)).json();
				if (job.status === 'COMPLETED' || job.status === 'FAILED') break;
			}
		}
		return { status: res.status, job };
	}, { csv });
	const ok = r.status < 500 && (r.status >= 400 || ['COMPLETED', 'FAILED'].includes(r.job?.status));
	const line = `${ok ? '  ok ' : 'FLAG '} ${r.status} ${label} → ${r.job?.status ?? r.job?.detail ?? ''} rows=${r.job?.totalRows ?? '-'} failed=${r.job?.failedRows ?? '-'}`;
	console.log(line);
	if (!ok) flags.push(line);
}
await a.context().close();

console.log(`\n${n} probes, ${flags.length} flagged:\n${flags.join('\n')}`);
await close();

// Phase 1 — ORG_ADMIN through the UI: hierarchy, people, role grants, plus admin-side negative checks.
import { writeFileSync } from 'node:fs';
import { api, attempt, check, close, launch, login, navLabels, selectByText, settle, shot, summary, toast, APP, PASSWORD } from './lib.mjs';

const sfx = Date.now().toString(36).slice(-4).toUpperCase();
const P = (id, name, home) => ({ id, email: `${id}.${sfx}@teampulse.local`.toLowerCase(), name, home });
const admin = { id: 'admin', email: 'admin@teampulse.local', name: 'TeamPulse Admin' };
const people = [
	P('wendy', `Wendy Wellness ${sfx}`, 'bu'),
	P('mark', `Mark Manager ${sfx}`, 'bu'),
	P('tara', `Tara Lead ${sfx}`, 'atlas'),
	...[1, 2, 3, 4, 5, 6].map((i) => P(`atlas${i}`, `Atlas Member${i} ${sfx}`, 'atlas')),
	P('beacon1', `Beacon Member1 ${sfx}`, 'beacon'),
	P('beacon2', `Beacon Member2 ${sfx}`, 'beacon')
];
const names = { bu: `QA Unit ${sfx}`, account: `Contoso ${sfx}`, atlas: `Atlas ${sfx}`, beacon: `Beacon ${sfx}` };

await launch();
const page = await login(admin);
check('admin: signed in', await page.locator('nav').isVisible());
const nav = await navLabels(page);
check('admin: nav has Organization/People/Access/Audit', ['Organization', 'People', 'Access', 'Audit log'].every((l) => nav.includes(l)), nav);
check('admin: no Catalog/Badges (not wellness admin)', !nav.includes('Activity catalog') && !nav.includes('Badges'), nav);

// --- Hierarchy -----------------------------------------------------------------------------------------
await page.goto(APP + '/admin/organization');
await settle(page);
async function addChild(parentName, label, name, code) {
	await page.locator('.tree .name', { hasText: parentName }).first().click();
	await settle(page, 400);
	await page.getByRole('button', { name: label }).click();
	await page.fill('#n-name', name);
	await page.fill('#n-code', code);
	await page.getByRole('button', { name: 'Create', exact: true }).click();
	await toast(page, /created/);
	await settle(page, 500);
}
await attempt('org: create BU → account → 2 projects', async () => {
	await addChild('Acme Group', /Add business unit/, names.bu, `QA-${sfx}`);
	await addChild(names.bu, /Add account/, names.account, `CON-${sfx}`);
	await addChild(names.account, /Add project/, names.atlas, `ATL-${sfx}`);
	await addChild(names.account, /Add project/, names.beacon, `BEA-${sfx}`);
	check('org: hierarchy created', await page.locator('.tree .name', { hasText: names.beacon }).isVisible());
});
await attempt('org: project has no "Add" child action', async () => {
	await page.locator('.tree .name', { hasText: names.atlas }).first().click();
	await settle(page, 500);
	check('org: project has no "Add" child action', (await page.getByRole('button', { name: /^Add / }).count()) === 0);
});
await attempt('org: duplicate sibling code rejected', async () => {
	await page.locator('.tree .name', { hasText: names.account }).first().click();
	await settle(page, 400);
	await page.getByRole('button', { name: /Add project/ }).click();
	await page.fill('#n-name', 'Dup');
	await page.fill('#n-code', `ATL-${sfx}`);
	page.allow.push(/^409 POST \/api\/v1\/org\/nodes/, /^400 POST \/api\/v1\/org\/nodes/);
	await page.getByRole('button', { name: 'Create', exact: true }).click();
	await page.waitForTimeout(1500);
	const dlgOpen = await page.locator('dialog[open]').count();
	const msg = await page.locator('.toast, dialog[open] .error').allInnerTexts();
	check('org: duplicate sibling code rejected with a message', dlgOpen > 0 && msg.length > 0, msg);
	await page.keyboard.press('Escape');
});
await attempt('org: rename node', async () => {
	await page.locator('.tree .name', { hasText: names.beacon }).first().click();
	await settle(page, 400);
	await page.getByRole('button', { name: 'Edit' }).click();
	names.beacon = names.beacon + ' Team';
	await page.fill('#n-name', names.beacon);
	await page.getByRole('button', { name: 'Save', exact: true }).click();
	await toast(page, /Saved/);
	await settle(page);
	check('org: rename reflected in tree', await page.locator('.tree .name', { hasText: names.beacon }).isVisible());
});
await shot(page, '1-org');
const tree = (await api(page, 'GET', '/api/v1/org/tree')).json;
const find = (n, name) => (n.name === name ? n : n.children?.map((c) => find(c, name)).find(Boolean));
const ids = Object.fromEntries(Object.entries(names).map(([k, v]) => [k, find(tree, v)?.id]));
check('org: ids resolved', Object.values(ids).every(Boolean), JSON.stringify(ids));

// --- People --------------------------------------------------------------------------------------------
await page.goto(APP + '/admin/people');
await settle(page);
for (const p of people) {
	await attempt(`people: add ${p.id}`, async () => {
		await page.getByRole('button', { name: 'Add person' }).click();
		await page.fill('#e-name', p.name);
		await page.fill('#e-no', `E-${sfx}-${p.id}`.toUpperCase());
		await page.fill('#e-email', p.email);
		await selectByText(page, '#e-home', names[p.home]);
		await page.fill('#e-tz', 'Asia/Kolkata');
		await page.getByRole('button', { name: 'Add', exact: true }).click();
		await toast(page, /Employee added/);
	});
}
await attempt('people: duplicate email rejected', async () => {
	page.allow.push(/^(409|400|422) POST \/api\/v1\/employees/);
	await page.getByRole('button', { name: 'Add person' }).click();
	await page.fill('#e-name', 'Dup Person');
	await page.fill('#e-no', `E-${sfx}-DUP`);
	await page.fill('#e-email', people[0].email);
	await page.getByRole('button', { name: 'Add', exact: true }).click();
	await page.waitForTimeout(1500);
	const still = await page.locator('dialog[open]').count();
	const msg = await page.locator('.toast, dialog[open] .error').allInnerTexts();
	check('people: duplicate email rejected with a message', still > 0 && msg.length > 0, msg);
	await page.keyboard.press('Escape');
});
await attempt('people: search', async () => {
	await page.getByPlaceholder('Search name, email or number').fill(`Atlas Member3 ${sfx}`);
	await page.waitForTimeout(1200);
	const rows = await page.locator('tbody tr').count();
	check('people: search narrows to one row', rows === 1, rows);
	check('people: search writes ?q=', page.url().includes('q='), page.url());
	await page.locator('tbody tr').first().click();
	await page.waitForTimeout(800);
	const sheet = await page.locator('dialog[open]').innerText();
	check('people: detail sheet shows home path', sheet.includes(names.atlas), sheet.slice(0, 200));
	await shot(page, '1-person-sheet');
	await page.keyboard.press('Escape');
});
// Look up ids
for (const p of people) {
	const r = await api(page, 'GET', `/api/v1/employees?q=${encodeURIComponent(p.email)}`);
	p.employeeId = r.json?.items?.[0]?.id;
}
check('people: all ids resolved', people.every((p) => p.employeeId), people.filter((p) => !p.employeeId).map((p) => p.id));

// Passwords: the first through the People panel (as an admin would), the rest through the same API
await attempt('people: set a password in the person panel', async () => {
	await page.goto(APP + '/admin/people?q=' + encodeURIComponent(people[0].email));
	await settle(page, 1200);
	await page.locator('tbody tr').first().click();
	await page.getByLabel('New password').fill('short1');
	await page.getByRole('button', { name: 'Set', exact: true }).click();
	check('people: weak password refused inline', await page.getByText('At least 10 characters').isVisible());
	await page.getByLabel('New password').fill(PASSWORD);
	await page.getByRole('button', { name: 'Set', exact: true }).click();
	await toast(page, /Password set/);
	await page.keyboard.press('Escape');
});
for (const p of people.slice(1)) {
	const r = await api(page, 'PUT', `/api/v1/employees/${p.employeeId}/password`, { password: PASSWORD });
	if (r.status !== 204) check(`people: password for ${p.id}`, false, r.status);
}

// --- Access --------------------------------------------------------------------------------------------
await page.goto(APP + '/admin/access');
await settle(page);
async function grant(p, roleLabel, scopeText) {
	await page.getByRole('button', { name: 'Grant role' }).click();
	await page.fill('#g-person', p.name.split(' ').slice(0, 2).join(' ') + ' ' + sfx);
	await page.locator('.matches button', { hasText: p.name }).first().click({ timeout: 8000 });
	await page.selectOption('#g-role', { label: roleLabel });
	await selectByText(page, '#g-scope', scopeText);
	await page.getByRole('button', { name: 'Grant', exact: true }).click();
	await toast(page, /granted/);
}
const [wendy, mark, tara] = people;
await attempt('access: grant WELLNESS_ADMIN@org', () => grant(wendy, 'Wellness admin', 'Acme Group'));
await attempt('access: grant MANAGER@BU', () => grant(mark, 'Manager', names.bu));
await attempt('access: grant TEAM_LEAD@Atlas', () => grant(tara, 'Team lead', names.atlas));
await attempt('access: team lead scope offers projects only', async () => {
	await page.getByRole('button', { name: 'Grant role' }).click();
	await page.selectOption('#g-role', { label: 'Team lead' });
	const opts = await page.locator('#g-scope option:not([disabled])').allInnerTexts();
	check('access: team lead scope offers projects only', opts.length > 0 && opts.every((o) => o.includes('Project')), opts.slice(0, 5));
	await page.selectOption('#g-role', { label: 'Manager' });
	const mOpts = await page.locator('#g-scope option:not([disabled])').allInnerTexts();
	check('access: manager scope excludes the org', mOpts.length > 0 && !mOpts.some((o) => o.includes('Organization')), mOpts.slice(0, 5));
	await page.keyboard.press('Escape');
});
await attempt('access: self-grant blocked', async () => {
	await page.getByRole('button', { name: 'Grant role' }).click();
	await page.fill('#g-person', 'TeamPulse Admin');
	await page.locator('.matches button', { hasText: 'TeamPulse Admin' }).first().click({ timeout: 8000 });
	await selectByText(page, '#g-scope', names.atlas);
	await page.getByRole('button', { name: 'Grant', exact: true }).click();
	await page.waitForTimeout(800);
	const err = await page.locator('dialog[open] .error').allInnerTexts();
	check('access: self-grant blocked with a message', err.some((e) => /yourself/i.test(e)), err);
	await page.keyboard.press('Escape');
});
await settle(page);
const rows = await page.locator('tbody tr').allInnerTexts();
check('access: grants listed with names', [wendy, mark, tara].every((p) => rows.some((r) => r.includes(p.name))), rows.slice(0, 5));
await shot(page, '1-access');

// --- Audit --------------------------------------------------------------------------------------------
await page.goto(APP + '/admin/audit');
await settle(page);
const audit = await page.locator('tbody tr').allInnerTexts();
check('audit: shows role grant events', audit.some((r) => /role|grant/i.test(r)), audit.slice(0, 4));
await shot(page, '1-audit');

// --- Admin cannot see insights (separation of duties) ---
await page.goto(APP + '/analytics');
await settle(page);
check('admin: analytics has no Team tab', (await page.getByRole('radio', { name: 'Team' }).count()) === 0);
await page.goto(APP + '/admin/catalog');
await settle(page);
check('admin: catalog page guarded', await page.getByText('isn’t available to you').isVisible());

writeFileSync(new URL('./.state.json', import.meta.url), JSON.stringify({ sfx, names, ids, admin, people }, null, 2));
summary();
await close();

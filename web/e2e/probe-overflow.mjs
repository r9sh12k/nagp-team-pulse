// Maximum-length, unbroken names everywhere they are shown: no page may scroll sideways (desktop and phone).
import { readFileSync } from 'node:fs';
import { api, check, close, launch, login, settle, summary, APP } from './lib.mjs';

const st = JSON.parse(readFileSync(new URL('./.state.json', import.meta.url)));
const by = (id) => st.people.find((p) => p.id === id);
const word = (n) => 'Pneumonoultramicroscopic'.repeat(10).slice(0, n);
const today = new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
const plus = (d) => new Date(Date.now() + d * 864e5).toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' });
const allow = [/^404 GET \/api\/v1\/challenges\/[^/]+\/progress\/me/, /^404 GET \/api\/v1\/insights\/team-goals/];
await launch();

async function sweep(persona, routes) {
	for (const [w, h] of [[1440, 900], [390, 844]]) {
		const p = await login(persona, { viewport: { width: w, height: h } });
		p.allow.push(...allow);
		for (const r of routes) {
			await p.goto(APP + r);
			await settle(p, 1300);
			const o = await p.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
			check(`${persona.id} ${r} @${w}px: no sideways scroll`, o <= 1, o);
		}
		await p.context().close();
	}
}

// Data with maximum-length names
const m = await login(by('mark'));
const ch = (await api(m, 'POST', '/api/v1/challenges', { scopeNodeId: st.ids.bu, name: word(120), description: word(400), teamLevel: 'PROJECT', activityTypes: ['STEPS'], metric: 'SUM_QUANTITY', startDate: today, endDate: plus(5) })).json;
await api(m, 'POST', `/api/v1/challenges/${ch.id}/publish`);
await api(m, 'POST', '/api/v1/team-goals', { nodeId: st.ids.atlas, name: word(100), activityType: 'STEPS', targetValue: 1000, period: 'WEEKLY', startDate: today });
await m.context().close();
const a = await login(st.admin);
const node = (await api(a, 'POST', '/api/v1/org/nodes', { nodeType: 'PROJECT', parentId: st.ids.account, code: `LONG-${Date.now() % 100000}`, name: word(200) })).json;
await a.context().close();
const e = await login(by('atlas3'));
await api(e, 'POST', `/api/v1/challenges/${ch.id}/enrollments`, { alias: word(40), leaderboardOptIn: true });
await e.context().close();
await new Promise((r) => setTimeout(r, 3000));

await sweep(by('atlas3'), ['/', '/challenges', `/challenges/${ch.id}`, '/team', '/profile']);
await sweep(by('mark'), [`/analytics?tab=team&node=${st.ids.account}`]);
await sweep(st.admin, ['/admin/organization', '/admin/access', '/admin/audit', `/admin/people?q=${encodeURIComponent('Atlas Member')}`]);
console.log('created', ch.id, node?.id);
summary();
await close();

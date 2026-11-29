// Is the BFF write limit (60/min) really per user? User A spends it; user B then writes once.
import { readFileSync } from 'node:fs';
import { api, close, launch, login } from './lib.mjs';

const st = JSON.parse(readFileSync(new URL('./.state.json', import.meta.url)));
const by = (id) => st.people.find((p) => p.id === id);
await launch();
const a = await login(by('atlas5'));
const b = await login(by('atlas6'));
// wait for a fresh minute window
await new Promise((r) => setTimeout(r, (60 - new Date().getSeconds() + 1) * 1000));
const statuses = [];
for (let i = 0; i < 62; i++) statuses.push((await api(a, 'POST', '/api/v1/habits', { name: '' })).status);
console.log('A last statuses:', statuses.slice(-4).join(','), '429s:', statuses.filter((s) => s === 429).length);
const rb = await api(b, 'POST', '/api/v1/habits', { name: '' });
console.log('B first write:', rb.status, rb.status === 429 ? 'SHARED LIMIT (bug)' : 'per-user (ok)');
await close();

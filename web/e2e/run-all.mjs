// Runs the six phases in order against a running stack + dev server; exits non-zero on any failed check.
import { spawnSync } from 'node:child_process';
const phases = ['1-admin', '2-roles', '3-members', '4-outcomes', '5-more', '6-edges'];
let failed = false;
for (const p of phases) {
	console.log(`\n=== ${p}`);
	const r = spawnSync(process.execPath, [new URL(`./${p}.mjs`, import.meta.url).pathname.replace(/^\/(\w:)/, '$1')], { stdio: 'inherit' });
	if (r.status !== 0) failed = true;
}
process.exit(failed ? 1 : 0);

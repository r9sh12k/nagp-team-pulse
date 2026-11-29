/**
 * CloudFront sends `script-src 'self'` (deployment/aws/modules/edge), which blocks the inline bootstrap
 * script SvelteKit writes into the SPA fallback page. This post-build step moves it into a hashed, same-origin
 * file, keeping it a classic script in the same place so `document.currentScript` still finds its mount point.
 */
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const dir = process.argv[2] ?? 'build';
const page = join(dir, 'index.html');
const html = readFileSync(page, 'utf8');

const inline = /<script>([\s\S]*?)<\/script>/g;
let count = 0;
const out = html.replace(inline, (_, code) => {
	const hash = createHash('sha256').update(code).digest('hex').slice(0, 12);
	const file = `_app/immutable/boot.${hash}.js`;
	writeFileSync(join(dir, file), code.trim() + '\n');
	count++;
	return `<script src="/${file}"></script>`;
});

if (count === 0) {
	console.error('externalize-boot: no inline script found in', page);
	process.exit(1);
}
if (/<script>(?!<\/script>)/.test(out)) {
	console.error('externalize-boot: an inline script is still present');
	process.exit(1);
}
writeFileSync(page, out);
console.log(`externalize-boot: moved ${count} inline script(s) out of ${page}`);

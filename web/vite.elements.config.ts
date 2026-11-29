import { copyFileSync, mkdirSync } from 'node:fs';
import { svelte } from '@sveltejs/vite-plugin-svelte';
import { defineConfig } from 'vite';

/**
 * Library build of the shared widgets as custom elements (<tp-progress-ring>, <tp-progress-card>,
 * <tp-trend-chart>, <tp-leaderboard-table>). Light DOM (shadow: 'none') so the governed design tokens
 * (tokens.css, shipped next to the bundle) style them exactly like inside the SPA.
 */
export default defineConfig({
	plugins: [
		svelte({
			configFile: false,
			compilerOptions: { runes: true, css: 'injected' },
			dynamicCompileOptions: ({ filename }) =>
				/[/\\]lib[/\\]elements[/\\]/.test(filename) ? { customElement: true } : undefined
		}),
		{
			name: 'copy-tokens',
			closeBundle() {
				mkdirSync('dist/elements', { recursive: true });
				copyFileSync('src/lib/styles/tokens.css', 'dist/elements/tokens.css');
			}
		}
	],
	build: {
		outDir: 'dist/elements',
		emptyOutDir: true,
		lib: { entry: 'src/lib/elements/index.ts', formats: ['es'], fileName: () => 'teampulse-elements.js' }
	}
});

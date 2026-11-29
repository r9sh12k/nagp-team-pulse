/// <reference types="vitest/config" />
import adapter from '@sveltejs/adapter-static';
import { sveltekit } from '@sveltejs/kit/vite';
import { defineConfig } from 'vite';

/** Local backends when the services run on this machine (see docs/local-deployment.md). */
const BFF = process.env.TP_BFF_URL ?? 'http://localhost:8088';
const IDENTITY = process.env.TP_IDENTITY_URL ?? 'http://localhost:8080';

export default defineConfig({
	plugins: [
		sveltekit({
			compilerOptions: {
				runes: ({ filename }) =>
					filename.split(/[/\\]/).includes('node_modules') ? undefined : true
			},
			// Static SPA on S3 + CloudFront (ADR-005/009). The CloudFront function rewrites extension-less
			// paths to /index.html, so the fallback page is index.html; nothing is prerendered.
			adapter: adapter({ pages: 'build', assets: 'build', fallback: 'index.html', strict: true }),
			paths: { relative: false },
			version: { pollInterval: 5 * 60_000 }
		})
	],
	server: {
		port: 5173,
		strictPort: true,
		// One origin in the browser, like CloudFront (and the local gateway): /bff + /api → BFF, /auth → identity.
		// The browser's Host is kept and X-Forwarded-* added, so redirect URIs stay on http://localhost:5173.
		proxy: {
			'/bff': { target: BFF, xfwd: true },
			'/api': { target: BFF, xfwd: true },
			'/auth': { target: IDENTITY, xfwd: true },
			'/.well-known': { target: IDENTITY, xfwd: true } // OIDC discovery of the issuer (this origin)
		}
	},
	// Never inline assets as data: URLs — the CSP (CloudFront and the local gateway) has no data: in font-src
	build: { target: 'es2022', sourcemap: true, assetsInlineLimit: 0 },
	test: {
		include: ['src/**/*.test.ts'],
		environment: 'node'
	}
});

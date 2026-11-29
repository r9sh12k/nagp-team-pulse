// Shared helpers for the multi-persona E2E run (see README.md in this folder).
import { chromium } from 'playwright-core';
import { mkdirSync } from 'node:fs';

export const APP = process.env.TP_APP_URL ?? 'http://localhost:5173';
export const AUTH = process.env.TP_AUTH_URL ?? APP; // the login page is served on the same origin (gateway or Vite)
export const PASSWORD = process.env.TP_DEMO_PASSWORD ?? 'TeamPulse@2026';
const CHROME = process.env.CHROME_PATH ?? 'C:/Program Files/Google/Chrome/Application/chrome.exe';
export const SHOTS = new URL('./shots/e2e/', import.meta.url).pathname.replace(/^\/(\w:)/, '$1');
mkdirSync(SHOTS, { recursive: true });

export const results = [];
export const problems = [];
export function check(name, ok, detail = '') {
	results.push({ name, ok: !!ok, detail: String(detail ?? '') });
	console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${ok ? '' : '  -> ' + String(detail).slice(0, 300)}`);
	return !!ok;
}
export async function attempt(name, fn) {
	try {
		await fn();
		return true;
	} catch (e) {
		check(name, false, e.message.split('\n')[0]);
		return false;
	}
}

let browser;
export async function launch() {
	browser = await chromium.launch({ executablePath: CHROME, headless: true });
	return browser;
}
export const close = () => browser?.close();

/**
 * Signs in as a persona in a fresh context, the way a person does: the SPA sends the browser to identity-service's
 * login page (via the BFF's OIDC flow), email + password are submitted, and the flow returns to the app.
 * Throws LoginRejected when the login page answers with an error. Expected 4xx can be whitelisted per persona.
 */
export class LoginRejected extends Error {}
export async function login(persona, { viewport = { width: 1440, height: 900 } } = {}) {
	const ctx = await browser.newContext({ viewport });
	const page = await ctx.newPage();
	page.persona = persona.id;
	page.allow = [];
	page.on('pageerror', (e) => problems.push(`[${persona.id}] pageerror ${page.url()} ${e.message}`));
	page.on('console', (m) => {
		if (m.type() !== 'error') return;
		if (/status of (401|404)|favicon/.test(m.text())) return;
		problems.push(`[${persona.id}] console ${page.url().replace(APP, '')} ${m.text()}`);
	});
	page.on('response', (r) => {
		const u = r.url().replace(APP, '');
		if (!u.startsWith('/api/') || r.status() < 400) return;
		if (page.allow.some((re) => re.test(`${r.status()} ${r.request().method()} ${u}`))) return;
		problems.push(`[${persona.id}] http ${r.status()} ${r.request().method()} ${u}`);
	});
	await page.goto(APP + '/');
	await page.waitForURL(AUTH + '/auth/login**', { timeout: 20000 });
	await page.fill('input[name=email]', persona.email);
	await page.fill('input[name=password]', persona.password ?? PASSWORD);
	await page.getByRole('button', { name: 'Sign in' }).click();
	await page.waitForURL((u) => u.href.startsWith(APP) || u.href.includes('/auth/login?error'), { timeout: 30000 });
	if (page.url().includes('/auth/login?error')) {
		const reason = page.url().split('error=')[1];
		await ctx.close();
		throw new LoginRejected(reason);
	}
	await page.waitForSelector('aside nav', { timeout: 30000 });
	return page;
}

export async function settle(page, ms = 700) {
	await page.waitForLoadState('networkidle').catch(() => {});
	await page.waitForTimeout(ms);
}

export async function shot(page, name) {
	await page.screenshot({ path: `${SHOTS}${name}.png`, fullPage: true });
}

/** Picks an <option> whose text contains `text` (NodeSelect labels carry indentation and the level). */
export async function selectByText(page, selector, text) {
	const value = await page.locator(`${selector} option`, { hasText: text }).first().getAttribute('value');
	if (!value) throw new Error(`no option "${text}" in ${selector}`);
	await page.selectOption(selector, value);
}

export async function toast(page, re, timeout = 10000) {
	await page.locator('.toast', { hasText: re }).first().waitFor({ timeout });
}

export async function navLabels(page) {
	return page.locator('aside nav a').allInnerTexts();
}

/** Same-origin API call with the page's session (for assertions only; actions go through the UI). */
export async function api(page, method, path, body) {
	return page.evaluate(
		async ({ method, path, body }) => {
			const xsrf = document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='))?.split('=')[1];
			const r = await fetch(path, {
				method,
				headers: { Accept: 'application/json', 'Content-Type': 'application/json', ...(xsrf ? { 'X-XSRF-TOKEN': decodeURIComponent(xsrf) } : {}) },
				body: body ? JSON.stringify(body) : undefined
			});
			let json = null;
			try {
				json = await r.json();
			} catch {}
			return { status: r.status, json };
		},
		{ method, path, body }
	);
}

export function summary() {
	const failed = results.filter((r) => !r.ok);
	console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
	if (failed.length) console.log('FAILED:\n' + failed.map((f) => ` - ${f.name}: ${f.detail.slice(0, 300)}`).join('\n'));
	console.log('--- unexpected problems ---\n' + ([...new Set(problems)].join('\n') || 'none'));
	if (failed.length) process.exitCode = 1;
}

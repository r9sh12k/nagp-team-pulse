// The sign-in experience itself: login page, errors, lockout, password change, sign-out.
// Uses the demo users from deployment/local/scripts/seed-demo.py.
import { chromium } from 'playwright-core';
import { APP, AUTH, PASSWORD, SHOTS, api, check, close, launch, login, summary } from './lib.mjs';

const CHROME = process.env.CHROME_PATH ?? 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const browser = await chromium.launch({ executablePath: CHROME, headless: true });
const fresh = async () => (await browser.newContext({ viewport: { width: 1280, height: 820 } })).newPage();

// 1. Opening the app goes straight to TeamPulse's own login page
let p = await fresh();
await p.goto(APP + '/challenges');
await p.waitForURL(AUTH + '/auth/login**');
check('login: the app sends signed-out people to the login page', p.url().startsWith(AUTH + '/auth/login'));
check('login: email + password form, no SSO button, no mock IdP', (await p.locator('input[name=email]').count()) === 1
	&& (await p.locator('input[name=password]').count()) === 1 && (await p.getByText('SSO').count()) === 0);
await p.screenshot({ path: SHOTS + 'login-page.png' });

// 2. Wrong password: generic message, email kept (and HTML-escaped), password cleared
const tricky = 'daniel.brooks@teampulse.local"><b id="x">';
await p.fill('input[name=email]', tricky);
await p.fill('input[name=password]', 'not-the-password-1');
await p.getByRole('button', { name: 'Sign in' }).click();
await p.waitForURL('**/auth/login?error=invalid');
check('login: wrong password → generic message', await p.getByText('That email and password don’t match').isVisible());
check('login: typed email kept for the retry', (await p.inputValue('input[name=email]')) === tricky);
check('login: echoed email is escaped (no injected element)', (await p.locator('#x').count()) === 0);
check('login: password field cleared', (await p.inputValue('input[name=password]')) === '');
await p.screenshot({ path: SHOTS + 'login-error.png' });

// 3. Right password → back into the app where they started
await p.fill('input[name=email]', 'daniel.brooks@teampulse.local');
await p.fill('input[name=password]', PASSWORD);
await p.getByRole('button', { name: 'Sign in' }).click();
await p.waitForURL(APP + '/**');
await p.waitForSelector('aside nav');
check('login: success lands in the app', p.url().startsWith(APP));
check('login: signed in as Daniel', (await p.locator('aside .who strong').innerText()).includes('Daniel Brooks'));

// 4. Change password in Profile, sign out, sign in with the new one, change it back
const NEW = 'Brooks@Walks2026';
await p.goto(APP + '/profile');
await p.waitForSelector('#pw-current');
await p.fill('#pw-current', 'wrong-current-1');
await p.fill('#pw-new', NEW);
await p.fill('#pw-repeat', NEW);
await p.getByRole('button', { name: 'Change password' }).click();
await p.waitForTimeout(1200);
check('profile: wrong current password shown inline', await p.getByText('Current password is incorrect').isVisible());
await p.fill('#pw-current', PASSWORD);
await p.fill('#pw-repeat', NEW + 'x');
await p.getByRole('button', { name: 'Change password' }).click();
check('profile: mismatch caught before sending', await p.getByText('don’t match').isVisible());
await p.fill('#pw-repeat', NEW);
await p.getByRole('button', { name: 'Change password' }).click();
await p.locator('.toast', { hasText: 'Password changed' }).waitFor({ timeout: 8000 });
check('profile: password changed', true);
await p.locator('header.topbar .menu .trigger').click();
await p.getByRole('menuitem', { name: 'Sign out' }).click();
await p.waitForURL('**/auth/login**', { timeout: 20000 });
check('sign out: ends on the login page', await p.locator('input[name=password]').isVisible());
await p.fill('input[name=email]', 'daniel.brooks@teampulse.local');
await p.fill('input[name=password]', PASSWORD);
await p.getByRole('button', { name: 'Sign in' }).click();
await p.waitForURL('**/auth/login?error=invalid');
check('sign in: old password no longer works', true);
await p.fill('input[name=password]', NEW);
await p.getByRole('button', { name: 'Sign in' }).click();
await p.waitForURL(APP + '/**');
await p.waitForSelector('aside nav');
check('sign in: new password works', true);
await p.goto(APP + '/profile');
await p.waitForSelector('#pw-current');
await p.fill('#pw-current', NEW);
await p.fill('#pw-new', PASSWORD);
await p.fill('#pw-repeat', PASSWORD);
await p.getByRole('button', { name: 'Change password' }).click();
await p.locator('.toast', { hasText: 'Password changed' }).waitFor({ timeout: 8000 });
await p.context().close();

// 5. Lockout after 5 wrong attempts (on a throwaway: Mia), then the right password is refused too
p = await fresh();
await p.goto(APP + '/');
await p.waitForURL(AUTH + '/auth/login**');
for (let i = 0; i < 5; i++) {
	await p.fill('input[name=email]', 'mia.rossi@teampulse.local');
	await p.fill('input[name=password]', `wrong-guess-${i}x`);
	await p.getByRole('button', { name: 'Sign in' }).click();
	await p.waitForURL('**/auth/login?error=**');
}
check('lockout: 5th wrong attempt locks', p.url().includes('error=locked') && (await p.getByText('locked for a few minutes').isVisible()));
await p.fill('input[name=password]', PASSWORD);
await p.getByRole('button', { name: 'Sign in' }).click();
await p.waitForURL('**/auth/login?error=**');
check('lockout: even the right password is refused while locked', p.url().includes('error=locked'));
await p.screenshot({ path: SHOTS + 'login-locked.png' });
await p.context().close();

// An admin resetting the password clears the lock (and leaves the demo user usable)
await launch();
const admin = await login({ id: 'admin', email: 'admin@teampulse.local' });
const mia = (await api(admin, 'GET', '/api/v1/employees?q=mia.rossi%40teampulse.local')).json.items[0];
const reset = await api(admin, 'PUT', `/api/v1/employees/${mia.id}/password`, { password: PASSWORD });
check('lockout: an admin password reset unlocks the account', reset.status === 204, reset.status);
const back = await login({ id: 'mia', email: 'mia.rossi@teampulse.local' }).then(() => true, (e) => e.message);
check('lockout: Mia can sign in again', back === true, back);
await close();

summary();
await browser.close();

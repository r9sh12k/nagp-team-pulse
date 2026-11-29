import { ApiError, csrfToken, setCsrfToken, setUnauthorizedHandler } from '#lib/api/client.ts';
import { bff } from '#lib/api/endpoints.ts';
import { setDisplayTimeZone } from '#lib/utils/format.ts';
import type { Permission, Profile } from '#lib/api/types.ts';
import { canAnywhere, canAt, parseGrants, permissionsOf, scopesFor, type Grant } from './grants';

type Status = 'loading' | 'authenticated' | 'anonymous' | 'expired' | 'error';

/** The signed-in employee, from GET /bff/me (profile + grants for role-based navigation). */
class Session {
	status = $state<Status>('loading');
	profile = $state<Profile | null>(null);
	grants = $derived<Grant[]>(parseGrants(this.profile?.grants));
	permissions = $derived<Set<Permission>>(permissionsOf(this.grants));
	firstName = $derived((this.profile?.displayName ?? '').split(/\s+/)[0] ?? '');

	constructor() {
		setUnauthorizedHandler(() => {
			if (this.status === 'authenticated') this.status = 'expired';
		});
	}

	async load() {
		this.status = 'loading';
		try {
			const me = await bff.me();
			this.profile = me.profile;
			setDisplayTimeZone(me.profile.timezone);
			setCsrfToken(me.csrfToken);
			this.status = 'authenticated';
		} catch (err) {
			this.profile = null;
			this.status = err instanceof ApiError && err.status === 401 ? 'anonymous' : 'error';
		}
	}

	can(permission: Permission): boolean {
		return canAnywhere(this.grants, permission);
	}

	canAt(permission: Permission, path: string | null | undefined): boolean {
		return !!path && canAt(this.grants, permission, path);
	}

	scopes(permission: Permission): Grant[] {
		return scopesFor(this.grants, permission);
	}

	/** Full-page navigation into the OIDC flow; the BFF returns to the SPA afterwards. */
	signIn() {
		location.assign('/bff/login');
	}

	/**
	 * POST /bff/logout as a real form submission so the browser follows the RP-initiated logout redirects
	 * (BFF → identity-service end-session → back to the SPA).
	 */
	signOut() {
		const form = document.createElement('form');
		form.method = 'POST';
		form.action = '/bff/logout';
		const token = csrfToken();
		if (token) {
			const input = document.createElement('input');
			input.type = 'hidden';
			input.name = '_csrf';
			input.value = token;
			form.append(input);
		}
		document.body.append(form);
		form.submit();
	}
}

export const session = new Session();

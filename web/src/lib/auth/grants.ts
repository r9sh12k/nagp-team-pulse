import type { NodeType, Permission, Role } from '#lib/api/types.ts';

/**
 * Client mirror of tp-starter-security (RolePermissions v1 + Grant.covers). It only decides what the UI
 * *offers* — every service re-checks the token, so a stale or tampered mirror can hide UI but never grant access.
 */

export const ROLE_PERMISSIONS: Record<Role, readonly Permission[]> = {
	EMPLOYEE: [],
	TEAM_LEAD: ['TEAM_GOAL_MANAGE', 'CHALLENGE_MANAGE', 'INSIGHT_VIEW_AGGREGATES'],
	MANAGER: ['TEAM_GOAL_MANAGE', 'CHALLENGE_MANAGE', 'INSIGHT_VIEW_AGGREGATES'],
	WELLNESS_ADMIN: ['TEAM_GOAL_MANAGE', 'CHALLENGE_MANAGE', 'INSIGHT_VIEW_AGGREGATES', 'CATALOG_MANAGE', 'BADGE_MANAGE'],
	ORG_ADMIN: ['ORG_MANAGE', 'AUDIT_VIEW'],
	SUPPORT_OPS: ['OPS_TOOLING']
};

export const ROLE_SCOPES: Record<Role, readonly NodeType[]> = {
	EMPLOYEE: [],
	TEAM_LEAD: ['PROJECT'],
	MANAGER: ['PROJECT', 'ACCOUNT', 'BU'],
	WELLNESS_ADMIN: ['BU', 'ORG'],
	ORG_ADMIN: ['ORG'],
	SUPPORT_OPS: ['ORG']
};

export const ROLE_LABELS: Record<Role, string> = {
	EMPLOYEE: 'Employee',
	TEAM_LEAD: 'Team lead',
	MANAGER: 'Manager',
	WELLNESS_ADMIN: 'Wellness admin',
	ORG_ADMIN: 'Org admin',
	SUPPORT_OPS: 'Support ops'
};

export interface Grant {
	role: Role;
	/** Materialized path /{org}/{bu}/{account}/{project} of the scope node. */
	path: string;
	/** The scope node: the last path segment. */
	nodeId: string;
}

/** Parses "ROLE:/path" claims; malformed or unknown entries are dropped. */
export function parseGrants(claims: readonly string[] | null | undefined): Grant[] {
	const out: Grant[] = [];
	for (const claim of claims ?? []) {
		const i = claim.indexOf(':');
		if (i <= 0) continue;
		const role = claim.slice(0, i) as Role;
		const path = claim.slice(i + 1);
		if (!(role in ROLE_PERMISSIONS) || !path.startsWith('/')) continue;
		const segments = path.split('/').filter(Boolean);
		if (segments.length === 0) continue;
		out.push({ role, path, nodeId: segments[segments.length - 1] });
	}
	return out;
}

/** A grant covers its own node and every descendant (segment-boundary prefix match). */
export function covers(grantPath: string, targetPath: string): boolean {
	return targetPath === grantPath || targetPath.startsWith(grantPath + '/');
}

export function permits(grant: Grant, permission: Permission): boolean {
	return ROLE_PERMISSIONS[grant.role].includes(permission);
}

export function canAnywhere(grants: readonly Grant[], permission: Permission): boolean {
	return grants.some((g) => permits(g, permission));
}

export function canAt(grants: readonly Grant[], permission: Permission, targetPath: string): boolean {
	return grants.some((g) => permits(g, permission) && covers(g.path, targetPath));
}

/** The scope roots where a permission applies, without nested duplicates (a BU grant hides its projects). */
export function scopesFor(grants: readonly Grant[], permission: Permission): Grant[] {
	const matching = grants.filter((g) => permits(g, permission));
	return matching.filter(
		(g, i) => !matching.some((other, j) => j !== i && other.path !== g.path && covers(other.path, g.path))
	);
}

export function permissionsOf(grants: readonly Grant[]): Set<Permission> {
	return new Set(grants.flatMap((g) => ROLE_PERMISSIONS[g.role]));
}

import { describe, expect, it } from 'vitest';
import { canAnywhere, canAt, covers, parseGrants, permissionsOf, scopesFor } from './grants';

const ORG = '/o1';
const BU = '/o1/b1';
const PROJECT = '/o1/b1/a1/p1';

describe('grants', () => {
	it('parses role:path claims and drops malformed ones', () => {
		const grants = parseGrants([`MANAGER:${BU}`, 'nonsense', 'UNKNOWN:/x', 'TEAM_LEAD:', `ORG_ADMIN:${ORG}`]);
		expect(grants).toEqual([
			{ role: 'MANAGER', path: BU, nodeId: 'b1' },
			{ role: 'ORG_ADMIN', path: ORG, nodeId: 'o1' }
		]);
	});

	it('covers the node and its subtree on segment boundaries only', () => {
		expect(covers(BU, BU)).toBe(true);
		expect(covers(BU, PROJECT)).toBe(true);
		expect(covers(BU, '/o1/b10')).toBe(false);
		expect(covers(PROJECT, BU)).toBe(false);
	});

	it('keeps separation of duties: ORG_ADMIN has no insight access', () => {
		const grants = parseGrants([`ORG_ADMIN:${ORG}`]);
		expect(canAnywhere(grants, 'ORG_MANAGE')).toBe(true);
		expect(canAnywhere(grants, 'INSIGHT_VIEW_AGGREGATES')).toBe(false);
		expect(permissionsOf(grants)).toEqual(new Set(['ORG_MANAGE', 'AUDIT_VIEW']));
	});

	it('scopes a permission to the grant subtree', () => {
		const grants = parseGrants([`TEAM_LEAD:${PROJECT}`]);
		expect(canAt(grants, 'CHALLENGE_MANAGE', PROJECT)).toBe(true);
		expect(canAt(grants, 'CHALLENGE_MANAGE', BU)).toBe(false);
	});

	it('collapses nested scopes to their roots', () => {
		const grants = parseGrants([`TEAM_LEAD:${PROJECT}`, `MANAGER:${BU}`, 'MANAGER:/o1/b2']);
		expect(scopesFor(grants, 'INSIGHT_VIEW_AGGREGATES').map((g) => g.path)).toEqual([BU, '/o1/b2']);
	});
});

import type { Component } from 'svelte';
import {
	Activity,
	Award,
	Bell,
	ChartLine,
	House,
	KeyRound,
	Network,
	ScrollText,
	Tags,
	Target,
	Trophy,
	Users
} from '@lucide/svelte';
import type { Permission } from '#lib/api/types.ts';

export interface NavItem {
	href: string;
	label: string;
	icon: Component<{ size?: number; strokeWidth?: number }>;
	/** Shown only when the user holds this permission somewhere (role-based navigation). */
	requires?: Permission;
	/** Alternative permissions, any of which grants the item. */
	requiresAny?: Permission[];
	keywords?: string;
}

export interface NavSection {
	label?: string;
	items: NavItem[];
}

export const NAV: NavSection[] = [
	{
		items: [
			{ href: '/', label: 'Today', icon: House, keywords: 'home dashboard' },
			{ href: '/habits', label: 'Habits', icon: Target, keywords: 'goals personal' },
			{ href: '/activity', label: 'Activity', icon: Activity, keywords: 'history log' },
			{ href: '/challenges', label: 'Challenges', icon: Trophy, keywords: 'competition leaderboard' },
			{ href: '/team', label: 'Team goals', icon: Users, keywords: 'team shared' },
			{ href: '/analytics', label: 'Analytics', icon: ChartLine, keywords: 'insights trends' }
		]
	},
	{
		label: 'Admin',
		items: [
			{ href: '/admin/organization', label: 'Organization', icon: Network, requires: 'ORG_MANAGE', keywords: 'hierarchy bu account project' },
			{ href: '/admin/people', label: 'People', icon: Users, requires: 'ORG_MANAGE', keywords: 'employees import' },
			{ href: '/admin/access', label: 'Access', icon: KeyRound, requires: 'ORG_MANAGE', keywords: 'roles grants' },
			{ href: '/admin/audit', label: 'Audit log', icon: ScrollText, requires: 'AUDIT_VIEW' },
			{ href: '/admin/catalog', label: 'Activity catalog', icon: Tags, requires: 'CATALOG_MANAGE', keywords: 'types' },
			{ href: '/admin/badges', label: 'Badges', icon: Award, requires: 'BADGE_MANAGE', keywords: 'rules' }
		]
	}
];

export const SECONDARY: NavItem[] = [{ href: '/notifications', label: 'Notifications', icon: Bell, keywords: 'inbox' }];

export function allowed(item: NavItem, has: (p: Permission) => boolean): boolean {
	if (item.requires && !has(item.requires)) return false;
	if (item.requiresAny && !item.requiresAny.some(has)) return false;
	return true;
}

export function isActive(href: string, pathname: string): boolean {
	return href === '/' ? pathname === '/' : pathname === href || pathname.startsWith(href + '/');
}

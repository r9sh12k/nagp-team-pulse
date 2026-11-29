<script lang="ts">
	import { ScrollText } from '@lucide/svelte';
	import { page } from '$app/state';
	import { identity } from '#lib/api/endpoints.ts';
	import type { AuditEventView } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { ROLE_LABELS } from '#lib/auth/grants.ts';
	import type { Role } from '#lib/api/types.ts';
	import { humanize } from '#lib/stores/catalog.svelte.ts';
	import { org } from '#lib/stores/org.svelte.ts';
	import { addDays, dateTime, todayIn } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import { setParams } from '#lib/utils/url.svelte.ts';
	import { sanitizeRange } from '#lib/utils/params.ts';
	import DateRangeFilter from '#lib/components/filters/DateRangeFilter.svelte';
	import FilterBar from '#lib/components/filters/FilterBar.svelte';
	import Guard from '#lib/components/Guard.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';

	const today = $derived(todayIn(session.profile?.timezone));
	const sp = $derived(page.url.searchParams);
	const range = $derived(sanitizeRange(sp.get('from') ?? addDays(today, -6), sp.get('to') ?? today));
	const from = $derived(range.from ?? addDays(today, -6));
	const to = $derived(range.to ?? today);

	let extra = $state<AuditEventView[]>([]);
	let cursor = $state<string | null>(null);
	let loadingMore = $state(false);
	let openRow = $state<string | null>(null);

	const list = resource(async (signal) => {
		if (!session.can('AUDIT_VIEW')) return [];
		const res = await identity.audit({ from, to, limit: 50 }, { signal });
		extra = [];
		cursor = res.nextCursor;
		return res.items;
	});
	const items = $derived([...(list.data ?? []), ...extra]);

	async function more() {
		if (!cursor) return;
		loadingMore = true;
		// The filters may change while this page loads: then the result belongs to the old list
		const base = list.data;
		try {
			const res = await identity.audit({ from, to, limit: 50, cursor });
			if (list.data !== base) return;
			extra = [...extra, ...res.items];
			cursor = res.nextCursor;
		} finally {
			loadingMore = false;
		}
	}

	// Names for the people the events mention (actors and employee targets), fetched once each.
	let names = $state(new Map<string, string>());
	$effect(() => {
		const ids = new Set<string>();
		for (const e of items) {
			if (e.actorId) ids.add(e.actorId);
			if (e.targetType === 'EMPLOYEE' && e.targetId) ids.add(e.targetId);
			const d = parse(e.details);
			if (typeof d.employeeId === 'string') ids.add(d.employeeId);
		}
		const missing = [...ids].filter((id) => !names.has(id));
		if (!missing.length) return;
		Promise.all(missing.map((id) => identity.employee(id).then((v) => v.displayName).catch(() => null))).then((found) => {
			const next = new Map(names);
			missing.forEach((id, i) => next.set(id, found[i] ?? `…${id.slice(-6)}`));
			names = next;
		});
	});

	function parse(details: string | null): Record<string, unknown> {
		try {
			return details ? JSON.parse(details) : {};
		} catch {
			return {};
		}
	}

	const person = (id: unknown) => (typeof id === 'string' ? (names.get(id) ?? '…') : '');

	/** "Manager for Mark at QA Unit" instead of a bare id (UUIDv7 prefixes are timestamps and all look alike). */
	function target(e: AuditEventView): string {
		const d = parse(e.details);
		switch (e.targetType) {
			case 'ORG_NODE':
				return org.name(e.targetId) || `Node …${e.targetId?.slice(-6)}`;
			case 'EMPLOYEE':
				return person(e.targetId);
			case 'ROLE_ASSIGNMENT': {
				const role = typeof d.role === 'string' && d.role in ROLE_LABELS ? ROLE_LABELS[d.role as Role] : 'Role';
				const where = typeof d.scopeNodeId === 'string' ? ` at ${org.name(d.scopeNodeId)}` : '';
				return d.employeeId ? `${role} for ${person(d.employeeId)}${where}` : `${role}${where}`;
			}
			default:
				return `${humanize(e.targetType)} …${e.targetId?.slice(-6) ?? ''}`;
		}
	}

	function pretty(details: string | null): string {
		if (!details) return '';
		try {
			return JSON.stringify(JSON.parse(details), null, 2);
		} catch {
			return details;
		}
	}
</script>

<Guard permission="AUDIT_VIEW">
	<div class="stack">
		<PageHeader title="Audit log" />
		<FilterBar>
			<DateRangeFilter {from} {to} {today} clearable={false} presets={[1, 7, 30, 90]} onchange={(r) => setParams(r)} />
		</FilterBar>

		{#if list.error}
			<ErrorState error={list.error} onretry={list.reload} />
		{:else if list.loading}
			<Skeleton count={8} height="40px" />
		{:else if items.length === 0}
			<Card><EmptyState icon={ScrollText} title="No events in this range" /></Card>
		{:else}
			<div class="table-wrap">
				<table class="table">
					<thead><tr><th>When</th><th>Action</th><th>Target</th><th>Actor</th></tr></thead>
					<tbody>
						{#each items as e (e.id)}
							<tr class="click" onclick={() => (openRow = openRow === e.id ? null : e.id)} aria-expanded={openRow === e.id}>
								<td class="subtle num nowrap">{dateTime(e.createdAt)}</td>
								<td><strong class="act">{humanize(e.action)}</strong></td>
								<td>{target(e)}</td>
								<td class="subtle">{e.actorId ? person(e.actorId) : 'System'}</td>
							</tr>
							{#if openRow === e.id && e.details}
								<tr class="details"><td colspan="4"><pre>{pretty(e.details)}</pre></td></tr>
							{/if}
						{/each}
					</tbody>
				</table>
			</div>
			{#if cursor}<div class="more"><Button loading={loadingMore} onclick={more}>Load more</Button></div>{/if}
		{/if}
	</div>
</Guard>

<style>
	.click {
		cursor: pointer;
	}

	.nowrap {
		white-space: nowrap;
	}

	.act {
		font-weight: 500;
	}

	.details td {
		background: var(--tp-surface-2);
	}

	pre {
		margin: 0;
		font-family: var(--tp-font-mono);
		font-size: var(--tp-text-xs);
		white-space: pre-wrap;
		color: var(--tp-text-2);
	}

	.more {
		display: flex;
		justify-content: center;
	}
</style>

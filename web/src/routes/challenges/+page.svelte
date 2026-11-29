<script lang="ts">
	import { CalendarRange, Plus, Trophy, Users } from '@lucide/svelte';
	import { page } from '$app/state';
	import { challenges } from '#lib/api/endpoints.ts';
	import type { Challenge, ChallengeStatus } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { METRIC_LABEL, STATUS_LABEL, STATUS_TONE } from '#lib/challenge.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { NODE_LABELS, org } from '#lib/stores/org.svelte.ts';
	import { dateRange, daysBetween, todayIn } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import { setParams } from '#lib/utils/url.svelte.ts';
	import { allowedValues, sanitizeRange } from '#lib/utils/params.ts';

	import DateRangeFilter from '#lib/components/filters/DateRangeFilter.svelte';
	import FilterBar from '#lib/components/filters/FilterBar.svelte';
	import MultiFilter from '#lib/components/filters/MultiFilter.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Pill from '#lib/components/ui/Pill.svelte';
	import Segmented from '#lib/components/ui/Segmented.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';

	const canManage = $derived(session.can('CHALLENGE_MANAGE'));
	const today = $derived(todayIn(session.profile?.timezone));
	const sp = $derived(page.url.searchParams);
	const view = $derived<'eligible' | 'managed'>(canManage && sp.get('view') === 'managed' ? 'managed' : 'eligible');
	const statuses = $derived(
		allowedValues(sp.getAll('status'), ['DRAFT', 'PUBLISHED', 'ACTIVE', 'COMPLETED', 'CANCELLED'] as ChallengeStatus[])
	);
	const types = $derived(
		catalog.loaded ? allowedValues(sp.getAll('activityType'), catalog.types.map((t) => t.code)) : sp.getAll('activityType')
	);
	const range = $derived(sanitizeRange(sp.get('from'), sp.get('to')));
	const from = $derived(range.from);
	const to = $derived(range.to);
	const filtered = $derived(statuses.length > 0 || types.length > 0 || !!from);

	const statusOptions = $derived(
		(view === 'managed'
			? (['DRAFT', 'PUBLISHED', 'ACTIVE', 'COMPLETED', 'CANCELLED'] as ChallengeStatus[])
			: (['PUBLISHED', 'ACTIVE', 'COMPLETED'] as ChallengeStatus[])
		).map((s) => ({ value: s, label: STATUS_LABEL[s] }))
	);

	let extra = $state<Challenge[]>([]);
	let cursor = $state<string | null>(null);
	let loadingMore = $state(false);

	const query = $derived({
		view,
		status: statuses,
		activityType: types,
		from: from ?? undefined,
		to: to ?? undefined,
		limit: 24
	});

	const list = resource(async (signal) => {
		const res = await challenges.list(query, { signal });
		extra = [];
		cursor = res.nextCursor;
		return res.items;
	});

	const ORDER: Record<ChallengeStatus, number> = { ACTIVE: 0, PUBLISHED: 1, DRAFT: 2, COMPLETED: 3, CANCELLED: 4 };
	const items = $derived(
		[...(list.data ?? []), ...extra].sort(
			(a, b) => ORDER[a.status] - ORDER[b.status] || a.startDate.localeCompare(b.startDate)
		)
	);

	async function more() {
		if (!cursor) return;
		loadingMore = true;
		// The filters may change while this page loads: then the result belongs to the old list
		const base = list.data;
		try {
			const res = await challenges.list({ ...query, cursor });
			if (list.data !== base) return;
			extra = [...extra, ...res.items];
			cursor = res.nextCursor;
		} finally {
			loadingMore = false;
		}
	}

	function timing(c: Challenge): string {
		if (c.status === 'ACTIVE') {
			const left = daysBetween(today, c.endDate);
			return left <= 0 ? 'Ends today' : `${left} ${left === 1 ? 'day' : 'days'} left`;
		}
		if (c.status === 'PUBLISHED') {
			const until = daysBetween(today, c.startDate);
			return until <= 0 ? 'Starts today' : `Starts in ${until} ${until === 1 ? 'day' : 'days'}`;
		}
		return dateRange(c.startDate, c.endDate);
	}

	function elapsed(c: Challenge): number {
		const total = Math.max(1, daysBetween(c.startDate, c.endDate) + 1);
		return Math.max(0, Math.min(100, ((daysBetween(c.startDate, today) + 1) / total) * 100));
	}
</script>

<div class="stack">
	<PageHeader title="Challenges">
		{#snippet actions()}
			{#if canManage}
				<Button variant="primary" href="/challenges/new"><Plus />New challenge</Button>
			{/if}
		{/snippet}
	</PageHeader>

	<FilterBar active={filtered} onreset={() => setParams({ status: null, activityType: null, from: null, to: null })}>
		<MultiFilter label="Status" options={statusOptions} selected={statuses} onchange={(v) => setParams({ status: v })} />
		<MultiFilter
			label="Activity"
			options={catalog.types.filter((t) => !t.sensitive).map((t) => ({ value: t.code, label: t.name, color: catalog.color(t.code) }))}
			selected={types}
			onchange={(v) => setParams({ activityType: v })}
		/>
		<DateRangeFilter {from} {to} {today} onchange={(r) => setParams(r)} />
		{#snippet end()}
			{#if canManage}
				<Segmented
					label="Which challenges"
					value={view}
					onchange={(v) => setParams({ view: v === 'managed' ? 'managed' : null, status: null })}
					options={[
						{ value: 'eligible', label: 'For me' },
						{ value: 'managed', label: 'Managed by me' }
					]}
				/>
			{/if}
		{/snippet}
	</FilterBar>

	{#if list.error}
		<ErrorState error={list.error} onretry={list.reload} />
	{:else if list.loading}
		<div class="grid grid-3">
			{#each { length: 6 }, i (i)}<Skeleton height="190px" radius="14px" />{/each}
		</div>
	{:else if items.length === 0}
		<Card>
			<EmptyState
				icon={Trophy}
				title={filtered ? 'No challenges match' : view === 'managed' ? 'You haven’t created a challenge yet' : 'No challenges right now'}
				message={filtered ? 'Try fewer filters.' : view === 'managed' ? undefined : 'New ones for your team will show up here.'}
			>
				{#if canManage && !filtered}<Button variant="primary" href="/challenges/new"><Plus />New challenge</Button>{/if}
			</EmptyState>
		</Card>
	{:else}
		<div class="grid grid-3">
			{#each items as c (c.id)}
				<a class="ch" href="/challenges/{c.id}">
					<div class="row">
						<Pill tone={STATUS_TONE[c.status]} dot={c.status === 'ACTIVE'}>{STATUS_LABEL[c.status]}</Pill>
						<span class="spacer"></span>
						<span class="types">
							{#each c.activityTypes.slice(0, 4) as t (t)}<i style:background={catalog.color(t)} title={catalog.name(t)}></i>{/each}
						</span>
					</div>
					<h3>{c.name}</h3>
					{#if c.description}<p class="desc">{c.description}</p>{/if}
					<div class="meta">
						<span><CalendarRange size={13} />{timing(c)}</span>
						<span><Users size={13} />{NODE_LABELS[c.teamLevel]} teams · {org.name(c.scopeNodeId)}</span>
					</div>
					{#if c.status === 'ACTIVE'}
						<div class="time" aria-label="Time elapsed"><i style:width="{elapsed(c)}%"></i></div>
					{:else}
						<div class="metric subtle">{METRIC_LABEL[c.metric]}</div>
					{/if}
				</a>
			{/each}
		</div>
		{#if cursor}
			<div class="more"><Button loading={loadingMore} onclick={more}>Load more</Button></div>
		{/if}
	{/if}
</div>

<style>
	.ch {
		display: flex;
		flex-direction: column;
		gap: var(--tp-space-3);
		padding: var(--tp-space-5);
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		box-shadow: var(--tp-shadow-sm);
		transition:
			border-color var(--tp-duration) var(--tp-ease),
			box-shadow var(--tp-duration) var(--tp-ease),
			transform var(--tp-duration) var(--tp-ease);
	}

	.ch:hover {
		border-color: var(--tp-border-strong);
		box-shadow: var(--tp-shadow-md);
		transform: translateY(-1px);
	}

	.types {
		display: flex;
		gap: 4px;
	}

	.types i {
		width: 8px;
		height: 8px;
		border-radius: 50%;
	}

	h3 {
		font-size: var(--tp-text-lg);
		line-height: 1.3;
	}

	.desc {
		color: var(--tp-text-2);
		font-size: var(--tp-text-sm);
		display: -webkit-box;
		-webkit-line-clamp: 2;
		line-clamp: 2;
		-webkit-box-orient: vertical;
		overflow: hidden;
	}

	.meta {
		display: grid;
		gap: 4px;
		margin-top: auto;
		font-size: var(--tp-text-sm);
		color: var(--tp-text-2);
	}

	.meta span {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		overflow: hidden;
		white-space: nowrap;
		text-overflow: ellipsis;
	}

	.meta :global(svg) {
		color: var(--tp-text-3);
		flex: none;
	}

	.time {
		height: 4px;
		border-radius: 2px;
		background: var(--tp-surface-3);
		overflow: hidden;
	}

	.time i {
		display: block;
		height: 100%;
		background: var(--tp-success);
		border-radius: 2px;
	}

	.metric {
		font-size: var(--tp-text-xs);
	}

	.more {
		display: flex;
		justify-content: center;
	}
</style>

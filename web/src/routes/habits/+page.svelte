<script lang="ts">
	import { Bell, Pause, Plus, Target } from '@lucide/svelte';
	import { page } from '$app/state';
	import { habits, tracking } from '#lib/api/endpoints.ts';
	import type { Habit, HabitStatus } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { activityLog } from '#lib/stores/activity.svelte.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { num, todayIn, unit as unitLabel } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import { setParams } from '#lib/utils/url.svelte.ts';
	import { allowedValues, sanitizeRange } from '#lib/utils/params.ts';

	import DateRangeFilter from '#lib/components/filters/DateRangeFilter.svelte';
	import FilterBar from '#lib/components/filters/FilterBar.svelte';
	import MultiFilter from '#lib/components/filters/MultiFilter.svelte';
	import SearchInput from '#lib/components/filters/SearchInput.svelte';
	import HabitForm from '#lib/components/HabitForm.svelte';
	import TypeTag from '#lib/components/TypeTag.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Pill from '#lib/components/ui/Pill.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';
	import ProgressRing from '#lib/components/widgets/ProgressRing.svelte';

	const STATUSES: { value: HabitStatus; label: string }[] = [
		{ value: 'ACTIVE', label: 'Active' },
		{ value: 'PAUSED', label: 'Paused' },
		{ value: 'ARCHIVED', label: 'Archived' }
	];

	// Reactive filters, derived from the URL (shareable, survive reloads)
	const sp = $derived(page.url.searchParams);
	// Sanitised: a hand-edited or stale URL degrades to the nearest valid filter instead of a 400 page
	const types = $derived(
		catalog.loaded ? allowedValues(sp.getAll('activityType'), catalog.types.map((t) => t.code)) : sp.getAll('activityType')
	);
	const statuses = $derived(allowedValues(sp.getAll('status'), STATUSES.map((s) => s.value)));
	const q = $derived((sp.get('q') ?? '').trim().length >= 2 ? (sp.get('q') ?? '').trim() : '');
	const range = $derived(sanitizeRange(sp.get('from'), sp.get('to')));
	const from = $derived(range.from);
	const to = $derived(range.to);
	const filtered = $derived(types.length > 0 || statuses.length > 0 || !!q || !!from);
	const today = $derived(todayIn(session.profile?.timezone));

	let formOpen = $state(false);
	let extra = $state<Habit[]>([]);
	let cursor = $state<string | null>(null);
	let loadingMore = $state(false);

	$effect(() => {
		if (sp.get('new') === '1') {
			formOpen = true;
			setParams({ new: null });
		}
	});

	const list = resource(async (signal) => {
		const res = await habits.list(
			{
				activityType: types,
				status: statuses.length ? statuses : ['ACTIVE', 'PAUSED'],
				q: q || undefined,
				from: from ?? undefined,
				to: to ?? undefined,
				limit: 24
			},
			{ signal }
		);
		extra = [];
		cursor = res.nextCursor;
		return res.items;
	});

	const progress = resource((signal) => {
		void activityLog.version;
		return tracking.progress(today, { signal });
	}, { keepPrevious: true });

	const progressById = $derived(new Map((progress.data ?? []).map((p) => [p.habitId, p])));
	const items = $derived([...(list.data ?? []), ...extra]);

	async function more() {
		if (!cursor) return;
		loadingMore = true;
		// The filters may change while this page loads: then the result belongs to the old list
		const base = list.data;
		try {
			const res = await habits.list({
				activityType: types,
				status: statuses.length ? statuses : ['ACTIVE', 'PAUSED'],
				q: q || undefined,
				from: from ?? undefined,
				to: to ?? undefined,
				limit: 24,
				cursor
			});
			if (list.data !== base) return;
			extra = [...extra, ...res.items];
			cursor = res.nextCursor;
		} finally {
			loadingMore = false;
		}
	}
</script>

<div class="stack">
	<PageHeader title="Habits">
		{#snippet actions()}
			<Button variant="primary" onclick={() => (formOpen = true)}><Plus />New habit</Button>
		{/snippet}
	</PageHeader>

	<FilterBar active={filtered} onreset={() => setParams({ activityType: null, status: null, q: null, from: null, to: null })}>
		<SearchInput value={q} placeholder="Search habits" onsearch={(v) => setParams({ q: v })} />
		<MultiFilter
			label="Activity"
			options={catalog.types.map((t) => ({ value: t.code, label: t.name, color: catalog.color(t.code) }))}
			selected={types}
			onchange={(v) => setParams({ activityType: v })}
		/>
		<MultiFilter label="Status" options={STATUSES} selected={statuses} onchange={(v) => setParams({ status: v })} />
		<DateRangeFilter {from} {to} {today} onchange={(r) => setParams(r)} />
	</FilterBar>

	{#if list.error}
		<ErrorState error={list.error} onretry={list.reload} />
	{:else if list.loading}
		<div class="grid grid-3">
			{#each { length: 6 }, i (i)}<Skeleton height="148px" radius="14px" />{/each}
		</div>
	{:else if items.length === 0}
		<Card>
			{#if filtered}
				<EmptyState icon={Target} title="No habits match" message="Try fewer filters." />
			{:else}
				<EmptyState icon={Target} title="No habits yet" message="Small, repeatable, and only visible to you.">
					<Button variant="primary" onclick={() => (formOpen = true)}><Plus />New habit</Button>
				</EmptyState>
			{/if}
		</Card>
	{:else}
		<div class="grid grid-3">
			{#each items as h (h.id)}
				{@const p = progressById.get(h.id)}
				<a class="habit" href="/habits/{h.id}" class:paused={h.status !== 'ACTIVE'}>
					<div class="top">
						<TypeTag code={h.activityType} />
						{#if h.status === 'PAUSED'}<Pill><Pause />Paused</Pill>{/if}
						{#if h.status === 'ARCHIVED'}<Pill>Archived</Pill>{/if}
					</div>
					<div class="mid">
						<div class="txt">
							<h3>{h.name}</h3>
							<p class="num">
								{num(h.targetValue)}
								{unitLabel(h.unit, h.targetValue)}
								<span class="subtle">/ {h.period === 'DAILY' ? 'day' : 'week'}</span>
							</p>
						</div>
						{#if h.status === 'ACTIVE'}
							<ProgressRing value={p?.percent ?? 0} size={52} color={catalog.color(h.activityType)} label="{h.name} progress">
								<span class="num pct">{Math.round(Math.min(999, p?.percent ?? 0))}%</span>
							</ProgressRing>
						{/if}
					</div>
					<div class="foot">
						{#if h.reminderTime}<span class="subtle rem"><Bell size={12} />{h.reminderTime.slice(0, 5)}</span>{/if}
						<span class="spacer"></span>
						{#if h.status === 'ACTIVE'}
							<button
								class="log"
								type="button"
								onclick={(e) => {
									e.preventDefault();
									activityLog.show({ habitId: h.id });
								}}><Plus size={14} />Log</button
							>
						{/if}
					</div>
				</a>
			{/each}
		</div>
		{#if cursor}
			<div class="more"><Button loading={loadingMore} onclick={more}>Load more</Button></div>
		{/if}
	{/if}
</div>

<HabitForm bind:open={formOpen} onsaved={() => list.reload()} />

<style>
	.habit {
		display: grid;
		grid-template-columns: minmax(0, 1fr); /* long names truncate instead of widening the card */
		gap: var(--tp-space-3);
		padding: var(--tp-space-4) var(--tp-space-5);
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		box-shadow: var(--tp-shadow-sm);
		transition:
			border-color var(--tp-duration) var(--tp-ease),
			box-shadow var(--tp-duration) var(--tp-ease),
			transform var(--tp-duration) var(--tp-ease);
	}

	.habit:hover {
		border-color: var(--tp-border-strong);
		box-shadow: var(--tp-shadow-md);
		transform: translateY(-1px);
	}

	.paused {
		opacity: 0.75;
	}

	.top {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: var(--tp-space-2);
	}

	.mid {
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
	}

	.txt {
		flex: 1;
		min-width: 0;
	}

	h3 {
		font-size: var(--tp-text-lg);
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.txt p {
		color: var(--tp-text-2);
		font-size: var(--tp-text-sm);
	}

	.pct {
		font-size: 12px;
	}

	.foot {
		display: flex;
		align-items: center;
		min-height: 28px;
	}

	.rem {
		display: inline-flex;
		align-items: center;
		gap: 4px;
		font-size: var(--tp-text-xs);
	}

	.log {
		display: inline-flex;
		align-items: center;
		gap: 4px;
		height: 28px;
		padding: 0 10px;
		border: 0;
		border-radius: var(--tp-radius-full);
		background: var(--tp-accent-soft);
		color: var(--tp-accent-ink);
		font-size: var(--tp-text-sm);
		font-weight: 600;
	}

	.log:hover {
		background: color-mix(in srgb, var(--tp-accent) 20%, transparent);
	}

	.more {
		display: flex;
		justify-content: center;
	}
</style>

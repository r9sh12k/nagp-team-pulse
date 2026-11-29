<script lang="ts">
	import { Activity as ActivityIcon, Plus, Undo2 } from '@lucide/svelte';
	import { page } from '$app/state';
	import { tracking } from '#lib/api/endpoints.ts';
	import type { Activity } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { activityLog } from '#lib/stores/activity.svelte.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { addDays, date, num, qty, time, todayIn, unit as unitLabel, weekday } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import { setParams } from '#lib/utils/url.svelte.ts';
	import { allowedValues, sanitizeRange } from '#lib/utils/params.ts';

	import DateRangeFilter from '#lib/components/filters/DateRangeFilter.svelte';
	import FilterBar from '#lib/components/filters/FilterBar.svelte';
	import MultiFilter from '#lib/components/filters/MultiFilter.svelte';
	import TypeTag from '#lib/components/TypeTag.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Pill from '#lib/components/ui/Pill.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';

	const today = $derived(todayIn(session.profile?.timezone));
	const sp = $derived(page.url.searchParams);
	const types = $derived(
		catalog.loaded ? allowedValues(sp.getAll('activityType'), catalog.types.map((t) => t.code)) : sp.getAll('activityType')
	);
	const range = $derived(sanitizeRange(sp.get('from') ?? addDays(today, -29), sp.get('to') ?? today));
	const from = $derived(range.from ?? addDays(today, -29));
	const to = $derived(range.to ?? today);
	const filtered = $derived(types.length > 0 || sp.has('from'));

	let extra = $state<Activity[]>([]);
	let cursor = $state<string | null>(null);
	let loadingMore = $state(false);

	const list = resource(async (signal) => {
		void activityLog.version;
		const res = await tracking.history({ activityType: types, from, to, limit: 50 }, { signal });
		extra = [];
		cursor = res.nextCursor;
		return res.items;
	}, { keepPrevious: true });

	const items = $derived([...(list.data ?? []), ...extra]);
	const days = $derived.by(() => {
		const groups = new Map<string, Activity[]>();
		for (const a of items) groups.set(a.localDate, [...(groups.get(a.localDate) ?? []), a]);
		return [...groups.entries()];
	});
	/** Per-type totals of the visible range (completed entries only). */
	const totals = $derived.by(() => {
		const t = new Map<string, { sum: number; unit: string; n: number }>();
		for (const a of items) {
			if (a.status !== 'COMPLETED') continue;
			const cur = t.get(a.activityType) ?? { sum: 0, unit: a.unit, n: 0 };
			t.set(a.activityType, { sum: cur.sum + a.quantity, unit: a.unit, n: cur.n + 1 });
		}
		return [...t.entries()].sort((a, b) => b[1].n - a[1].n).slice(0, 4);
	});

	async function more() {
		if (!cursor) return;
		loadingMore = true;
		// The filters may change while this page loads: then the result belongs to the old list
		const base = list.data;
		try {
			const res = await tracking.history({ activityType: types, from, to, limit: 50, cursor });
			if (list.data !== base) return;
			extra = [...extra, ...res.items];
			cursor = res.nextCursor;
		} finally {
			loadingMore = false;
		}
	}

	async function retract(a: Activity) {
		try {
			await tracking.retract(a.id);
			activityLog.changed();
			toast.info('Entry removed');
		} catch (err) {
			toast.error(err);
		}
	}

	const retractable = (a: Activity) =>
		a.status === 'COMPLETED' && Date.now() - Date.parse(a.recordedAt ?? a.occurredAt) < 24 * 3600_000 - 60_000;
	const dayLabel = (d: string) => (d === today ? 'Today' : d === addDays(today, -1) ? 'Yesterday' : `${weekday(d)}, ${date(d)}`);
</script>

<div class="stack">
	<PageHeader title="Activity">
		{#snippet actions()}
			<Button variant="primary" onclick={() => activityLog.show()}><Plus />Log activity</Button>
		{/snippet}
	</PageHeader>

	<FilterBar active={filtered} onreset={() => setParams({ activityType: null, from: null, to: null })}>
		<MultiFilter
			label="Activity"
			options={catalog.types.map((t) => ({ value: t.code, label: t.name, color: catalog.color(t.code) }))}
			selected={types}
			onchange={(v) => setParams({ activityType: v })}
		/>
		<DateRangeFilter {from} {to} {today} clearable={false} onchange={(r) => setParams(r)} />
	</FilterBar>

	{#if totals.length}
		<div class="grid grid-4">
			{#each totals as [code, t] (code)}
				<div class="total">
					<TypeTag {code} />
					<strong class="num">{num(t.sum)} <span>{unitLabel(t.unit, t.sum)}</span></strong>
					<span class="subtle">{t.n} {t.n === 1 ? 'entry' : 'entries'}</span>
				</div>
			{/each}
		</div>
	{/if}

	{#if list.error}
		<ErrorState error={list.error} onretry={list.reload} />
	{:else if list.loading && !list.data}
		<Skeleton count={6} height="48px" />
	{:else if items.length === 0}
		<Card>
			<EmptyState icon={ActivityIcon} title="Nothing logged in this range">
				<Button variant="primary" onclick={() => activityLog.show()}><Plus />Log activity</Button>
			</EmptyState>
		</Card>
	{:else}
		<div class="days">
			{#each days as [day, entries] (day)}
				<section>
					<h2>{dayLabel(day)}</h2>
					<ul>
						{#each entries as a (a.id)}
							<li class:retracted={a.status === 'RETRACTED'}>
								<span class="sw" style:background={catalog.color(a.activityType)}></span>
								<div class="main">
									<strong class="num">{qty(a.quantity, a.unit)}</strong>
									<span class="subtle">{catalog.name(a.activityType)}</span>
								</div>
								<span class="subtle num">{time(a.occurredAt)}</span>
								<div class="act">
									{#if a.status === 'RETRACTED'}
										<Pill>Removed</Pill>
									{:else if retractable(a)}
										<Button variant="ghost" size="sm" onclick={() => retract(a)}><Undo2 />Undo</Button>
									{/if}
								</div>
							</li>
						{/each}
					</ul>
				</section>
			{/each}
		</div>
		{#if cursor}
			<div class="more"><Button loading={loadingMore} onclick={more}>Load more</Button></div>
		{/if}
	{/if}
</div>

<style>
	.total {
		display: grid;
		gap: 4px;
		padding: var(--tp-space-4);
		border-radius: var(--tp-radius-lg);
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
	}

	.total strong {
		font-size: var(--tp-text-xl);
		font-weight: 600;
		letter-spacing: -0.02em;
	}

	.total strong span {
		font-size: var(--tp-text-sm);
		font-weight: 500;
		color: var(--tp-text-3);
		letter-spacing: 0;
	}

	.total .subtle {
		font-size: var(--tp-text-xs);
	}

	.days {
		display: grid;
		gap: var(--tp-space-6);
	}

	h2 {
		font-size: var(--tp-text-sm);
		font-weight: 600;
		color: var(--tp-text-2);
		margin-bottom: var(--tp-space-2);
	}

	ul {
		list-style: none;
		margin: 0;
		padding: 0;
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		overflow: hidden;
	}

	li {
		display: flex;
		align-items: center;
		gap: var(--tp-space-4);
		min-height: 54px;
		padding: 0 var(--tp-space-4) 0 var(--tp-space-5);
	}

	li + li {
		border-top: 1px solid var(--tp-border);
	}

	li.retracted strong {
		text-decoration: line-through;
		color: var(--tp-text-3);
	}

	.sw {
		width: 8px;
		height: 8px;
		border-radius: 50%;
		flex: none;
	}

	.main {
		flex: 1;
		display: flex;
		align-items: baseline;
		gap: var(--tp-space-3);
		min-width: 0;
	}

	.main .subtle {
		font-size: var(--tp-text-sm);
	}

	.act {
		width: 84px;
		display: flex;
		justify-content: flex-end;
	}

	.more {
		display: flex;
		justify-content: center;
	}
</style>

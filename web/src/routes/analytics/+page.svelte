<script lang="ts">
	import { CalendarCheck, ChartLine, ShieldCheck, Sigma, Table, TrendingUp, Users } from '@lucide/svelte';
	import { page } from '$app/state';
	import { insights } from '#lib/api/endpoints.ts';
	import type { Granularity } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { activityLog } from '#lib/stores/activity.svelte.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { NODE_LABELS, org } from '#lib/stores/org.svelte.ts';
	import { addDays, num, periodLabel, todayIn, unit as unitLabel } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import { setParams } from '#lib/utils/url.svelte.ts';
	import { sanitizeRange } from '#lib/utils/params.ts';
	import DateRangeFilter from '#lib/components/filters/DateRangeFilter.svelte';
	import FilterBar from '#lib/components/filters/FilterBar.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Segmented from '#lib/components/ui/Segmented.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';
	import BarList from '#lib/components/widgets/BarList.svelte';
	import StatTile from '#lib/components/widgets/StatTile.svelte';
	import TrendChart from '#lib/components/widgets/TrendChart.svelte';

	const canTeam = $derived(session.can('INSIGHT_VIEW_AGGREGATES'));
	const today = $derived(todayIn(session.profile?.timezone));
	const sp = $derived(page.url.searchParams);
	const tab = $derived<'me' | 'team'>(canTeam && sp.get('tab') === 'team' ? 'team' : 'me');
	const granularity = $derived<Granularity>((['day', 'week', 'month'] as const).find((g) => g === sp.get('granularity')) ?? 'day');
	const defaultFrom = $derived(addDays(today, granularity === 'month' ? -364 : granularity === 'week' ? -83 : -29));
	const range = $derived(sanitizeRange(sp.get('from') ?? defaultFrom, sp.get('to') ?? today));
	const from = $derived(range.from ?? defaultFrom);
	const to = $derived(range.to ?? today);

	// Team views never include sensitive types (P4); personal views may.
	const typeOptions = $derived(tab === 'team' ? catalog.active.filter((t) => !t.sensitive) : catalog.active);
	const preferred = $derived(typeOptions.find((t) => t.code === 'STEPS') ?? typeOptions[0]);
	const activityType = $derived(
		typeOptions.find((t) => t.code === sp.get('activityType'))?.code ?? preferred?.code ?? ''
	);
	const type = $derived(catalog.byCode.get(activityType));

	const insightScopes = $derived(session.scopes('INSIGHT_VIEW_AGGREGATES'));
	const nodeOptions = $derived(org.within(insightScopes.map((g) => g.path)));
	const nodeId = $derived(
		nodeOptions.find((n) => n.id === sp.get('node'))?.id ?? insightScopes[0]?.nodeId ?? ''
	);
	const node = $derived(org.byId.get(nodeId));
	const minDepth = $derived(Math.min(...nodeOptions.map((o) => o.depth)));

	let view = $state<'chart' | 'table'>('chart');

	const personal = resource((signal) => {
		void activityLog.version;
		if (tab !== 'me' || !activityType) return Promise.resolve(null);
		return insights.mine({ from, to, activityType, granularity }, { signal });
	}, { keepPrevious: true });

	const team = resource((signal) => {
		if (tab !== 'team' || !activityType || !nodeId) return Promise.resolve(null);
		return insights.node(nodeId, { from, to, activityType, granularity }, { signal });
	}, { keepPrevious: true });

	/** The breakdown uses the latest complete-or-current period of the trend. */
	const breakdownPeriod = $derived.by(() => {
		const cells = team.data ?? [];
		const visible = [...cells].reverse().find((c) => !c.suppressed && (c.sum ?? 0) > 0);
		return (visible ?? cells[cells.length - 1])?.key ?? null;
	});

	const children = resource((signal) => {
		const period = breakdownPeriod;
		if (tab !== 'team' || !period || !nodeId || node?.nodeType === 'PROJECT') return Promise.resolve(null);
		return insights.children(nodeId, { period, activityType, granularity }, { signal });
	}, { keepPrevious: true });

	const stats = $derived.by(() => {
		const pts = personal.data ?? [];
		const total = pts.reduce((s, p) => s + p.sum, 0);
		const active = pts.filter((p) => p.sum > 0);
		const best = pts.reduce<{ key: string; sum: number } | null>((b, p) => (p.sum > (b?.sum ?? 0) ? { key: p.period, sum: p.sum } : b), null);
		return { total, activeCount: active.length, avg: active.length ? total / active.length : 0, best };
	});

	const teamStats = $derived.by(() => {
		const cells = (team.data ?? []).filter((c) => !c.suppressed);
		const total = cells.reduce((s, c) => s + (c.sum ?? 0), 0);
		const peak = Math.max(0, ...cells.map((c) => c.participants ?? 0));
		return { total, peak, shown: cells.length, hidden: (team.data ?? []).length - cells.length };
	});

	const periodWord = $derived(granularity === 'day' ? 'day' : granularity === 'week' ? 'week' : 'month');
</script>

<div class="stack">
	<PageHeader title="Analytics">
		{#snippet actions()}
			{#if canTeam}
				<Segmented
					label="Scope"
					value={tab}
					onchange={(v) => setParams({ tab: v === 'team' ? 'team' : null, activityType: null })}
					options={[
						{ value: 'me', label: 'Personal' },
						{ value: 'team', label: 'Team' }
					]}
				/>
			{/if}
		{/snippet}
	</PageHeader>

	<FilterBar active={sp.has('from') || sp.has('granularity')} onreset={() => setParams({ from: null, to: null, granularity: null })}>
		{#if tab === 'team'}
			<select class="select input-sm pick" aria-label="Team" value={nodeId} onchange={(e) => setParams({ node: e.currentTarget.value })}>
				{#each nodeOptions as n (n.id)}
					<option value={n.id}>{' '.repeat(n.depth - minDepth)}{n.name} · {NODE_LABELS[n.nodeType]}</option>
				{/each}
			</select>
		{/if}
		<select class="select input-sm pick" aria-label="Activity" value={activityType} onchange={(e) => setParams({ activityType: e.currentTarget.value })}>
			{#each typeOptions as t (t.code)}<option value={t.code}>{t.name}</option>{/each}
		</select>
		<DateRangeFilter {from} {to} {today} clearable={false} onchange={(r) => setParams(r)} />
		{#snippet end()}
			<Segmented
				size="sm"
				label="Granularity"
				value={granularity}
				onchange={(v) => setParams({ granularity: v === 'day' ? null : v, from: null, to: null })}
				options={[
					{ value: 'day', label: 'Day' },
					{ value: 'week', label: 'Week' },
					{ value: 'month', label: 'Month' }
				]}
			/>
		{/snippet}
	</FilterBar>

	{#if !activityType}
		<Card><EmptyState icon={ChartLine} title="No activity types yet" /></Card>
	{:else if tab === 'me'}
		<div class="grid grid-4">
			<StatTile label="Total" value={num(stats.total)} suffix={unitLabel(type?.unit)} icon={Sigma} tone="accent" />
			<StatTile label="Active {periodWord}s" value={String(stats.activeCount)} suffix="of {personal.data?.length ?? 0}" icon={CalendarCheck} />
			<StatTile label="Per active {periodWord}" value={num(Math.round(stats.avg))} icon={TrendingUp} />
			<StatTile label="Best {periodWord}" value={stats.best ? num(stats.best.sum) : '—'} suffix={stats.best ? periodLabel(stats.best.key) : ''} icon={ChartLine} />
		</div>
		<Card title={`${type?.name ?? ''} per ${periodWord}`}>
			{#snippet actions()}
				<Button variant="ghost" size="sm" icon aria-label={view === 'chart' ? 'Show table' : 'Show chart'} aria-pressed={view === 'table'} onclick={() => (view = view === 'chart' ? 'table' : 'chart')}><Table /></Button>
			{/snippet}
			{#if personal.error}
				<ErrorState compact error={personal.error} onretry={personal.reload} />
			{:else if !personal.data}
				<Skeleton height="280px" />
			{:else}
				<TrendChart
					kind={personal.data.length > 45 ? 'area' : 'bar'}
					height={280}
					points={personal.data.map((p) => ({ key: p.period, value: p.sum, events: p.events }))}
					unit={type?.unit}
					color={catalog.color(activityType)}
					{view}
					label="Your {type?.name} per {periodWord}"
				/>
			{/if}
		</Card>
		<p class="privacy"><ShieldCheck size={14} /> Only you can see these numbers.</p>
	{:else if !nodeId}
		<Card><EmptyState icon={Users} title="No team in your scope" /></Card>
	{:else}
		<div class="grid grid-4">
			<StatTile label="Team total" value={num(teamStats.total)} suffix={unitLabel(type?.unit)} icon={Sigma} tone="accent" />
			<StatTile label="Peak participants" value={teamStats.peak ? String(teamStats.peak) : '—'} icon={Users} />
			<StatTile label="Periods shown" value={String(teamStats.shown)} suffix={teamStats.hidden ? `${teamStats.hidden} hidden` : ''} icon={CalendarCheck} />
		</div>
		<div class="team-grid">
			<Card title={`${node?.name ?? ''} · ${type?.name ?? ''} per ${periodWord}`}>
				{#snippet actions()}
					<Button variant="ghost" size="sm" icon aria-label={view === 'chart' ? 'Show table' : 'Show chart'} aria-pressed={view === 'table'} onclick={() => (view = view === 'chart' ? 'table' : 'chart')}><Table /></Button>
				{/snippet}
				{#if team.error}
					<ErrorState compact error={team.error} onretry={team.reload} />
				{:else if !team.data}
					<Skeleton height="280px" />
				{:else}
					<TrendChart
						kind={team.data.length > 45 ? 'area' : 'bar'}
						height={280}
						points={team.data.map((c) => ({ key: c.key, value: c.sum, suppressed: c.suppressed, participants: c.participants }))}
						unit={type?.unit}
						{view}
						label="{node?.name} {type?.name} per {periodWord}"
					/>
				{/if}
			</Card>
			{#if node?.nodeType !== 'PROJECT'}
				<Card title={breakdownPeriod ? `By team · ${periodLabel(breakdownPeriod, true)}` : 'By team'}>
					{#if children.error}
						<ErrorState compact error={children.error} onretry={children.reload} />
					{:else if !children.data}
						<Skeleton count={4} height="28px" />
					{:else if children.data.length === 0}
						<EmptyState compact title="No sub-teams" />
					{:else}
						<BarList
							items={children.data.map((ch) => ({
								id: ch.nodeId,
								label: ch.name,
								value: ch.value.sum,
								hidden: ch.value.suppressed,
								caption: ch.value.suppressed ? undefined : `${ch.value.participants} people`
							}))}
						/>
					{/if}
				</Card>
			{/if}
		</div>
		<p class="privacy"><ShieldCheck size={14} /> Aggregates only. Groups under 5 people are hidden, and no one’s personal data is shown.</p>
	{/if}
</div>

<style>
	.pick {
		width: auto;
		min-width: 150px;
		max-width: 280px;
		border-radius: var(--tp-radius-full);
		padding-left: 14px;
	}

	.team-grid > :global(*) {
		min-width: 0;
	}

	.team-grid {
		display: grid;
		grid-template-columns: minmax(0, 2fr) minmax(0, 1fr);
		gap: var(--tp-space-4);
	}

	.privacy {
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: var(--tp-text-sm);
		color: var(--tp-text-3);
	}

	@media (max-width: 960px) {
		.team-grid {
			grid-template-columns: 1fr;
		}
	}
</style>

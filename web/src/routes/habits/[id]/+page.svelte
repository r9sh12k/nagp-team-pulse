<script lang="ts">
	import { Archive, Flame, Pause, Pencil, Play, Plus, Table, Trophy, Undo2 } from '@lucide/svelte';
	import { goto } from '$app/navigation';
	import { page } from '$app/state';
	import { habits, insights, tracking } from '#lib/api/endpoints.ts';
	import type { Activity, Habit } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { activityLog } from '#lib/stores/activity.svelte.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { confirm } from '#lib/stores/confirm.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { addDays, dateTime, num, qty, todayIn, unit as unitLabel } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import HabitForm from '#lib/components/HabitForm.svelte';
	import TypeTag from '#lib/components/TypeTag.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Pill from '#lib/components/ui/Pill.svelte';
	import Segmented from '#lib/components/ui/Segmented.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';
	import ProgressRing from '#lib/components/widgets/ProgressRing.svelte';
	import StatTile from '#lib/components/widgets/StatTile.svelte';
	import TrendChart from '#lib/components/widgets/TrendChart.svelte';

	const id = $derived(page.params.id ?? '');
	const today = $derived(todayIn(session.profile?.timezone));

	let editOpen = $state(false);
	let busy = $state(false);
	let range = $state<'14' | '30' | '90'>('30');
	let view = $state<'chart' | 'table'>('chart');

	const habit = resource((signal) => habits.get(id, { signal }));
	const progress = resource((signal) => {
		void activityLog.version;
		return tracking.progress(today, { signal }).then((all) => all.find((p) => p.habitId === id) ?? null);
	}, { keepPrevious: true });
	const streak = resource((signal) => {
		void activityLog.version;
		return tracking.streaks({ signal }).then((all) => all.find((s) => s.habitId === id) ?? null);
	}, { keepPrevious: true });
	const trend = resource((signal) => {
		void activityLog.version;
		const type = habit.data?.activityType;
		if (!type) return Promise.resolve([]);
		return insights.mine({ from: addDays(today, -(Number(range) - 1)), to: today, activityType: type, granularity: 'day' }, { signal });
	}, { keepPrevious: true });
	const recent = resource((signal) => {
		void activityLog.version;
		const type = habit.data?.activityType;
		if (!type) return Promise.resolve([]);
		return tracking
			.history({ activityType: [type], from: addDays(today, -30), to: today, limit: 50 }, { signal })
			.then((p) => p.items.filter((a) => a.habitId === id).slice(0, 10));
	}, { keepPrevious: true });

	const h = $derived(habit.data);
	const color = $derived(catalog.color(h?.activityType));

	async function setStatus(status: Habit['status']) {
		if (!h) return;
		busy = true;
		try {
			habit.set(
				await habits.update(h.id, h.version, {
					name: h.name,
					targetValue: h.targetValue,
					period: h.period,
					scheduleDays: h.scheduleDays,
					reminderTime: h.reminderTime,
					status
				})
			);
			toast.success(status === 'PAUSED' ? 'Habit paused' : 'Habit resumed');
		} catch (err) {
			toast.error(err);
		} finally {
			busy = false;
		}
	}

	async function archive() {
		if (!h) return;
		const ok = await confirm({
			title: 'Archive this habit?',
			message: 'Its history stays. It stops counting towards today.',
			confirmLabel: 'Archive',
			danger: true
		});
		if (!ok) return;
		try {
			await habits.archive(h.id);
			toast.success('Habit archived');
			goto('/habits');
		} catch (err) {
			toast.error(err);
		}
	}

	async function retract(activityId: string) {
		try {
			await tracking.retract(activityId);
			activityLog.changed();
			toast.info('Entry removed');
		} catch (err) {
			toast.error(err);
		}
	}

	const retractable = (a: Activity) => Date.now() - Date.parse(a.recordedAt ?? a.occurredAt) < 24 * 3600_000 - 60_000;
</script>

{#if habit.error}
	<PageHeader title="Habit" back={{ href: '/habits', label: 'Habits' }} />
	<ErrorState error={habit.error} onretry={habit.reload} />
{:else if !h}
	<div class="stack">
		<Skeleton width="240px" height="32px" />
		<Skeleton height="200px" radius="14px" />
	</div>
{:else}
	<div class="stack">
		<PageHeader title={h.name} back={{ href: '/habits', label: 'Habits' }}>
			{#snippet meta()}
				{#if h.status !== 'ACTIVE'}<Pill tone={h.status === 'PAUSED' ? 'warning' : 'neutral'}>{h.status === 'PAUSED' ? 'Paused' : 'Archived'}</Pill>{/if}
			{/snippet}
			{#snippet actions()}
				{#if h.status !== 'ARCHIVED'}
					<Button variant="ghost" icon aria-label="Edit" onclick={() => (editOpen = true)}><Pencil /></Button>
					{#if h.status === 'ACTIVE'}
						<Button variant="ghost" icon aria-label="Pause" loading={busy} onclick={() => setStatus('PAUSED')}><Pause /></Button>
					{:else}
						<Button variant="ghost" icon aria-label="Resume" loading={busy} onclick={() => setStatus('ACTIVE')}><Play /></Button>
					{/if}
					<Button variant="ghost" icon aria-label="Archive" onclick={archive}><Archive /></Button>
					{#if h.status === 'ACTIVE'}
						<Button variant="primary" onclick={() => activityLog.show({ habitId: h.id })}><Plus />Log</Button>
					{/if}
				{/if}
			{/snippet}
		</PageHeader>

		<div class="top">
			<Card>
				<div class="now">
					<ProgressRing value={progress.data?.percent ?? 0} size={148} thickness={13} {color} label="Progress this period">
						<span class="ring-v num">{num(progress.data?.total ?? 0)}</span>
						<span class="ring-u">of {num(h.targetValue)} {unitLabel(h.unit, h.targetValue)}</span>
					</ProgressRing>
					<div class="now-txt">
						<TypeTag code={h.activityType} />
						<h2>{h.period === 'DAILY' ? 'Today' : 'This week'}</h2>
						<p class="muted">
							{#if progress.data?.met}Target reached{:else if progress.data}{qty(Math.max(0, progress.data.target - progress.data.total), h.unit)} to go{:else}Nothing logged yet{/if}
						</p>
					</div>
				</div>
			</Card>
			<div class="tiles">
				<StatTile label="Current streak" value={String(streak.data?.current ?? 0)} suffix={h.period === 'DAILY' ? 'days' : 'weeks'} icon={Flame} tone="warning" />
				<StatTile label="Longest streak" value={String(streak.data?.longest ?? 0)} suffix={h.period === 'DAILY' ? 'days' : 'weeks'} icon={Trophy} />
			</div>
		</div>

		<Card title="Trend">
			{#snippet actions()}
				<Segmented
					size="sm"
					label="Range"
					bind:value={range}
					options={[
						{ value: '14', label: '14d' },
						{ value: '30', label: '30d' },
						{ value: '90', label: '90d' }
					]}
				/>
				<Button variant="ghost" size="sm" icon aria-label={view === 'chart' ? 'Show table' : 'Show chart'} aria-pressed={view === 'table'} onclick={() => (view = view === 'chart' ? 'table' : 'chart')}><Table /></Button>
			{/snippet}
			{#if trend.error}
				<ErrorState compact error={trend.error} onretry={trend.reload} />
			{:else if trend.loading && !trend.data}
				<Skeleton height="240px" />
			{:else}
				<TrendChart
					kind={range === '90' ? 'area' : 'bar'}
					points={(trend.data ?? []).map((p) => ({ key: p.period, value: p.sum, events: p.events }))}
					unit={h.unit}
					{color}
					{view}
					label="{catalog.name(h.activityType)} per day, last {range} days"
				/>
			{/if}
		</Card>

		<Card title="Recent entries" padded={false}>
			{#if recent.data && recent.data.length === 0}
				<EmptyState compact title="No entries in the last 30 days" />
			{:else}
				<ul class="entries">
					{#each recent.data ?? [] as a (a.id)}
						<li class:retracted={a.status === 'RETRACTED'}>
							<span class="dot" style:background={color}></span>
							<span class="q num">{qty(a.quantity, a.unit)}</span>
							<span class="subtle">{dateTime(a.occurredAt)}</span>
							<span class="spacer"></span>
							{#if a.status === 'RETRACTED'}
								<Pill>Removed</Pill>
							{:else if retractable(a)}
								<Button variant="ghost" size="sm" onclick={() => retract(a.id)}><Undo2 />Undo</Button>
							{/if}
						</li>
					{/each}
				</ul>
			{/if}
		</Card>
	</div>

	<HabitForm bind:open={editOpen} habit={h} onsaved={(saved) => habit.set(saved)} />
{/if}

<style>
	.top {
		display: grid;
		grid-template-columns: 2fr 1fr;
		gap: var(--tp-space-4);
	}

	.now {
		display: flex;
		align-items: center;
		gap: var(--tp-space-8);
		padding: var(--tp-space-2);
	}

	.ring-v {
		font-size: 30px;
		font-weight: 650;
		letter-spacing: -0.03em;
	}

	.ring-u {
		font-size: 12px;
		font-weight: 500;
		color: var(--tp-text-3);
		letter-spacing: 0;
	}

	.now-txt {
		display: grid;
		gap: 4px;
	}

	.now-txt h2 {
		font-size: var(--tp-text-xl);
	}

	.tiles {
		display: grid;
		gap: var(--tp-space-4);
	}

	.entries {
		list-style: none;
		margin: 0;
		padding: 0 0 var(--tp-space-2);
	}

	.entries li {
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
		padding: 10px var(--tp-space-5);
		border-top: 1px solid var(--tp-border);
		font-size: var(--tp-text-sm);
	}

	.entries li.retracted .q {
		text-decoration: line-through;
		color: var(--tp-text-3);
	}

	.dot {
		width: 8px;
		height: 8px;
		border-radius: 50%;
	}

	.q {
		font-weight: 600;
	}

	@media (max-width: 860px) {
		.top {
			grid-template-columns: 1fr;
		}

		.tiles {
			grid-template-columns: 1fr 1fr;
		}

		.now {
			gap: var(--tp-space-5);
		}
	}
</style>

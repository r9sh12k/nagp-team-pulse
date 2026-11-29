<script lang="ts">
	import { Archive, EyeOff, LogOut, Plus, Users } from '@lucide/svelte';
	import { page } from '$app/state';
	import { ApiError } from '#lib/api/client.ts';
	import { habits, insights } from '#lib/api/endpoints.ts';
	import type { HabitPeriod, TeamGoal, TeamGoalProgress } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { activityLog } from '#lib/stores/activity.svelte.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { confirm } from '#lib/stores/confirm.svelte.ts';
	import { org } from '#lib/stores/org.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { dateRange, num, todayIn, unit as unitLabel } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import { setParams } from '#lib/utils/url.svelte.ts';
	import FilterBar from '#lib/components/filters/FilterBar.svelte';
	import NodeSelect from '#lib/components/NodeSelect.svelte';
	import TypeTag from '#lib/components/TypeTag.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import Dialog from '#lib/components/ui/Dialog.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import Field from '#lib/components/ui/Field.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Segmented from '#lib/components/ui/Segmented.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';
	import ProgressRing from '#lib/components/widgets/ProgressRing.svelte';

	const today = $derived(todayIn(session.profile?.timezone));
	const scopes = $derived(session.scopes('TEAM_GOAL_MANAGE').map((g) => g.path));
	const canCreate = $derived(scopes.length > 0);
	const show = $derived<'all' | 'joined' | 'archived'>(
		(['joined', 'archived'] as const).find((v) => v === page.url.searchParams.get('show')) ?? 'all'
	);

	const goals = resource(async (signal) => {
		const res = await habits.teamGoals({ status: [show === 'archived' ? 'ARCHIVED' : 'ACTIVE'], limit: 100 }, { signal });
		return show === 'joined' ? res.items.filter((g) => g.joined) : res.items;
	});

	const progress = resource(async (signal) => {
		void activityLog.version;
		const map = new Map<string, TeamGoalProgress | null>();
		const list = (goals.data ?? []).filter((g) => g.status === 'ACTIVE');
		await Promise.all(
			list.map(async (g) => map.set(g.id, await insights.teamGoal(g.id, undefined, { signal }).catch(() => null)))
		);
		return map;
	}, { keepPrevious: true });

	// Create dialog
	let createOpen = $state(false);
	let saving = $state(false);
	let f = $state({ nodeId: '', name: '', activityType: '', targetValue: null as number | null, period: 'WEEKLY' as HabitPeriod, startDate: '', endDate: '' });
	let errors = $state<Record<string, string>>({});

	function openCreate() {
		f = { nodeId: '', name: '', activityType: '', targetValue: null, period: 'WEEKLY', startDate: today, endDate: '' };
		errors = {};
		createOpen = true;
	}

	async function create(e: SubmitEvent) {
		e.preventDefault();
		const errs: Record<string, string> = {};
		if (!f.nodeId) errs.nodeId = 'Choose a team';
		if (!f.name.trim()) errs.name = 'Name the goal';
		if (!f.activityType) errs.activityType = 'Choose an activity';
		if (!f.targetValue || f.targetValue <= 0) errs.targetValue = 'Set a target';
		errors = errs;
		if (Object.keys(errs).length) return;
		saving = true;
		try {
			await habits.createTeamGoal({ ...f, name: f.name.trim(), targetValue: f.targetValue!, endDate: f.endDate || null });
			toast.success('Team goal created');
			createOpen = false;
			goals.reload();
		} catch (err) {
			if (err instanceof ApiError && Object.keys(err.fieldErrors).length) errors = err.fieldErrors;
			else toast.error(err);
		} finally {
			saving = false;
		}
	}

	async function toggleJoin(g: TeamGoal) {
		try {
			if (g.joined) {
				const ok = await confirm({ title: `Leave “${g.name}”?`, confirmLabel: 'Leave' });
				if (!ok) return;
				await habits.leaveTeamGoal(g.id);
				toast.info('You left the goal');
			} else {
				await habits.joinTeamGoal(g.id);
				toast.success('Joined. Your entries now count for the team.');
			}
			goals.reload();
		} catch (err) {
			toast.error(err);
		}
	}

	async function archive(g: TeamGoal) {
		const ok = await confirm({ title: `Archive “${g.name}”?`, confirmLabel: 'Archive', danger: true });
		if (!ok) return;
		try {
			await habits.archiveTeamGoal(g.id);
			toast.success('Goal archived');
			goals.reload();
		} catch (err) {
			toast.error(err);
		}
	}

	const canManage = (g: TeamGoal) => session.canAt('TEAM_GOAL_MANAGE', org.byId.get(g.nodeId)?.path);
</script>

<div class="stack">
	<PageHeader title="Team goals">
		{#snippet actions()}
			{#if canCreate}<Button variant="primary" onclick={openCreate}><Plus />New team goal</Button>{/if}
		{/snippet}
	</PageHeader>

	<FilterBar>
		<Segmented
			label="Show"
			value={show}
			onchange={(v) => setParams({ show: v === 'all' ? null : v })}
			options={[
				{ value: 'all', label: 'All' },
				{ value: 'joined', label: 'Joined' },
				{ value: 'archived', label: 'Archived' }
			]}
		/>
	</FilterBar>

	{#if goals.error}
		<ErrorState error={goals.error} onretry={goals.reload} />
	{:else if goals.loading}
		<div class="grid grid-2">{#each { length: 4 }, i (i)}<Skeleton height="168px" radius="14px" />{/each}</div>
	{:else if !goals.data?.length}
		<Card>
			<EmptyState icon={Users} title={show === 'joined' ? 'You haven’t joined a team goal' : 'No team goals yet'} message={canCreate ? undefined : 'Your team lead can start one.'}>
				{#if canCreate && show !== 'joined'}<Button variant="primary" onclick={openCreate}><Plus />New team goal</Button>{/if}
			</EmptyState>
		</Card>
	{:else}
		<div class="grid grid-2">
			{#each goals.data as g (g.id)}
				{@const p = progress.data?.get(g.id)}
				{@const hidden = !p || p.value.suppressed}
				<article class="goal" id={g.id}>
					<div class="ring">
						<ProgressRing value={hidden ? null : (p?.percent ?? 0)} size={88} color={catalog.color(g.activityType)} label="{g.name} team progress">
							{#if hidden}<EyeOff size={20} />{:else}<span class="num pct">{Math.round(p?.percent ?? 0)}%</span>{/if}
						</ProgressRing>
					</div>
					<div class="body">
						<div class="row">
							<TypeTag code={g.activityType} />
							<span class="spacer"></span>
							{#if g.joined}<span class="joined">Joined</span>{/if}
						</div>
						<h3>{g.name}</h3>
						<p class="muted">
							{org.name(g.nodeId)} · {num(g.targetValue)} {unitLabel(g.unit, g.targetValue)} / {g.period === 'DAILY' ? 'day' : 'week'}
						</p>
						<p class="subtle small">
							{#if hidden}
								Team total appears once 5 people take part
							{:else}
								{num(p?.value.sum)} so far · {p?.value.participants} people
							{/if}
							· {dateRange(g.startDate, g.endDate ?? g.startDate)}
						</p>
						{#if g.status === 'ACTIVE' && g.endDate && g.endDate < today}
							<p class="subtle small">Ended</p>
						{:else if g.status === 'ACTIVE'}
							<div class="actions">
								{#if g.joined}
									<Button size="sm" variant="soft" onclick={() => activityLog.show({ teamGoalId: g.id })}><Plus />Log</Button>
									<Button size="sm" variant="ghost" onclick={() => toggleJoin(g)}><LogOut />Leave</Button>
								{:else}
									<Button size="sm" variant="primary" onclick={() => toggleJoin(g)}>Join</Button>
								{/if}
								{#if canManage(g)}
									<span class="spacer"></span>
									<Button size="sm" variant="ghost" icon aria-label="Archive goal" onclick={() => archive(g)}><Archive /></Button>
								{/if}
							</div>
						{/if}
					</div>
				</article>
			{/each}
		</div>
	{/if}
</div>

<Dialog bind:open={createOpen} title="New team goal">
	<form id="tg-form" class="form" onsubmit={create} novalidate>
		<Field label="Team" for="tg-node" error={errors.nodeId}>
			<NodeSelect id="tg-node" bind:value={f.nodeId} {scopes} invalid={!!errors.nodeId} />
		</Field>
		<Field label="Name" for="tg-name" error={errors.name}>
			<input id="tg-name" class="input" bind:value={f.name} maxlength="100" placeholder="1 million steps" />
		</Field>
		<div class="form-row">
			<Field label="Activity" for="tg-type" error={errors.activityType}>
				<select id="tg-type" class="select" bind:value={f.activityType}>
					<option value="" disabled>Choose…</option>
					{#each catalog.active.filter((t) => !t.sensitive) as t (t.code)}<option value={t.code}>{t.name}</option>{/each}
				</select>
			</Field>
			<Field label="Target" for="tg-target" error={errors.targetValue}>
				<input id="tg-target" class="input num" type="number" min="0" step="any" bind:value={f.targetValue} />
			</Field>
		</div>
		<div class="form-row">
			<Field label="Per" for="tg-period">
				<select id="tg-period" class="select" bind:value={f.period}>
					<option value="DAILY">Day</option>
					<option value="WEEKLY">Week</option>
				</select>
			</Field>
			<Field label="Starts" for="tg-start"><input id="tg-start" class="input" type="date" bind:value={f.startDate} /></Field>
			<Field label="Ends" for="tg-end" optional><input id="tg-end" class="input" type="date" bind:value={f.endDate} min={f.startDate} /></Field>
		</div>
	</form>
	{#snippet footer()}
		<Button variant="ghost" onclick={() => (createOpen = false)}>Cancel</Button>
		<Button variant="primary" type="submit" form="tg-form" loading={saving}>Create</Button>
	{/snippet}
</Dialog>

<style>
	.goal {
		display: flex;
		gap: var(--tp-space-5);
		padding: var(--tp-space-5);
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		box-shadow: var(--tp-shadow-sm);
		scroll-margin-top: 80px;
	}

	.goal:target {
		border-color: var(--tp-accent);
	}

	.ring :global(.center) {
		color: var(--tp-text-3);
	}

	.pct {
		font-size: 17px;
		color: var(--tp-text);
	}

	.body {
		flex: 1;
		min-width: 0;
		display: grid;
		gap: 4px;
		align-content: start;
	}

	h3 {
		font-size: var(--tp-text-lg);
		margin-top: 2px;
	}

	.muted {
		font-size: var(--tp-text-sm);
	}

	.small {
		font-size: var(--tp-text-xs);
	}

	.joined {
		font-size: var(--tp-text-xs);
		font-weight: 600;
		color: var(--tp-accent-ink);
	}

	.actions {
		display: flex;
		align-items: center;
		gap: var(--tp-space-2);
		margin-top: var(--tp-space-3);
	}
</style>

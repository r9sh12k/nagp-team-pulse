<script lang="ts">
	import { ApiError, newIdempotencyKey } from '#lib/api/client.ts';
	import { habits as habitApi, tracking } from '#lib/api/endpoints.ts';
	import type { Habit, TeamGoal } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { activityLog } from '#lib/stores/activity.svelte.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { qty, unit as unitLabel } from '#lib/utils/format.ts';
	import Button from './ui/Button.svelte';
	import Dialog from './ui/Dialog.svelte';
	import Field from './ui/Field.svelte';
	import EmptyState from './ui/EmptyState.svelte';
	import Skeleton from './ui/Skeleton.svelte';
	import { Plus, Target } from '@lucide/svelte';

	let myHabits = $state<Habit[]>([]);
	let goal = $state<TeamGoal | null>(null);
	let habitId = $state('');
	let quantity = $state<number | null>(null);
	let when = $state('');
	let saving = $state(false);
	let loaded = $state(false);
	let errors = $state<Record<string, string>>({});
	// One key per dialog session: a double-submit or retry replays instead of logging twice
	let key = newIdempotencyKey();

	// Every entry counts towards exactly one habit or one team goal (the API requires one of them)
	const habit = $derived(myHabits.find((h) => h.id === habitId) ?? null);
	const forGoal = $derived(!!activityLog.teamGoalId);
	const type = $derived(catalog.byCode.get(habit?.activityType ?? goal?.activityType ?? ''));
	const unit = $derived(habit?.unit ?? goal?.unit ?? type?.unit ?? '');
	const overBound = $derived(!!type && quantity !== null && quantity > type.maxPerEvent);

	function localNow() {
		const d = new Date();
		d.setSeconds(0, 0);
		return new Date(d.getTime() - d.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
	}

	$effect(() => {
		if (!activityLog.open) return;
		key = newIdempotencyKey();
		errors = {};
		loaded = false;
		quantity = null;
		when = localNow();
		habitId = activityLog.habitId ?? '';
		goal = null;
		catalog.ensure();
		if (activityLog.teamGoalId) {
			habitApi
				.teamGoals({ limit: 100 })
				.then((p) => (goal = p.items.find((g) => g.id === activityLog.teamGoalId && g.joined) ?? null))
				.catch(() => (goal = null))
				.finally(() => (loaded = true));
		} else {
			habitApi
				.list({ status: ['ACTIVE'], limit: 100 })
				.then((page) => {
					myHabits = page.items;
					if (!page.items.some((h) => h.id === habitId)) habitId = page.items[0]?.id ?? '';
				})
				.catch(() => (myHabits = []))
				.finally(() => (loaded = true));
		}
	});

	async function submit(e: SubmitEvent) {
		e.preventDefault();
		if (saving) return; // Enter pressed again while the first submit is in flight
		const code = habit?.activityType ?? goal?.activityType;
		if (!code) return (errors = { habit: 'Choose a habit' });
		if (!quantity || quantity <= 0) return (errors = { quantity: 'Enter an amount' });
		const at = new Date(when);
		if (!when || Number.isNaN(at.getTime())) return (errors = { occurredAt: 'Enter when it happened' });
		if (at.getTime() > Date.now() + 60_000) return (errors = { occurredAt: 'That’s in the future' });
		saving = true;
		errors = {};
		try {
			const logged = await tracking.log(
				{
					habitId: habit?.id ?? null,
					teamGoalId: goal?.id ?? null,
					activityType: code,
					quantity,
					unit,
					occurredAt: at.toISOString()
				},
				key
			);
			activityLog.open = false;
			activityLog.changed();
			toast.success(`Logged ${qty(logged.quantity, logged.unit)}`, {
				label: 'Undo',
				run: async () => {
					try {
						await tracking.retract(logged.id);
						activityLog.changed();
						toast.info('Entry removed');
					} catch (err) {
						toast.error(err);
					}
				}
			});
		} catch (err) {
			// A rejected body is not stored under the key; a corrected retry needs a fresh one
			if (err instanceof ApiError) key = newIdempotencyKey();
			if (err instanceof ApiError && Object.keys(err.fieldErrors).length) errors = err.fieldErrors;
			else if (err instanceof ApiError && (err.status === 422 || err.status === 400))
				errors = { quantity: err.problem.detail ?? 'This entry isn’t allowed' };
			else toast.error(err);
		} finally {
			saving = false;
		}
	}
</script>

<Dialog bind:open={activityLog.open} title="Log activity" size="sm">
	{#if !loaded}
		<Skeleton count={3} height="38px" />
	{:else if forGoal && !goal}
		<EmptyState compact title="Join this team goal first" message="Only participants log towards a team goal." />
	{:else if !forGoal && myHabits.length === 0}
		<EmptyState compact icon={Target} title="Start with a habit" message="Entries count towards one of your habits.">
			<Button variant="primary" href="/habits?new=1" onclick={() => (activityLog.open = false)}><Plus />New habit</Button>
		</EmptyState>
	{:else}
		<form id="log-activity" class="form" onsubmit={submit} novalidate>
			{#if goal}
				<div class="goal">
					<span class="subtle">Team goal</span>
					<strong>{goal.name}</strong>
				</div>
			{:else}
				<Field label="Habit" for="la-habit" error={errors.habit}>
					<select id="la-habit" class="select" bind:value={habitId}>
						{#each myHabits as h (h.id)}<option value={h.id}>{h.name}</option>{/each}
					</select>
				</Field>
			{/if}
			<div class="form-row">
				<Field
					label={unit ? `Amount (${unitLabel(unit)})` : 'Amount'}
					for="la-qty"
					error={errors.quantity ?? (overBound ? `Max ${type?.maxPerEvent} per entry` : null)}
				>
					<!-- svelte-ignore a11y_autofocus -->
					<input
						id="la-qty"
						class="input num"
						type="number"
						inputmode="decimal"
						min="0"
						step="any"
						bind:value={quantity}
						aria-invalid={!!errors.quantity || overBound}
						autofocus
					/>
				</Field>
				<Field label="When" for="la-when" error={errors.occurredAt}>
					<input id="la-when" class="input" type="datetime-local" bind:value={when} max={localNow()} aria-invalid={!!errors.occurredAt} />
				</Field>
			</div>
			{#if session.profile?.timezone}
				<p class="subtle tz">Counts towards your day in {session.profile.timezone}</p>
			{/if}
		</form>
	{/if}
	{#snippet footer()}
		<Button variant="ghost" onclick={() => (activityLog.open = false)}>Cancel</Button>
		{#if loaded && (goal || (!forGoal && myHabits.length))}
			<Button variant="primary" type="submit" form="log-activity" loading={saving} disabled={overBound}>Log</Button>
		{/if}
	{/snippet}
</Dialog>

<style>
	.goal {
		display: grid;
		gap: 2px;
		padding: var(--tp-space-3) var(--tp-space-4);
		border-radius: var(--tp-radius-md);
		background: var(--tp-surface-2);
		font-size: var(--tp-text-sm);
	}

	.tz {
		font-size: var(--tp-text-xs);
	}
</style>

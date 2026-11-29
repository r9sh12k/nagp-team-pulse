<script lang="ts">
	import { ApiError } from '#lib/api/client.ts';
	import { habits } from '#lib/api/endpoints.ts';
	import type { DayOfWeek, Habit, HabitPeriod } from '#lib/api/types.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { unit as unitLabel } from '#lib/utils/format.ts';
	import Button from './ui/Button.svelte';
	import Dialog from './ui/Dialog.svelte';
	import Field from './ui/Field.svelte';
	import Segmented from './ui/Segmented.svelte';

	interface Props {
		open: boolean;
		/** Edit this habit; create when absent. */
		habit?: Habit | null;
		onsaved?: (habit: Habit) => void;
	}

	let { open = $bindable(), habit = null, onsaved }: Props = $props();

	const DAYS: { value: DayOfWeek; label: string }[] = [
		{ value: 'MONDAY', label: 'M' },
		{ value: 'TUESDAY', label: 'T' },
		{ value: 'WEDNESDAY', label: 'W' },
		{ value: 'THURSDAY', label: 'T' },
		{ value: 'FRIDAY', label: 'F' },
		{ value: 'SATURDAY', label: 'S' },
		{ value: 'SUNDAY', label: 'S' }
	];

	let name = $state('');
	let activityType = $state('');
	let targetValue = $state<number | null>(null);
	let period = $state<HabitPeriod>('DAILY');
	let days = $state<DayOfWeek[]>([]);
	let reminder = $state('');
	let saving = $state(false);
	let errors = $state<Record<string, string>>({});

	const type = $derived(catalog.byCode.get(activityType));

	$effect(() => {
		if (!open) return;
		catalog.ensure();
		errors = {};
		name = habit?.name ?? '';
		activityType = habit?.activityType ?? '';
		targetValue = habit?.targetValue ?? null;
		period = habit?.period ?? 'DAILY';
		days = habit?.scheduleDays ? [...habit.scheduleDays] : [];
		reminder = habit?.reminderTime?.slice(0, 5) ?? '';
	});

	function toggleDay(d: DayOfWeek) {
		days = days.includes(d) ? days.filter((x) => x !== d) : [...days, d];
	}

	async function submit(e: SubmitEvent) {
		e.preventDefault();
		const errs: Record<string, string> = {};
		if (!name.trim()) errs.name = 'Give it a name';
		if (!habit && !activityType) errs.activityType = 'Choose an activity';
		if (!targetValue || targetValue <= 0) errs.targetValue = 'Set a target above zero';
		errors = errs;
		if (Object.keys(errs).length) return;

		saving = true;
		const common = {
			name: name.trim(),
			targetValue: targetValue!,
			period,
			scheduleDays: period === 'DAILY' && days.length && days.length < 7 ? days : null,
			reminderTime: reminder || null
		};
		try {
			const saved = habit
				? await habits.update(habit.id, habit.version, { ...common, status: habit.status })
				: await habits.create({ ...common, activityType });
			toast.success(habit ? 'Habit updated' : 'Habit created');
			open = false;
			onsaved?.(saved);
		} catch (err) {
			if (err instanceof ApiError && Object.keys(err.fieldErrors).length) errors = err.fieldErrors;
			else toast.error(err);
		} finally {
			saving = false;
		}
	}
</script>

<Dialog bind:open title={habit ? 'Edit habit' : 'New habit'}>
	<form id="habit-form" class="form" onsubmit={submit} novalidate>
		<Field label="Name" for="hf-name" error={errors.name}>
			<input id="hf-name" class="input" bind:value={name} maxlength="100" placeholder="Morning walk" aria-invalid={!!errors.name} />
		</Field>

		{#if !habit}
			<Field label="Activity" for="hf-type" error={errors.activityType}>
				<select id="hf-type" class="select" bind:value={activityType} aria-invalid={!!errors.activityType}>
					<option value="" disabled>Choose…</option>
					{#each catalog.active as t (t.code)}<option value={t.code}>{t.name}</option>{/each}
				</select>
			</Field>
		{/if}

		<div class="form-row">
			<Field label="Target" for="hf-target" error={errors.targetValue}>
				<div class="with-unit">
					<input
						id="hf-target"
						class="input num"
						type="number"
						min="0"
						step="any"
						bind:value={targetValue}
						aria-invalid={!!errors.targetValue}
					/>
					{#if type || habit}<span>{unitLabel(type?.unit ?? habit?.unit)}</span>{/if}
				</div>
			</Field>
			<Field label="Every" for="hf-period">
				<Segmented
					label="Period"
					bind:value={period}
					options={[
						{ value: 'DAILY', label: 'Day' },
						{ value: 'WEEKLY', label: 'Week' }
					]}
				/>
			</Field>
		</div>

		{#if period === 'DAILY'}
			<Field label="On" hint={days.length === 0 || days.length === 7 ? 'Every day' : undefined} optional>
				<div class="days" role="group" aria-label="Schedule days">
					{#each DAYS as d (d.value)}
						<button
							type="button"
							class:on={days.includes(d.value)}
							aria-pressed={days.includes(d.value)}
							aria-label={d.value.toLowerCase()}
							onclick={() => toggleDay(d.value)}>{d.label}</button
						>
					{/each}
				</div>
			</Field>
		{/if}

		<Field label="Reminder" for="hf-rem" optional error={errors.reminderTime}>
			<input id="hf-rem" class="input" type="time" bind:value={reminder} />
		</Field>
	</form>
	{#snippet footer()}
		<Button variant="ghost" onclick={() => (open = false)}>Cancel</Button>
		<Button variant="primary" type="submit" form="habit-form" loading={saving}>{habit ? 'Save' : 'Create habit'}</Button>
	{/snippet}
</Dialog>

<style>
	.with-unit {
		position: relative;
	}

	.with-unit span {
		position: absolute;
		right: 12px;
		top: 50%;
		transform: translateY(-50%);
		color: var(--tp-text-3);
		font-size: var(--tp-text-sm);
		pointer-events: none;
	}

	.days {
		display: flex;
		gap: 6px;
	}

	.days button {
		width: 36px;
		height: 36px;
		border-radius: 50%;
		border: 1px solid var(--tp-border-strong);
		background: var(--tp-surface);
		color: var(--tp-text-2);
		font-weight: 600;
		font-size: var(--tp-text-sm);
	}

	.days button.on {
		background: var(--tp-accent);
		border-color: var(--tp-accent);
		color: var(--tp-accent-fg);
	}
</style>

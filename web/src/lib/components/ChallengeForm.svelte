<script lang="ts">
	import { untrack } from 'svelte';
	import { Check } from '@lucide/svelte';
	import { ApiError } from '#lib/api/client.ts';
	import type { Challenge, ChallengeRequest, NodeType, ScoringMetric } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { METRIC_LABEL } from '#lib/challenge.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { NODE_LABELS, org } from '#lib/stores/org.svelte.ts';
	import { addDays, daysBetween, todayIn } from '#lib/utils/format.ts';
	import NodeSelect from './NodeSelect.svelte';
	import Button from './ui/Button.svelte';
	import Field from './ui/Field.svelte';

	interface Props {
		challenge?: Challenge | null;
		submitLabel: string;
		onsubmit: (body: ChallengeRequest) => Promise<void>;
		oncancel: () => void;
	}

	let { challenge = null, submitLabel, onsubmit, oncancel }: Props = $props();

	const LEVELS: NodeType[] = ['ORG', 'BU', 'ACCOUNT', 'PROJECT'];
	const today = todayIn(session.profile?.timezone);
	const scopes = $derived(session.scopes('CHALLENGE_MANAGE').map((g) => g.path));

	// The form edits a copy: later prop changes don't overwrite what the user typed
	const init = untrack(() => challenge);
	let name = $state(init?.name ?? '');
	let description = $state(init?.description ?? '');
	let scopeNodeId = $state(init?.scopeNodeId ?? '');
	let teamLevel = $state<NodeType>(init?.teamLevel ?? 'PROJECT');
	let activityTypes = $state<string[]>(init ? [...init.activityTypes] : []);
	let metric = $state<ScoringMetric>(init?.metric ?? 'SUM_QUANTITY');
	let dailyCap = $state<number | null>(init?.dailyCap ?? null);
	let goalValue = $state<number | null>(init?.goalValue ?? null);
	let startDate = $state(init?.startDate ?? addDays(today, 1));
	let endDate = $state(init?.endDate ?? addDays(today, 28));
	let minTeamSize = $state<number>(init?.minTeamSize ?? 5);
	let saving = $state(false);
	let errors = $state<Record<string, string>>({});

	const scopeType = $derived(org.byId.get(scopeNodeId)?.nodeType);
	const levelOptions = $derived(
		scopeType ? LEVELS.slice(LEVELS.indexOf(scopeType)).filter((l) => l !== 'ORG') : (['BU', 'ACCOUNT', 'PROJECT'] as NodeType[])
	);
	const eligibleTypes = $derived(catalog.active.filter((t) => !t.sensitive));

	$effect(() => {
		if (!levelOptions.includes(teamLevel)) teamLevel = levelOptions[levelOptions.length - 1] ?? 'PROJECT';
	});

	$effect(() => {
		// Default to the single scope the user manages
		if (!scopeNodeId && scopes.length === 1) scopeNodeId = scopes[0].split('/').pop() ?? '';
	});

	function toggleType(code: string) {
		activityTypes = activityTypes.includes(code) ? activityTypes.filter((c) => c !== code) : [...activityTypes, code];
	}

	async function submit(e: SubmitEvent) {
		e.preventDefault();
		const errs: Record<string, string> = {};
		if (!name.trim()) errs.name = 'Name the challenge';
		if (!scopeNodeId) errs.scopeNodeId = 'Choose who it is for';
		if (activityTypes.length === 0) errs.activityTypes = 'Pick at least one activity';
		if (!startDate || !endDate || endDate < startDate) errs.endDate = 'End after the start';
		else if (daysBetween(startDate, endDate) > 365) errs.endDate = 'At most 366 days';
		if (startDate && startDate < today && (!init || startDate !== init.startDate)) errs.startDate = 'Can’t start in the past';
		if (minTeamSize < 5) errs.minTeamSize = 'At least 5 for privacy';
		errors = errs;
		if (Object.keys(errs).length) return;
		saving = true;
		try {
			await onsubmit({
				scopeNodeId,
				name: name.trim(),
				description: description.trim() || null,
				teamLevel,
				activityTypes,
				metric,
				dailyCap: dailyCap || null,
				goalValue: goalValue || null,
				startDate,
				endDate,
				minTeamSize
			});
		} catch (err) {
			if (err instanceof ApiError && Object.keys(err.fieldErrors).length) errors = err.fieldErrors;
			else toast.error(err);
		} finally {
			saving = false;
		}
	}
</script>

<form class="cf" onsubmit={submit} novalidate>
	<section>
		<h2>Basics</h2>
		<div class="form">
			<Field label="Name" for="cf-name" error={errors.name}>
				<input id="cf-name" class="input" bind:value={name} maxlength="120" placeholder="November step-up" aria-invalid={!!errors.name} />
			</Field>
			<Field label="Description" for="cf-desc" optional>
				<textarea id="cf-desc" class="textarea" bind:value={description} maxlength="2000" rows="3"></textarea>
			</Field>
		</div>
	</section>

	<section>
		<h2>Who competes</h2>
		<div class="form">
			<div class="form-row">
				<Field label="Open to" for="cf-scope" error={errors.scopeNodeId}>
					<NodeSelect id="cf-scope" bind:value={scopeNodeId} {scopes} invalid={!!errors.scopeNodeId} />
				</Field>
				<Field label="Teams are" for="cf-level">
					<select id="cf-level" class="select" bind:value={teamLevel}>
						{#each levelOptions as l (l)}<option value={l}>{NODE_LABELS[l]}s</option>{/each}
					</select>
				</Field>
			</div>
			<Field label="Minimum team size" for="cf-min" hint="Teams below this never show a score." error={errors.minTeamSize}>
				<input id="cf-min" class="input num narrow" type="number" min="5" bind:value={minTeamSize} />
			</Field>
		</div>
	</section>

	<section>
		<h2>Scoring</h2>
		<div class="form">
			<Field label="Activities" error={errors.activityTypes}>
				<div class="chips" role="group" aria-label="Activities">
					{#each eligibleTypes as t (t.code)}
						{@const on = activityTypes.includes(t.code)}
						<button type="button" class="chip" class:on aria-pressed={on} onclick={() => toggleType(t.code)}>
							{#if on}<Check size={13} strokeWidth={3} />{:else}<i style:background={catalog.color(t.code)}></i>{/if}
							{t.name}
						</button>
					{/each}
				</div>
			</Field>
			<div class="form-row">
				<Field label="Score by" for="cf-metric">
					<select id="cf-metric" class="select" bind:value={metric}>
						{#each Object.entries(METRIC_LABEL) as [value, label] (value)}<option {value}>{label}</option>{/each}
					</select>
				</Field>
				<Field label="Daily cap" for="cf-cap" optional>
					<input id="cf-cap" class="input num" type="number" min="0" step="any" bind:value={dailyCap} />
				</Field>
				<Field label="Goal per person" for="cf-goal" optional>
					<input id="cf-goal" class="input num" type="number" min="0" step="any" bind:value={goalValue} />
				</Field>
			</div>
		</div>
	</section>

	<section>
		<h2>When</h2>
		<div class="form-row">
			<Field label="Starts" for="cf-start" error={errors.startDate}>
				<input id="cf-start" class="input" type="date" bind:value={startDate} min={today} />
			</Field>
			<Field label="Ends" for="cf-end" error={errors.endDate}>
				<input id="cf-end" class="input" type="date" bind:value={endDate} min={startDate} max={startDate ? addDays(startDate, 365) : undefined} />
			</Field>
		</div>
	</section>

	<div class="actions">
		<Button variant="ghost" onclick={oncancel}>Cancel</Button>
		<Button variant="primary" type="submit" loading={saving}>{submitLabel}</Button>
	</div>
</form>

<style>
	.cf {
		display: grid;
		gap: var(--tp-space-6);
		max-width: 720px;
	}

	section {
		display: grid;
		grid-template-columns: 180px 1fr;
		gap: var(--tp-space-6);
		padding-bottom: var(--tp-space-6);
		border-bottom: 1px solid var(--tp-border);
	}

	h2 {
		font-size: var(--tp-text-md);
		padding-top: 6px;
	}

	.narrow {
		max-width: 120px;
	}

	.chips {
		display: flex;
		flex-wrap: wrap;
		gap: 8px;
	}

	.chip {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		height: 32px;
		padding: 0 12px;
		border-radius: var(--tp-radius-full);
		border: 1px solid var(--tp-border-strong);
		background: var(--tp-surface);
		font-size: var(--tp-text-sm);
		font-weight: 500;
		color: var(--tp-text-2);
	}

	.chip i {
		width: 8px;
		height: 8px;
		border-radius: 50%;
	}

	.chip.on {
		background: var(--tp-accent);
		border-color: var(--tp-accent);
		color: var(--tp-accent-fg);
	}

	.actions {
		display: flex;
		justify-content: flex-end;
		gap: var(--tp-space-2);
	}

	@media (max-width: 720px) {
		section {
			grid-template-columns: 1fr;
			gap: var(--tp-space-3);
		}
	}
</style>

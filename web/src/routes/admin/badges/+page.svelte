<script lang="ts">
	import { Award, Pencil, Plus, Send } from '@lucide/svelte';
	import { ApiError } from '#lib/api/client.ts';
	import { challenges } from '#lib/api/endpoints.ts';
	import type { BadgeDefinition, BadgeRuleType } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { confirm } from '#lib/stores/confirm.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { numFull } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import Guard from '#lib/components/Guard.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import Dialog from '#lib/components/ui/Dialog.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import Field from '#lib/components/ui/Field.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Pill from '#lib/components/ui/Pill.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';
	import Switch from '#lib/components/ui/Switch.svelte';

	const RULES: Record<BadgeRuleType, { label: string; threshold?: string; activity?: boolean }> = {
		STREAK_REACHED: { label: 'Streak reached', threshold: 'Days in a row' },
		FIRST_ACTIVITY: { label: 'First activity', activity: true },
		TOTAL_QUANTITY: { label: 'Total amount', threshold: 'Total', activity: true },
		CHALLENGE_COMPLETED: { label: 'Challenge completed' },
		TEAM_PODIUM: { label: 'Team on the podium' }
	};

	// Only fetch what the guard will show: no 403 noise for people without the permission
	const list = resource((signal) =>
		session.can('BADGE_MANAGE') ? challenges.badgeDefinitions({ signal }) : Promise.resolve([])
	);

	let open = $state(false);
	let editing = $state<BadgeDefinition | null>(null);
	let f = $state<BadgeDefinition>({ code: '', name: '', description: '', ruleType: 'STREAK_REACHED', threshold: 7, activityType: null, active: true });
	let errors = $state<Record<string, string>>({});
	let saving = $state(false);
	let publishing = $state(false);
	const rule = $derived(RULES[f.ruleType]);

	function edit(b: BadgeDefinition | null) {
		editing = b;
		f = b ? { ...b } : { code: '', name: '', description: '', ruleType: 'STREAK_REACHED', threshold: 7, activityType: null, active: true };
		errors = {};
		open = true;
	}

	async function save(e: SubmitEvent) {
		e.preventDefault();
		const errs: Record<string, string> = {};
		if (!editing && !/^[A-Z][A-Z0-9_]{1,39}$/.test(f.code)) errs.code = 'UPPER_SNAKE_CASE';
		if (!f.name.trim()) errs.name = 'Required';
		if (rule.threshold && !(Number(f.threshold) > 0)) errs.threshold = 'Above zero';
		errors = errs;
		if (Object.keys(errs).length) return;
		saving = true;
		const body = {
			...f,
			name: f.name.trim(),
			description: f.description?.trim() || null,
			threshold: rule.threshold ? Number(f.threshold) : null,
			activityType: rule.activity ? f.activityType || null : null
		};
		try {
			if (editing) {
				const { code, ...rest } = body;
				await challenges.updateBadge(code, rest);
			} else await challenges.createBadge(body);
			toast.success('Saved. Publish to apply the new rules.');
			open = false;
			list.reload();
		} catch (err) {
			if (err instanceof ApiError && Object.keys(err.fieldErrors).length) errors = err.fieldErrors;
			else toast.error(err);
		} finally {
			saving = false;
		}
	}

	async function publish() {
		const ok = await confirm({ title: 'Publish badge rules?', message: 'New awards follow these rules from now on. Badges already earned are kept.', confirmLabel: 'Publish' });
		if (!ok) return;
		publishing = true;
		try {
			const r = await challenges.publishBadges();
			toast.success(`Version ${r.ruleVersion} live · ${r.rules} rules`);
		} catch (err) {
			toast.error(err);
		} finally {
			publishing = false;
		}
	}
</script>

<Guard permission="BADGE_MANAGE">
	<div class="stack">
		<PageHeader title="Badges">
			{#snippet actions()}
				<Button loading={publishing} onclick={publish}><Send />Publish rules</Button>
				<Button variant="primary" onclick={() => edit(null)}><Plus />New badge</Button>
			{/snippet}
		</PageHeader>

		{#if list.error}
			<ErrorState error={list.error} onretry={list.reload} />
		{:else if list.loading}
			<div class="grid grid-3">{#each { length: 6 }, i (i)}<Skeleton height="120px" radius="14px" />{/each}</div>
		{:else if !list.data?.length}
			<Card><EmptyState icon={Award} title="No badges defined" /></Card>
		{:else}
			<div class="grid grid-3">
				{#each list.data as b (b.code)}
					<button class="badge" class:inactive={!b.active} onclick={() => edit(b)}>
						<span class="medal"><Award size={20} /></span>
						<span class="body">
							<strong>{b.name}</strong>
							<span class="subtle">
								{RULES[b.ruleType].label}{b.threshold ? ` · ${numFull(b.threshold)}` : ''}{b.activityType ? ` · ${catalog.name(b.activityType)}` : ''}
							</span>
							{#if !b.active}<Pill>Inactive</Pill>{/if}
						</span>
						<Pencil size={14} />
					</button>
				{/each}
			</div>
		{/if}
	</div>

	<Dialog bind:open title={editing ? `Edit ${editing.name}` : 'New badge'}>
		<form id="badge-form" class="form" onsubmit={save} novalidate>
			<div class="form-row">
				<Field label="Name" for="b-name" error={errors.name}><input id="b-name" class="input" bind:value={f.name} maxlength="80" /></Field>
				<Field label="Code" for="b-code" error={errors.code}>
					<input id="b-code" class="input mono" bind:value={f.code} disabled={!!editing} oninput={() => (f.code = f.code.toUpperCase())} />
				</Field>
			</div>
			<Field label="Description" for="b-desc" optional>
				<input id="b-desc" class="input" value={f.description ?? ''} oninput={(e) => (f.description = e.currentTarget.value)} maxlength="500" />
			</Field>
			<div class="form-row">
				<Field label="Awarded for" for="b-rule">
					<select id="b-rule" class="select" bind:value={f.ruleType}>
						{#each Object.entries(RULES) as [value, r] (value)}<option {value}>{r.label}</option>{/each}
					</select>
				</Field>
				{#if rule.threshold}
					<Field label={rule.threshold} for="b-th" error={errors.threshold}>
						<input id="b-th" class="input num" type="number" min="0" step="any" value={f.threshold ?? ''} oninput={(e) => (f.threshold = Number(e.currentTarget.value))} />
					</Field>
				{/if}
			</div>
			{#if rule.activity}
				<Field label="Activity" for="b-act" optional hint="Any activity when empty.">
					<select id="b-act" class="select" value={f.activityType ?? ''} onchange={(e) => (f.activityType = e.currentTarget.value || null)}>
						<option value="">Any</option>
						{#each catalog.active as t (t.code)}<option value={t.code}>{t.name}</option>{/each}
					</select>
				</Field>
			{/if}
			<Switch bind:checked={f.active} label="Active" />
		</form>
		{#snippet footer()}
			<Button variant="ghost" onclick={() => (open = false)}>Cancel</Button>
			<Button variant="primary" type="submit" form="badge-form" loading={saving}>Save</Button>
		{/snippet}
	</Dialog>
</Guard>

<style>
	.badge {
		display: flex;
		align-items: center;
		gap: var(--tp-space-4);
		padding: var(--tp-space-4) var(--tp-space-5);
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		box-shadow: var(--tp-shadow-sm);
		text-align: left;
		color: var(--tp-text-3);
		transition: border-color var(--tp-duration) var(--tp-ease);
	}

	.badge:hover {
		border-color: var(--tp-border-strong);
	}

	.inactive {
		opacity: 0.6;
	}

	.medal {
		display: grid;
		place-items: center;
		flex: none;
		width: 44px;
		height: 44px;
		border-radius: 50%;
		background: linear-gradient(145deg, #f6d365, var(--tp-gold));
		color: #fff;
	}

	.body {
		flex: 1;
		display: grid;
		gap: 2px;
		justify-items: start;
		min-width: 0;
	}

	.body strong {
		color: var(--tp-text);
	}

	.body .subtle {
		font-size: var(--tp-text-sm);
	}
</style>

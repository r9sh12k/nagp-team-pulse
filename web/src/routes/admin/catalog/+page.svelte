<script lang="ts">
	import { Lock, Pencil, Plus, Tags } from '@lucide/svelte';
	import { ApiError } from '#lib/api/client.ts';
	import { habits } from '#lib/api/endpoints.ts';
	import type { ActivityType } from '#lib/api/types.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { numFull, unit as unitLabel } from '#lib/utils/format.ts';
	import Guard from '#lib/components/Guard.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import Dialog from '#lib/components/ui/Dialog.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import Field from '#lib/components/ui/Field.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Pill from '#lib/components/ui/Pill.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';
	import Switch from '#lib/components/ui/Switch.svelte';

	$effect(() => {
		catalog.ensure();
	});

	const rows = $derived([...catalog.types].sort((a, b) => Number(b.active) - Number(a.active) || a.name.localeCompare(b.name)));

	let open = $state(false);
	let editing = $state<ActivityType | null>(null);
	let f = $state<ActivityType>({ code: '', name: '', unit: '', maxPerEvent: 0, maxPerDay: 0, sensitive: false, active: true });
	let errors = $state<Record<string, string>>({});
	let saving = $state(false);

	function edit(t: ActivityType | null) {
		editing = t;
		f = t ? { ...t } : { code: '', name: '', unit: 'MINUTES', maxPerEvent: 120, maxPerDay: 600, sensitive: false, active: true };
		errors = {};
		open = true;
	}

	async function save(e: SubmitEvent) {
		e.preventDefault();
		const errs: Record<string, string> = {};
		if (!/^[A-Z][A-Z0-9_]{1,39}$/.test(f.code)) errs.code = 'UPPER_SNAKE_CASE, 2–40 characters';
		if (!f.name.trim()) errs.name = 'Required';
		if (!/^[A-Z_]{1,20}$/.test(f.unit)) errs.unit = 'UPPER_CASE, e.g. MINUTES';
		if (!(f.maxPerEvent > 0)) errs.maxPerEvent = 'Above zero';
		if (!(f.maxPerDay >= f.maxPerEvent)) errs.maxPerDay = 'At least the per-entry max';
		errors = errs;
		if (Object.keys(errs).length) return;
		saving = true;
		try {
			const { code, ...body } = f;
			await habits.upsertActivityType(code, { ...body, name: body.name.trim() });
			toast.success(editing ? 'Activity updated' : 'Activity added');
			open = false;
			catalog.refresh();
		} catch (err) {
			if (err instanceof ApiError && Object.keys(err.fieldErrors).length) errors = err.fieldErrors;
			else toast.error(err);
		} finally {
			saving = false;
		}
	}
</script>

<Guard permission="CATALOG_MANAGE">
	<div class="stack">
		<PageHeader title="Activity catalog">
			{#snippet actions()}<Button variant="primary" onclick={() => edit(null)}><Plus />Add activity</Button>{/snippet}
		</PageHeader>

		{#if !catalog.loaded}
			<Skeleton count={6} height="44px" />
		{:else if rows.length === 0}
			<Card><EmptyState icon={Tags} title="No activities yet" /></Card>
		{:else}
			<div class="table-wrap">
				<table class="table">
					<thead><tr><th>Activity</th><th>Code</th><th>Unit</th><th class="right">Max / entry</th><th class="right">Max / day</th><th>Visibility</th><th></th></tr></thead>
					<tbody>
						{#each rows as t (t.code)}
							<tr class:inactive={!t.active}>
								<td><span class="name"><i style:background={catalog.color(t.code)}></i>{t.name}</span></td>
								<td class="mono subtle">{t.code}</td>
								<td>{unitLabel(t.unit)}</td>
								<td class="right num">{numFull(t.maxPerEvent)}</td>
								<td class="right num">{numFull(t.maxPerDay)}</td>
								<td>
									{#if !t.active}<Pill>Inactive</Pill>{:else if t.sensitive}<Pill tone="warning"><Lock />Private only</Pill>{:else}<Pill tone="success">Team &amp; personal</Pill>{/if}
								</td>
								<td class="right"><Button variant="ghost" size="sm" icon aria-label="Edit {t.name}" onclick={() => edit(t)}><Pencil /></Button></td>
							</tr>
						{/each}
					</tbody>
				</table>
			</div>
		{/if}
	</div>

	<Dialog bind:open title={editing ? `Edit ${editing.name}` : 'Add activity'}>
		<form id="at-form" class="form" onsubmit={save} novalidate>
			<div class="form-row">
				<Field label="Name" for="at-name" error={errors.name}><input id="at-name" class="input" bind:value={f.name} maxlength="100" /></Field>
				<Field label="Code" for="at-code" error={errors.code}>
					<input id="at-code" class="input mono" bind:value={f.code} disabled={!!editing} oninput={() => (f.code = f.code.toUpperCase())} />
				</Field>
			</div>
			<div class="form-row">
				<Field label="Unit" for="at-unit" error={errors.unit}><input id="at-unit" class="input mono" bind:value={f.unit} oninput={() => (f.unit = f.unit.toUpperCase())} /></Field>
				<Field label="Max per entry" for="at-ev" error={errors.maxPerEvent}><input id="at-ev" class="input num" type="number" min="0" step="any" bind:value={f.maxPerEvent} /></Field>
				<Field label="Max per day" for="at-day" error={errors.maxPerDay}><input id="at-day" class="input num" type="number" min="0" step="any" bind:value={f.maxPerDay} /></Field>
			</div>
			<Switch bind:checked={f.sensitive} label="Private only" hint="Never counted in team numbers, leaderboards or challenges." />
			<Switch bind:checked={f.active} label="Active" hint="Inactive activities can’t be logged or chosen for new habits." />
		</form>
		{#snippet footer()}
			<Button variant="ghost" onclick={() => (open = false)}>Cancel</Button>
			<Button variant="primary" type="submit" form="at-form" loading={saving}>Save</Button>
		{/snippet}
	</Dialog>
</Guard>

<style>
	.name {
		display: inline-flex;
		align-items: center;
		gap: 10px;
		font-weight: 500;
	}

	.name i {
		width: 10px;
		height: 10px;
		border-radius: 3px;
	}

	tr.inactive td {
		opacity: 0.55;
	}
</style>

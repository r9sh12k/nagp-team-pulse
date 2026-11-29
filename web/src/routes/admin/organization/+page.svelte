<script lang="ts">
	import { Archive, ChevronRight, Network, Pencil, Plus } from '@lucide/svelte';
	import { ApiError } from '#lib/api/client.ts';
	import { identity } from '#lib/api/endpoints.ts';
	import type { NodeType } from '#lib/api/types.ts';
	import { confirm } from '#lib/stores/confirm.svelte.ts';
	import { NODE_LABELS, org, type OrgEntry } from '#lib/stores/org.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { date } from '#lib/utils/format.ts';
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

	const CHILD: Record<NodeType, NodeType | null> = { ORG: 'BU', BU: 'ACCOUNT', ACCOUNT: 'PROJECT', PROJECT: null };

	let expanded = $state(new Set<string>());
	let selectedId = $state<string | null>(null);
	let showArchived = $state(false);

	$effect(() => {
		org.ensure();
	});

	$effect(() => {
		// Expand the org and its BUs on first load
		if (org.root && expanded.size === 0) {
			expanded = new Set([org.root.id, ...org.children(org.root.id).map((c) => c.id)]);
			selectedId ??= org.root.id;
		}
	});

	const visible = $derived.by(() => {
		const out: OrgEntry[] = [];
		const walk = (id: string) => {
			for (const c of org.children(id)) {
				if (!showArchived && c.status === 'ARCHIVED') continue;
				out.push(c);
				if (expanded.has(c.id)) walk(c.id);
			}
		};
		if (org.root) {
			const root = org.byId.get(org.root.id);
			if (root) out.push(root);
			if (expanded.has(org.root.id)) walk(org.root.id);
		}
		return out;
	});

	const detail = resource((signal) => (selectedId ? identity.node(selectedId, { signal }) : Promise.resolve(null)), { keepPrevious: true });
	const selected = $derived(detail.data);
	const childCount = $derived(selectedId ? org.children(selectedId).filter((c) => c.status !== 'ARCHIVED').length : 0);

	function toggle(id: string) {
		const next = new Set(expanded);
		if (next.has(id)) next.delete(id);
		else next.add(id);
		expanded = next;
	}

	// Create / rename dialog
	let dlgOpen = $state(false);
	let mode = $state<'create' | 'rename'>('create');
	let form = $state({ name: '', code: '', costCentre: '', clientName: '' });
	let errors = $state<Record<string, string>>({});
	let saving = $state(false);
	const createType = $derived(selected ? CHILD[selected.nodeType] : null);

	function openCreate() {
		mode = 'create';
		form = { name: '', code: '', costCentre: '', clientName: '' };
		errors = {};
		dlgOpen = true;
	}

	function openRename() {
		if (!selected) return;
		mode = 'rename';
		form = { name: selected.name, code: selected.code, costCentre: selected.costCentre ?? '', clientName: selected.clientName ?? '' };
		errors = {};
		dlgOpen = true;
	}

	async function submit(e: SubmitEvent) {
		e.preventDefault();
		if (!selected) return;
		const errs: Record<string, string> = {};
		if (!form.name.trim()) errs.name = 'Required';
		if (mode === 'create' && !/^[A-Za-z0-9_-]{1,40}$/.test(form.code)) errs.code = 'Letters, digits, - or _ (max 40)';
		errors = errs;
		if (Object.keys(errs).length) return;
		saving = true;
		try {
			if (mode === 'create' && createType) {
				const created = await identity.createNode({
					nodeType: createType,
					parentId: selected.id,
					code: form.code,
					name: form.name.trim(),
					costCentre: createType === 'BU' && form.costCentre ? form.costCentre : undefined,
					clientName: createType === 'ACCOUNT' && form.clientName ? form.clientName : undefined
				});
				toast.success(`${NODE_LABELS[createType]} created`);
				expanded = new Set([...expanded, selected.id]);
				await org.refresh();
				selectedId = created.id;
			} else {
				detail.set(
					await identity.updateNode(selected.id, selected.version, {
						name: form.name.trim(),
						costCentre: selected.nodeType === 'BU' ? form.costCentre || undefined : undefined,
						clientName: selected.nodeType === 'ACCOUNT' ? form.clientName || undefined : undefined
					})
				);
				toast.success('Saved');
				await org.refresh();
			}
			dlgOpen = false;
		} catch (err) {
			if (err instanceof ApiError && Object.keys(err.fieldErrors).length) errors = err.fieldErrors;
			else toast.error(err);
		} finally {
			saving = false;
		}
	}

	async function archive() {
		if (!selected) return;
		const cascade = childCount > 0;
		const ok = await confirm({
			title: `Archive ${selected.name}?`,
			message: cascade ? `Its ${childCount} active child ${childCount === 1 ? 'node is' : 'nodes are'} archived too. Team goals close.` : 'Team goals for it close.',
			confirmLabel: 'Archive',
			danger: true
		});
		if (!ok) return;
		try {
			detail.set(await identity.archiveNode(selected.id, cascade));
			toast.success('Archived');
			await org.refresh();
		} catch (err) {
			toast.error(err);
		}
	}
</script>

<Guard permission="ORG_MANAGE">
	<div class="stack">
		<PageHeader title="Organization" />

		{#if !org.loaded}
			<Skeleton count={6} height="36px" />
		{:else if !org.root}
			<Card><EmptyState icon={Network} title="No organization found" /></Card>
		{:else}
			<div class="split">
				<Card padded={false}>
					<div class="tree-head">
						<label class="check subtle"><input type="checkbox" bind:checked={showArchived} />Show archived</label>
					</div>
					<ul class="tree" role="tree" aria-label="Organization hierarchy">
						{#each visible as n (n.id)}
							{@const hasKids = org.children(n.id).some((c) => showArchived || c.status !== 'ARCHIVED')}
							<li role="treeitem" aria-selected={selectedId === n.id} aria-expanded={hasKids ? expanded.has(n.id) : undefined}>
								<div class="node" class:sel={selectedId === n.id} class:arch={n.status === 'ARCHIVED'} style:padding-left="{12 + n.depth * 20}px">
									<button class="tw" class:open={expanded.has(n.id)} aria-label={expanded.has(n.id) ? 'Collapse' : 'Expand'} disabled={!hasKids} onclick={() => toggle(n.id)}>
										{#if hasKids}<ChevronRight size={14} />{/if}
									</button>
									<button class="name" onclick={() => (selectedId = n.id)}>
										<span>{n.name}</span>
										<span class="type">{NODE_LABELS[n.nodeType]}</span>
									</button>
								</div>
							</li>
						{/each}
					</ul>
				</Card>

				<Card>
					{#if detail.error}
						<ErrorState compact error={detail.error} onretry={detail.reload} />
					{:else if !selected}
						<Skeleton count={4} />
					{:else}
						<div class="detail">
							<div class="row">
								<Pill>{NODE_LABELS[selected.nodeType]}</Pill>
								{#if selected.status === 'ARCHIVED'}<Pill tone="danger">Archived</Pill>{/if}
							</div>
							<h2>{selected.name}</h2>
							<dl>
								<dt>Code</dt><dd class="mono">{selected.code}</dd>
								{#if selected.costCentre}<dt>Cost centre</dt><dd>{selected.costCentre}</dd>{/if}
								{#if selected.clientName}<dt>Client</dt><dd>{selected.clientName}</dd>{/if}
								{#if selected.startDate}<dt>Starts</dt><dd>{date(selected.startDate, true)}</dd>{/if}
								<dt>Path</dt><dd>{org.trail(selected.path).join(' / ')}</dd>
								<dt>Active children</dt><dd class="num">{childCount}</dd>
							</dl>
							{#if selected.status !== 'ARCHIVED'}
								<div class="actions">
									{#if createType}<Button variant="primary" size="sm" onclick={openCreate}><Plus />Add {NODE_LABELS[createType].toLowerCase()}</Button>{/if}
									<Button size="sm" onclick={openRename}><Pencil />Edit</Button>
									{#if selected.nodeType !== 'ORG'}<Button size="sm" variant="ghost" onclick={archive}><Archive />Archive</Button>{/if}
								</div>
							{/if}
						</div>
					{/if}
				</Card>
			</div>
		{/if}
	</div>

	<Dialog
		bind:open={dlgOpen}
		title={mode === 'create' && createType ? `New ${NODE_LABELS[createType].toLowerCase()}` : 'Edit node'}
		description={mode === 'create' ? `Inside ${selected?.name ?? ''}` : undefined}
		size="sm"
	>
		<form id="node-form" class="form" onsubmit={submit} novalidate>
			<Field label="Name" for="n-name" error={errors.name}>
				<input id="n-name" class="input" bind:value={form.name} maxlength="200" />
			</Field>
			{#if mode === 'create'}
				<Field label="Code" for="n-code" hint="Unique among siblings. Can’t be changed later." error={errors.code}>
					<input id="n-code" class="input mono" bind:value={form.code} maxlength="40" />
				</Field>
			{/if}
			{#if (mode === 'create' ? createType : selected?.nodeType) === 'BU'}
				<Field label="Cost centre" for="n-cc" optional><input id="n-cc" class="input" bind:value={form.costCentre} maxlength="40" /></Field>
			{/if}
			{#if (mode === 'create' ? createType : selected?.nodeType) === 'ACCOUNT'}
				<Field label="Client" for="n-client" optional><input id="n-client" class="input" bind:value={form.clientName} maxlength="200" /></Field>
			{/if}
		</form>
		{#snippet footer()}
			<Button variant="ghost" onclick={() => (dlgOpen = false)}>Cancel</Button>
			<Button variant="primary" type="submit" form="node-form" loading={saving}>{mode === 'create' ? 'Create' : 'Save'}</Button>
		{/snippet}
	</Dialog>
</Guard>

<style>
	.split {
		display: grid;
		grid-template-columns: minmax(0, 1.4fr) minmax(0, 1fr);
		gap: var(--tp-space-4);
		align-items: start;
	}

	.tree-head {
		display: flex;
		justify-content: flex-end;
		padding: var(--tp-space-3) var(--tp-space-4) 0;
		font-size: var(--tp-text-sm);
	}

	.tree {
		list-style: none;
		margin: 0;
		padding: var(--tp-space-2);
	}

	.node {
		display: flex;
		align-items: center;
		gap: 4px;
		height: 38px;
		padding-right: 12px;
		border-radius: var(--tp-radius-md);
	}

	.node:hover {
		background: var(--tp-surface-2);
	}

	.node.sel {
		background: var(--tp-accent-soft);
	}

	.node.arch {
		opacity: 0.55;
	}

	.tw {
		display: grid;
		place-items: center;
		width: 22px;
		height: 22px;
		border: 0;
		border-radius: 4px;
		background: transparent;
		color: var(--tp-text-3);
		transition: transform var(--tp-duration-fast) var(--tp-ease);
	}

	.tw.open {
		transform: rotate(90deg);
	}

	.tw:disabled {
		cursor: default;
	}

	.name {
		flex: 1;
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: var(--tp-space-3);
		min-width: 0;
		height: 100%;
		border: 0;
		background: transparent;
		text-align: left;
		font-weight: 500;
	}

	.name span:first-child {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.type {
		font-size: var(--tp-text-xs);
		font-weight: 400;
		color: var(--tp-text-3);
		white-space: nowrap;
	}

	.detail {
		display: grid;
		gap: var(--tp-space-3);
	}

	.detail h2 {
		font-size: var(--tp-text-xl);
	}

	dl {
		display: grid;
		grid-template-columns: 120px 1fr;
		gap: 8px var(--tp-space-4);
		margin: 0;
		font-size: var(--tp-text-sm);
	}

	dt {
		color: var(--tp-text-3);
	}

	dd {
		margin: 0;
		min-width: 0;
		overflow-wrap: anywhere;
	}

	.actions {
		display: flex;
		flex-wrap: wrap;
		gap: var(--tp-space-2);
		margin-top: var(--tp-space-2);
	}

	@media (max-width: 960px) {
		.split {
			grid-template-columns: 1fr;
		}
	}
</style>

<script lang="ts">
	import { KeyRound, Plus, X } from '@lucide/svelte';
	import { page } from '$app/state';
	import { ApiError } from '#lib/api/client.ts';
	import { identity } from '#lib/api/endpoints.ts';
	import type { EmployeeView, Role, RoleAssignmentView } from '#lib/api/types.ts';
	import { ROLE_LABELS, ROLE_SCOPES } from '#lib/auth/grants.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { confirm } from '#lib/stores/confirm.svelte.ts';
	import { NODE_LABELS, org } from '#lib/stores/org.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { date } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import { debounce, setParams } from '#lib/utils/url.svelte.ts';
	import FilterBar from '#lib/components/filters/FilterBar.svelte';
	import Guard from '#lib/components/Guard.svelte';
	import NodeSelect from '#lib/components/NodeSelect.svelte';
	import Avatar from '#lib/components/ui/Avatar.svelte';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import Dialog from '#lib/components/ui/Dialog.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import Field from '#lib/components/ui/Field.svelte';
	import PageHeader from '#lib/components/ui/PageHeader.svelte';
	import Pill from '#lib/components/ui/Pill.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';

	const sp = $derived(page.url.searchParams);
	const employeeId = $derived(sp.get('employee') ?? undefined);
	const includeRevoked = $derived(sp.get('revoked') === '1');
	const rootPaths = $derived(org.root ? [`/${org.root.id}`] : []);

	const allowed = $derived(session.can('ORG_MANAGE'));
	const roles = resource((signal) => (allowed ? identity.roles({ signal }) : Promise.resolve([])));
	const list = resource((signal) =>
		allowed
			? identity.assignments({ employeeId, includeRevoked, limit: 100 }, { signal }).then((p) => p.items)
			: Promise.resolve([])
	);

	// Names for the employee ids on screen (cached across reloads)
	let people = $state(new Map<string, EmployeeView | null>());
	$effect(() => {
		const missing = [...new Set((list.data ?? []).map((a) => a.employeeId))].filter((id) => !people.has(id));
		if (!missing.length) return;
		Promise.all(missing.map((id) => identity.employee(id).catch(() => null))).then((found) => {
			const next = new Map(people);
			missing.forEach((id, i) => next.set(id, found[i]));
			people = next;
		});
	});

	const filterPerson = $derived(employeeId ? people.get(employeeId) : undefined);

	async function revoke(a: RoleAssignmentView) {
		const who = people.get(a.employeeId)?.displayName ?? 'this person';
		const ok = await confirm({ title: `Revoke ${ROLE_LABELS[a.role]} from ${who}?`, message: 'Takes effect within 10 minutes.', confirmLabel: 'Revoke', danger: true });
		if (!ok) return;
		try {
			await identity.revoke(a.id);
			toast.success('Access revoked');
			list.reload();
		} catch (err) {
			toast.error(err);
		}
	}

	// Grant dialog
	let grantOpen = $state(false);
	let saving = $state(false);
	let search = $state('');
	let matches = $state<EmployeeView[]>([]);
	let picked = $state<EmployeeView | null>(null);
	let role = $state<Role>('TEAM_LEAD');
	let scopeNodeId = $state('');
	let expires = $state('');
	let errors = $state<Record<string, string>>({});

	const tomorrow = new Date(Date.now() + 86_400_000).toISOString().slice(0, 10);
	const grantable = $derived((roles.data ?? []).map((r) => r.code));
	const scopeTypes = $derived(roles.data?.find((r) => r.code === role)?.allowedScopeTypes ?? ROLE_SCOPES[role]);

	const find = debounce(async (text: string) => {
		if (text.trim().length < 2) return (matches = []);
		try {
			matches = (await identity.employees({ q: text.trim(), status: 'ACTIVE', limit: 6 })).items;
		} catch {
			matches = [];
		}
	}, 200);

	function openGrant() {
		picked = filterPerson ?? null;
		search = '';
		matches = [];
		role = 'TEAM_LEAD';
		scopeNodeId = '';
		expires = '';
		errors = {};
		grantOpen = true;
	}

	$effect(() => {
		// A scope picked for another role may not fit this role's levels
		const t = org.byId.get(scopeNodeId)?.nodeType;
		if (t && !scopeTypes.includes(t)) scopeNodeId = '';
	});

	async function grant(e: SubmitEvent) {
		e.preventDefault();
		const errs: Record<string, string> = {};
		if (!picked) errs.employeeId = 'Choose a person';
		else if (picked.id === session.profile?.id) errs.employeeId = 'You can’t grant roles to yourself';
		if (!scopeNodeId) errs.scopeNodeId = 'Choose where it applies';
		if (expires && expires < tomorrow) errs.expiresAt = 'Pick a future date';
		errors = errs;
		if (Object.keys(errs).length || !picked) return;
		saving = true;
		try {
			await identity.grant({
				employeeId: picked.id,
				role,
				scopeNodeId,
				expiresAt: expires ? new Date(expires + 'T23:59:59').toISOString() : null
			});
			toast.success(`${ROLE_LABELS[role]} granted to ${picked.displayName}`);
			grantOpen = false;
			list.reload();
		} catch (err) {
			if (err instanceof ApiError && Object.keys(err.fieldErrors).length) errors = err.fieldErrors;
			else toast.error(err);
		} finally {
			saving = false;
		}
	}
</script>

<Guard permission="ORG_MANAGE">
	<div class="stack">
		<PageHeader title="Access">
			{#snippet actions()}<Button variant="primary" onclick={openGrant}><Plus />Grant role</Button>{/snippet}
		</PageHeader>

		<FilterBar>
			{#if employeeId}
				<span class="chip">
					{filterPerson?.displayName ?? 'One person'}
					<button aria-label="Show everyone" onclick={() => setParams({ employee: null })}><X size={12} /></button>
				</span>
			{/if}
			<label class="check subtle">
				<input type="checkbox" checked={includeRevoked} onchange={(e) => setParams({ revoked: e.currentTarget.checked ? '1' : null })} />
				Include revoked
			</label>
		</FilterBar>

		{#if list.error}
			<ErrorState error={list.error} onretry={list.reload} />
		{:else if list.loading}
			<Skeleton count={6} height="44px" />
		{:else if !list.data?.length}
			<Card><EmptyState icon={KeyRound} title="No role grants" message="Everyone is an employee by default." /></Card>
		{:else}
			<div class="table-wrap">
				<table class="table">
					<thead><tr><th>Person</th><th>Role</th><th>Scope</th><th>Source</th><th>Expires</th><th></th></tr></thead>
					<tbody>
						{#each list.data as a (a.id)}
							{@const p = people.get(a.employeeId)}
							<tr class:revoked={!!a.revokedAt}>
								<td>
									<span class="person"><Avatar name={p?.displayName} size={26} />{p?.displayName ?? '…'}</span>
								</td>
								<td><Pill tone={a.revokedAt ? 'neutral' : 'accent'}>{ROLE_LABELS[a.role]}</Pill></td>
								<td>
									{org.nameOfPath(a.scopePath)}
									<span class="subtle small">{NODE_LABELS[org.byId.get(a.scopeNodeId)?.nodeType ?? 'ORG']}</span>
								</td>
								<td class="subtle">{a.source === 'DERIVED' ? 'Derived' : 'Manual'}</td>
								<td class="subtle">{a.revokedAt ? `Revoked ${date(a.revokedAt)}` : a.expiresAt ? date(a.expiresAt, true) : 'Never'}</td>
								<td class="right">
									{#if !a.revokedAt && a.source !== 'DERIVED' && a.employeeId !== session.profile?.id}
										<Button variant="ghost" size="sm" onclick={() => revoke(a)}>Revoke</Button>
									{/if}
								</td>
							</tr>
						{/each}
					</tbody>
				</table>
			</div>
		{/if}
	</div>

	<Dialog bind:open={grantOpen} title="Grant role">
		<form id="grant-form" class="form" onsubmit={grant} novalidate>
			<Field label="Person" for="g-person" error={errors.employeeId}>
				{#if picked}
					<div class="picked">
						<Avatar name={picked.displayName} size={28} />
						<span><strong>{picked.displayName}</strong><span class="subtle">{picked.email}</span></span>
						<button type="button" aria-label="Change person" onclick={() => (picked = null)}><X size={14} /></button>
					</div>
				{:else}
					<div class="combo">
						<input id="g-person" class="input" placeholder="Search by name or email" bind:value={search} oninput={() => find(search)} autocomplete="off" />
						{#if matches.length}
							<ul class="matches" role="listbox">
								{#each matches as m (m.id)}
									<li>
										<button type="button" role="option" aria-selected="false" onclick={() => ((picked = m), (matches = []))}>
											<Avatar name={m.displayName} size={24} />
											<span>{m.displayName}</span>
											<span class="subtle small">{m.email}</span>
										</button>
									</li>
								{/each}
							</ul>
						{/if}
					</div>
				{/if}
			</Field>
			<div class="form-row">
				<Field label="Role" for="g-role">
					<select id="g-role" class="select" bind:value={role}>
						{#each grantable as r (r)}<option value={r}>{ROLE_LABELS[r]}</option>{/each}
					</select>
				</Field>
				<Field label="Expires" for="g-exp" optional error={errors.expiresAt}>
					<input id="g-exp" class="input" type="date" bind:value={expires} min={tomorrow} />
				</Field>
			</div>
			<Field label="Applies to" for="g-scope" hint="Covers this node and everything under it." error={errors.scopeNodeId}>
				<NodeSelect id="g-scope" bind:value={scopeNodeId} scopes={rootPaths} types={[...scopeTypes]} invalid={!!errors.scopeNodeId} />
			</Field>
		</form>
		{#snippet footer()}
			<Button variant="ghost" onclick={() => (grantOpen = false)}>Cancel</Button>
			<Button variant="primary" type="submit" form="grant-form" loading={saving}>Grant</Button>
		{/snippet}
	</Dialog>
</Guard>

<style>
	.person {
		display: inline-flex;
		align-items: center;
		gap: var(--tp-space-3);
		font-weight: 500;
	}

	.small {
		font-size: var(--tp-text-xs);
		margin-left: 6px;
	}

	tr.revoked td {
		opacity: 0.55;
	}

	.chip {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		height: 32px;
		padding: 0 6px 0 12px;
		border-radius: var(--tp-radius-full);
		background: var(--tp-accent-soft);
		color: var(--tp-accent-ink);
		font-size: var(--tp-text-sm);
		font-weight: 500;
	}

	.chip button,
	.picked button {
		display: grid;
		place-items: center;
		width: 22px;
		height: 22px;
		border: 0;
		border-radius: 50%;
		background: transparent;
		color: inherit;
	}

	.picked {
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
		padding: 6px 8px 6px 10px;
		border: 1px solid var(--tp-border-strong);
		border-radius: var(--tp-radius-md);
	}

	.picked > span {
		flex: 1;
		display: grid;
		line-height: 1.3;
	}

	.picked .subtle {
		font-size: var(--tp-text-xs);
	}

	.combo {
		position: relative;
	}

	.matches {
		position: absolute;
		left: 0;
		right: 0;
		top: calc(100% + 4px);
		z-index: 5;
		list-style: none;
		margin: 0;
		padding: 4px;
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-md);
		box-shadow: var(--tp-shadow-lg);
	}

	.matches button {
		display: flex;
		align-items: center;
		gap: 10px;
		width: 100%;
		height: 38px;
		padding: 0 8px;
		border: 0;
		border-radius: var(--tp-radius-sm);
		background: transparent;
		text-align: left;
	}

	.matches button:hover {
		background: var(--tp-surface-2);
	}
</style>

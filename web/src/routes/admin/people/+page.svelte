<script lang="ts">
	import { FileUp, KeyRound, Plus, UserMinus, Users } from '@lucide/svelte';
	import { page } from '$app/state';
	import { ApiError } from '#lib/api/client.ts';
	import { identity } from '#lib/api/endpoints.ts';
	import type { EmployeeView, ImportJobView } from '#lib/api/types.ts';
	import { ROLE_LABELS } from '#lib/auth/grants.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { confirm } from '#lib/stores/confirm.svelte.ts';
	import { org } from '#lib/stores/org.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import { setParams } from '#lib/utils/url.svelte.ts';
	import FilterBar from '#lib/components/filters/FilterBar.svelte';
	import SearchInput from '#lib/components/filters/SearchInput.svelte';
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
	import Segmented from '#lib/components/ui/Segmented.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';

	const sp = $derived(page.url.searchParams);
	const q = $derived((sp.get('q') ?? '').trim().length >= 2 ? (sp.get('q') ?? '').trim() : '');
	// identity's EmployeeStatus: ACTIVE | LEAVER
	const status = $derived(sp.get('status') === 'LEAVER' ? 'LEAVER' : 'ACTIVE');
	const rootPaths = $derived(org.root ? [`/${org.root.id}`] : []);

	let extra = $state<EmployeeView[]>([]);
	let cursor = $state<string | null>(null);
	let loadingMore = $state(false);

	const list = resource(async (signal) => {
		if (!session.can('ORG_MANAGE')) return [];
		const res = await identity.employees({ q: q || undefined, status, limit: 50 }, { signal });
		extra = [];
		cursor = res.nextCursor;
		return res.items;
	});
	const items = $derived([...(list.data ?? []), ...extra]);

	async function more() {
		if (!cursor) return;
		loadingMore = true;
		// The filters may change while this page loads: then the result belongs to the old list
		const base = list.data;
		try {
			const res = await identity.employees({ q: q || undefined, status, limit: 50, cursor });
			if (list.data !== base) return;
			extra = [...extra, ...res.items];
			cursor = res.nextCursor;
		} finally {
			loadingMore = false;
		}
	}

	// Detail sheet
	let selected = $state<EmployeeView | null>(null);
	let sheetOpen = $state(false);
	let moveTo = $state('');
	let moving = $state(false);
	const grants = resource((signal) =>
		selected ? identity.assignments({ employeeId: selected.id, limit: 50 }, { signal }).then((p) => p.items) : Promise.resolve([])
	);

	function open(e: EmployeeView) {
		selected = e;
		newPassword = '';
		passwordError = null;
		moveTo = e.homeNodeId ?? '';
		sheetOpen = true;
	}

	async function changeHome() {
		if (!selected || !moveTo || moveTo === selected.homeNodeId) return;
		moving = true;
		try {
			selected = await identity.changeHome(selected.id, { nodeId: moveTo });
			toast.success('Home team updated');
			list.reload();
		} catch (err) {
			toast.error(err);
		} finally {
			moving = false;
		}
	}

	let newPassword = $state('');
	let passwordError = $state<string | null>(null);
	let settingPassword = $state(false);

	async function setPassword(e: SubmitEvent) {
		e.preventDefault();
		if (!selected || settingPassword) return;
		if (newPassword.length < 10 || !/[A-Za-z]/.test(newPassword) || !/\d/.test(newPassword)) {
			passwordError = 'At least 10 characters, with a letter and a digit';
			return;
		}
		settingPassword = true;
		try {
			await identity.setPassword(selected.id, newPassword);
			newPassword = '';
			toast.success(`Password set for ${selected.displayName}`);
		} catch (err) {
			if (err instanceof ApiError) passwordError = err.fieldErrors.newPassword ?? err.message;
			else toast.error(err);
		} finally {
			settingPassword = false;
		}
	}

	async function offboard() {
		if (!selected) return;
		const ok = await confirm({
			title: `Offboard ${selected.displayName}?`,
			message: 'Their access ends now and their personal wellness data is erased across services.',
			confirmLabel: 'Offboard',
			danger: true
		});
		if (!ok) return;
		try {
			selected = await identity.offboard(selected.id);
			toast.success('Offboarded');
			list.reload();
		} catch (err) {
			toast.error(err);
		}
	}

	// Create
	let createOpen = $state(false);
	let saving = $state(false);
	let f = $state({ employeeNo: '', displayName: '', email: '', timezone: '', homeNodeId: '', projectRole: '' });
	let errors = $state<Record<string, string>>({});

	function openCreate() {
		f = { employeeNo: '', displayName: '', email: '', timezone: Intl.DateTimeFormat().resolvedOptions().timeZone, homeNodeId: '', projectRole: '' };
		errors = {};
		createOpen = true;
	}

	const zones: string[] = (() => {
		try {
			return Intl.supportedValuesOf('timeZone');
		} catch {
			return [];
		}
	})();

	/** Any IANA zone the browser knows (aliases such as Asia/Calcutta and UTC included). */
	function validZone(zone: string): boolean {
		try {
			new Intl.DateTimeFormat('en', { timeZone: zone });
			return true;
		} catch {
			return false;
		}
	}

	async function create(e: SubmitEvent) {
		e.preventDefault();
		if (saving) return;
		const errs: Record<string, string> = {};
		if (!f.displayName.trim()) errs.displayName = 'Required';
		if (!/^[A-Za-z0-9_-]{1,40}$/.test(f.employeeNo.trim())) errs.employeeNo = 'Letters, digits, - or _';
		if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(f.email.trim())) errs.email = 'Enter a valid email';
		if (f.timezone && !validZone(f.timezone)) errs.timezone = 'Unknown timezone';
		errors = errs;
		if (Object.keys(errs).length) return;
		saving = true;
		try {
			await identity.createEmployee({
				employeeNo: f.employeeNo.trim(),
				displayName: f.displayName.trim(),
				email: f.email.trim(),
				timezone: f.timezone || undefined,
				homeNodeId: f.homeNodeId || undefined,
				projectRole: f.projectRole || undefined
			});
			toast.success('Employee added');
			createOpen = false;
			list.reload();
		} catch (err) {
			if (err instanceof ApiError && Object.keys(err.fieldErrors).length) errors = err.fieldErrors;
			else toast.error(err);
		} finally {
			saving = false;
		}
	}

	// CSV import with status polling
	let importOpen = $state(false);
	let file = $state<File | null>(null);
	let job = $state<ImportJobView | null>(null);
	let uploading = $state(false);

	const MAX_IMPORT = 10 * 1024 * 1024;

	async function upload() {
		if (!file) return;
		if (file.size === 0) return toast.error('That file is empty');
		if (file.size > MAX_IMPORT) return toast.error('The file is larger than 10 MB');
		uploading = true;
		try {
			job = await identity.importEmployees(file);
			while (job && (job.status === 'PENDING' || job.status === 'RUNNING' || job.status === 'QUEUED')) {
				await new Promise((r) => setTimeout(r, 1500));
				job = await identity.importStatus(job.id);
			}
			list.reload();
		} catch (err) {
			toast.error(err);
		} finally {
			uploading = false;
		}
	}
</script>

<Guard permission="ORG_MANAGE">
	<div class="stack">
		<PageHeader title="People">
			{#snippet actions()}
				<Button onclick={() => ((job = null), (file = null), (importOpen = true))}><FileUp />Import CSV</Button>
				<Button variant="primary" onclick={openCreate}><Plus />Add person</Button>
			{/snippet}
		</PageHeader>

		<FilterBar>
			<SearchInput value={q} placeholder="Search name, email or number" onsearch={(v) => setParams({ q: v })} />
			{#snippet end()}
				<Segmented
					label="Status"
					value={status}
					onchange={(v) => setParams({ status: v === 'ACTIVE' ? null : v })}
					options={[
						{ value: 'ACTIVE', label: 'Active' },
						{ value: 'LEAVER', label: 'Offboarded' }
					]}
				/>
			{/snippet}
		</FilterBar>

		{#if list.error}
			<ErrorState error={list.error} onretry={list.reload} />
		{:else if list.loading}
			<Skeleton count={8} height="44px" />
		{:else if items.length === 0}
			<Card><EmptyState icon={Users} title={q ? 'No one matches' : 'No people yet'} /></Card>
		{:else}
			<div class="table-wrap">
				<table class="table">
					<thead>
						<tr><th>Name</th><th>Number</th><th>Home team</th><th>Timezone</th></tr>
					</thead>
					<tbody>
						{#each items as e (e.id)}
							<tr class="click" onclick={() => open(e)}>
								<td>
									<button class="person" onclick={(ev) => (ev.stopPropagation(), open(e))}>
										<Avatar name={e.displayName} size={28} />
										<span><strong>{e.displayName}</strong><span class="subtle">{e.email}</span></span>
									</button>
								</td>
								<td class="mono subtle">{e.employeeNo}</td>
								<td>{org.nameOfPath(e.homePath) || '—'}</td>
								<td class="subtle">{e.timezone}</td>
							</tr>
						{/each}
					</tbody>
				</table>
			</div>
			{#if cursor}<div class="more"><Button loading={loadingMore} onclick={more}>Load more</Button></div>{/if}
		{/if}
	</div>

	<Dialog bind:open={sheetOpen} side title={selected?.displayName ?? ''} description={selected?.email}>
		{#if selected}
			<div class="sheet">
				<dl>
					<dt>Number</dt><dd class="mono">{selected.employeeNo}</dd>
					<dt>Status</dt><dd><Pill tone={selected.status === 'ACTIVE' ? 'success' : 'neutral'} dot>{selected.status === 'ACTIVE' ? 'Active' : 'Offboarded'}</Pill></dd>
					<dt>Timezone</dt><dd>{selected.timezone}</dd>
					<dt>Home</dt><dd>{org.trail(selected.homePath).slice(1).join(' / ') || '—'}</dd>
				</dl>

				<section>
					<h3>Roles</h3>
					{#if grants.loading}
						<Skeleton count={2} />
					{:else if !grants.data?.length}
						<p class="subtle">Employee only</p>
					{:else}
						<div class="roles">
							{#each grants.data as g (g.id)}<Pill tone="accent">{ROLE_LABELS[g.role]} · {org.nameOfPath(g.scopePath)}</Pill>{/each}
						</div>
					{/if}
					<a class="link small" href="/admin/access?employee={selected.id}">Manage access</a>
				</section>

				{#if selected.status === 'ACTIVE'}
					<section>
						<h3>Move to another team</h3>
						<div class="move">
							<NodeSelect bind:value={moveTo} scopes={rootPaths} types={['PROJECT', 'ACCOUNT', 'BU']} />
							<Button loading={moving} disabled={!moveTo || moveTo === selected.homeNodeId} onclick={changeHome}>Move</Button>
						</div>
					</section>
					<section>
						<h3>Password</h3>
						<form class="move" onsubmit={setPassword} novalidate>
							<input class="input" type="password" autocomplete="new-password" placeholder="New password" aria-label="New password" bind:value={newPassword} aria-invalid={!!passwordError} oninput={() => (passwordError = null)} />
							<Button type="submit" loading={settingPassword}><KeyRound />Set</Button>
						</form>
						{#if passwordError}<p class="pw-error" role="alert">{passwordError}</p>{:else}<p class="subtle small">They sign in with their email and this password, and can change it in their profile.</p>{/if}
					</section>
					<section class="danger">
						<Button variant="ghost" onclick={offboard}><UserMinus />Offboard</Button>
					</section>
				{/if}
			</div>
		{/if}
	</Dialog>

	<Dialog bind:open={createOpen} title="Add person">
		<form id="emp-form" class="form" onsubmit={create} novalidate>
			<div class="form-row">
				<Field label="Full name" for="e-name" error={errors.displayName}><input id="e-name" class="input" bind:value={f.displayName} required /></Field>
				<Field label="Employee number" for="e-no" error={errors.employeeNo}><input id="e-no" class="input mono" bind:value={f.employeeNo} required /></Field>
			</div>
			<Field label="Work email" for="e-email" error={errors.email}><input id="e-email" class="input" type="email" bind:value={f.email} required /></Field>
			<Field label="Home team" for="e-home" optional error={errors.homeNodeId}>
				<NodeSelect id="e-home" bind:value={f.homeNodeId} scopes={rootPaths} types={['PROJECT', 'ACCOUNT', 'BU']} placeholder="Choose later" />
			</Field>
			<div class="form-row">
				<Field label="Project role" for="e-role" optional><input id="e-role" class="input" bind:value={f.projectRole} placeholder="DEVELOPER" /></Field>
				<Field label="Timezone" for="e-tz" error={errors.timezone}>
					<input id="e-tz" class="input" bind:value={f.timezone} list="tz-list" autocomplete="off" />
					<datalist id="tz-list">{#each zones as z (z)}<option value={z}></option>{/each}</datalist>
				</Field>
			</div>
		</form>
		{#snippet footer()}
			<Button variant="ghost" onclick={() => (createOpen = false)}>Cancel</Button>
			<Button variant="primary" type="submit" form="emp-form" loading={saving}>Add</Button>
		{/snippet}
	</Dialog>

	<Dialog bind:open={importOpen} title="Import from HR" description="CSV export from the HR system. Existing people are updated." size="sm">
		{#if job && !uploading}
			<div class="result">
				<Pill tone={job.failedRows ? 'warning' : 'success'} dot>{job.status}</Pill>
				<p class="num"><strong>{job.importedRows}</strong> of {job.totalRows} rows imported{job.failedRows ? `, ${job.failedRows} failed` : ''}</p>
				{#if job.errors && job.failedRows}<pre class="errs">{job.errors}</pre>{/if}
			</div>
		{:else}
			<label class="drop" class:has={!!file}>
				<FileUp size={22} />
				<span>{file ? file.name : 'Choose a .csv file'}</span>
				<input type="file" accept=".csv,text/csv" onchange={(e) => (file = e.currentTarget.files?.[0] ?? null)} />
			</label>
		{/if}
		{#snippet footer()}
			{#if job && !uploading}
				<Button variant="primary" onclick={() => (importOpen = false)}>Done</Button>
			{:else}
				<Button variant="ghost" onclick={() => (importOpen = false)}>Cancel</Button>
				<Button variant="primary" loading={uploading} disabled={!file} onclick={upload}>Import</Button>
			{/if}
		{/snippet}
	</Dialog>
</Guard>

<style>
	.click {
		cursor: pointer;
	}

	.person {
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
		border: 0;
		background: transparent;
		padding: 0;
		text-align: left;
	}

	.person > span {
		display: grid;
		line-height: 1.3;
	}

	.person strong {
		font-weight: 500;
	}

	.person .subtle {
		font-size: var(--tp-text-xs);
	}

	.more {
		display: flex;
		justify-content: center;
	}

	.sheet {
		display: grid;
		gap: var(--tp-space-6);
	}

	dl {
		display: grid;
		grid-template-columns: 96px 1fr;
		gap: 10px var(--tp-space-4);
		margin: 0;
		font-size: var(--tp-text-sm);
	}

	dt {
		color: var(--tp-text-3);
	}

	dd {
		margin: 0;
	}

	section {
		display: grid;
		gap: var(--tp-space-2);
	}

	h3 {
		font-size: var(--tp-text-sm);
	}

	.roles {
		display: flex;
		flex-wrap: wrap;
		gap: 6px;
	}

	.small {
		font-size: var(--tp-text-sm);
	}

	.move {
		display: flex;
		gap: var(--tp-space-2);
	}

	.pw-error {
		font-size: var(--tp-text-xs);
		color: var(--tp-danger);
	}

	.danger {
		padding-top: var(--tp-space-4);
		border-top: 1px solid var(--tp-border);
		--tp-text-2: var(--tp-danger);
	}

	.drop {
		display: grid;
		justify-items: center;
		gap: 8px;
		padding: var(--tp-space-8);
		border: 1.5px dashed var(--tp-border-strong);
		border-radius: var(--tp-radius-lg);
		color: var(--tp-text-2);
		cursor: pointer;
		text-align: center;
	}

	.drop:hover,
	.drop.has {
		border-color: var(--tp-accent);
		color: var(--tp-accent-ink);
	}

	.drop input {
		position: absolute;
		opacity: 0;
		pointer-events: none;
		width: 1px;
	}

	.result {
		display: grid;
		gap: var(--tp-space-3);
		justify-items: start;
	}

	.errs {
		max-height: 160px;
		overflow: auto;
		width: 100%;
		padding: var(--tp-space-3);
		border-radius: var(--tp-radius-md);
		background: var(--tp-surface-2);
		font-size: var(--tp-text-xs);
		white-space: pre-wrap;
	}
</style>

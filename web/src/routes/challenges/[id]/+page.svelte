<script lang="ts">
	import { Ban, CalendarRange, EyeOff, Gauge, LogOut, Pencil, Send, Settings2, Target, Trophy, Users } from '@lucide/svelte';
	import { page } from '$app/state';
	import { ApiError } from '#lib/api/client.ts';
	import { challenges } from '#lib/api/endpoints.ts';
	import type { MyChallengeProgress } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { METRIC_LABEL, METRIC_SCORE, STATUS_LABEL, STATUS_TONE } from '#lib/challenge.ts';
	import { activityLog } from '#lib/stores/activity.svelte.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { confirm } from '#lib/stores/confirm.svelte.ts';
	import { NODE_LABELS, org } from '#lib/stores/org.svelte.ts';
	import { toast } from '#lib/stores/toast.svelte.ts';
	import { dateRange, daysBetween, num, numFull, todayIn } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import ChallengeForm from '#lib/components/ChallengeForm.svelte';
	import TypeTag from '#lib/components/TypeTag.svelte';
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
	import Switch from '#lib/components/ui/Switch.svelte';
	import LeaderboardTable, { type LeaderRow } from '#lib/components/widgets/LeaderboardTable.svelte';
	import ProgressRing from '#lib/components/widgets/ProgressRing.svelte';

	const id = $derived(page.params.id ?? '');
	const today = $derived(todayIn(session.profile?.timezone));

	let board = $state<'team' | 'individual'>('team');
	let editing = $state(false);
	let joinOpen = $state(false);
	let joinMode = $state<'join' | 'edit'>('join');
	let alias = $state('');
	let optIn = $state(false);
	let busy = $state(false);
	let aliasError = $state<string | null>(null);

	const challenge = resource((signal) => challenges.get(id, { signal }));
	const mine = resource(async (signal) => {
		void activityLog.version;
		try {
			return await challenges.myProgress(id, { signal });
		} catch (err) {
			if (err instanceof ApiError && err.status === 404) return null as MyChallengeProgress | null;
			throw err;
		}
	}, { keepPrevious: true });
	const leaderboard = resource((signal) => {
		void activityLog.version;
		return challenges.leaderboard(id, board, { signal, limit: 50 });
	}, { keepPrevious: true });

	const c = $derived(challenge.data);
	const joined = $derived(!!mine.data);
	const scopePath = $derived(c ? org.byId.get(c.scopeNodeId)?.path : undefined);
	const canManage = $derived(session.canAt('CHALLENGE_MANAGE', scopePath));
	// Close-out runs on an hourly tick: between the last day and that tick a challenge is still ACTIVE but over
	const over = $derived(!!c && daysBetween(today, c.endDate) < 0);
	const joinable = $derived((c?.status === 'PUBLISHED' || c?.status === 'ACTIVE') && !over);
	/** Teams are the user's ancestor at the challenge's team level: home must sit at or below it, inside the scope. */
	const LEVEL_DEPTH = { ORG: 1, BU: 2, ACCOUNT: 3, PROJECT: 4 } as const;
	const eligible = $derived.by(() => {
		const home = session.profile?.homePath;
		if (!c || !home || !scopePath) return false;
		const depth = home.split('/').filter(Boolean).length;
		return depth >= LEVEL_DEPTH[c.teamLevel] && (home === scopePath || home.startsWith(scopePath + '/'));
	});

	const rows = $derived.by<LeaderRow[]>(() => {
		const lb = leaderboard.data;
		if (!lb) return [];
		if (lb.type === 'team')
			return (lb.team?.standings ?? []).map((s) => ({
				id: s.teamNodeId,
				name: org.name(s.teamNodeId),
				rank: s.rank,
				score: s.score,
				participation: s.participationRate,
				hidden: !s.enoughParticipants,
				mine: s.teamNodeId === (lb.team?.myTeamNodeId ?? mine.data?.teamNodeId)
			}));
		return (lb.individuals ?? []).map((e, i) => ({
			id: `${i}-${e.alias}`,
			name: e.alias,
			rank: i + 1,
			score: e.points
		}));
	});

	const daysLeft = $derived(c ? daysBetween(today, c.endDate) : 0);
	const elapsedPct = $derived.by(() => {
		if (!c) return 0;
		const total = Math.max(1, daysBetween(c.startDate, c.endDate) + 1);
		return Math.max(0, Math.min(100, ((daysBetween(c.startDate, today) + 1) / total) * 100));
	});

	function openJoin(mode: 'join' | 'edit') {
		joinMode = mode;
		if (mode === 'join') {
			alias = '';
			optIn = false;
		}
		joinOpen = true;
	}

	async function saveEnrollment(e: SubmitEvent) {
		e.preventDefault();
		if (busy) return;
		aliasError = null;
		if (optIn && !alias.trim()) return (aliasError = 'Choose an alias to appear on the board');
		busy = true;
		const body = { alias: optIn ? alias.trim() : null, leaderboardOptIn: optIn };
		try {
			if (joinMode === 'join') {
				await challenges.join(id, body);
				toast.success('You’re in. Good luck!');
			} else {
				await challenges.updateEnrollment(id, body);
				toast.success('Visibility updated');
			}
			joinOpen = false;
			refreshSoon();
		} catch (err) {
			if (err instanceof ApiError && (err.fieldErrors.alias || (err.status === 409 && /alias/i.test(err.message))))
				aliasError = err.fieldErrors.alias ?? err.message;
			else toast.error(err);
		} finally {
			busy = false;
		}
	}

	/** Enrollment changes reach the leaderboard through the challenge-progress Lambda: refresh now and again. */
	function refreshSoon() {
		mine.reload();
		leaderboard.reload();
		for (const ms of [2000, 5000]) setTimeout(() => leaderboard.reload(), ms);
	}

	async function leave() {
		const ok = await confirm({ title: 'Leave this challenge?', message: 'Your points stop counting for your team.', confirmLabel: 'Leave', danger: true });
		if (!ok) return;
		try {
			await challenges.leave(id);
			toast.info('You left the challenge');
			refreshSoon();
		} catch (err) {
			toast.error(err);
		}
	}

	async function lifecycle(action: 'publish' | 'cancel') {
		if (action === 'cancel') {
			const ok = await confirm({ title: 'Cancel this challenge?', message: 'Participants are notified. This can’t be undone.', confirmLabel: 'Cancel challenge', danger: true });
			if (!ok) return;
		}
		try {
			challenge.set(action === 'publish' ? await challenges.publish(id) : await challenges.cancel(id));
			toast.success(action === 'publish' ? 'Published — your teams can join now' : 'Challenge cancelled');
		} catch (err) {
			toast.error(err);
		}
	}
</script>

{#if challenge.error}
	<PageHeader title="Challenge" back={{ href: '/challenges', label: 'Challenges' }} />
	<ErrorState error={challenge.error} onretry={challenge.reload} />
{:else if !c}
	<div class="stack">
		<Skeleton width="320px" height="32px" />
		<Skeleton height="160px" radius="14px" />
		<Skeleton height="320px" radius="14px" />
	</div>
{:else if editing}
	<div class="stack">
		<PageHeader title="Edit challenge" back={{ href: `/challenges/${c.id}`, label: c.name }} />
		<ChallengeForm
			challenge={c}
			submitLabel="Save changes"
			oncancel={() => (editing = false)}
			onsubmit={async (body) => {
				challenge.set(await challenges.update(c.id, c.version, body));
				toast.success('Challenge updated');
				editing = false;
			}}
		/>
	</div>
{:else}
	<div class="stack">
		<PageHeader title={c.name} back={{ href: '/challenges', label: 'Challenges' }}>
			{#snippet meta()}<Pill tone={STATUS_TONE[c.status]} dot={c.status === 'ACTIVE'}>{STATUS_LABEL[c.status]}</Pill>{/snippet}
			{#snippet actions()}
				{#if canManage}
					{#if c.status === 'DRAFT'}
						<!-- the API only lets drafts change: a published challenge is a promise to participants -->
						<Button variant="ghost" onclick={() => (editing = true)}><Pencil />Edit</Button>
					{/if}
					{#if c.status === 'DRAFT' || c.status === 'PUBLISHED' || c.status === 'ACTIVE'}
						<Button variant="ghost" onclick={() => lifecycle('cancel')}><Ban />Cancel</Button>
					{/if}
					{#if c.status === 'DRAFT'}
						<Button variant="primary" onclick={() => lifecycle('publish')}><Send />Publish</Button>
					{/if}
				{/if}
				{#if joinable && !joined && !mine.loading}
					{#if eligible}
						<Button variant="primary" onclick={() => openJoin('join')}>Join challenge</Button>
					{:else}
						<span class="not-eligible">Open to members of {NODE_LABELS[c.teamLevel].toLowerCase()} teams</span>
					{/if}
				{/if}
			{/snippet}
		</PageHeader>

		{#if c.description}<p class="desc">{c.description}</p>{/if}

		<div class="facts">
			<div><CalendarRange size={15} /><span>{dateRange(c.startDate, c.endDate)}</span></div>
			<div><Users size={15} /><span>{NODE_LABELS[c.teamLevel]} teams in {org.name(c.scopeNodeId)}</span></div>
			<div><Gauge size={15} /><span>{METRIC_LABEL[c.metric]}{c.dailyCap ? ` · cap ${num(c.dailyCap)}/day` : ''}</span></div>
			{#if c.goalValue}<div><Target size={15} /><span>Goal {numFull(c.goalValue)} per person</span></div>{/if}
			<div class="types">{#each c.activityTypes as t (t)}<TypeTag code={t} />{/each}</div>
		</div>

		{#if joined && mine.data}
			<Card>
				<div class="mine">
					{#if mine.data.progressPercent !== null}
						<ProgressRing value={mine.data.progressPercent} size={84} label="Your progress">
							<span class="num pct">{Math.round(mine.data.progressPercent)}%</span>
						</ProgressRing>
					{:else}
						<div class="trophy"><Trophy size={26} /></div>
					{/if}
					<div class="mine-txt">
						<span class="subtle">Your contribution</span>
						<strong class="num">{num(mine.data.points)} <span>points</span></strong>
						<span class="muted">For {org.name(mine.data.teamNodeId)}</span>
					</div>
					{#if c.status === 'ACTIVE' && !over}
						<div class="left">
							<span class="num">{Math.max(0, daysLeft)}</span>
							<span class="subtle">days left</span>
							<div class="bar"><i style:width="{elapsedPct}%"></i></div>
						</div>
					{/if}
					<div class="mine-actions">
						<Button variant="ghost" size="sm" onclick={() => openJoin('edit')}><Settings2 />Visibility</Button>
						{#if c.status !== 'COMPLETED' && c.status !== 'CANCELLED' && !over}
							<Button variant="ghost" size="sm" onclick={leave}><LogOut />Leave</Button>
						{/if}
					</div>
				</div>
			</Card>
		{/if}

		<Card title="Leaderboard">
			{#snippet actions()}
				<Segmented
					size="sm"
					label="Leaderboard"
					bind:value={board}
					options={[
						{ value: 'team', label: 'Teams' },
						{ value: 'individual', label: 'People' }
					]}
				/>
			{/snippet}
			{#if leaderboard.error}
				<ErrorState compact error={leaderboard.error} onretry={leaderboard.reload} />
			{:else if leaderboard.loading && !leaderboard.data}
				<Skeleton count={5} height="36px" />
			{:else if rows.length === 0}
				<EmptyState
					compact
					icon={board === 'team' ? Trophy : EyeOff}
					title={board === 'team' ? 'No standings yet' : 'No one has opted in yet'}
					message={board === 'individual' ? 'Only people who choose to appear are listed, under their alias.' : undefined}
				/>
			{:else}
				<LeaderboardTable
					{rows}
					nameLabel={board === 'team' ? 'Team' : 'Alias'}
					scoreLabel={board === 'team' ? METRIC_SCORE[c.metric] : 'Points'}
					showParticipation={board === 'team'}
				/>
				{#if board === 'team'}
					<p class="note subtle"><EyeOff size={12} /> Teams under {c.minTeamSize} participants show no score.</p>
				{/if}
			{/if}
		</Card>
	</div>

	<Dialog bind:open={joinOpen} title={joinMode === 'join' ? 'Join challenge' : 'Leaderboard visibility'} size="sm">
		<form id="join-form" class="form" onsubmit={saveEnrollment}>
			<Switch bind:checked={optIn} label="Show me on the people leaderboard" hint="Off by default. Your team score counts either way." />
			{#if optIn}
				<Field label="Alias" for="j-alias" hint="Shown instead of your name." error={aliasError}>
					<input id="j-alias" class="input" bind:value={alias} maxlength="40" placeholder="Speedy Sloth" aria-invalid={!!aliasError} oninput={() => (aliasError = null)} />
				</Field>
			{/if}
		</form>
		{#snippet footer()}
			<Button variant="ghost" onclick={() => (joinOpen = false)}>Cancel</Button>
			<Button variant="primary" type="submit" form="join-form" loading={busy}>{joinMode === 'join' ? 'Join' : 'Save'}</Button>
		{/snippet}
	</Dialog>
{/if}

<style>
	.not-eligible {
		align-self: center;
		font-size: var(--tp-text-sm);
		color: var(--tp-text-3);
	}

	.desc {
		max-width: 72ch;
		color: var(--tp-text-2);
		margin-top: calc(var(--tp-space-3) * -1);
	}

	.facts {
		display: flex;
		flex-wrap: wrap;
		gap: var(--tp-space-3) var(--tp-space-6);
		font-size: var(--tp-text-sm);
		color: var(--tp-text-2);
	}

	.facts > div {
		display: inline-flex;
		align-items: center;
		gap: 8px;
	}

	.facts :global(svg) {
		color: var(--tp-text-3);
	}

	.types {
		gap: var(--tp-space-3) !important;
	}

	.mine {
		display: flex;
		align-items: center;
		flex-wrap: wrap;
		gap: var(--tp-space-6);
	}

	.pct {
		font-size: 17px;
	}

	.trophy {
		display: grid;
		place-items: center;
		width: 64px;
		height: 64px;
		border-radius: 50%;
		background: var(--tp-warning-soft);
		color: var(--tp-warning);
	}

	.mine-txt {
		display: grid;
		gap: 2px;
	}

	.mine-txt strong {
		font-size: var(--tp-text-2xl);
		font-weight: 650;
		letter-spacing: -0.02em;
	}

	.mine-txt strong span {
		font-size: var(--tp-text-md);
		font-weight: 500;
		color: var(--tp-text-3);
		letter-spacing: 0;
	}

	.mine-txt .subtle,
	.mine-txt .muted {
		font-size: var(--tp-text-sm);
	}

	.left {
		display: grid;
		gap: 2px;
		min-width: 140px;
		padding-left: var(--tp-space-6);
		border-left: 1px solid var(--tp-border);
	}

	.left .num {
		font-size: var(--tp-text-2xl);
		font-weight: 650;
	}

	.left .subtle {
		font-size: var(--tp-text-sm);
	}

	.bar {
		height: 4px;
		margin-top: 6px;
		border-radius: 2px;
		background: var(--tp-surface-3);
		overflow: hidden;
	}

	.bar i {
		display: block;
		height: 100%;
		background: var(--tp-success);
	}

	.mine-actions {
		display: flex;
		gap: var(--tp-space-2);
		margin-left: auto;
	}

	.note {
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: var(--tp-text-xs);
	}
</style>

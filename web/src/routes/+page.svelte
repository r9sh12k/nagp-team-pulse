<script lang="ts">
	import { ArrowRight, Award, Flame, Plus, Target, Trophy, Users } from '@lucide/svelte';
	import { ApiError } from '#lib/api/client.ts';
	import { challenges, habits, insights, tracking } from '#lib/api/endpoints.ts';
	import type { MyChallengeProgress, TeamGoalProgress } from '#lib/api/types.ts';
	import { session } from '#lib/auth/session.svelte.ts';
	import { activityLog } from '#lib/stores/activity.svelte.ts';
	import { catalog } from '#lib/stores/catalog.svelte.ts';
	import { org } from '#lib/stores/org.svelte.ts';
	import { date, daysBetween, greeting, num, pct, todayIn } from '#lib/utils/format.ts';
	import { resource } from '#lib/utils/resource.svelte.ts';
	import Button from '#lib/components/ui/Button.svelte';
	import Card from '#lib/components/ui/Card.svelte';
	import EmptyState from '#lib/components/ui/EmptyState.svelte';
	import ErrorState from '#lib/components/ui/ErrorState.svelte';
	import Skeleton from '#lib/components/ui/Skeleton.svelte';
	import ProgressCard from '#lib/components/widgets/ProgressCard.svelte';
	import ProgressRing from '#lib/components/widgets/ProgressRing.svelte';

	const today = $derived(todayIn(session.profile?.timezone));

	const progress = resource((signal) => {
		void activityLog.version;
		return tracking.progress(today, { signal });
	}, { keepPrevious: true });
	const streaks = resource((signal) => {
		void activityLog.version;
		return tracking.streaks({ signal });
	}, { keepPrevious: true });
	const myHabits = resource((signal) => habits.list({ status: ['ACTIVE'], limit: 100 }, { signal }));
	const badges = resource((signal) => challenges.myBadges({ signal }));

	/** Active challenges I'm enrolled in: /progress/me answers 404 when not enrolled. */
	const myChallenges = resource(async (signal) => {
		void activityLog.version;
		const page = await challenges.list({ view: 'eligible', status: ['ACTIVE'], limit: 12 }, { signal });
		const rows = await Promise.all(
			page.items.map(async (c) => {
				try {
					return { challenge: c, mine: await challenges.myProgress(c.id, { signal }) };
				} catch (err) {
					if (err instanceof ApiError && err.status === 404) return { challenge: c, mine: null as MyChallengeProgress | null };
					throw err;
				}
			})
		);
		return { joined: rows.filter((r) => r.mine), open: rows.filter((r) => !r.mine).length };
	}, { keepPrevious: true });

	const teamGoals = resource(async (signal) => {
		const page = await habits.teamGoals({ status: ['ACTIVE'], limit: 20 }, { signal });
		const joined = page.items.filter((g) => g.joined).slice(0, 4);
		const progressById = new Map<string, TeamGoalProgress | null>();
		await Promise.all(
			joined.map(async (g) => {
				progressById.set(g.id, await insights.teamGoal(g.id, undefined, { signal }).catch(() => null));
			})
		);
		return { joined, available: page.items.length - joined.length, progressById };
	});

	/** Calendar days in the employee's timezone (endDate is a local date, not an instant). */
	function endsIn(endDate: string): string {
		const left = daysBetween(today, endDate);
		return left < 0 ? 'Ended' : left === 0 ? 'Ends today' : left === 1 ? 'Ends tomorrow' : `${left} days left`;
	}

	const habitById = $derived(new Map((myHabits.data?.items ?? []).map((h) => [h.id, h])));
	const streakByHabit = $derived(new Map((streaks.data ?? []).map((s) => [s.habitId, s])));
	// event-tracking's habit projection catches up asynchronously: only show habits habit-service calls active
	const rows = $derived(
		(progress.data ?? []).filter((r) => !myHabits.data || habitById.has(r.habitId))
	);
	const metCount = $derived(rows.filter((r) => r.met).length);
	const overall = $derived(
		rows.length ? rows.reduce((sum, r) => sum + Math.min(100, r.percent), 0) / rows.length : 0
	);
	const bestStreak = $derived(Math.max(0, ...(streaks.data ?? []).map((s) => s.current)));
	const recentBadge = $derived(
		[...(badges.data ?? [])].sort((a, b) => b.awardedAt.localeCompare(a.awardedAt))[0]
	);
</script>

<svelte:head><title>Today · TeamPulse</title></svelte:head>

<div class="stack">
	<header class="hello">
		<div>
			<p class="subtle">{date(today, true)}</p>
			<h1>{greeting()}, {session.firstName}</h1>
		</div>
	</header>

	<section class="hero">
		<div class="hero-ring">
			{#if progress.loading}
				<Skeleton width="132px" height="132px" radius="50%" />
			{:else}
				<ProgressRing value={overall} size={132} thickness={12} label="Today’s progress">
					<span class="big num">{Math.round(overall)}<small>%</small></span>
				</ProgressRing>
			{/if}
			<div class="hero-text">
				<h2>Today</h2>
				<p class="muted">
					{#if rows.length === 0}
						No habits yet
					{:else if metCount === rows.length}
						Every habit done. Nice work.
					{:else}
						{metCount} of {rows.length} habits done
					{/if}
				</p>
				<Button variant="primary" onclick={() => activityLog.show()}><Plus />Log activity</Button>
			</div>
		</div>
		<div class="hero-stats">
			<div class="hs">
				<span class="hs-icon warm"><Flame size={16} /></span>
				<div>
					<strong class="num">{streaks.loading ? '–' : bestStreak}</strong>
					<span>Best streak</span>
				</div>
			</div>
			<div class="hs">
				<span class="hs-icon"><Trophy size={16} /></span>
				<div>
					<strong class="num">{myChallenges.data?.joined.length ?? '–'}</strong>
					<span>Active challenges</span>
				</div>
			</div>
			<div class="hs">
				<span class="hs-icon"><Award size={16} /></span>
				<div>
					<strong class="num">{badges.data?.length ?? '–'}</strong>
					<span>{recentBadge ? `Latest: ${recentBadge.name}` : 'Badges'}</span>
				</div>
			</div>
		</div>
	</section>

	<section class="stack tight">
		<div class="row">
			<h2 class="section-title">Your habits</h2>
			<div class="spacer"></div>
			<Button variant="ghost" size="sm" href="/habits">All habits<ArrowRight /></Button>
		</div>
		{#if progress.error}
			<ErrorState error={progress.error} onretry={progress.reload} />
		{:else if progress.loading}
			<div class="grid grid-3">
				{#each { length: 3 }, i (i)}<Skeleton height="96px" radius="14px" />{/each}
			</div>
		{:else if rows.length === 0}
			<Card>
				<EmptyState icon={Target} title="Start with one small habit" message="A daily walk, water, or ten minutes of quiet.">
					<Button variant="primary" href="/habits?new=1"><Plus />New habit</Button>
				</EmptyState>
			</Card>
		{:else}
			<div class="grid grid-3">
				{#each rows as r (r.habitId)}
					{@const habit = habitById.get(r.habitId)}
					<ProgressCard
						title={habit?.name ?? catalog.name(r.activityType)}
						period={r.period === 'WEEKLY' ? 'This week' : 'Today'}
						total={r.total}
						target={r.target}
						percent={r.percent}
						unit={r.unit}
						met={r.met}
						color={catalog.color(r.activityType)}
						streak={streakByHabit.get(r.habitId)?.current}
						href="/habits/{r.habitId}"
					/>
				{/each}
			</div>
		{/if}
	</section>

	<div class="grid grid-2">
		<Card title="Challenges">
			{#snippet actions()}<Button variant="ghost" size="sm" href="/challenges">Browse<ArrowRight /></Button>{/snippet}
			{#if myChallenges.error}
				<ErrorState compact error={myChallenges.error} onretry={myChallenges.reload} />
			{:else if myChallenges.loading}
				<Skeleton count={3} height="40px" />
			{:else if !myChallenges.data?.joined.length}
				<EmptyState
					compact
					icon={Trophy}
					title="No active challenges"
					message={myChallenges.data?.open ? `${myChallenges.data.open} open to join` : undefined}
				>
					<Button size="sm" href="/challenges">Find a challenge</Button>
				</EmptyState>
			{:else}
				<ul class="list">
					{#each myChallenges.data.joined as { challenge, mine } (challenge.id)}
						<li>
							<a href="/challenges/{challenge.id}" class="item">
								<div class="item-main">
									<strong>{challenge.name}</strong>
									<span class="subtle">{endsIn(challenge.endDate)}</span>
								</div>
								<div class="item-end">
									{#if mine?.progressPercent !== null && mine?.progressPercent !== undefined}
										<div class="mini"><i style:width="{Math.min(100, mine.progressPercent)}%"></i></div>
										<span class="num">{pct(mine.progressPercent)}</span>
									{:else}
										<span class="num">{num(mine?.points)} pts</span>
									{/if}
								</div>
							</a>
						</li>
					{/each}
				</ul>
			{/if}
		</Card>

		<Card title="Team goals">
			{#snippet actions()}<Button variant="ghost" size="sm" href="/team">All<ArrowRight /></Button>{/snippet}
			{#if teamGoals.error}
				<ErrorState compact error={teamGoals.error} onretry={teamGoals.reload} />
			{:else if teamGoals.loading}
				<Skeleton count={3} height="40px" />
			{:else if !teamGoals.data?.joined.length}
				<EmptyState
					compact
					icon={Users}
					title="Not part of a team goal yet"
					message={teamGoals.data?.available ? `${teamGoals.data.available} available for your team` : undefined}
				>
					<Button size="sm" href="/team">See team goals</Button>
				</EmptyState>
			{:else}
				<ul class="list">
					{#each teamGoals.data.joined as g (g.id)}
						{@const p = teamGoals.data.progressById.get(g.id)}
						<li>
							<a href="/team#{g.id}" class="item">
								<div class="item-main">
									<strong>{g.name}</strong>
									<span class="subtle">{org.name(g.nodeId)}</span>
								</div>
								<div class="item-end">
									{#if !p || p.value.suppressed || p.percent === null}
										<span class="subtle">Building up</span>
									{:else}
										<div class="mini"><i style:width="{Math.min(100, p.percent)}%" style:background={catalog.color(g.activityType)}></i></div>
										<span class="num">{pct(p.percent)}</span>
									{/if}
								</div>
							</a>
						</li>
					{/each}
				</ul>
			{/if}
		</Card>
	</div>
</div>

<style>
	.hello h1 {
		font-size: var(--tp-text-3xl);
		letter-spacing: -0.03em;
	}

	.hero {
		display: grid;
		grid-template-columns: 1.3fr 1fr;
		gap: var(--tp-space-6);
		padding: var(--tp-space-6);
		border-radius: var(--tp-radius-xl);
		background:
			radial-gradient(120% 140% at 0% 0%, var(--tp-accent-soft) 0%, transparent 60%),
			var(--tp-surface);
		border: 1px solid var(--tp-border);
		box-shadow: var(--tp-shadow-sm);
	}

	.hero-ring {
		display: flex;
		align-items: center;
		gap: var(--tp-space-6);
	}

	.big {
		font-size: 34px;
		font-weight: 650;
		letter-spacing: -0.04em;
	}

	.big small {
		font-size: 16px;
		font-weight: 500;
		color: var(--tp-text-3);
		margin-left: 1px;
	}

	.hero-text {
		display: grid;
		gap: var(--tp-space-2);
		justify-items: start;
	}

	.hero-text h2 {
		font-size: var(--tp-text-xl);
	}

	.hero-text p {
		margin-bottom: var(--tp-space-2);
	}

	.hero-stats {
		display: grid;
		align-content: center;
		gap: var(--tp-space-3);
		padding-left: var(--tp-space-6);
		border-left: 1px solid var(--tp-border);
	}

	.hs {
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
	}

	.hs div {
		display: grid;
		line-height: 1.25;
	}

	.hs strong {
		font-size: var(--tp-text-xl);
		font-weight: 600;
	}

	.hs span:not(.hs-icon) {
		font-size: var(--tp-text-sm);
		color: var(--tp-text-2);
	}

	.hs-icon {
		display: grid;
		place-items: center;
		width: 36px;
		height: 36px;
		border-radius: var(--tp-radius-md);
		background: var(--tp-surface-2);
		color: var(--tp-text-2);
	}

	.hs-icon.warm {
		background: var(--tp-warning-soft);
		color: var(--tp-warning);
	}

	.tight {
		gap: var(--tp-space-3);
	}

	.list {
		list-style: none;
		margin: calc(var(--tp-space-2) * -1) calc(var(--tp-space-3) * -1);
		padding: 0;
	}

	.item {
		display: flex;
		align-items: center;
		gap: var(--tp-space-4);
		padding: var(--tp-space-3);
		border-radius: var(--tp-radius-md);
	}

	.item:hover {
		background: var(--tp-surface-2);
	}

	.item-main {
		flex: 1;
		min-width: 0;
		display: grid;
		line-height: 1.35;
	}

	.item-main strong {
		font-weight: 500;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.item-main span {
		font-size: var(--tp-text-xs);
	}

	.item-end {
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
		font-size: var(--tp-text-sm);
		font-weight: 600;
	}

	.mini {
		width: 88px;
		height: 6px;
		border-radius: 3px;
		background: var(--tp-surface-3);
		overflow: hidden;
	}

	.mini i {
		display: block;
		height: 100%;
		border-radius: 3px;
		background: var(--tp-accent);
	}

	@media (max-width: 860px) {
		.hero {
			grid-template-columns: 1fr;
		}

		.hero-stats {
			padding-left: 0;
			border-left: 0;
			padding-top: var(--tp-space-4);
			border-top: 1px solid var(--tp-border);
			grid-template-columns: repeat(3, 1fr);
		}

		.hs {
			flex-direction: column;
			align-items: flex-start;
		}
	}
</style>

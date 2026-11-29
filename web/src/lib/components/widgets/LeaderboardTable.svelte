<script lang="ts" module>
	export interface LeaderRow {
		id: string;
		name: string;
		rank: number | null;
		score: number | null;
		/** 0..1 share of the team taking part (team boards). */
		participation?: number | null;
		/** k-anonymity: too few participants to show a score. */
		hidden?: boolean;
		mine?: boolean;
	}
</script>

<script lang="ts">
	import { EyeOff } from '@lucide/svelte';
	import { num } from '#lib/utils/format.ts';

	interface Props {
		rows: LeaderRow[];
		/** Column title for the score, e.g. "Points" or "Steps per person". */
		scoreLabel?: string;
		nameLabel?: string;
		showParticipation?: boolean;
		emptyMessage?: string;
	}

	let {
		rows,
		scoreLabel = 'Points',
		nameLabel = 'Team',
		showParticipation = false,
		emptyMessage = 'No standings yet'
	}: Props = $props();

	const best = $derived(Math.max(1, ...rows.map((r) => (r.hidden ? 0 : (r.score ?? 0)))));
	const medal = (rank: number | null) =>
		rank === 1 ? 'gold' : rank === 2 ? 'silver' : rank === 3 ? 'bronze' : null;
</script>

{#if rows.length === 0}
	<p class="empty">{emptyMessage}</p>
{:else}
	<table class="lb">
		<thead>
			<tr>
				<th class="rank" scope="col" aria-label="Rank">#</th>
				<th scope="col">{nameLabel}</th>
				{#if showParticipation}<th scope="col" class="part">Taking part</th>{/if}
				<th scope="col" class="score">{scoreLabel}</th>
			</tr>
		</thead>
		<tbody>
			{#each rows as row (row.id)}
				{@const m = medal(row.rank)}
				<tr class:mine={row.mine}>
					<td class="rank">
						{#if row.hidden || row.rank === null}
							<span class="r none">–</span>
						{:else if m}
							<span class="r medal {m}">{row.rank}</span>
						{:else}
							<span class="r num">{row.rank}</span>
						{/if}
					</td>
					<td class="name">
						<span>{row.name}</span>
						{#if row.mine}<span class="you">You</span>{/if}
					</td>
					{#if showParticipation}
						<td class="part">
							{#if row.hidden || row.participation === null || row.participation === undefined}
								<span class="dash">—</span>
							{:else}
								<div class="partcell">
									<div class="meter" aria-label="{Math.round(row.participation * 100)}% taking part">
										<i style:width="{Math.round(Math.min(1, row.participation) * 100)}%"></i>
									</div>
									<span class="num pv">{Math.round(row.participation * 100)}%</span>
								</div>
							{/if}
						</td>
					{/if}
					<td class="score">
						{#if row.hidden}
							<span class="hidden" title="Fewer than 5 participants"><EyeOff size={13} /> Too few</span>
						{:else}
							<div class="scorecell">
								<div class="bar"><i style:width="{((row.score ?? 0) / best) * 100}%"></i></div>
								<span class="num">{num(row.score)}</span>
							</div>
						{/if}
					</td>
				</tr>
			{/each}
		</tbody>
	</table>
{/if}

<style>
	.lb {
		width: 100%;
		border-collapse: separate;
		border-spacing: 0;
	}

	th {
		text-align: left;
		font-size: var(--tp-text-xs);
		font-weight: 500;
		text-transform: uppercase;
		letter-spacing: 0.04em;
		color: var(--tp-text-3);
		padding: 0 var(--tp-space-3) var(--tp-space-2);
	}

	td {
		padding: 10px var(--tp-space-3);
		border-top: 1px solid var(--tp-border);
	}

	tr.mine td {
		background: var(--tp-accent-soft);
	}

	tr.mine td:first-child {
		border-radius: var(--tp-radius-md) 0 0 var(--tp-radius-md);
	}

	tr.mine td:last-child {
		border-radius: 0 var(--tp-radius-md) var(--tp-radius-md) 0;
	}

	tr.mine td,
	tr.mine + tr td {
		border-top-color: transparent;
	}

	.rank {
		width: 48px;
	}

	.r {
		display: inline-grid;
		place-items: center;
		width: 26px;
		height: 26px;
		border-radius: 50%;
		font-size: var(--tp-text-sm);
		font-weight: 600;
		color: var(--tp-text-2);
	}

	.medal {
		color: #fff;
	}

	.gold {
		background: var(--tp-gold);
	}

	.silver {
		background: var(--tp-silver);
	}

	.bronze {
		background: var(--tp-bronze);
	}

	.none {
		color: var(--tp-text-3);
	}

	.name {
		font-weight: 500;
	}

	.name span:first-child {
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.you {
		margin-left: 8px;
		padding: 1px 6px;
		border-radius: var(--tp-radius-full);
		background: var(--tp-accent);
		color: var(--tp-accent-fg);
		font-size: 10px;
		font-weight: 600;
		text-transform: uppercase;
		letter-spacing: 0.04em;
	}

	.part {
		width: 170px;
	}

	.partcell {
		display: flex;
		align-items: center;
		gap: 8px;
	}

	.pv,
	.dash {
		color: var(--tp-text-3);
		font-size: var(--tp-text-sm);
	}

	.meter {
		flex: 1;
		height: 6px;
		border-radius: 3px;
		background: var(--tp-surface-3);
		overflow: hidden;
	}

	.meter i {
		display: block;
		height: 100%;
		background: var(--tp-text-3);
		border-radius: 3px;
	}

	.score {
		text-align: right;
		width: 40%;
	}

	.scorecell {
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
		justify-content: flex-end;
	}

	.scorecell .num {
		min-width: 56px;
		font-weight: 600;
	}

	.bar {
		flex: 1;
		max-width: 220px;
		height: 8px;
		display: flex;
		justify-content: flex-end;
	}

	.bar i {
		display: block;
		height: 100%;
		border-radius: 4px;
		background: var(--tp-accent);
		opacity: 0.85;
		transition: width var(--tp-duration-slow) var(--tp-ease);
	}

	.hidden {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		color: var(--tp-text-3);
		font-size: var(--tp-text-sm);
	}

	.empty {
		padding: var(--tp-space-6);
		text-align: center;
		color: var(--tp-text-3);
	}

	@media (max-width: 640px) {
		.bar,
		.part {
			display: none;
		}
	}
</style>

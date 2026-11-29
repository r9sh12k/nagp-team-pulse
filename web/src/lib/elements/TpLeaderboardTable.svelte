<svelte:options
	customElement={{ tag: 'tp-leaderboard-table', shadow: 'none', props: { rows: { type: 'Array' }, showParticipation: { type: 'Boolean', attribute: 'show-participation' } } }}
/>

<script lang="ts">
	import LeaderboardTable, { type LeaderRow } from '../components/widgets/LeaderboardTable.svelte';

	/** `rows`: [{ "id": "t1", "name": "Platform", "rank": 1, "score": 4200, "participation": 0.8, "hidden": false, "mine": true }] */
	let {
		rows = [],
		scoreLabel = 'Points',
		nameLabel = 'Team',
		showParticipation = false
	}: { rows?: LeaderRow[]; scoreLabel?: string; nameLabel?: string; showParticipation?: boolean } = $props();
</script>

<LeaderboardTable {rows} {scoreLabel} {nameLabel} {showParticipation} />

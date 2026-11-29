<svelte:options
	customElement={{
		tag: 'tp-progress-card',
		shadow: 'none',
		props: { total: { type: 'Number' }, target: { type: 'Number' }, percent: { type: 'Number' }, streak: { type: 'Number' }, met: { type: 'Boolean' } }
	}}
/>

<script lang="ts">
	import ProgressCard from '../components/widgets/ProgressCard.svelte';

	let {
		title = '',
		period = 'Today',
		total = 0,
		target = 0,
		percent = 0,
		unit = '',
		color,
		streak,
		met = false,
		href
	}: {
		title?: string;
		period?: string;
		total?: number;
		target?: number;
		percent?: number;
		unit?: string;
		color?: string;
		streak?: number;
		met?: boolean;
		href?: string;
	} = $props();
</script>

<ProgressCard {title} {period} {total} {target} {percent} {unit} {color} {streak} {met} {href} />

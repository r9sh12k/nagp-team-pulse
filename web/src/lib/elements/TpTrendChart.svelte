<svelte:options
	customElement={{ tag: 'tp-trend-chart', shadow: 'none', props: { points: { type: 'Array' }, height: { type: 'Number' } } }}
/>

<script lang="ts">
	import TrendChart, { type TrendPoint } from '../components/widgets/TrendChart.svelte';

	/** `points` accepts a JSON attribute or a property: [{ "key": "2026-11-28", "value": 8000, "suppressed": false }] */
	let {
		points = [],
		kind = 'area',
		height = 240,
		unit = '',
		color,
		label = 'Trend',
		view = 'chart'
	}: {
		points?: TrendPoint[];
		kind?: 'area' | 'bar';
		height?: number;
		unit?: string;
		color?: string;
		label?: string;
		view?: 'chart' | 'table';
	} = $props();
</script>

<TrendChart {points} {kind} {height} {unit} {color} {label} {view} />

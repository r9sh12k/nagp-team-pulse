<svelte:options customElement={{ tag: 'tp-progress-ring', shadow: 'none', props: { value: { type: 'Number' }, size: { type: 'Number' } } }} />

<script lang="ts">
	import ProgressRing from '../components/widgets/ProgressRing.svelte';

	let { value = 0, size = 96, color, label = 'Progress' }: { value?: number; size?: number; color?: string; label?: string } = $props();
</script>

<ProgressRing {value} {size} {color} {label} />

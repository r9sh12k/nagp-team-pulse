<script lang="ts">
	import type { NodeType } from '#lib/api/types.ts';
	import { NODE_LABELS, org } from '#lib/stores/org.svelte.ts';

	interface Props {
		id?: string;
		value: string;
		/** Only nodes inside these scope paths. */
		scopes: string[];
		types?: NodeType[];
		placeholder?: string;
		invalid?: boolean;
	}

	let { id, value = $bindable(), scopes, types, placeholder = 'Select a node', invalid = false }: Props = $props();

	$effect(() => {
		org.ensure();
	});

	const options = $derived(org.within(scopes, types));
	const minDepth = $derived(Math.min(...options.map((o) => o.depth)));
</script>

<select {id} class="select" bind:value aria-invalid={invalid || undefined}>
	<option value="" disabled>{options.length ? placeholder : 'No nodes in your scope'}</option>
	{#each options as o (o.id)}
		<option value={o.id}>{' '.repeat(o.depth - minDepth)}{o.name} · {NODE_LABELS[o.nodeType]}</option>
	{/each}
</select>

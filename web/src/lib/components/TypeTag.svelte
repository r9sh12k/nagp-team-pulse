<script lang="ts">
	import { Lock } from '@lucide/svelte';
	import { catalog } from '#lib/stores/catalog.svelte.ts';

	/** Activity type with its identity swatch; sensitive types carry a lock (they stay personal, P4). */
	let { code }: { code: string } = $props();

	const sensitive = $derived(catalog.byCode.get(code)?.sensitive ?? false);
</script>

<span class="tag">
	<i style:background={catalog.color(code)}></i>
	{catalog.name(code)}
	{#if sensitive}<span class="lock" title="Private type — never in team numbers"><Lock size={11} /></span>{/if}
</span>

<style>
	.tag {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		font-size: var(--tp-text-sm);
		color: var(--tp-text-2);
		white-space: nowrap;
	}

	i {
		width: 8px;
		height: 8px;
		border-radius: 50%;
		flex: none;
	}

	.lock {
		display: inline-grid;
		color: var(--tp-text-3);
	}
</style>

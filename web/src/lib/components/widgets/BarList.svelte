<script lang="ts" module>
	export interface BarItem {
		id: string;
		label: string;
		value: number | null;
		hidden?: boolean;
		caption?: string;
	}
</script>

<script lang="ts">
	import { EyeOff } from '@lucide/svelte';
	import { num } from '#lib/utils/format.ts';

	/** Horizontal ranked bars (child breakdowns). Withheld rows show a hatched track, never a number. */
	let { items, color = 'var(--tp-viz-line)' }: { items: BarItem[]; color?: string } = $props();

	const max = $derived(Math.max(1, ...items.map((i) => (i.hidden ? 0 : (i.value ?? 0)))));
</script>

<ul class="bars">
	{#each items as item (item.id)}
		<li>
			<div class="head">
				<span class="lbl">{item.label}</span>
				{#if item.hidden}
					<span class="hid"><EyeOff size={12} /> Too few people</span>
				{:else}
					<span class="val num">{num(item.value)}</span>
				{/if}
			</div>
			<div class="track" class:hatched={item.hidden}>
				{#if !item.hidden}<i style:width="{((item.value ?? 0) / max) * 100}%" style:background={color}></i>{/if}
			</div>
			{#if item.caption}<span class="cap">{item.caption}</span>{/if}
		</li>
	{/each}
</ul>

<style>
	.bars {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		gap: var(--tp-space-4);
	}

	.head {
		display: flex;
		justify-content: space-between;
		gap: var(--tp-space-3);
		margin-bottom: 6px;
		font-size: var(--tp-text-sm);
	}

	.lbl {
		min-width: 0;
		font-weight: 500;
	}

	li {
		min-width: 0;
	}

	.val {
		font-weight: 600;
	}

	.hid {
		display: inline-flex;
		align-items: center;
		gap: 4px;
		color: var(--tp-text-3);
	}

	.track {
		height: 10px;
		border-radius: 5px;
		background: var(--tp-surface-2);
		overflow: hidden;
	}

	.hatched {
		background-image: repeating-linear-gradient(45deg, var(--tp-viz-suppressed) 0 2px, transparent 2px 6px);
	}

	.track i {
		display: block;
		height: 100%;
		border-radius: 5px;
		transition: width var(--tp-duration-slow) var(--tp-ease);
	}

	.cap {
		font-size: var(--tp-text-xs);
		color: var(--tp-text-3);
	}
</style>

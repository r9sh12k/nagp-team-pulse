<script lang="ts">
	import type { Snippet } from 'svelte';

	interface Props {
		children: Snippet;
		/** Right side (view toggles, counts). */
		end?: Snippet;
		/** Shows "Reset" when any filter is set. */
		active?: boolean;
		onreset?: () => void;
	}

	let { children, end, active = false, onreset }: Props = $props();
</script>

<div class="bar" role="toolbar" aria-label="Filters">
	<div class="filters">
		{@render children()}
		{#if active && onreset}
			<button type="button" class="reset" onclick={onreset}>Reset</button>
		{/if}
	</div>
	{#if end}<div class="end">{@render end()}</div>{/if}
</div>

<style>
	.bar {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: var(--tp-space-3);
	}

	.filters {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: var(--tp-space-2);
		flex: 1;
	}

	.end {
		display: flex;
		align-items: center;
		gap: var(--tp-space-2);
	}

	.reset {
		height: 32px;
		padding: 0 10px;
		border: 0;
		background: transparent;
		color: var(--tp-text-2);
		font-size: var(--tp-text-sm);
		font-weight: 500;
		border-radius: var(--tp-radius-sm);
	}

	.reset:hover {
		color: var(--tp-text);
		background: var(--tp-surface-2);
	}
</style>

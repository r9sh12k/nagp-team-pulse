<script lang="ts">
	import type { Snippet } from 'svelte';

	interface Props {
		tone?: 'neutral' | 'accent' | 'success' | 'warning' | 'danger' | 'outline';
		/** Leading status dot. */
		dot?: boolean;
		children: Snippet;
	}

	let { tone = 'neutral', dot = false, children }: Props = $props();
</script>

<span class="pill {tone}">
	{#if dot}<i aria-hidden="true"></i>{/if}
	{@render children()}
</span>

<style>
	.pill {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		height: 22px;
		padding: 0 8px;
		border-radius: var(--tp-radius-full);
		font-size: var(--tp-text-xs);
		font-weight: 500;
		white-space: nowrap;
		background: var(--tp-surface-3);
		color: var(--tp-text-2);
	}

	.pill :global(svg) {
		width: 12px;
		height: 12px;
	}

	i {
		width: 6px;
		height: 6px;
		border-radius: 50%;
		background: currentColor;
	}

	.accent {
		background: var(--tp-accent-soft);
		color: var(--tp-accent-ink);
	}

	.success {
		background: var(--tp-success-soft);
		color: var(--tp-success);
	}

	.warning {
		background: var(--tp-warning-soft);
		color: var(--tp-warning);
	}

	.danger {
		background: var(--tp-danger-soft);
		color: var(--tp-danger);
	}

	.outline {
		background: transparent;
		border: 1px solid var(--tp-border-strong);
	}
</style>

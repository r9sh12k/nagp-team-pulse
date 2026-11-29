<script lang="ts">
	import type { Snippet } from 'svelte';

	interface Props {
		title?: string;
		/** Right-aligned header content (actions, links). */
		actions?: Snippet;
		children: Snippet;
		padded?: boolean;
		href?: string;
		class?: string;
	}

	let { title, actions, children, padded = true, href, class: cls = '' }: Props = $props();
</script>

<svelte:element this={href ? 'a' : 'section'} {href} class="card {cls}" class:padded class:interactive={!!href}>
	{#if title || actions}
		<header>
			{#if title}<h2>{title}</h2>{/if}
			{#if actions}<div class="actions">{@render actions()}</div>{/if}
		</header>
	{/if}
	{@render children()}
</svelte:element>

<style>
	.card {
		display: flex;
		flex-direction: column;
		gap: var(--tp-space-4);
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		box-shadow: var(--tp-shadow-sm);
		min-width: 0;
	}

	.padded {
		padding: var(--tp-space-5);
	}

	.interactive {
		transition:
			border-color var(--tp-duration) var(--tp-ease),
			box-shadow var(--tp-duration) var(--tp-ease),
			transform var(--tp-duration) var(--tp-ease);
	}

	.interactive:hover {
		border-color: var(--tp-border-strong);
		box-shadow: var(--tp-shadow-md);
		transform: translateY(-1px);
	}

	.card:not(.padded) > header {
		padding: var(--tp-space-5) var(--tp-space-5) 0;
	}

	header {
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
		min-height: 24px;
	}

	h2 {
		font-size: var(--tp-text-md);
		font-weight: 600;
		flex: 1;
	}

	.actions {
		display: flex;
		align-items: center;
		gap: var(--tp-space-2);
	}
</style>

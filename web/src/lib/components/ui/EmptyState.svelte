<script lang="ts">
	import type { Component, Snippet } from 'svelte';

	interface Props {
		icon?: Component<{ size?: number; strokeWidth?: number }>;
		title: string;
		message?: string;
		children?: Snippet;
		compact?: boolean;
	}

	let { icon: Icon, title, message, children, compact = false }: Props = $props();
</script>

<div class="empty" class:compact>
	{#if Icon}
		<div class="icon"><Icon size={compact ? 18 : 22} strokeWidth={1.75} /></div>
	{/if}
	<h3>{title}</h3>
	{#if message}<p>{message}</p>{/if}
	{#if children}<div class="actions">{@render children()}</div>{/if}
</div>

<style>
	.empty {
		display: grid;
		justify-items: center;
		text-align: center;
		gap: var(--tp-space-2);
		padding: var(--tp-space-12) var(--tp-space-6);
	}

	.compact {
		padding: var(--tp-space-6) var(--tp-space-4);
	}

	.icon {
		display: grid;
		place-items: center;
		width: 44px;
		height: 44px;
		margin-bottom: var(--tp-space-2);
		border-radius: var(--tp-radius-lg);
		background: var(--tp-accent-soft);
		color: var(--tp-accent-ink);
	}

	.compact .icon {
		width: 36px;
		height: 36px;
	}

	h3 {
		font-size: var(--tp-text-md);
	}

	p {
		max-width: 36ch;
		color: var(--tp-text-2);
		font-size: var(--tp-text-sm);
	}

	.actions {
		margin-top: var(--tp-space-3);
		display: flex;
		gap: var(--tp-space-2);
	}
</style>

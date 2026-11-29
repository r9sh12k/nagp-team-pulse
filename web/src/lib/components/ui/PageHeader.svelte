<script lang="ts">
	import type { Snippet } from 'svelte';
	import { ChevronRight } from '@lucide/svelte';

	interface Props {
		title: string;
		subtitle?: string;
		back?: { href: string; label: string };
		actions?: Snippet;
		/** Inline element after the title (status pill). */
		meta?: Snippet;
	}

	let { title, subtitle, back, actions, meta }: Props = $props();
</script>

<svelte:head><title>{title} · TeamPulse</title></svelte:head>

<header class="ph">
	<div class="text">
		{#if back}
			<a class="crumb" href={back.href}>{back.label}<ChevronRight size={14} /></a>
		{/if}
		<div class="titlerow">
			<h1>{title}</h1>
			{#if meta}{@render meta()}{/if}
		</div>
		{#if subtitle}<p>{subtitle}</p>{/if}
	</div>
	{#if actions}<div class="actions">{@render actions()}</div>{/if}
</header>

<style>
	.ph {
		display: flex;
		align-items: flex-end;
		justify-content: space-between;
		flex-wrap: wrap;
		gap: var(--tp-space-4);
	}

	.text {
		min-width: 0;
	}

	.crumb {
		display: inline-flex;
		align-items: center;
		gap: 2px;
		margin-bottom: 4px;
		font-size: var(--tp-text-sm);
		color: var(--tp-text-3);
	}

	.crumb:hover {
		color: var(--tp-text);
	}

	.titlerow {
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
		flex-wrap: wrap;
	}

	h1 {
		font-size: var(--tp-text-2xl);
		letter-spacing: -0.025em;
	}

	p {
		margin-top: 4px;
		color: var(--tp-text-2);
	}

	.actions {
		display: flex;
		gap: var(--tp-space-2);
		flex-wrap: wrap;
	}
</style>

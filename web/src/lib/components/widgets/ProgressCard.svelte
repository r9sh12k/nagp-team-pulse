<script lang="ts">
	import type { Snippet } from 'svelte';
	import { Check, Flame } from '@lucide/svelte';
	import { num, unit as unitLabel } from '#lib/utils/format.ts';
	import ProgressRing from './ProgressRing.svelte';

	interface Props {
		title: string;
		/** e.g. "Today" or "This week". */
		period: string;
		total: number;
		target: number;
		percent: number;
		unit: string;
		color?: string;
		streak?: number | null;
		met?: boolean;
		href?: string;
		/** Trailing action (e.g. a quick "log" button). */
		action?: Snippet;
	}

	let { title, period, total, target, percent, unit, color, streak, met = false, href, action }: Props = $props();
</script>

<svelte:element this={href ? 'a' : 'article'} {href} class="pc" class:met class:clickable={!!href}>
	<ProgressRing value={percent} size={64} {color} label="{title}: {percent}%">
		{#if met}<Check size={22} strokeWidth={2.5} />{:else}<span class="num pct">{Math.round(percent)}%</span>{/if}
	</ProgressRing>
	<div class="body">
		<h3>{title}</h3>
		<p class="num">
			<strong>{num(total)}</strong>
			<span class="muted">/ {num(target)} {unitLabel(unit, target)}</span>
		</p>
		<div class="meta">
			<span>{period}</span>
			{#if streak}
				<span class="streak"><Flame size={13} />{streak}</span>
			{/if}
		</div>
	</div>
	{#if action}<div class="action">{@render action()}</div>{/if}
</svelte:element>

<style>
	.pc {
		display: flex;
		align-items: center;
		gap: var(--tp-space-4);
		padding: var(--tp-space-4);
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		box-shadow: var(--tp-shadow-sm);
		min-width: 0;
		transition:
			border-color var(--tp-duration) var(--tp-ease),
			box-shadow var(--tp-duration) var(--tp-ease);
	}

	.clickable:hover {
		border-color: var(--tp-border-strong);
		box-shadow: var(--tp-shadow-md);
	}

	.pct {
		font-size: 14px;
	}

	.met :global(.center) {
		color: var(--tp-success);
	}

	.body {
		flex: 1;
		min-width: 0;
		display: grid;
		gap: 2px;
	}

	h3 {
		font-size: var(--tp-text-md);
		font-weight: 600;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	strong {
		font-size: var(--tp-text-lg);
		font-weight: 600;
	}

	.muted {
		font-size: var(--tp-text-sm);
	}

	.meta {
		display: flex;
		gap: var(--tp-space-3);
		font-size: var(--tp-text-xs);
		color: var(--tp-text-3);
	}

	.streak {
		display: inline-flex;
		align-items: center;
		gap: 3px;
		color: var(--tp-warning);
		font-weight: 600;
	}

	.action {
		flex: none;
	}
</style>

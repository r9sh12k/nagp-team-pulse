<script lang="ts">
	import type { Component } from 'svelte';

	interface Props {
		label: string;
		value: string;
		/** Small trailing unit or context, e.g. "days". */
		suffix?: string;
		icon?: Component<{ size?: number }>;
		tone?: 'accent' | 'warning' | 'neutral';
	}

	let { label, value, suffix, icon: Icon, tone = 'neutral' }: Props = $props();
</script>

<div class="tile {tone}">
	<div class="top">
		<span class="label">{label}</span>
		{#if Icon}<span class="icon"><Icon size={15} /></span>{/if}
	</div>
	<div class="value num">
		{value}{#if suffix}<span class="suffix">{suffix}</span>{/if}
	</div>
</div>

<style>
	.tile {
		display: grid;
		gap: var(--tp-space-2);
		padding: var(--tp-space-4) var(--tp-space-5);
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		box-shadow: var(--tp-shadow-sm);
	}

	.top {
		display: flex;
		align-items: center;
		justify-content: space-between;
	}

	.label {
		font-size: var(--tp-text-sm);
		color: var(--tp-text-2);
	}

	.icon {
		display: grid;
		place-items: center;
		width: 28px;
		height: 28px;
		border-radius: var(--tp-radius-sm);
		background: var(--tp-surface-2);
		color: var(--tp-text-2);
	}

	.accent .icon {
		background: var(--tp-accent-soft);
		color: var(--tp-accent-ink);
	}

	.warning .icon {
		background: var(--tp-warning-soft);
		color: var(--tp-warning);
	}

	.value {
		font-size: var(--tp-text-2xl);
		font-weight: 600;
		letter-spacing: -0.02em;
		line-height: 1.1;
	}

	.suffix {
		margin-left: 6px;
		font-size: var(--tp-text-md);
		font-weight: 500;
		color: var(--tp-text-3);
		letter-spacing: 0;
	}
</style>

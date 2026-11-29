<script lang="ts">
	import type { Snippet } from 'svelte';
	import type { HTMLButtonAttributes } from 'svelte/elements';
	import Spinner from './Spinner.svelte';

	interface Props extends HTMLButtonAttributes {
		variant?: 'primary' | 'secondary' | 'ghost' | 'danger' | 'soft';
		size?: 'sm' | 'md' | 'lg';
		href?: string;
		loading?: boolean;
		block?: boolean;
		icon?: boolean;
		children?: Snippet;
	}

	let {
		variant = 'secondary',
		size = 'md',
		href,
		loading = false,
		block = false,
		icon = false,
		type = 'button',
		disabled,
		children,
		class: cls = '',
		...rest
	}: Props = $props();
</script>

{#if href}
	<a {href} class="btn {variant} {size} {cls}" class:block class:icon aria-disabled={disabled || undefined}>
		{@render children?.()}
	</a>
{:else}
	<button
		{type}
		class="btn {variant} {size} {cls}"
		class:block
		class:icon
		disabled={disabled || loading}
		aria-busy={loading || undefined}
		{...rest}
	>
		{#if loading}<Spinner size={14} />{/if}
		{@render children?.()}
	</button>
{/if}

<style>
	.btn {
		--h: 36px;
		display: inline-flex;
		align-items: center;
		justify-content: center;
		gap: var(--tp-space-2);
		height: var(--h);
		padding: 0 var(--tp-space-4);
		border-radius: var(--tp-radius-md);
		border: 1px solid transparent;
		font-weight: 500;
		font-size: var(--tp-text-md);
		white-space: nowrap;
		user-select: none;
		transition:
			background-color var(--tp-duration-fast) var(--tp-ease),
			border-color var(--tp-duration-fast) var(--tp-ease),
			color var(--tp-duration-fast) var(--tp-ease),
			transform var(--tp-duration-fast) var(--tp-ease);
	}

	.btn:active:not(:disabled) {
		transform: translateY(1px);
	}

	.btn :global(svg) {
		width: 16px;
		height: 16px;
		flex: none;
	}

	.sm {
		--h: 30px;
		padding: 0 var(--tp-space-3);
		font-size: var(--tp-text-sm);
		border-radius: var(--tp-radius-sm);
	}

	.lg {
		--h: 44px;
		padding: 0 var(--tp-space-6);
		font-size: var(--tp-text-lg);
	}

	.icon {
		width: var(--h);
		padding: 0;
	}

	.block {
		width: 100%;
	}

	.primary {
		background: var(--tp-accent);
		color: var(--tp-accent-fg);
		box-shadow: var(--tp-shadow-sm);
	}

	.primary:hover:not(:disabled) {
		background: var(--tp-accent-hover);
	}

	.secondary {
		background: var(--tp-surface);
		border-color: var(--tp-border-strong);
		color: var(--tp-text);
		box-shadow: var(--tp-shadow-sm);
	}

	.secondary:hover:not(:disabled) {
		background: var(--tp-surface-2);
	}

	.soft {
		background: var(--tp-accent-soft);
		color: var(--tp-accent-ink);
	}

	.soft:hover:not(:disabled) {
		background: color-mix(in srgb, var(--tp-accent) 18%, transparent);
	}

	.ghost {
		background: transparent;
		color: var(--tp-text-2);
	}

	.ghost:hover:not(:disabled) {
		background: var(--tp-surface-2);
		color: var(--tp-text);
	}

	.danger {
		background: var(--tp-danger);
		color: #fff;
	}

	.danger:hover:not(:disabled) {
		background: color-mix(in srgb, var(--tp-danger) 88%, black);
	}

	.btn:disabled,
	.btn[aria-disabled='true'] {
		opacity: 0.55;
		cursor: not-allowed;
	}
</style>

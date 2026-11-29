<script lang="ts">
	import type { Snippet } from 'svelte';

	interface Props {
		/** The trigger, rendered inside the toggle button. */
		trigger: Snippet;
		label: string;
		align?: 'start' | 'end';
		width?: string;
		children: Snippet<[() => void]>;
		triggerClass?: string;
	}

	let { trigger, label, align = 'end', width = '220px', children, triggerClass = '' }: Props = $props();

	let open = $state(false);
	let root: HTMLElement | undefined = $state();

	function close() {
		open = false;
	}

	$effect(() => {
		if (!open) return;
		const onDown = (e: PointerEvent) => !root?.contains(e.target as Node) && close();
		const onKey = (e: KeyboardEvent) => {
			if (e.key === 'Escape') {
				close();
				root?.querySelector<HTMLElement>('.trigger')?.focus();
			}
			if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
				const items = [...(root?.querySelectorAll<HTMLElement>('[role="menuitem"]') ?? [])];
				const i = items.indexOf(document.activeElement as HTMLElement);
				const next = items[(i + (e.key === 'ArrowDown' ? 1 : items.length - 1) + items.length) % items.length];
				next?.focus();
				e.preventDefault();
			}
		};
		document.addEventListener('pointerdown', onDown);
		document.addEventListener('keydown', onKey);
		return () => {
			document.removeEventListener('pointerdown', onDown);
			document.removeEventListener('keydown', onKey);
		};
	});
</script>

<div class="menu" bind:this={root}>
	<button
		type="button"
		class="trigger {triggerClass}"
		aria-haspopup="menu"
		aria-expanded={open}
		aria-label={label}
		onclick={() => (open = !open)}
	>
		{@render trigger()}
	</button>
	{#if open}
		<div class="pop {align}" role="menu" style:width>
			{@render children(close)}
		</div>
	{/if}
</div>

<style>
	.menu {
		position: relative;
	}

	.trigger {
		display: inline-flex;
		align-items: center;
		gap: var(--tp-space-2);
		border: 0;
		background: transparent;
		padding: 0;
		border-radius: var(--tp-radius-md);
	}

	.pop {
		position: absolute;
		top: calc(100% + 6px);
		z-index: 50;
		padding: 6px;
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		box-shadow: var(--tp-shadow-lg);
		animation: in var(--tp-duration-fast) var(--tp-ease);
	}

	.end {
		right: 0;
	}

	.start {
		left: 0;
	}

	.pop :global([role='menuitem']) {
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
		width: 100%;
		min-height: 34px;
		padding: 0 var(--tp-space-3);
		border: 0;
		border-radius: var(--tp-radius-sm);
		background: transparent;
		color: var(--tp-text);
		font-size: var(--tp-text-md);
		text-align: left;
	}

	.pop :global([role='menuitem'] svg) {
		width: 16px;
		height: 16px;
		color: var(--tp-text-3);
	}

	.pop :global([role='menuitem']:hover),
	.pop :global([role='menuitem']:focus-visible) {
		background: var(--tp-surface-2);
		outline: none;
	}

	.pop :global(hr) {
		border: 0;
		border-top: 1px solid var(--tp-border);
		margin: 6px -6px;
	}

	@keyframes in {
		from {
			opacity: 0;
			transform: translateY(-4px);
		}
	}
</style>

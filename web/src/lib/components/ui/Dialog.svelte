<script lang="ts">
	import type { Snippet } from 'svelte';
	import { X } from '@lucide/svelte';

	interface Props {
		open: boolean;
		title: string;
		/** One short line under the title. Keep it optional and rare. */
		description?: string;
		size?: 'sm' | 'md' | 'lg';
		/** Side sheet instead of a centred modal. */
		side?: boolean;
		children: Snippet;
		footer?: Snippet;
		onclose?: () => void;
	}

	let { open = $bindable(), title, description, size = 'md', side = false, children, footer, onclose }: Props =
		$props();

	const uid = $props.id();
	let el: HTMLDialogElement | undefined = $state();

	$effect(() => {
		if (!el) return;
		if (open && !el.open) el.showModal();
		else if (!open && el.open) el.close();
	});

	function close() {
		open = false;
		onclose?.();
	}
</script>

<dialog
	bind:this={el}
	class="dialog {size}"
	class:side
	aria-labelledby="{uid}-title"
	onclose={() => open && close()}
	onclick={(e) => e.target === el && close()}
>
	{#if open}
		<div class="panel">
			<header>
				<div>
					<h2 id="{uid}-title">{title}</h2>
					{#if description}<p class="desc">{description}</p>{/if}
				</div>
				<button class="x" type="button" aria-label="Close" onclick={close}><X size={18} /></button>
			</header>
			<div class="body">{@render children()}</div>
			{#if footer}<footer>{@render footer()}</footer>{/if}
		</div>
	{/if}
</dialog>

<style>
	.dialog {
		padding: 0;
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-xl);
		background: var(--tp-surface);
		color: var(--tp-text);
		box-shadow: var(--tp-shadow-lg);
		width: min(calc(100vw - 32px), var(--w));
		max-height: min(88dvh, 880px);
		--w: 520px;
	}

	.sm {
		--w: 400px;
	}

	.lg {
		--w: 720px;
	}

	.dialog[open] {
		animation: pop var(--tp-duration) var(--tp-ease);
	}

	.dialog::backdrop {
		background: var(--tp-overlay);
		backdrop-filter: blur(2px);
	}

	.side {
		margin: 0 0 0 auto;
		height: 100dvh;
		max-height: 100dvh;
		border-radius: 0;
		border-width: 0 0 0 1px;
		--w: 460px;
	}

	.side[open] {
		animation: slide var(--tp-duration-slow) var(--tp-ease);
	}

	.side .panel {
		height: 100%;
	}

	.panel {
		display: flex;
		flex-direction: column;
		max-height: inherit;
	}

	header {
		display: flex;
		align-items: flex-start;
		gap: var(--tp-space-4);
		padding: var(--tp-space-5) var(--tp-space-6) var(--tp-space-2);
	}

	header > div {
		flex: 1;
	}

	h2 {
		font-size: var(--tp-text-lg);
	}

	.desc {
		margin-top: 2px;
		color: var(--tp-text-2);
		font-size: var(--tp-text-sm);
	}

	.x {
		display: grid;
		place-items: center;
		width: 30px;
		height: 30px;
		margin: -4px -8px 0 0;
		border: 0;
		border-radius: var(--tp-radius-sm);
		background: transparent;
		color: var(--tp-text-3);
	}

	.x:hover {
		background: var(--tp-surface-2);
		color: var(--tp-text);
	}

	.body {
		padding: var(--tp-space-3) var(--tp-space-6) var(--tp-space-6);
		overflow-y: auto;
		flex: 1;
	}

	footer {
		display: flex;
		justify-content: flex-end;
		gap: var(--tp-space-2);
		padding: var(--tp-space-4) var(--tp-space-6);
		border-top: 1px solid var(--tp-border);
		background: var(--tp-surface-2);
		border-radius: 0 0 var(--tp-radius-xl) var(--tp-radius-xl);
	}

	.side footer {
		border-radius: 0;
	}

	@keyframes pop {
		from {
			opacity: 0;
			transform: translateY(6px) scale(0.98);
		}
	}

	@keyframes slide {
		from {
			transform: translateX(24px);
			opacity: 0;
		}
	}
</style>

<script lang="ts">
	import { CircleCheck, CircleAlert, Info, X } from '@lucide/svelte';
	import { flip } from 'svelte/animate';
	import { fly } from 'svelte/transition';
	import { toast } from '#lib/stores/toast.svelte.ts';

	const icons = { success: CircleCheck, error: CircleAlert, info: Info };
</script>

<div class="toaster" aria-live="polite" aria-relevant="additions">
	{#each toast.items as t (t.id)}
		{@const Icon = icons[t.kind]}
		<div class="toast {t.kind}" role={t.kind === 'error' ? 'alert' : 'status'} animate:flip={{ duration: 200 }} transition:fly={{ y: 12, duration: 220 }}>
			<Icon size={16} />
			<p>{t.message}</p>
			{#if t.action}
				<button
					class="action"
					type="button"
					onclick={() => {
						t.action?.run();
						toast.dismiss(t.id);
					}}>{t.action.label}</button
				>
			{/if}
			<button class="close" type="button" aria-label="Dismiss" onclick={() => toast.dismiss(t.id)}><X size={14} /></button>
		</div>
	{/each}
</div>

<style>
	.toaster {
		position: fixed;
		bottom: var(--tp-space-6);
		right: var(--tp-space-6);
		z-index: 100;
		display: grid;
		gap: var(--tp-space-2);
		width: min(380px, calc(100vw - 32px));
	}

	.toast {
		display: flex;
		align-items: center;
		gap: var(--tp-space-3);
		padding: var(--tp-space-3) var(--tp-space-3) var(--tp-space-3) var(--tp-space-4);
		border-radius: var(--tp-radius-lg);
		background: var(--tp-text);
		color: var(--tp-bg);
		box-shadow: var(--tp-shadow-lg);
		font-size: var(--tp-text-md);
	}

	.toast :global(svg) {
		flex: none;
	}

	.success :global(svg:first-child) {
		color: #3ccb7f;
	}

	.error :global(svg:first-child) {
		color: #ff8a6b;
	}

	p {
		flex: 1;
	}

	button {
		border: 0;
		background: transparent;
		color: inherit;
	}

	.action {
		font-weight: 600;
		padding: 4px 8px;
		border-radius: var(--tp-radius-sm);
	}

	.action:hover {
		background: color-mix(in srgb, var(--tp-bg) 14%, transparent);
	}

	.close {
		display: grid;
		place-items: center;
		opacity: 0.6;
		padding: 4px;
	}

	.close:hover {
		opacity: 1;
	}
</style>

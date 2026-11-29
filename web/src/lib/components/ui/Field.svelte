<script lang="ts">
	import type { Snippet } from 'svelte';

	interface Props {
		label: string;
		/** id of the control, links the label. */
		for?: string;
		hint?: string;
		error?: string | null;
		optional?: boolean;
		children: Snippet;
	}

	let { label, for: htmlFor, hint, error, optional = false, children }: Props = $props();
</script>

<div class="field">
	<label for={htmlFor}>
		{label}
		{#if optional}<span class="opt">Optional</span>{/if}
	</label>
	{@render children()}
	{#if error}
		<p class="error" role="alert">{error}</p>
	{:else if hint}
		<p class="hint">{hint}</p>
	{/if}
</div>

<style>
	.field {
		display: grid;
		gap: 6px;
		min-width: 0;
	}

	label {
		display: flex;
		align-items: baseline;
		gap: var(--tp-space-2);
		font-size: var(--tp-text-sm);
		font-weight: 500;
		color: var(--tp-text);
	}

	.opt {
		font-weight: 400;
		color: var(--tp-text-3);
		font-size: var(--tp-text-xs);
	}

	.hint,
	.error {
		font-size: var(--tp-text-xs);
		color: var(--tp-text-3);
	}

	.error {
		color: var(--tp-danger);
	}
</style>

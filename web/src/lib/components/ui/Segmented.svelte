<script lang="ts" generics="V extends string">
	interface Option {
		value: V;
		label: string;
		count?: number;
	}

	interface Props {
		options: Option[];
		value: V;
		label: string;
		size?: 'sm' | 'md';
		onchange?: (value: V) => void;
	}

	let { options, value = $bindable(), label, size = 'md', onchange }: Props = $props();

	function select(v: V) {
		value = v;
		onchange?.(v);
	}

	function onkeydown(e: KeyboardEvent) {
		if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return;
		const i = options.findIndex((o) => o.value === value);
		const next = options[(i + (e.key === 'ArrowRight' ? 1 : options.length - 1)) % options.length];
		select(next.value);
		(e.currentTarget as HTMLElement).querySelector<HTMLElement>(`[data-value="${next.value}"]`)?.focus();
	}
</script>

<div class="seg {size}" role="radiogroup" aria-label={label} tabindex="-1" {onkeydown}>
	{#each options as o (o.value)}
		<button
			type="button"
			role="radio"
			aria-checked={o.value === value}
			tabindex={o.value === value ? 0 : -1}
			data-value={o.value}
			onclick={() => select(o.value)}
		>
			{o.label}
			{#if o.count !== undefined}<span class="count num">{o.count}</span>{/if}
		</button>
	{/each}
</div>

<style>
	.seg {
		display: inline-flex;
		padding: 3px;
		gap: 2px;
		border-radius: var(--tp-radius-md);
		background: var(--tp-surface-2);
		border: 1px solid var(--tp-border);
	}

	button {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		height: 28px;
		padding: 0 var(--tp-space-3);
		border: 0;
		border-radius: 7px;
		background: transparent;
		color: var(--tp-text-2);
		font-weight: 500;
		font-size: var(--tp-text-sm);
		white-space: nowrap;
		transition:
			background-color var(--tp-duration-fast) var(--tp-ease),
			color var(--tp-duration-fast) var(--tp-ease);
	}

	.sm button {
		height: 24px;
		padding: 0 var(--tp-space-2);
		font-size: var(--tp-text-xs);
	}

	button:hover {
		color: var(--tp-text);
	}

	button[aria-checked='true'] {
		background: var(--tp-surface);
		color: var(--tp-text);
		box-shadow: var(--tp-shadow-sm);
	}

	.count {
		font-size: var(--tp-text-xs);
		color: var(--tp-text-3);
	}
</style>

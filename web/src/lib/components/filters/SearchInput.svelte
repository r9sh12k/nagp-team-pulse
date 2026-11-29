<script lang="ts">
	import { Search, X } from '@lucide/svelte';
	import { debounce } from '#lib/utils/url.svelte.ts';

	interface Props {
		value: string;
		placeholder?: string;
		/** Called debounced; the API requires ≥ 2 characters, so shorter input counts as empty. */
		onsearch: (q: string) => void;
		minLength?: number;
	}

	let { value, placeholder = 'Search', onsearch, minLength = 2 }: Props = $props();

	let text = $state('');
	$effect.pre(() => {
		text = value;
	});

	const emit = debounce((q: string) => onsearch(q.trim().length >= minLength ? q.trim() : ''), 250);
</script>

<label class="search">
	<Search size={15} />
	<input
		type="search"
		{placeholder}
		aria-label={placeholder}
		bind:value={text}
		oninput={() => emit(text)}
		onkeydown={(e) => e.key === 'Escape' && text && ((text = ''), onsearch(''))}
	/>
	{#if text}
		<button type="button" aria-label="Clear search" onclick={() => ((text = ''), onsearch(''))}><X size={14} /></button>
	{/if}
</label>

<style>
	.search {
		display: flex;
		align-items: center;
		gap: 8px;
		height: 32px;
		min-width: 200px;
		padding: 0 6px 0 12px;
		border: 1px solid var(--tp-border-strong);
		border-radius: var(--tp-radius-full);
		background: var(--tp-surface);
		color: var(--tp-text-3);
		transition: border-color var(--tp-duration-fast) var(--tp-ease);
	}

	.search:focus-within {
		border-color: var(--tp-accent);
		box-shadow: 0 0 0 3px color-mix(in srgb, var(--tp-accent) 18%, transparent);
	}

	input {
		flex: 1;
		min-width: 0;
		border: 0;
		outline: none;
		background: transparent;
		color: var(--tp-text);
		font-size: var(--tp-text-sm);
	}

	input::-webkit-search-cancel-button {
		display: none;
	}

	button {
		display: grid;
		place-items: center;
		width: 22px;
		height: 22px;
		border: 0;
		border-radius: 50%;
		background: transparent;
		color: var(--tp-text-3);
	}

	button:hover {
		background: var(--tp-surface-2);
		color: var(--tp-text);
	}
</style>

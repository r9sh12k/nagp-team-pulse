<script lang="ts">
	import { Check, ChevronDown, X } from '@lucide/svelte';

	interface Option {
		value: string;
		label: string;
		/** Leading swatch colour (activity type identity). */
		color?: string;
	}

	interface Props {
		label: string;
		options: Option[];
		selected: string[];
		onchange: (values: string[]) => void;
	}

	let { label, options, selected, onchange }: Props = $props();

	let open = $state(false);
	let query = $state('');
	let root: HTMLElement | undefined = $state();

	const visible = $derived(
		query.length < 1 ? options : options.filter((o) => o.label.toLowerCase().includes(query.toLowerCase()))
	);
	const summary = $derived.by(() => {
		if (selected.length === 0) return label;
		if (selected.length === 1) return options.find((o) => o.value === selected[0])?.label ?? label;
		return `${label} · ${selected.length}`;
	});

	function toggle(value: string) {
		onchange(selected.includes(value) ? selected.filter((v) => v !== value) : [...selected, value]);
	}

	$effect(() => {
		if (!open) return;
		const onDown = (e: PointerEvent) => !root?.contains(e.target as Node) && (open = false);
		const onKey = (e: KeyboardEvent) => e.key === 'Escape' && (open = false);
		document.addEventListener('pointerdown', onDown);
		document.addEventListener('keydown', onKey);
		return () => {
			document.removeEventListener('pointerdown', onDown);
			document.removeEventListener('keydown', onKey);
			query = '';
		};
	});
</script>

<div class="mf" bind:this={root}>
	<button
		type="button"
		class="chip"
		class:active={selected.length > 0}
		aria-haspopup="listbox"
		aria-expanded={open}
		onclick={() => (open = !open)}
	>
		<span>{summary}</span>
		{#if selected.length > 0}
			<span
				class="clear"
				role="button"
				tabindex="0"
				aria-label="Clear {label}"
				onclick={(e) => {
					e.stopPropagation();
					onchange([]);
				}}
				onkeydown={(e) => {
					if (e.key === 'Enter' || e.key === ' ') {
						e.preventDefault();
						e.stopPropagation();
						onchange([]);
					}
				}}><X size={12} /></span
			>
		{:else}
			<ChevronDown size={14} />
		{/if}
	</button>
	{#if open}
		<div class="pop">
			{#if options.length > 7}
				<!-- svelte-ignore a11y_autofocus -->
				<input class="input input-sm" placeholder="Filter…" bind:value={query} autofocus aria-label="Filter options" />
			{/if}
			<ul role="listbox" aria-multiselectable="true" aria-label={label}>
				{#each visible as o (o.value)}
					{@const on = selected.includes(o.value)}
					<li>
						<button type="button" role="option" aria-selected={on} onclick={() => toggle(o.value)}>
							<span class="box" class:on>{#if on}<Check size={12} strokeWidth={3} />{/if}</span>
							{#if o.color}<span class="sw" style:background={o.color}></span>{/if}
							<span class="lbl">{o.label}</span>
						</button>
					</li>
				{:else}
					<li class="none">No matches</li>
				{/each}
			</ul>
		</div>
	{/if}
</div>

<style>
	.mf {
		position: relative;
	}

	.chip {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		height: 32px;
		padding: 0 10px 0 12px;
		border: 1px dashed var(--tp-border-strong);
		border-radius: var(--tp-radius-full);
		background: var(--tp-surface);
		color: var(--tp-text-2);
		font-size: var(--tp-text-sm);
		font-weight: 500;
		white-space: nowrap;
	}

	.chip:hover {
		color: var(--tp-text);
		border-color: var(--tp-text-3);
	}

	.chip.active {
		border-style: solid;
		border-color: color-mix(in srgb, var(--tp-accent) 40%, transparent);
		background: var(--tp-accent-soft);
		color: var(--tp-accent-ink);
	}

	.clear {
		display: grid;
		place-items: center;
		width: 18px;
		height: 18px;
		border-radius: 50%;
	}

	.clear:hover {
		background: color-mix(in srgb, var(--tp-accent) 20%, transparent);
	}

	.pop {
		position: absolute;
		top: calc(100% + 6px);
		left: 0;
		z-index: 40;
		width: 240px;
		padding: 6px;
		display: grid;
		gap: 6px;
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		box-shadow: var(--tp-shadow-lg);
	}

	ul {
		list-style: none;
		margin: 0;
		padding: 0;
		max-height: 280px;
		overflow-y: auto;
	}

	li button {
		display: flex;
		align-items: center;
		gap: 10px;
		width: 100%;
		height: 34px;
		padding: 0 8px;
		border: 0;
		border-radius: var(--tp-radius-sm);
		background: transparent;
		text-align: left;
	}

	li button:hover {
		background: var(--tp-surface-2);
	}

	.box {
		display: grid;
		place-items: center;
		width: 16px;
		height: 16px;
		border-radius: 4px;
		border: 1.5px solid var(--tp-border-strong);
		color: var(--tp-accent-fg);
	}

	.box.on {
		background: var(--tp-accent);
		border-color: var(--tp-accent);
	}

	.sw {
		width: 8px;
		height: 8px;
		border-radius: 50%;
	}

	.lbl {
		flex: 1;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.none {
		padding: 8px;
		color: var(--tp-text-3);
		font-size: var(--tp-text-sm);
	}
</style>

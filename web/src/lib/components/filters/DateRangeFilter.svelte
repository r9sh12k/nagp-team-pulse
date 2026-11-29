<script lang="ts">
	import { CalendarRange, ChevronDown, X } from '@lucide/svelte';
	import { addDays, dateRange, daysBetween } from '#lib/utils/format.ts';

	interface Props {
		from: string | null;
		to: string | null;
		/** "Today" in the employee's timezone, for presets. */
		today: string;
		onchange: (range: { from: string | null; to: string | null }) => void;
		/** Allow clearing (no range = everything). */
		clearable?: boolean;
		presets?: number[];
		/** API bound: ranges are ≤ 366 days. */
		maxDays?: number;
	}

	let { from, to, today, onchange, clearable = true, presets = [7, 30, 90, 365], maxDays = 366 }: Props = $props();

	let open = $state(false);
	let root: HTMLElement | undefined = $state();
	let draftFrom = $state('');
	let draftTo = $state('');

	const label = $derived.by(() => {
		if (!from || !to) return 'Any date';
		const preset = presets.find((d) => to === today && daysBetween(from, to) === d - 1);
		return preset ? `Last ${preset} days` : dateRange(from, to);
	});
	const invalid = $derived(
		!!draftFrom && !!draftTo && (draftFrom > draftTo || daysBetween(draftFrom, draftTo) > maxDays - 1)
	);

	function show() {
		draftFrom = from ?? addDays(today, -29);
		draftTo = to ?? today;
		open = !open;
	}

	function apply(f: string | null, t: string | null) {
		onchange({ from: f, to: t });
		open = false;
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
		};
	});
</script>

<div class="dr" bind:this={root}>
	<button type="button" class="chip" class:active={!!from} aria-expanded={open} onclick={show}>
		<CalendarRange size={14} />
		<span class="num">{label}</span>
		{#if clearable && from}
			<span
				class="clear"
				role="button"
				tabindex="0"
				aria-label="Clear dates"
				onclick={(e) => {
					e.stopPropagation();
					apply(null, null);
				}}
				onkeydown={(e) => {
					if (e.key === 'Enter') {
						e.stopPropagation();
						apply(null, null);
					}
				}}><X size={12} /></span
			>
		{:else}
			<ChevronDown size={14} />
		{/if}
	</button>
	{#if open}
		<div class="pop">
			<div class="presets">
				{#each presets as d (d)}
					<button type="button" onclick={() => apply(addDays(today, -(d - 1)), today)}>Last {d} days</button>
				{/each}
			</div>
			<div class="custom">
				<label>
					<span>From</span>
					<input class="input input-sm" type="date" bind:value={draftFrom} max={draftTo || today} />
				</label>
				<label>
					<span>To</span>
					<input class="input input-sm" type="date" bind:value={draftTo} min={draftFrom} />
				</label>
				<button
					type="button"
					class="applybtn"
					disabled={!draftFrom || !draftTo || invalid}
					onclick={() => apply(draftFrom, draftTo)}>Apply</button
				>
				{#if invalid}<p class="err">Up to {maxDays} days, start before end.</p>{/if}
			</div>
		</div>
	{/if}
</div>

<style>
	.dr {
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

	.pop {
		position: absolute;
		top: calc(100% + 6px);
		left: 0;
		z-index: 40;
		display: grid;
		grid-template-columns: 140px 200px;
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-lg);
		box-shadow: var(--tp-shadow-lg);
		overflow: hidden;
	}

	.presets {
		display: grid;
		align-content: start;
		gap: 2px;
		padding: 6px;
		border-right: 1px solid var(--tp-border);
		background: var(--tp-surface-2);
	}

	.presets button {
		height: 32px;
		padding: 0 10px;
		border: 0;
		border-radius: var(--tp-radius-sm);
		background: transparent;
		text-align: left;
		font-size: var(--tp-text-sm);
	}

	.presets button:hover {
		background: var(--tp-surface);
	}

	.custom {
		display: grid;
		gap: 10px;
		padding: 12px;
	}

	label {
		display: grid;
		gap: 4px;
		font-size: var(--tp-text-xs);
		color: var(--tp-text-2);
	}

	.applybtn {
		height: 32px;
		border: 0;
		border-radius: var(--tp-radius-sm);
		background: var(--tp-accent);
		color: var(--tp-accent-fg);
		font-weight: 500;
	}

	.applybtn:disabled {
		opacity: 0.5;
	}

	.err {
		font-size: var(--tp-text-xs);
		color: var(--tp-danger);
	}

	@media (max-width: 520px) {
		.pop {
			grid-template-columns: 1fr;
		}
	}
</style>

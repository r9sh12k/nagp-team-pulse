<script lang="ts">
	import type { Snippet } from 'svelte';

	interface Props {
		/** Percent towards the target; values above 100 show a full ring. */
		value: number | null;
		size?: number;
		thickness?: number;
		/** Ring colour (any CSS colour or var()). The track is a lighter step of the same hue. */
		color?: string;
		/** Accessible name, e.g. "Steps today". */
		label: string;
		/** Centre content; defaults to the rounded percent. */
		children?: Snippet;
	}

	let { value, size = 96, thickness, color = 'var(--tp-accent)', label, children }: Props = $props();

	const stroke = $derived(thickness ?? Math.max(4, Math.round(size / 11)));
	const r = $derived((size - stroke) / 2);
	const c = $derived(2 * Math.PI * r);
	const clamped = $derived(Math.max(0, Math.min(100, value ?? 0)));
	const done = $derived((value ?? 0) >= 100);

	// Draw from 0 on mount so the ring animates in
	let shown = $state(0);
	$effect(() => {
		const target = clamped;
		const raf = requestAnimationFrame(() => (shown = target));
		return () => cancelAnimationFrame(raf);
	});
</script>

<div
	class="ring"
	style:width="{size}px"
	style:height="{size}px"
	style:--ring={color}
	role="meter"
	aria-label={label}
	aria-valuemin={0}
	aria-valuemax={100}
	aria-valuenow={Math.round(clamped)}
>
	<svg width={size} height={size} viewBox="0 0 {size} {size}">
		<circle class="track" cx={size / 2} cy={size / 2} {r} stroke-width={stroke} />
		<circle
			class="bar"
			cx={size / 2}
			cy={size / 2}
			{r}
			stroke-width={stroke}
			stroke-dasharray={c}
			stroke-dashoffset={c * (1 - shown / 100)}
			transform="rotate(-90 {size / 2} {size / 2})"
			opacity={value === null ? 0 : 1}
		/>
	</svg>
	<div class="center" class:done style:font-size="{Math.max(11, Math.round(size / 4.6))}px">
		{#if children}
			{@render children()}
		{:else}
			<span class="num">{value === null ? '—' : `${Math.round(value)}%`}</span>
		{/if}
	</div>
</div>

<style>
	.ring {
		position: relative;
		flex: none;
	}

	svg {
		display: block;
	}

	circle {
		fill: none;
	}

	.track {
		stroke: color-mix(in srgb, var(--ring) 14%, var(--tp-surface-3));
	}

	.bar {
		stroke: var(--ring);
		stroke-linecap: round;
		transition: stroke-dashoffset 900ms var(--tp-ease);
	}

	.center {
		position: absolute;
		inset: 0;
		display: grid;
		place-items: center;
		align-content: center;
		font-weight: 600;
		letter-spacing: -0.02em;
		color: var(--tp-text);
		text-align: center;
		line-height: 1.1;
	}
</style>

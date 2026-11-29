<script lang="ts" module>
	export interface TrendPoint {
		/** Period key (2026-11-28, 2026-W48, 2026-11). */
		key: string;
		value: number | null;
		/** k-anonymity: fewer than k contributors, the number is withheld. */
		suppressed?: boolean;
		events?: number | null;
		participants?: number | null;
	}
</script>

<script lang="ts">
	import { compactTick, niceTicks, thinLabels } from '#lib/utils/scale.ts';
	import { numFull, periodLabel, unit as unitLabel } from '#lib/utils/format.ts';

	interface Props {
		points: TrendPoint[];
		kind?: 'area' | 'bar';
		height?: number;
		unit?: string;
		color?: string;
		/** Accessible summary, e.g. "Steps per day, last 30 days". */
		label: string;
		view?: 'chart' | 'table';
	}

	let {
		points,
		kind = 'area',
		height = 240,
		unit = '',
		color = 'var(--tp-viz-line)',
		label,
		view = 'chart'
	}: Props = $props();

	const uid = $props.id();
	const M = { top: 12, right: 12, bottom: 26, left: 44 };

	let width = $state(0);
	let hover = $state<number | null>(null);

	const innerW = $derived(Math.max(0, width - M.left - M.right));
	const innerH = $derived(height - M.top - M.bottom);
	const max = $derived(Math.max(0, ...points.map((p) => (p.suppressed ? 0 : (p.value ?? 0)))));
	const ticks = $derived(niceTicks(max));
	const top = $derived(ticks[ticks.length - 1] || 1);
	const n = $derived(points.length);
	const band = $derived(n > 0 ? innerW / n : 0);
	const labels = $derived(thinLabels(n, Math.max(2, Math.floor(innerW / 64))));
	const hasSuppressed = $derived(points.some((p) => p.suppressed));
	const empty = $derived(!hasSuppressed && points.every((p) => !p.value));

	const x = (i: number) => (kind === 'bar' ? band * i + band / 2 : n <= 1 ? innerW / 2 : (innerW * i) / (n - 1));
	const y = (v: number) => innerH - (v / top) * innerH;

	/** Line/area segments, broken at withheld or missing periods (never interpolate across them). */
	const segments = $derived.by(() => {
		const out: { i: number; v: number }[][] = [];
		let cur: { i: number; v: number }[] = [];
		points.forEach((p, i) => {
			if (p.suppressed || p.value === null) {
				if (cur.length) out.push(cur);
				cur = [];
			} else cur.push({ i, v: p.value });
		});
		if (cur.length) out.push(cur);
		return out;
	});

	const linePath = (seg: { i: number; v: number }[]) => seg.map((p, k) => `${k ? 'L' : 'M'}${x(p.i)},${y(p.v)}`).join('');
	const areaPath = (seg: { i: number; v: number }[]) =>
		`${linePath(seg)}L${x(seg[seg.length - 1].i)},${innerH}L${x(seg[0].i)},${innerH}Z`;

	const barW = $derived(Math.max(2, Math.min(24, band * 0.62)));
	function barPath(i: number, v: number) {
		const h = Math.max(0, innerH - y(v));
		const r = Math.min(4, barW / 2, h);
		const x0 = x(i) - barW / 2;
		const y0 = innerH - h;
		if (h <= 0) return '';
		return `M${x0},${innerH}V${y0 + r}Q${x0},${y0} ${x0 + r},${y0}H${x0 + barW - r}Q${x0 + barW},${y0} ${x0 + barW},${y0 + r}V${innerH}Z`;
	}

	function onmove(e: PointerEvent) {
		const rect = (e.currentTarget as SVGElement).getBoundingClientRect();
		const px = e.clientX - rect.left - M.left;
		if (n === 0) return;
		const i = kind === 'bar' ? Math.floor(px / band) : Math.round((px / Math.max(1, innerW)) * (n - 1));
		hover = Math.max(0, Math.min(n - 1, i));
	}

	function onkey(e: KeyboardEvent) {
		if (e.key === 'ArrowRight') hover = Math.min(n - 1, (hover ?? -1) + 1);
		else if (e.key === 'ArrowLeft') hover = Math.max(0, (hover ?? n) - 1);
		else if (e.key === 'Escape') hover = null;
		else return;
		e.preventDefault();
	}

	const hp = $derived(hover !== null ? points[hover] : null);
	const tipLeft = $derived(hover !== null ? Math.min(Math.max(M.left + x(hover), 80), width - 80) : 0);
	const fmt = (v: number | null | undefined) => (v === null || v === undefined ? '—' : numFull(v));
</script>

{#if view === 'table'}
	<div class="table-wrap">
		<table class="table">
			<caption class="sr-only">{label}</caption>
			<thead>
				<tr>
					<th>Period</th>
					<th class="right">{unit ? unitLabel(unit) : 'Value'}</th>
					{#if points.some((p) => p.participants !== undefined)}<th class="right">People</th>{/if}
				</tr>
			</thead>
			<tbody>
				{#each points as p (p.key)}
					<tr>
						<td>{periodLabel(p.key, true)}</td>
						<td class="right num">{p.suppressed ? 'Hidden' : fmt(p.value)}</td>
						{#if p.participants !== undefined}<td class="right num">{p.suppressed ? '< k' : fmt(p.participants)}</td>{/if}
					</tr>
				{/each}
			</tbody>
		</table>
	</div>
{:else}
	<div class="chart" bind:clientWidth={width} style:height="{height}px">
		{#if width > 0}
			<!-- Focusable chart: arrow keys move the same readout the pointer shows (keyboard parity) -->
			<!-- svelte-ignore a11y_no_noninteractive_tabindex, a11y_no_noninteractive_element_interactions -->
			<svg
				{width}
				{height}
				role="img"
				aria-label={label}
				tabindex="0"
				onpointermove={onmove}
				onpointerleave={() => (hover = null)}
				onkeydown={onkey}
				onblur={() => (hover = null)}
			>
				<defs>
					<pattern id="{uid}-hatch" width="6" height="6" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
						<rect width="6" height="6" fill="transparent" />
						<line x1="0" y1="0" x2="0" y2="6" stroke="var(--tp-viz-suppressed)" stroke-width="1.25" />
					</pattern>
				</defs>
				<g transform="translate({M.left},{M.top})">
					{#each ticks as t (t)}
						<line class="grid" x1="0" x2={innerW} y1={y(t)} y2={y(t)} />
						<text class="tick" x="-10" y={y(t)} dy="0.32em" text-anchor="end">{compactTick(t)}</text>
					{/each}

					{#each points as p, i (p.key)}
						{#if p.suppressed}
							<rect
								class="withheld"
								x={kind === 'bar' ? x(i) - barW / 2 : x(i) - Math.max(3, band / 2)}
								width={kind === 'bar' ? barW : Math.max(6, n > 1 ? innerW / (n - 1) : band)}
								y="0"
								height={innerH}
								fill="url(#{uid}-hatch)"
							/>
						{/if}
						{#if labels.has(i)}
							<text class="tick" x={x(i)} y={innerH + 18} text-anchor={kind === 'area' && i === n - 1 && n > 1 ? 'end' : kind === 'area' && i === 0 && n > 1 ? 'start' : 'middle'}>{periodLabel(p.key)}</text>
						{/if}
					{/each}

					{#if kind === 'area'}
						{#each segments as seg, s (s)}
							<path class="area" d={areaPath(seg)} style:fill={color} />
							<path class="line" d={linePath(seg)} style:stroke={color} />
							{#if seg.length === 1}
								<circle cx={x(seg[0].i)} cy={y(seg[0].v)} r="4" style:fill={color} class="dot" />
							{/if}
						{/each}
					{:else}
						{#each points as p, i (p.key)}
							{#if !p.suppressed && p.value}
								<path d={barPath(i, p.value)} style:fill={color} class="bar" class:dim={hover !== null && hover !== i} />
							{/if}
						{/each}
					{/if}

					<line class="axis" x1="0" x2={innerW} y1={innerH} y2={innerH} />

					{#if hover !== null && hp}
						{#if kind === 'area'}
							<line class="cross" x1={x(hover)} x2={x(hover)} y1="0" y2={innerH} />
							{#if !hp.suppressed && hp.value !== null}
								<circle cx={x(hover)} cy={y(hp.value)} r="5" style:fill={color} class="dot" />
							{/if}
						{/if}
					{/if}
				</g>
			</svg>
			{#if empty}<p class="empty">Nothing logged in this range</p>{/if}
			{#if hp && !empty}
				<div class="tip" style:left="{tipLeft}px" role="status">
					<div class="tip-k">{periodLabel(hp.key, true)}</div>
					{#if hp.suppressed}
						<div class="tip-v">Hidden for privacy</div>
						<div class="tip-s">Fewer than 5 people contributed</div>
					{:else}
						<div class="tip-v num">{fmt(hp.value)} <span>{unitLabel(unit, hp.value ?? 2)}</span></div>
						{#if hp.participants !== undefined && hp.participants !== null}
							<div class="tip-s num">{hp.participants} people</div>
						{:else if hp.events}
							<div class="tip-s num">{hp.events} {hp.events === 1 ? 'entry' : 'entries'}</div>
						{/if}
					{/if}
				</div>
			{/if}
		{/if}
	</div>
	{#if hasSuppressed}
		<p class="legend"><span class="sw" style:background-image="repeating-linear-gradient(45deg, var(--tp-viz-suppressed) 0 2px, transparent 2px 5px)"></span>Hidden — fewer than 5 people</p>
	{/if}
{/if}

<style>
	.chart {
		position: relative;
		width: 100%;
	}

	svg {
		display: block;
		overflow: visible;
		touch-action: pan-y;
	}

	svg:focus-visible {
		outline: 2px solid var(--tp-focus);
		outline-offset: 4px;
	}

	.grid {
		stroke: var(--tp-viz-grid);
		stroke-width: 1;
	}

	.axis {
		stroke: var(--tp-border-strong);
		stroke-width: 1;
	}

	.tick {
		fill: var(--tp-text-3);
		font-size: 11px;
		font-variant-numeric: tabular-nums;
	}

	.area {
		opacity: 0.1;
	}

	.line {
		fill: none;
		stroke-width: 2;
		stroke-linejoin: round;
		stroke-linecap: round;
	}

	.dot {
		stroke: var(--tp-surface);
		stroke-width: 2;
	}

	.bar {
		transition: opacity var(--tp-duration-fast) var(--tp-ease);
	}

	.bar.dim {
		opacity: 0.45;
	}

	.cross {
		stroke: var(--tp-text-3);
		stroke-width: 1;
	}

	.tip {
		position: absolute;
		top: 0;
		transform: translate(-50%, -8px);
		min-width: 140px;
		padding: 8px 10px;
		pointer-events: none;
		background: var(--tp-surface);
		border: 1px solid var(--tp-border);
		border-radius: var(--tp-radius-md);
		box-shadow: var(--tp-shadow-md);
		font-size: var(--tp-text-sm);
		z-index: 2;
	}

	.tip-k {
		color: var(--tp-text-3);
		font-size: var(--tp-text-xs);
	}

	.tip-v {
		font-weight: 600;
		font-size: var(--tp-text-lg);
	}

	.tip-v span {
		font-weight: 400;
		font-size: var(--tp-text-sm);
		color: var(--tp-text-2);
	}

	.tip-s {
		color: var(--tp-text-2);
		font-size: var(--tp-text-xs);
	}

	.empty {
		position: absolute;
		inset: 0 0 26px 44px;
		display: grid;
		place-items: center;
		color: var(--tp-text-3);
		font-size: var(--tp-text-sm);
		pointer-events: none;
	}

	.withheld {
		opacity: 0.7;
	}

	.legend {
		display: flex;
		align-items: center;
		gap: 8px;
		margin-top: var(--tp-space-2);
		font-size: var(--tp-text-xs);
		color: var(--tp-text-3);
	}

	.sw {
		width: 14px;
		height: 10px;
		border-radius: 2px;
	}
</style>

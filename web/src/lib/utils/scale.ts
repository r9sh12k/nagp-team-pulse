/** Clean axis ticks: 0 .. max rounded up to a 1/2/2.5/5 × 10^n step. */
export function niceTicks(max: number, count = 4): number[] {
	if (!Number.isFinite(max) || max <= 0) return [0, 1];
	const raw = max / count;
	const mag = 10 ** Math.floor(Math.log10(raw));
	const step = [1, 2, 2.5, 5, 10].map((m) => m * mag).find((s) => s >= raw) ?? 10 * mag;
	const top = Math.ceil(max / step) * step;
	const ticks: number[] = [];
	for (let v = 0; v <= top + step / 1e6; v += step) ticks.push(Number(v.toPrecision(12)));
	return ticks;
}

/** Indices of at most `max` evenly spaced labels, always including the last. */
export function thinLabels(length: number, max: number): Set<number> {
	if (length <= max) return new Set(Array.from({ length }, (_, i) => i));
	const step = Math.ceil(length / max);
	const out = new Set<number>();
	for (let i = length - 1; i >= 0; i -= step) out.add(i);
	return out;
}

export function compactTick(v: number): string {
	if (Math.abs(v) >= 1_000_000) return `${+(v / 1_000_000).toFixed(1)}M`;
	if (Math.abs(v) >= 10_000) return `${+(v / 1000).toFixed(1)}K`;
	return new Intl.NumberFormat().format(v);
}

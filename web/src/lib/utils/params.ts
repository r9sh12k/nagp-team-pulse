/**
 * Query-string sanitising. Filters live in the URL, so they can be hand-edited, truncated or stale (an old
 * bookmark). The API answers invalid filters with 400 — never ignores them — so the UI normalises them first
 * instead of showing an error page for a typo.
 */

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

/** A real calendar date in yyyy-MM-dd form, or null (rejects 2026-02-30, 2026-13-01, "yesterday"). */
export function validDate(value: string | null | undefined): string | null {
	if (!value || !ISO_DATE.test(value)) return null;
	const d = new Date(value + 'T00:00:00Z');
	return !Number.isNaN(d.getTime()) && d.toISOString().slice(0, 10) === value ? value : null;
}

/** Keeps only allowed values, without duplicates, in their given order. */
export function allowedValues<T extends string>(values: readonly string[], allowed: readonly T[]): T[] {
	return [...new Set(values)].filter((v): v is T => (allowed as readonly string[]).includes(v));
}

const DAY = 86_400_000;
const days = (from: string, to: string) => Math.round((Date.parse(to) - Date.parse(from)) / DAY);
const shift = (date: string, n: number) => new Date(Date.parse(date + 'T00:00:00Z') + n * DAY).toISOString().slice(0, 10);

/**
 * A usable [from, to] range: invalid parts dropped, a reversed range swapped, and a range longer than
 * `maxDays` (the API's bound, inclusive) shortened from the start so the most recent days stay in view.
 */
export function sanitizeRange(
	from: string | null | undefined,
	to: string | null | undefined,
	maxDays = 366
): { from: string | null; to: string | null } {
	let f = validDate(from);
	let t = validDate(to);
	if (f && t && f > t) [f, t] = [t, f];
	if (f && t && days(f, t) > maxDays - 1) f = shift(t, -(maxDays - 1));
	return { from: f, to: t };
}

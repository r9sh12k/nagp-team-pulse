/** Formatting helpers. Pure and locale-aware; every number in the UI goes through here. */

const LOCALE = undefined; // the browser's locale

const full = new Intl.NumberFormat(LOCALE, { maximumFractionDigits: 1 });
const compact = new Intl.NumberFormat(LOCALE, { notation: 'compact', maximumFractionDigits: 1 });

export function num(value: number | null | undefined): string {
	if (value === null || value === undefined || Number.isNaN(value)) return '—';
	return Math.abs(value) >= 10_000 ? compact.format(value) : full.format(value);
}

export function numFull(value: number | null | undefined): string {
	if (value === null || value === undefined || Number.isNaN(value)) return '—';
	return full.format(value);
}

export function pct(value: number | null | undefined): string {
	if (value === null || value === undefined) return '—';
	return `${Math.round(value)}%`;
}

const UNIT_LABELS: Record<string, [string, string]> = {
	STEPS: ['step', 'steps'],
	MINUTES: ['min', 'min'],
	MIN: ['min', 'min'],
	HOURS: ['hr', 'hrs'],
	KM: ['km', 'km'],
	KILOMETERS: ['km', 'km'],
	ML: ['ml', 'ml'],
	LITERS: ['L', 'L'],
	GLASSES: ['glass', 'glasses'],
	COUNT: ['', ''],
	SESSIONS: ['session', 'sessions'],
	TIMES: ['time', 'times']
};

export function unit(code: string | null | undefined, value = 2): string {
	if (!code) return '';
	const known = UNIT_LABELS[code.toUpperCase()];
	if (known) return value === 1 ? known[0] : known[1];
	return code.toLowerCase().replace(/_/g, ' ');
}

export function qty(value: number | null | undefined, unitCode?: string | null): string {
	const u = unit(unitCode, value ?? 2);
	return u ? `${num(value)} ${u}` : num(value);
}

/* ---- dates ---- */

/** yyyy-MM-dd of "now" in an IANA zone (the employee's profile timezone). */
export function todayIn(timeZone?: string | null): string {
	try {
		return new Intl.DateTimeFormat('en-CA', { timeZone: timeZone || undefined }).format(new Date());
	} catch {
		return new Intl.DateTimeFormat('en-CA').format(new Date());
	}
}

export function addDays(isoDate: string, days: number): string {
	const d = new Date(isoDate + 'T00:00:00Z');
	d.setUTCDate(d.getUTCDate() + days);
	return d.toISOString().slice(0, 10);
}

export function daysBetween(from: string, to: string): number {
	return Math.round((Date.parse(to + 'T00:00:00Z') - Date.parse(from + 'T00:00:00Z')) / 86_400_000);
}

/*
 * Local dates (yyyy-MM-dd) are calendar days and are formatted as such (UTC, no shifting). Instants are shown in
 * the employee's profile timezone — the same zone the backend uses to assign entries to days — so an entry
 * logged at 00:30 never appears under one day with another day's date. Falls back to the browser's zone.
 */
let displayZone: string | undefined;

export function setDisplayTimeZone(zone: string | null | undefined) {
	try {
		displayZone = zone ? new Intl.DateTimeFormat('en', { timeZone: zone }).resolvedOptions().timeZone : undefined;
	} catch {
		displayZone = undefined; // unknown IANA zone in the profile: use the browser's
	}
	cache.clear();
}

const cache = new Map<string, Intl.DateTimeFormat>();
function fmt(key: string, opts: Intl.DateTimeFormatOptions, zone: string | undefined) {
	const k = `${key}|${zone ?? ''}`;
	let f = cache.get(k);
	if (!f) cache.set(k, (f = new Intl.DateTimeFormat(LOCALE, { ...opts, timeZone: zone })));
	return f;
}

const DAY_OPTS: Intl.DateTimeFormatOptions = { month: 'short', day: 'numeric' };
const DAY_YEAR_OPTS: Intl.DateTimeFormatOptions = { month: 'short', day: 'numeric', year: 'numeric' };

export function date(iso: string | null | undefined, withYear = false): string {
	if (!iso) return '—';
	const localDate = iso.length === 10;
	const d = new Date(localDate ? iso + 'T00:00:00Z' : iso);
	if (Number.isNaN(d.getTime())) return iso;
	const opts = withYear ? DAY_YEAR_OPTS : DAY_OPTS;
	return fmt(withYear ? 'dy' : 'd', opts, localDate ? 'UTC' : displayZone).format(d);
}

export function dateRange(from: string | null | undefined, to: string | null | undefined): string {
	if (!from) return '—';
	const sameYear = from.slice(0, 4) === (to ?? from).slice(0, 4);
	return `${date(from, !sameYear)} – ${date(to, true)}`;
}

export function weekday(iso: string): string {
	return fmt('wd', { weekday: 'short' }, 'UTC').format(new Date(iso + 'T00:00:00Z'));
}

export function time(iso: string): string {
	return fmt('t', { hour: 'numeric', minute: '2-digit' }, displayZone).format(new Date(iso));
}

export function dateTime(iso: string | null | undefined): string {
	return iso ? fmt('dt', { month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' }, displayZone).format(new Date(iso)) : '—';
}

/** Hour of day (0–23) now, in the display zone. */
export function hourNow(now = new Date()): number {
	return Number(fmt('h', { hour: 'numeric', hourCycle: 'h23' }, displayZone).format(now)) % 24;
}

const rtf = new Intl.RelativeTimeFormat(LOCALE, { numeric: 'auto', style: 'short' });

export function relative(iso: string | null | undefined, now = Date.now()): string {
	if (!iso) return '';
	const seconds = (Date.parse(iso) - now) / 1000;
	// A few minutes in the future is clock skew between this device and the servers, not a future event
	if (seconds > 0 && seconds < 300) return 'just now';
	const abs = Math.abs(seconds);
	if (abs < 45) return 'just now';
	if (abs < 3600) return rtf.format(Math.round(seconds / 60), 'minute');
	if (abs < 86_400) return rtf.format(Math.round(seconds / 3600), 'hour');
	if (abs < 7 * 86_400) return rtf.format(Math.round(seconds / 86_400), 'day');
	return dateTime(iso);
}

/** Insight period keys: 2026-11-28 (day), 2026-W48 (week), 2026-11 (month). */
export function periodLabel(key: string, long = false): string {
	if (/^\d{4}-\d{2}-\d{2}$/.test(key)) return long ? date(key, true) : date(key);
	const week = /^(\d{4})-W(\d{1,2})$/.exec(key);
	if (week) return long ? `Week ${Number(week[2])}, ${week[1]}` : `W${Number(week[2])}`;
	if (/^\d{4}-\d{2}$/.test(key)) {
		const d = new Date(key + '-01T00:00:00Z');
		return fmt(long ? 'my' : 'm', long ? { month: 'short', year: 'numeric' } : { month: 'short' }, 'UTC').format(d);
	}
	return key;
}

export function greeting(hour = hourNow()): string {
	if (hour < 5) return 'Good evening';
	if (hour < 12) return 'Good morning';
	if (hour < 18) return 'Good afternoon';
	return 'Good evening';
}

export function initials(name: string | null | undefined): string {
	const parts = (name ?? '').trim().split(/\s+/).filter(Boolean);
	if (parts.length === 0) return '?';
	return (parts[0][0] + (parts.length > 1 ? parts[parts.length - 1][0] : '')).toUpperCase();
}

export function plural(n: number, one: string, many = one + 's'): string {
	return `${numFull(n)} ${n === 1 ? one : many}`;
}

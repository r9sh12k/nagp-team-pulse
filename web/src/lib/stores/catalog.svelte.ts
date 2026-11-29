import { habits } from '#lib/api/endpoints.ts';
import type { ActivityType } from '#lib/api/types.ts';

const SERIES = 8;

/** Activity type catalog, loaded once per session. Colour slot follows the type's catalog position. */
class Catalog {
	types = $state<ActivityType[]>([]);
	loaded = $state(false);
	#pending: Promise<void> | null = null;

	active = $derived(this.types.filter((t) => t.active));
	byCode = $derived(new Map(this.types.map((t) => [t.code, t])));
	#slots = $derived(new Map([...this.types].sort((a, b) => a.code.localeCompare(b.code)).map((t, i) => [t.code, i])));

	ensure(): Promise<void> {
		if (this.loaded) return Promise.resolve();
		this.#pending ??= habits
			.activityTypes({ includeInactive: true })
			.then((types) => {
				this.types = types;
				this.loaded = true;
			})
			.catch(() => {
				// A user without catalog access still gets a usable app; retry on next ensure()
			})
			.finally(() => (this.#pending = null));
		return this.#pending ?? Promise.resolve();
	}

	refresh() {
		this.loaded = false;
		return this.ensure();
	}

	name(code: string | null | undefined): string {
		if (!code) return '';
		return this.byCode.get(code)?.name ?? humanize(code);
	}

	/** CSS colour for a type: fixed categorical slot, a neutral for everything past slot 8. */
	color(code: string | null | undefined): string {
		const slot = code ? this.#slots.get(code) : undefined;
		return slot === undefined || slot >= SERIES ? 'var(--tp-series-other)' : `var(--tp-series-${slot + 1})`;
	}
}

export function humanize(code: string): string {
	const s = code.replace(/_/g, ' ').toLowerCase();
	return s.charAt(0).toUpperCase() + s.slice(1);
}

export const catalog = new Catalog();

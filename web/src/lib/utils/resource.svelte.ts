import { untrack } from 'svelte';

/**
 * Reactive async data for a component, built on runes: `fn` runs in an effect, so every reactive value it
 * reads synchronously (filters, route params) becomes a dependency. A change aborts the in-flight request
 * and starts a new one; stale responses are dropped. Must be created during component initialisation.
 */
export interface Resource<T> {
	readonly data: T | undefined;
	readonly error: unknown;
	/** True while the first or a dependency-triggered load is in flight. */
	readonly loading: boolean;
	/** True while a background reload (data already shown) is in flight. */
	readonly refreshing: boolean;
	reload(): void;
	/** Optimistic local update of the cached value. */
	set(value: T): void;
}

export function resource<T>(fn: (signal: AbortSignal) => Promise<T>, opts: { keepPrevious?: boolean } = {}): Resource<T> {
	let data = $state<T | undefined>(undefined);
	let error = $state<unknown>(undefined);
	let loading = $state(true);
	let refreshing = $state(false);
	let tick = $state(0);
	let background = false;

	$effect(() => {
		void tick;
		const ctrl = new AbortController();
		const isBackground = background;
		background = false;
		// With keepPrevious, a dependency change while data is on screen refreshes in place (no skeleton flash)
		if (isBackground || (opts.keepPrevious && untrack(() => data) !== undefined)) refreshing = true;
		else {
			loading = true;
			if (!opts.keepPrevious) data = undefined;
		}
		error = undefined;
		fn(ctrl.signal).then(
			(value) => {
				if (ctrl.signal.aborted) return;
				data = value;
				loading = false;
				refreshing = false;
			},
			(err) => {
				if (ctrl.signal.aborted) return;
				error = err;
				loading = false;
				refreshing = false;
			}
		);
		return () => ctrl.abort();
	});

	return {
		get data() {
			return data;
		},
		get error() {
			return error;
		},
		get loading() {
			return loading;
		},
		get refreshing() {
			return refreshing;
		},
		reload() {
			background = data !== undefined;
			tick++;
		},
		set(value: T) {
			data = value;
		}
	};
}

import { goto } from '$app/navigation';
import { page } from '$app/state';

/**
 * Filters live in the URL (shareable, back-button friendly). Pages derive their filter values from
 * `page.url`, so updating the query string is all it takes to re-run the dependent resources.
 */
export type ParamValue = string | string[] | number | boolean | null | undefined;

export function setParams(updates: Record<string, ParamValue>) {
	const url = new URL(page.url.href);
	for (const [key, value] of Object.entries(updates)) {
		url.searchParams.delete(key);
		if (Array.isArray(value)) value.forEach((v) => url.searchParams.append(key, v));
		else if (value !== null && value !== undefined && value !== '' && value !== false)
			url.searchParams.set(key, String(value));
	}
	if (url.search === page.url.search) return;
	goto(url, { replace: true, reset: false });
}

export function param(name: string): string | null {
	return page.url.searchParams.get(name);
}

export function params(name: string): string[] {
	return page.url.searchParams.getAll(name);
}

/** Debounces a function (search-as-you-type). */
export function debounce<A extends unknown[]>(fn: (...args: A) => void, ms = 250) {
	let t: ReturnType<typeof setTimeout> | undefined;
	return (...args: A) => {
		clearTimeout(t);
		t = setTimeout(() => fn(...args), ms);
	};
}

import type { Problem } from './types';

/**
 * The only HTTP client of the SPA. Same-origin calls to the BFF: the browser sends the HttpOnly session
 * cookie, we echo the CSRF cookie in a header on writes, and errors arrive as RFC 9457 Problem Details.
 * The SPA never sees an access token (ADR-005).
 */

export class ApiError extends Error {
	readonly status: number;
	readonly problem: Problem;

	constructor(status: number, problem: Problem) {
		super(problem.detail || problem.title || `Request failed (${status})`);
		this.name = 'ApiError';
		this.status = status;
		this.problem = problem;
	}

	/** Field errors keyed by field name, for inline form messages. */
	get fieldErrors(): Record<string, string> {
		const out: Record<string, string> = {};
		for (const e of this.problem.errors ?? []) {
			if (e.field && !out[e.field]) out[e.field] = e.message ?? 'Invalid value';
		}
		return out;
	}
}

export type Query = Record<string, string | number | boolean | null | undefined | (string | number)[]>;

export interface RequestOptions {
	query?: Query;
	body?: unknown;
	headers?: Record<string, string>;
	signal?: AbortSignal;
	/** Adds an Idempotency-Key header (required on creating POSTs: activities, enrollments). */
	idempotencyKey?: string;
	/** Entity version for If-Match on PATCH/PUT (optimistic concurrency → 412 on mismatch). */
	version?: number;
}

const CSRF_COOKIE = 'XSRF-TOKEN';
const CSRF_HEADER = 'X-XSRF-TOKEN';
const SAFE = new Set(['GET', 'HEAD', 'OPTIONS']);

let csrfFallback: string | null = null;
let onUnauthorized: (() => void) | null = null;

/** Token from /bff/me, used when the cookie is not readable yet (first write right after login). */
export function setCsrfToken(token: string | null) {
	csrfFallback = token;
}

/** Called once when any request answers 401: the session expired or was revoked. */
export function setUnauthorizedHandler(handler: () => void) {
	onUnauthorized = handler;
}

export function readCookie(name: string): string | null {
	if (typeof document === 'undefined') return null;
	const match = document.cookie.split('; ').find((c) => c.startsWith(name + '='));
	return match ? decodeURIComponent(match.slice(name.length + 1)) : null;
}

export function csrfToken(): string | null {
	return readCookie(CSRF_COOKIE) ?? csrfFallback;
}

export function buildUrl(path: string, query?: Query): string {
	const params = new URLSearchParams();
	for (const [key, value] of Object.entries(query ?? {})) {
		if (value === undefined || value === null || value === '') continue;
		if (Array.isArray(value)) value.forEach((v) => params.append(key, String(v)));
		else params.append(key, String(value));
	}
	const qs = params.toString();
	return qs ? `${path}?${qs}` : path;
}

async function parseBody(res: Response): Promise<unknown> {
	if (res.status === 204) return null;
	const text = await res.text();
	if (!text) return null;
	try {
		return JSON.parse(text);
	} catch {
		return text;
	}
}

function wait(ms: number, signal?: AbortSignal) {
	return new Promise<void>((resolve, reject) => {
		const t = setTimeout(resolve, ms);
		signal?.addEventListener('abort', () => {
			clearTimeout(t);
			reject(signal.reason);
		});
	});
}

export async function request<T>(method: string, path: string, opts: RequestOptions = {}): Promise<T> {
	const headers: Record<string, string> = { Accept: 'application/json, application/problem+json', ...opts.headers };
	let body: BodyInit | undefined;
	if (opts.body instanceof FormData) {
		body = opts.body;
	} else if (opts.body !== undefined) {
		headers['Content-Type'] = 'application/json';
		body = JSON.stringify(opts.body);
	}
	if (!SAFE.has(method)) {
		const token = csrfToken();
		if (token) headers[CSRF_HEADER] = token;
	}
	if (opts.idempotencyKey) headers['Idempotency-Key'] = opts.idempotencyKey;
	if (opts.version !== undefined) headers['If-Match'] = `"${opts.version}"`;

	const url = buildUrl(path, opts.query);
	// GETs are retried once on 503 (BFF circuit open), honouring Retry-After; writes never are.
	for (let attempt = 0; ; attempt++) {
		const res = await fetch(url, { method, headers, body, credentials: 'same-origin', signal: opts.signal });
		if (res.ok) return (await parseBody(res)) as T;

		if (res.status === 503 && SAFE.has(method) && attempt === 0) {
			const retryAfter = Number(res.headers.get('Retry-After') ?? '2');
			await wait(Math.min(Number.isFinite(retryAfter) ? retryAfter : 2, 5) * 1000, opts.signal);
			continue;
		}
		if (res.status === 401) onUnauthorized?.();

		const parsed = await parseBody(res);
		const problem: Problem =
			parsed && typeof parsed === 'object' ? (parsed as Problem) : { status: res.status, title: res.statusText };
		throw new ApiError(res.status, problem);
	}
}

export const http = {
	get: <T>(path: string, opts?: RequestOptions) => request<T>('GET', path, opts),
	post: <T>(path: string, body?: unknown, opts?: RequestOptions) => request<T>('POST', path, { ...opts, body }),
	put: <T>(path: string, body?: unknown, opts?: RequestOptions) => request<T>('PUT', path, { ...opts, body }),
	patch: <T>(path: string, body?: unknown, opts?: RequestOptions) => request<T>('PATCH', path, { ...opts, body }),
	del: <T = void>(path: string, opts?: RequestOptions) => request<T>('DELETE', path, opts)
};

/** A friendly one-liner for toasts: Problem detail first, then a status-based fallback. */
export function describeError(err: unknown): string {
	if (err instanceof ApiError) {
		if (err.problem.detail) return err.problem.detail;
		switch (err.status) {
			case 403:
				return 'You don’t have permission to do that.';
			case 404:
				return 'Not found.';
			case 409:
				return 'That conflicts with the current state. Refresh and try again.';
			case 412:
				return 'Someone else changed this. Refresh and try again.';
			case 429:
				return 'Too many requests. Please wait a moment.';
			case 503:
				return 'The service is temporarily unavailable.';
			default:
				return err.problem.title ?? 'Something went wrong.';
		}
	}
	if (err instanceof DOMException && err.name === 'AbortError') return 'Cancelled.';
	return 'Network error. Check your connection.';
}

export function newIdempotencyKey(): string {
	return crypto.randomUUID();
}

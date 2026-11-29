import { describe, expect, it } from 'vitest';
import { allowedValues, sanitizeRange, validDate } from './params';

describe('params', () => {
	it('accepts only real calendar dates', () => {
		expect(validDate('2026-11-28')).toBe('2026-11-28');
		expect(validDate('2024-02-29')).toBe('2024-02-29');
		expect(validDate('2026-02-30')).toBeNull();
		expect(validDate('2026-13-01')).toBeNull();
		expect(validDate('yesterday')).toBeNull();
		expect(validDate('')).toBeNull();
		expect(validDate(null)).toBeNull();
	});

	it('keeps allowed values once', () => {
		expect(allowedValues(['ACTIVE', 'BOGUS', 'ACTIVE', 'PAUSED'], ['ACTIVE', 'PAUSED', 'ARCHIVED'] as const)).toEqual(['ACTIVE', 'PAUSED']);
	});

	it('repairs ranges instead of failing', () => {
		expect(sanitizeRange('2026-11-28', '2026-11-01')).toEqual({ from: '2026-11-01', to: '2026-11-28' });
		expect(sanitizeRange('garbage', '2026-11-28')).toEqual({ from: null, to: '2026-11-28' });
		expect(sanitizeRange('2023-01-01', '2026-11-28')).toEqual({ from: '2025-11-28', to: '2026-11-28' });
		expect(sanitizeRange('2025-11-28', '2026-11-28', 366)).toEqual({ from: '2025-11-28', to: '2026-11-28' });
	});
});

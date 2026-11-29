import { describe, expect, it } from 'vitest';
import { addDays, date, dateTime, daysBetween, hourNow, initials, periodLabel, qty, relative, setDisplayTimeZone, unit } from './format';

describe('format', () => {
	it('labels insight period keys by granularity', () => {
		expect(periodLabel('2026-W48')).toBe('W48');
		expect(periodLabel('2026-W48', true)).toBe('Week 48, 2026');
		expect(periodLabel('2026-11-28')).toMatch(/28/);
		expect(periodLabel('2026-11')).toMatch(/Nov/);
	});

	it('does calendar arithmetic on local dates without timezone drift', () => {
		expect(addDays('2026-02-28', 1)).toBe('2026-03-01');
		expect(addDays('2026-01-01', -1)).toBe('2025-12-31');
		expect(daysBetween('2026-11-01', '2026-11-28')).toBe(27);
	});

	it('pluralises units', () => {
		expect(unit('STEPS', 1)).toBe('step');
		expect(unit('MINUTES')).toBe('min');
		expect(unit('CUSTOM_THING')).toBe('custom thing');
		expect(qty(8000, 'STEPS')).toMatch(/8.?000 steps/);
	});

	it('describes recent instants relatively', () => {
		const now = Date.parse('2026-11-28T12:00:00Z');
		expect(relative('2026-11-28T11:59:40Z', now)).toBe('just now');
		expect(relative('2026-11-28T11:00:00Z', now)).toMatch(/1 hr|hour/);
	});

	it('shows instants in the profile timezone, local dates as calendar days', () => {
		setDisplayTimeZone('Asia/Kolkata');
		expect(date('2026-11-28T20:00:00Z')).toMatch(/29/); // 01:30 on the 29th in India
		expect(date('2026-11-28')).toMatch(/28/); // a local date never shifts
		expect(hourNow(new Date('2026-11-28T20:00:00Z'))).toBe(1);
		setDisplayTimeZone('America/Los_Angeles');
		expect(date('2026-11-28T05:00:00Z')).toMatch(/27/);
		setDisplayTimeZone('Not/AZone');
		expect(dateTime('2026-11-28T05:00:00Z')).not.toBe('—');
		setDisplayTimeZone(null);
	});

	it('treats small future skew as now', () => {
		const now = Date.parse('2026-11-28T12:00:00Z');
		expect(relative('2026-11-28T12:02:00Z', now)).toBe('just now');
	});

	it('derives initials', () => {
		expect(initials('Ada Lovelace')).toBe('AL');
		expect(initials('admin')).toBe('A');
		expect(initials('')).toBe('?');
	});
});

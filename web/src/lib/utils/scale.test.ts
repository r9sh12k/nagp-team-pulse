import { describe, expect, it } from 'vitest';
import { compactTick, niceTicks, thinLabels } from './scale';

describe('scale', () => {
	it('rounds the axis up to clean steps', () => {
		expect(niceTicks(9000)).toEqual([0, 2500, 5000, 7500, 10000]);
		expect(niceTicks(37)).toEqual([0, 10, 20, 30, 40]);
		expect(niceTicks(0)).toEqual([0, 1]);
	});

	it('keeps the last label when thinning', () => {
		const idx = thinLabels(30, 6);
		expect(idx.has(29)).toBe(true);
		expect(idx.size).toBeLessThanOrEqual(6);
	});

	it('compacts only from 10K', () => {
		expect(compactTick(2500)).toBe('2,500');
		expect(compactTick(20000)).toBe('20K');
	});
});

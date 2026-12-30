import assert from 'node:assert/strict';
import { test } from 'node:test';
import { monthStart, storeDay } from "./dates.js";
test('the store day follows Guayaquil, not UTC', () => {
    assert.equal(storeDay(new Date('2026-12-29T03:30:00Z')), '2026-12-28');
    assert.equal(storeDay(new Date('2026-12-29T05:30:00Z')), '2026-12-29');
    assert.equal(storeDay('2026-12-28T15:00:00Z'), '2026-12-28');
});
test('month start keeps the year and month', () => {
    assert.equal(monthStart('2026-12-28'), '2026-12-01');
});

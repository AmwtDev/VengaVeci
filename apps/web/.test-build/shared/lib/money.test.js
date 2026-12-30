import assert from 'node:assert/strict';
import { test } from 'node:test';
import { centsToInput, formatCents, parseCents } from "./money.js";
test('parses prices the way a shopkeeper types them', () => {
    assert.equal(parseCents('1'), 100);
    assert.equal(parseCents('1.5'), 150);
    assert.equal(parseCents('1,50'), 150);
    assert.equal(parseCents('$ 2.25'), 225);
    assert.equal(parseCents('0.1'), 10);
    assert.equal(parseCents('0.29'), 29);
});
test('rejects text that is not a price', () => {
    for (const text of ['', 'abc', '1.234', '-1', '1.2.3', '.5'])
        assert.equal(parseCents(text), null, text);
});
test('formats cents as US dollars', () => {
    assert.match(formatCents(1050), /10[,.]50/);
    assert.match(formatCents(1050), /\$/);
    assert.equal(centsToInput(1050), '10.50');
    assert.equal(centsToInput(5), '0.05');
});

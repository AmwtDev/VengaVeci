import assert from 'node:assert/strict';
import { test } from 'node:test';
import { stockLevel } from "./inventory.js";
test('stock levels', () => {
    assert.equal(stockLevel(undefined), 'unknown');
    assert.equal(stockLevel(-1000), 'out');
    assert.equal(stockLevel(0), 'out');
    assert.equal(stockLevel(5000), 'low');
    assert.equal(stockLevel(5001), 'ok');
});

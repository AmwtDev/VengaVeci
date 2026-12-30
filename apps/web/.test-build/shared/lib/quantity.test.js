import assert from 'node:assert/strict';
import { test } from 'node:test';
import { formatQuantity, fromApiQuantity, lineTotalCents, parseQuantity, toApiQuantity } from "./quantity.js";
test('parses whole and decimal quantities into thousandths', () => {
    assert.equal(parseQuantity('2'), 2000);
    assert.equal(parseQuantity('0,5'), 500);
    assert.equal(parseQuantity('1.255'), 1255);
    assert.equal(parseQuantity('0'), null);
    assert.equal(parseQuantity('1.2345'), null);
    assert.equal(parseQuantity('-1'), null);
});
test('round trips through the API', () => {
    assert.equal(toApiQuantity(1500), 1.5);
    assert.equal(fromApiQuantity(1.5), 1500);
    assert.equal(fromApiQuantity('2.000'), 2000);
    assert.equal(fromApiQuantity(-3), -3000);
});
test('line totals round half up to the cent', () => {
    assert.equal(lineTotalCents(3000, 25), 75);
    assert.equal(lineTotalCents(1500, 65), 98); // 97.5 -> 98
    assert.equal(lineTotalCents(333, 100), 33); // 33.3 -> 33
});
test('formats quantities for people', () => {
    assert.match(formatQuantity(1500), /1[,.]5/);
});

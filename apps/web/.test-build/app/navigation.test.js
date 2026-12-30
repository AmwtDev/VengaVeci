import assert from 'node:assert/strict';
import { test } from 'node:test';
import { homeFor, itemsFor } from "./navigation.js";
import { primaryRole } from "./session.js";
test('the cashier sees only what the APIs let a cashier do', () => {
    assert.deepEqual(itemsFor('CASHIER').map((item) => item.path), ['/caja', '/ventas', '/bodega', '/mermas']);
    assert.equal(homeFor('CASHIER'), '/caja');
});
test('the owner sees every shop page', () => {
    assert.equal(itemsFor('OWNER').length, 8);
    assert.equal(homeFor('OWNER'), '/');
});
test('the strongest role wins', () => {
    assert.equal(primaryRole(['CUSTOMER', 'OWNER']), 'OWNER');
    assert.equal(primaryRole(['CASHIER']), 'CASHIER');
    assert.equal(primaryRole([]), 'CUSTOMER');
});

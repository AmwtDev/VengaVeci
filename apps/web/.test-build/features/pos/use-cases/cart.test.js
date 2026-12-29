import assert from 'node:assert/strict';
import { test } from 'node:test';
import { addProduct, cartTotal, changeDue, itemCount, MAX_LINES, MAX_QUANTITY, quickCashOptions, refreshPrices, setQuantity, toSaleRequest, } from "./cart.js";
const bread = { productId: 'p1', name: 'Pan de yuca', priceCents: 25, unitShort: 'u', decimals: false };
const cheese = { productId: 'p2', name: 'Queso fresco', priceCents: 450, unitShort: 'kg', decimals: true };
test('adding the same product twice adds to its line', () => {
    const cart = addProduct(addProduct([], bread), bread);
    assert.equal(cart.length, 1);
    assert.equal(cart[0].quantity, 2000);
    assert.equal(cartTotal(cart), 50);
});
test('decimal quantities total half up to the cent', () => {
    const cart = setQuantity(addProduct(addProduct([], bread, 3000), cheese), 'p2', 333);
    assert.equal(cartTotal(cart), 75 + 150); // 0.333 kg x $4.50 = 1.4985 -> 1.50
    assert.equal(itemCount(cart), 4);
});
test('a quantity of zero removes the line, and lines and quantities have limits', () => {
    assert.deepEqual(setQuantity(addProduct([], bread), 'p1', 0), []);
    assert.equal(setQuantity(addProduct([], bread), 'p1', MAX_QUANTITY + 5)[0].quantity, MAX_QUANTITY);
    let cart = addProduct([], bread);
    for (let index = 0; index < MAX_LINES + 5; index++)
        cart = addProduct(cart, { ...bread, productId: `x${index}` });
    assert.equal(cart.length, MAX_LINES);
});
test('change is shown only when the cash covers the total', () => {
    assert.equal(changeDue(275, 500), 225);
    assert.equal(changeDue(275, 200), null);
    assert.equal(changeDue(275, null), null);
    assert.deepEqual(quickCashOptions(275), [275, 300, 500, 1000]);
    assert.deepEqual(quickCashOptions(2000), [2000, 5000, 10000]);
});
test('a price change updates the note and says which products changed', () => {
    const cart = addProduct(addProduct([], bread), cheese);
    const result = refreshPrices(cart, new Map([['p1', 30]]));
    assert.deepEqual(result.changed, ['Pan de yuca']);
    assert.deepEqual(result.gone, ['Queso fresco']);
    assert.equal(result.cart[0].unitPriceCents, 30);
});
test('the sale request sends API quantities and the shown prices', () => {
    const request = toSaleRequest(setQuantity(addProduct([], cheese), 'p2', 1250), 'store-1', new Date('2026-12-28T15:00:00Z'));
    assert.deepEqual(request, {
        storeId: 'store-1',
        paymentMethod: 'CASH',
        clientOccurredAt: '2026-12-28T15:00:00.000Z',
        items: [{ productId: 'p2', quantity: 1.25, clientUnitPriceCents: 450 }],
    });
    assert.equal('storeId' in toSaleRequest([], undefined), false);
});

import assert from 'node:assert/strict';
import { test } from 'node:test';
import { categoryHue, initials, matchesSearch } from "./catalog.js";
test('initials skip short joining words', () => {
    assert.equal(initials('Pan de yuca'), 'PY');
    assert.equal(initials('Leche'), 'L');
    assert.equal(initials('Arroz Flor 1 libra'), 'AF');
    assert.equal(initials('Coca-Cola 500 ml'), 'CC');
    assert.equal(initials('Mantequilla 250 g'), 'M');
    assert.equal(initials('123'), '·');
});
test('search ignores accents and case', () => {
    assert.ok(matchesSearch({ name: 'Plátano verde', description: null }, 'platano'));
    assert.ok(matchesSearch({ name: 'Queso', description: 'de hoja' }, 'HOJA'));
    assert.ok(!matchesSearch({ name: 'Queso', description: null }, 'leche'));
    assert.ok(matchesSearch({ name: 'Queso', description: null }, '  '));
});
test('a category always gets the same colour', () => {
    assert.equal(categoryHue('BAKERY'), categoryHue('BAKERY'));
});

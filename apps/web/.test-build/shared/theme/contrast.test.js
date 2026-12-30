import assert from 'node:assert/strict';
import { test } from 'node:test';
import { contrastRatio } from "./contrast.js";
import { colors, contrastRules, cssVariable } from "./tokens.js";
test('known WCAG reference values', () => {
    assert.equal(Number(contrastRatio('#000000', '#ffffff').toFixed(2)), 21);
    assert.equal(Number(contrastRatio('#777777', '#ffffff').toFixed(2)), 4.48);
});
for (const [foreground, background, minimum, usage] of contrastRules) {
    test(`${foreground} on ${background} is readable (${usage})`, () => {
        const ratio = contrastRatio(colors[foreground], colors[background]);
        assert.ok(ratio >= minimum, `${foreground} on ${background} is ${ratio.toFixed(2)}:1, needs ${minimum}:1`);
    });
}
test('every token maps to a kebab-case CSS variable', () => {
    assert.equal(cssVariable('inkMuted'), '--ink-muted');
    assert.equal(cssVariable('paper'), '--paper');
});

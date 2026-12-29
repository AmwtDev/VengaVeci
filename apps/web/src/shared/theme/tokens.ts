/**
 * Colour tokens, the single source for the CSS variables (applied in main.tsx)
 * and for the contrast checks in contrast.test.ts.
 *
 * The palette keeps the brand green, lime and coral of the first web slice and
 * adds the colours of a tienda de barrio: the cream of a painted wall, maize
 * yellow, and the blue of the Pacific. Every text colour is checked against
 * every surface it is used on (WCAG 2.2: 4.5:1 for text, 3:1 for borders and
 * icons that carry meaning).
 */
export const colors = {
  // Surfaces
  paper: '#f6f3ea',
  surface: '#fffdf7',
  sunken: '#efeadc',
  // Text and lines
  ink: '#1f2a24',
  inkMuted: '#58635b',
  line: '#e2dccb',
  lineStrong: '#7d877c',
  // Brand: the green of a hand-painted shop sign
  brand: '#244d3d',
  brandStrong: '#1c3c30',
  onBrand: '#ffffff',
  brandTint: '#eef5d2',
  onBrandDark: '#fffdf7',
  onBrandDarkMuted: '#c9d6cd',
  // Accents
  lime: '#d9f06d',
  maize: '#f2c230',
  coral: '#f0785b',
  pacific: '#1f4e8c',
  // Status: text colour on its tint
  success: '#2e6b3c',
  successTint: '#e3f0de',
  warning: '#8a5300',
  warningTint: '#fbefd0',
  danger: '#b03a22',
  dangerTint: '#fbe4dc',
  info: '#1f4e8c',
  infoTint: '#e0e9f5',
  onDanger: '#ffffff',
} as const;

export type ColorToken = keyof typeof colors;

/** Pairs that must stay readable: [foreground, background, minimum ratio, where]. */
export const contrastRules: ReadonlyArray<readonly [ColorToken, ColorToken, number, string]> = [
  ['ink', 'paper', 4.5, 'body text'],
  ['ink', 'surface', 4.5, 'text on cards'],
  ['ink', 'sunken', 4.5, 'text on wells and inputs'],
  ['inkMuted', 'paper', 4.5, 'secondary text'],
  ['inkMuted', 'surface', 4.5, 'secondary text on cards'],
  ['inkMuted', 'sunken', 4.5, 'secondary text on wells'],
  ['brand', 'paper', 4.5, 'links and brand text'],
  ['brand', 'surface', 4.5, 'links on cards'],
  ['brand', 'brandTint', 4.5, 'selected navigation'],
  ['onBrand', 'brand', 4.5, 'primary buttons'],
  ['onBrand', 'brandStrong', 4.5, 'primary buttons, hover'],
  ['onBrandDark', 'brandStrong', 4.5, 'sidebar text'],
  ['onBrandDarkMuted', 'brandStrong', 4.5, 'sidebar secondary text'],
  ['lime', 'brandStrong', 4.5, 'active item in the sidebar'],
  ['ink', 'lime', 4.5, 'price tags and accent buttons'],
  ['ink', 'maize', 4.5, 'maize highlights'],
  ['ink', 'coral', 4.5, 'coral highlights'],
  ['onBrand', 'pacific', 4.5, 'pacific labels'],
  ['success', 'successTint', 4.5, 'success badges'],
  ['warning', 'warningTint', 4.5, 'warning badges'],
  ['danger', 'dangerTint', 4.5, 'error badges'],
  ['info', 'infoTint', 4.5, 'information badges'],
  ['success', 'surface', 4.5, 'success text on cards'],
  ['warning', 'surface', 4.5, 'warning text on cards'],
  ['danger', 'surface', 4.5, 'error text on cards'],
  ['onDanger', 'danger', 4.5, 'destructive buttons'],
  ['lineStrong', 'surface', 3, 'input borders'],
  ['lineStrong', 'paper', 3, 'input borders on the page'],
  ['brand', 'paper', 3, 'focus ring'],
];

/** CSS custom property name for a token: inkMuted -> --ink-muted. */
export function cssVariable(token: ColorToken): string {
  return `--${token.replace(/[A-Z]/g, (letter) => `-${letter.toLowerCase()}`)}`;
}

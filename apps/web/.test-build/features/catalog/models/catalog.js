export const unitLabels = {
    UNIT: { long: 'Unidad', short: 'u', decimals: false },
    PACKAGE: { long: 'Paquete', short: 'paq.', decimals: false },
    KILOGRAM: { long: 'Kilo', short: 'kg', decimals: true },
    GRAM: { long: 'Gramo', short: 'g', decimals: true },
    LITER: { long: 'Litro', short: 'L', decimals: true },
    MILLILITER: { long: 'Mililitro', short: 'ml', decimals: true },
};
export const statusLabels = { DRAFT: 'Borrador', PUBLISHED: 'En venta' };
/** Short initials for a product tile when there is no photo: "Pan de yuca" -> "PY". */
export function initials(name) {
    const words = name.split(/[\s-]+/).filter((word) => /^\p{L}/u.test(word));
    const meaningful = words.filter((word) => word.length > 2 || /^\p{Lu}/u.test(word));
    const chosen = meaningful.length ? meaningful : words;
    return chosen.slice(0, 2).map((word) => word[0].toUpperCase()).join('') || '·';
}
/** A stable warm colour for each category, chosen from the palette by the code. */
export function categoryHue(code) {
    const hues = ['lime', 'maize', 'coral', 'pacific', 'brand'];
    let hash = 0;
    for (const char of code)
        hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
    return hues[hash % hues.length];
}
export function matchesSearch(product, search) {
    const normalize = (text) => text.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase();
    const needle = normalize(search.trim());
    return !needle || normalize(`${product.name} ${product.description ?? ''}`).includes(needle);
}

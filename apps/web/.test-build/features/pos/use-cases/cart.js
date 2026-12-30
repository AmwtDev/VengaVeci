import { lineTotalCents, toApiQuantity } from "../../../shared/lib/quantity.js";
export const MAX_LINES = 50;
export const MAX_QUANTITY = 10_000_000; // 10,000 per line, the POS Sales limit
export function addProduct(cart, product, quantity = 1000) {
    const existing = cart.find((line) => line.productId === product.productId);
    if (existing)
        return setQuantity(cart, product.productId, existing.quantity + quantity);
    if (cart.length >= MAX_LINES)
        return [...cart];
    return [...cart, {
            productId: product.productId,
            name: product.name,
            unitShort: product.unitShort,
            decimals: product.decimals,
            unitPriceCents: product.priceCents,
            quantity: Math.min(quantity, MAX_QUANTITY),
        }];
}
export function setQuantity(cart, productId, quantity) {
    if (quantity <= 0)
        return removeLine(cart, productId);
    return cart.map((line) => line.productId === productId ? { ...line, quantity: Math.min(quantity, MAX_QUANTITY) } : line);
}
export function removeLine(cart, productId) {
    return cart.filter((line) => line.productId !== productId);
}
export function lineTotal(line) {
    return lineTotalCents(line.quantity, line.unitPriceCents);
}
export function cartTotal(cart) {
    return cart.reduce((sum, line) => sum + lineTotal(line), 0);
}
export function itemCount(cart) {
    return cart.reduce((sum, line) => sum + (line.decimals ? 1 : Math.round(line.quantity / 1000)), 0);
}
/** Change to hand back ("vuelto"); null while the cash received does not cover the total. */
export function changeDue(totalCents, receivedCents) {
    if (receivedCents === null || receivedCents < totalCents)
        return null;
    return receivedCents - totalCents;
}
/** Cash amounts a cashier taps instead of typing: the exact total, then the next common bills. */
export function quickCashOptions(totalCents) {
    const bills = [100, 500, 1000, 2000, 5000, 10000];
    const options = new Set([totalCents]);
    for (const bill of bills) {
        const rounded = Math.ceil(totalCents / bill) * bill;
        if (rounded > totalCents)
            options.add(rounded);
        if (options.size >= 4)
            break;
    }
    return [...options].filter((value) => value > 0).sort((a, b) => a - b);
}
/** After the catalog changes a price, the note shows the new one and names what changed. */
export function refreshPrices(cart, prices) {
    const changed = [];
    const gone = [];
    const next = [];
    for (const line of cart) {
        const price = prices.get(line.productId);
        if (price === undefined) {
            gone.push(line.name);
            continue;
        }
        if (price !== line.unitPriceCents)
            changed.push(line.name);
        next.push({ ...line, unitPriceCents: price });
    }
    return { cart: next, changed, gone };
}
export function toSaleRequest(cart, storeId, now = new Date()) {
    return {
        ...(storeId ? { storeId } : {}),
        paymentMethod: 'CASH',
        clientOccurredAt: now.toISOString(),
        items: cart.map((line) => ({ productId: line.productId, quantity: toApiQuantity(line.quantity), clientUnitPriceCents: line.unitPriceCents })),
    };
}

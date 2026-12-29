export const movementLabels = {
    RECEIPT: 'Ingreso',
    SALE: 'Venta',
    WASTE: 'Merma',
    ADJUSTMENT: 'Ajuste',
};
/** At or below this many units a product shows as running low. */
export const LOW_STOCK_MILLI = 5000;
export function stockLevel(onHandMilli) {
    if (onHandMilli === undefined)
        return 'unknown';
    if (onHandMilli <= 0)
        return 'out';
    if (onHandMilli <= LOW_STOCK_MILLI)
        return 'low';
    return 'ok';
}

import { useCallback, useMemo, useRef, useState } from 'react';
import { ApiError, newId } from "../../../shared/api/client.js";
import { parseCents } from "../../../shared/lib/money.js";
import { toApiQuantity } from "../../../shared/lib/quantity.js";
import { useAsync } from "../../../shared/view-model/useAsync.js";
import { readStoreId } from "../../../shared/view-model/useStoreId.js";
import { matchesSearch, unitLabels } from "../../catalog/models/catalog.js";
import { catalogRepository } from "../../catalog/repository/catalogRepository.js";
import { inventoryRepository } from "../../inventory/repository/inventoryRepository.js";
import { salesRepository } from "../repository/salesRepository.js";
import { addProduct, cartTotal, changeDue, refreshPrices, removeLine, setQuantity, toSaleRequest, } from "../use-cases/cart.js";
export function usePos() {
    const products = useAsync((signal) => catalogRepository.products({ status: 'PUBLISHED' }, signal), []);
    const categories = useAsync((signal) => catalogRepository.categories(signal), []);
    // Stock is helpful but not required to sell: a failure here leaves the register working.
    const stock = useAsync((signal) => inventoryRepository.balances(signal).catch(() => new Map()), []);
    const [cart, setCart] = useState([]);
    const [search, setSearch] = useState('');
    const [category, setCategory] = useState(null);
    const [received, setReceived] = useState('');
    const [step, setStep] = useState({ kind: 'idle' });
    const [error, setError] = useState(null);
    // One key per attempt to charge this note, so a retry after a timeout cannot record the sale twice.
    const attemptKey = useRef(null);
    const visible = useMemo(() => (products.data ?? [])
        .filter((product) => !category || product.categoryCode === category)
        .filter((product) => matchesSearch(product, search))
        .sort((a, b) => a.name.localeCompare(b.name, 'es')), [products.data, category, search]);
    const edit = useCallback((change) => {
        attemptKey.current = null;
        setError(null);
        setStep((current) => current.kind === 'done' ? { kind: 'idle' } : current);
        setCart(change);
    }, []);
    const total = cartTotal(cart);
    const receivedCents = received.trim() === '' ? null : parseCents(received);
    const change = changeDue(total, receivedCents);
    const add = (product) => edit((current) => addProduct(current, {
        productId: product.productId,
        name: product.name,
        priceCents: product.priceCents,
        unitShort: unitLabels[product.unitOfMeasure].short,
        decimals: unitLabels[product.unitOfMeasure].decimals,
    }));
    async function pay() {
        attemptKey.current ??= newId();
        setStep({ kind: 'paying' });
        setError(null);
        try {
            const sale = await salesRepository.record(toSaleRequest(cart, readStoreId()), attemptKey.current);
            setStep({ kind: 'done', sale, changeCents: change });
            setCart([]);
            setReceived('');
            attemptKey.current = null;
            stock.reload();
        }
        catch (cause) {
            setStep({ kind: 'idle' });
            if (cause instanceof ApiError && (cause.code === 'PRICE_MISMATCH' || cause.code === 'PRODUCT_NOT_FOR_SALE')) {
                attemptKey.current = null;
                const fresh = await catalogRepository.products({ status: 'PUBLISHED' });
                const refreshed = refreshPrices(cart, new Map(fresh.map((product) => [product.productId, product.priceCents])));
                setCart(refreshed.cart);
                products.reload();
                const parts = [
                    refreshed.changed.length ? `Cambió el precio de ${refreshed.changed.join(', ')}.` : '',
                    refreshed.gone.length ? `Ya no se vende ${refreshed.gone.join(', ')}.` : '',
                ].filter(Boolean);
                setError(new Error(`${parts.join(' ')} Revisa la nota y vuelve a cobrar.`.trim()));
            }
            else {
                setError(cause);
            }
        }
    }
    /** Asks Inventory first; a shortage is shown, and the cashier decides whether to sell anyway. */
    async function checkout() {
        if (cart.length === 0)
            return;
        setStep({ kind: 'checking' });
        setError(null);
        let availability = null;
        try {
            availability = await salesRepository.availability(cart.map((line) => ({ productId: line.productId, quantity: toApiQuantity(line.quantity) })));
        }
        catch {
            availability = null; // Inventory down: selling is still allowed.
        }
        const short = (availability?.items ?? []).filter((item) => item.status === 'INSUFFICIENT');
        if (short.length > 0) {
            setStep({ kind: 'short', items: short.map((item) => ({
                    name: cart.find((line) => line.productId === item.productId)?.name ?? 'Producto',
                    onHand: item.onHand,
                })) });
            return;
        }
        await pay();
    }
    return {
        products, categories, stock, visible, search, setSearch, category, setCategory,
        cart, total, received, setReceived, receivedCents, change, step, error,
        add,
        setLineQuantity: (productId, quantity) => edit((current) => setQuantity(current, productId, quantity)),
        remove: (productId) => edit((current) => removeLine(current, productId)),
        clear: () => edit(() => []),
        checkout,
        payAnyway: pay,
        cancelCheckout: () => setStep({ kind: 'idle' }),
        newSale: () => setStep({ kind: 'idle' }),
    };
}

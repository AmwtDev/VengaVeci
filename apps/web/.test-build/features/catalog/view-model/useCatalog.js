import { useCallback, useMemo, useState } from 'react';
import { useAsync } from "../../../shared/view-model/useAsync.js";
import { matchesSearch } from "../models/catalog.js";
import { catalogRepository } from "../repository/catalogRepository.js";
export function useCatalog() {
    const products = useAsync((signal) => catalogRepository.products({}, signal), []);
    const categories = useAsync((signal) => catalogRepository.categories(signal), []);
    const [search, setSearch] = useState('');
    const [category, setCategory] = useState(null);
    const [pending, setPending] = useState(null);
    const visible = useMemo(() => (products.data ?? [])
        .filter((product) => !category || product.categoryCode === category)
        .filter((product) => matchesSearch(product, search))
        .sort((a, b) => a.name.localeCompare(b.name, 'es')), [products.data, category, search]);
    const categoryName = useCallback((code) => categories.data?.find((item) => item.code === code)?.name ?? code, [categories.data]);
    const run = useCallback(async (key, action) => {
        setPending(key);
        try {
            return await action();
        }
        finally {
            setPending(null);
            products.reload();
        }
    }, [products]);
    return {
        products, categories, visible, search, setSearch, category, setCategory, categoryName, pending,
        create: (body) => run('create', () => catalogRepository.create(body)),
        update: (product, body) => run(product.productId, () => catalogRepository.update(product.productId, body)),
        togglePublication: (product) => run(product.productId, () => product.status === 'PUBLISHED'
            ? catalogRepository.withdraw(product.productId)
            : catalogRepository.publish(product.productId)),
    };
}

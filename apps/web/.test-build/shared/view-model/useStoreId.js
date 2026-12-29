/** The store profile id the owner created in "Mi tienda"; the Stores API cannot look it up yet. */
const key = 'vengaveci.storeId';
export function readStoreId() {
    return localStorage.getItem(key) ?? sessionStorage.getItem(key) ?? undefined;
}
export function saveStoreId(storeId) {
    localStorage.setItem(key, storeId);
}
export function forgetStoreId() {
    localStorage.removeItem(key);
    sessionStorage.removeItem(key);
}

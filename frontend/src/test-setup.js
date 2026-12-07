function createMemoryStorage() {
    const store = new Map();
    return {
        get length() {
            return store.size;
        },
        key(index) {
            return Array.from(store.keys())[index] ?? null;
        },
        getItem(key) {
            const k = String(key);
            return store.has(k) ? store.get(k) : null;
        },
        setItem(key, value) {
            store.set(String(key), String(value));
        },
        removeItem(key) {
            store.delete(String(key));
        },
        clear() {
            store.clear();
        }
    };
}

// Node 25+/26 defines an experimental globalThis.localStorage getter that evaluates
// to undefined unless --localstorage-file is passed, shadowing jsdom's Storage.
if (typeof globalThis.localStorage?.getItem !== 'function') {
    const memoryStorage = createMemoryStorage();
    Object.defineProperty(globalThis, 'localStorage', {
        value: memoryStorage,
        writable: true,
        configurable: true
    });
    if (typeof window !== 'undefined') {
        Object.defineProperty(window, 'localStorage', {
            value: memoryStorage,
            writable: true,
            configurable: true
        });
    }
}

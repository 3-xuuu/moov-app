/**
 * Moov: shim lưu trữ cho khung origin mờ. Phải là module ĐẦU TIÊN được nạp (import hoisting: các module khác chạy sau nó).
 */
// Origin mờ: `window.localStorage` ném SecurityError và `navigator.storage.persist()` bị từ chối. Thay bằng bản trong bộ nhớ (mất khi đóng khung: cài đặt của
// trình soạn không cần nhớ, dự án nằm ở máy chủ của Moov).
const memoryStorage = () => {
    const data = new Map();
    return {
        get length () {
            return data.size;
        },
        key: index => Array.from(data.keys())[index] ?? null,
        getItem: key => (data.has(String(key)) ? data.get(String(key)) : null),
        setItem: (key, value) => {
            data.set(String(key), String(value));
        },
        removeItem: key => {
            data.delete(String(key));
        },
        clear: () => data.clear()
    };
};
for (const name of ['localStorage', 'sessionStorage']) {
    let usable = true;
    try {
        window[name].getItem('moov');
    } catch (e) {
        usable = false;
    }
    if (!usable) {
        Object.defineProperty(window, name, {value: memoryStorage(), configurable: true});
    }
}
if (navigator.storage && navigator.storage.persist) {
    navigator.storage.persist = () => Promise.resolve(false);
}


/**
 * Moov: cầu nối giữa trình soạn (chạy trong <iframe sandbox="allow-scripts">, origin mờ) và trang của app, bằng postMessage.
 *
 * (Shim lưu trữ nằm ở `moov-shim.js`, import TRƯỚC file này.)
 *
 * Trang cha -> khung:  {type: 'moov:load', buffer: ArrayBuffer|null}   nạp dự án .sb3 (null: dự án trống)
 *                      {type: 'moov:save', id}                         đóng gói dự án hiện tại
 *                      {type: 'moov:flag'}                             cờ xanh
 *                      {type: 'moov:hello'}                            hỏi "đã sẵn sàng chưa": khung trả lại `moov:ready` nếu đã dựng xong
 * Khung -> trang cha:  {type: 'moov:ready'}                            bộ soạn đã dựng, sẵn sàng nhận `moov:load`
 *                      {type: 'moov:loaded'} | {type: 'moov:error', id?, message}
 *                      {type: 'moov:changed'}                          em vừa sửa dự án (đã gom, tối đa mỗi 500 ms)
 *                      {type: 'moov:saved', id, buffer}                (ArrayBuffer chuyển quyền sở hữu, không sao chép)
 * Chỉ nhận tin từ `window.parent`. Origin của khung là mờ nên không biết origin cha: gửi đi bằng '*' (dữ liệu chỉ là dự án của chính em,
 * cha đã tự kiểm `event.source` ở phía nó).
 */

// ── Cầu nối ─────────────────────────────────────────────────────────────────
import {vmInitialState as vm} from '../reducers/vm';

// Chỉ các extension cục bộ đã duyệt mới được nạp; procedures_enable_return là tính năng khối tự tạo (không nạp VM).
const ALLOWED_EXTENSIONS = new Set(['pen', 'music', 'text2speech', 'translate', 'makeymakey', 'tw']);
const post = (message, transfer) => window.parent.postMessage(message, '*', transfer || []);

// Chốt thứ hai (CSP đã chặn mạng): dự án có extensionURLs lạ không được nạp. Server cũng từ chối lúc lưu (`Sb3Inspector`).
const extensionManager = vm.extensionManager;
const loadExtensionURL = extensionManager.loadExtensionURL.bind(extensionManager);
extensionManager.loadExtensionURL = url => (
    ALLOWED_EXTENSIONS.has(url) ? loadExtensionURL(url) : Promise.reject(new Error(`Extension not allowed: ${url}`))
);

// Bộ soạn đã dựng xong dự án mặc định (hoặc dự án vừa nạp): sẵn sàng nhận `moov:load`.
vm.runtime.on('PROJECT_LOADED', () => announceReady());

let changedTimer = null;
let loading = false;
vm.on('PROJECT_CHANGED', () => {
    if (loading || changedTimer !== null) return;
    changedTimer = setTimeout(() => {
        changedTimer = null;
        post({type: 'moov:changed'});
    }, 500);
});

const loadProject = async buffer => {
    loading = true;
    try {
        if (buffer instanceof ArrayBuffer && buffer.byteLength > 0) {
            await vm.loadProject(buffer);
        } else {
            await vm.loadProject(await emptyProject());
        }
        vm.start();
        post({type: 'moov:loaded'});
    } catch (error) {
        post({type: 'moov:error', message: String(error && error.message || error)});
    } finally {
        // Sự kiện PROJECT_CHANGED do chính việc nạp gây ra đến sau một nhịp.
        setTimeout(() => {
            loading = false;
        }, 300);
    }
};

// Dự án trống: dự án mặc định (sân khấu và nhân vật mèo) đã nằm trong bản build, storage cache sẵn dưới id 0.
const emptyProject = async () => {
    const storage = vm.runtime.storage;
    const asset = await storage.load(storage.AssetType.Project, 0, storage.DataFormat.JSON);
    return asset.data;
};

const saveProject = async id => {
    try {
        const buffer = await vm.saveProjectSb3('arraybuffer');
        post({type: 'moov:saved', id, buffer}, [buffer]);
    } catch (error) {
        post({type: 'moov:error', id, message: String(error && error.message || error)});
    }
};

let announced = false;

window.addEventListener('message', event => {
    if (event.source !== window.parent) return;
    const message = event.data;
    if (!message || typeof message.type !== 'string') return;
    switch (message.type) {
    case 'moov:load':
        loadProject(message.buffer);
        break;
    case 'moov:save':
        saveProject(message.id);
        break;
    case 'moov:flag':
        vm.start();
        vm.greenFlag();
        break;
    case 'moov:hello':
        // App hỏi lại cho tới khi nhận `ready`: tin `ready` đầu có thể tới trước khi app kịp lắng nghe.
        if (announced) post({type: 'moov:ready'});
        break;
    }
});

export function announceReady () {
    if (announced) return;
    announced = true;
    post({type: 'moov:ready'});
}

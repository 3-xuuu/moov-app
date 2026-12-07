// Moov: bản thay cho `tw-svg-sandbox` của scratch-svg-renderer (webpack.config.js, NormalModuleReplacementPlugin).
// Bản gốc chèn SVG vào một <iframe sandbox="allow-same-origin"> để đo, nhưng trang của trình soạn đã chạy trong iframe
// `sandbox allow-scripts` KHÔNG có allow-same-origin (origin mờ, CSP của /stage/), nên iframe con thừa hưởng cờ sandbox đó,
// có origin riêng và `contentDocument` là null: mọi hình vector (costume SVG) báo lỗi và không hiện.
// Ở đây dùng một <div> ẩn ngay trong trang (visibility: hidden, KHÔNG display: none để getBBox vẫn đo được). SVG đã đi qua DOMPurify
// (hồ sơ svg, cấm a/audio/canvas/video) trước khi vào đây, và trang có CSP không cho script, khung hay mạng; cả trang đã nằm trong sandbox.
let box = null;

/** @returns {HTMLElement} Nơi chèn SVG để đo. */
const getSandbox = () => {
    if (!box) {
        box = document.createElement('div');
        box.className = 'scratch-svg-renderer-sandbox';
        box.style.position = 'absolute';
        box.style.top = '-10000px';
        box.style.left = '-10000px';
        box.style.width = '0';
        box.style.height = '0';
        box.style.overflow = 'hidden';
        box.style.opacity = '0';
        box.style.visibility = 'hidden';
        box.style.pointerEvents = 'none';
        box.setAttribute('aria-hidden', 'true');
        document.body.appendChild(box);
    }
    return box;
};

module.exports = getSandbox;

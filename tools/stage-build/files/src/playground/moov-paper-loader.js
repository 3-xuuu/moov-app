// Moov: webpack loader chạy trên `@turbowarp/paper/dist/paper-full.js` (thư viện vẽ của tab Trang phục).
// Bản gốc đo SVG trong một <iframe sandbox="allow-same-origin"> rồi đọc `contentDocument`. Trang của trình soạn đã nằm trong iframe
// `sandbox allow-scripts` KHÔNG có allow-same-origin (origin mờ), nên iframe con thừa hưởng sandbox đó và `contentDocument` là null:
// mở tab Trang phục báo "can't access property open, t.contentDocument is null". Cùng lý do với src/playground/moov-svg-sandbox.js (bản thay cho
// tw-svg-sandbox của scratch-svg-renderer); ở đây thay hàm getSandbox của paper bằng một <div> ẩn ngay trong trang (visibility: hidden, KHÔNG
// display: none để đo getBBox vẫn được). SVG đã qua DOMPurify trước khi vào đây và trang có CSP chặn script, khung, mạng.
// Không khớp mẫu thì ném lỗi: dựng hỏng còn hơn dựng ra bản mà tab Trang phục lại hỏng.
const PATTERN = /var iframe;\s*function getSandbox\(\) \{[\s\S]*?return iframe\.contentDocument\.body;\s*\}/;

const REPLACEMENT = `var sandboxBox;
	function getSandbox() {
		if (!sandboxBox) {
			sandboxBox = document.createElement('div');
			sandboxBox.className = 'tw-paper-sandbox';
			sandboxBox.style.position = 'absolute';
			sandboxBox.style.top = '-10000px';
			sandboxBox.style.left = '-10000px';
			sandboxBox.style.width = '0';
			sandboxBox.style.height = '0';
			sandboxBox.style.overflow = 'hidden';
			sandboxBox.style.opacity = '0';
			sandboxBox.style.visibility = 'hidden';
			sandboxBox.style.pointerEvents = 'none';
			sandboxBox.setAttribute('aria-hidden', 'true');
			document.body.appendChild(sandboxBox);
		}
		return sandboxBox;
	}`;

module.exports = function moovPaperLoader (source) {
    if (!PATTERN.test(source)) {
        throw new Error('moov-paper-loader: không thấy getSandbox của @turbowarp/paper (đổi phiên bản thư viện?)');
    }
    return source.replace(PATTERN, () => REPLACEMENT);
};

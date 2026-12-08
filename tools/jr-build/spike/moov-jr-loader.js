/* Bắt tay với trang cha rồi mới nạp app.bundle.js (iframe sandbox origin mờ không dùng được localStorage).
 * Giao thức postMessage:
 *   con → cha: {type:'jr-ready', sid}                  (sid: mã ngẫu nhiên con tự sinh mỗi lần nạp trang; lặp lại tới khi cha trả lời)
 *   cha → con: {type:'jr-init', sid, state}            (cha nhớ sid MỚI NHẤT; con chỉ nhận init mang đúng sid của mình)
 *   con → cha: {type:'jr-save', sid, state}            (cha CHỈ nhận khi sid là phiên mới nhất: trang cũ đã đi không ghi đè được)
 * Không có phương án "chạy trống sau X giây": con im lặng chờ cha. Chạy trống mà vẫn ghi lại sẽ xoá dự án đã lưu
 * của em khi cha trả lời chậm. Không lưu lúc pagehide: mọi lần ghi đã gửi ngay, và pagehide của trang cũ có thể
 * ghi đè trạng thái mới hơn. */
(function () {
  var started = false;
  var sid = Array.prototype.map.call(crypto.getRandomValues(new Uint8Array(12)), function (b) { return (b + 256).toString(16).slice(1); }).join('');
  function start(state) {
    if (started) return;
    started = true;
    clearInterval(retry);
    window.MoovJr.init(state, function (st) { parent.postMessage({ type: 'jr-save', sid: sid, state: st }, '*'); });
    var s = document.createElement('script');
    s.src = 'app.bundle.js';
    // app.js gán window.onload; vì nạp sau sự kiện load nên phải gọi tay
    s.onload = function () { if (typeof window.onload === 'function') window.onload(); };
    document.head.appendChild(s);
  }
  window.addEventListener('message', function (e) {
    if (e.source === parent && e.data && e.data.type === 'jr-init' && e.data.sid === sid) start(e.data.state);
  });
  function ready() { parent.postMessage({ type: 'jr-ready', sid: sid }, '*'); }
  var retry = setInterval(ready, 1000);
  ready();
})();

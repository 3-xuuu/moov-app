/* Bắt tay với trang cha rồi mới nạp app.bundle.js (iframe sandbox origin mờ không dùng được localStorage).
 * Giao thức postMessage:
 *   con → cha: {type:'jr-ready'}                       (lặp lại tới khi cha trả lời)
 *   cha → con: {type:'jr-init', gen, state}            (gen: số phiên, mỗi lần nạp iframe một số mới)
 *   con → cha: {type:'jr-save', gen, state}            (cha CHỈ nhận khi gen đúng phiên hiện tại)
 * Không có phương án "chạy trống sau X giây": con im lặng chờ cha. Chạy trống mà vẫn ghi lại sẽ xoá dự án đã lưu
 * của em khi cha trả lời chậm. Không lưu lúc pagehide: mọi lần ghi đã gửi ngay, và pagehide của trang cũ có thể
 * ghi đè trạng thái mới hơn. */
(function () {
  var started = false;
  function start(gen, state) {
    if (started) return;
    started = true;
    clearInterval(retry);
    window.MoovJr.init(state, function (st) { parent.postMessage({ type: 'jr-save', gen: gen, state: st }, '*'); });
    var s = document.createElement('script');
    s.src = 'app.bundle.js';
    // app.js gán window.onload; vì nạp sau sự kiện load nên phải gọi tay
    s.onload = function () { if (typeof window.onload === 'function') window.onload(); };
    document.head.appendChild(s);
  }
  window.addEventListener('message', function (e) {
    if (e.source === parent && e.data && e.data.type === 'jr-init') start(e.data.gen, e.data.state);
  });
  function ready() { parent.postMessage({ type: 'jr-ready' }, '*'); }
  var retry = setInterval(ready, 1000);
  ready();
})();

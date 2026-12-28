/* Sân khấu Bé (Moov): bắt tay với trang cha rồi mới nạp app.bundle.js (iframe sandbox origin mờ không dùng được localStorage).
 * Trang này (editor.html) là trang DUY NHẤT của bản dựng: không có lobby, trang nhà hay màn trợ giúp của ScratchJr gốc.
 * Giao thức postMessage (mọi thông điệp của con kèm `sid`):
 *   con → cha: {type:'jr-ready', sid}                  (sid: mã ngẫu nhiên con tự sinh mỗi lần nạp trang; lặp lại tới khi cha trả lời)
 *   cha → con: {type:'jr-init', sid, state, opts?}     (cha nhớ sid MỚI NHẤT; con chỉ nhận init mang đúng sid của mình)
 *                                                      state: kho dữ liệu đã lưu (hoặc null); opts: {mode:'edit'|'look', home:boolean, lang?:'vi'|'en'|'zh'|'fr'|'es'|'id'}
 *                                                      mode 'look' = chỉ chơi, không soạn (điện thoại): vào thẳng toàn màn hình, chỉ có cờ xanh và chuyển trang;
 *                                                      home:false = giấu nút nhà
 *   con → cha: {type:'jr-loaded', sid}                 (trình soạn đã nạp xong dự án; các lần ghi trước đó và ngay sau đó là trình soạn tự ghi lúc mở, không phải em sửa)
 *   con → cha: {type:'jr-save', sid, state}            (cha CHỈ nhận khi sid là phiên mới nhất: trang cũ đã đi không ghi đè được)
 *   cha → con: {type:'jr-flush', sid, id}              (cha muốn dự án được lưu NGAY, ví dụ trước khi nộp bài)
 *   con → cha: {type:'jr-flushed', sid, id}            (đã gửi xong mọi jr-save; id lặp lại id của jr-flush)
 *   con → cha: {type:'jr-exit', sid}                   (em bấm nút nhà: dự án đã lưu, trang cha tự quyết làm gì; trình soạn vẫn mở)
 * Dự án mở là dự án chưa xoá mới sửa gần nhất trong `state`; chưa có thì tạo dự án trống.
 * Không có phương án "chạy trống sau X giây": con im lặng chờ cha. Chạy trống mà vẫn ghi lại sẽ xoá dự án đã lưu
 * của em khi cha trả lời chậm. Không lưu lúc pagehide: mọi lần ghi đã gửi ngay, và pagehide của trang cũ có thể
 * ghi đè trạng thái mới hơn. */
(function () {
  var started = false;
  var sid = Array.prototype.map.call(crypto.getRandomValues(new Uint8Array(12)), function (b) { return (b + 256).toString(16).slice(1); }).join('');
  function post(msg) { msg.sid = sid; parent.postMessage(msg, '*'); }
  function start(state, opts) {
    if (started) return;
    started = true;
    clearInterval(retry);
    opts = opts && typeof opts === 'object' ? opts : {};
    window.MoovJr.init(state, function (st) { post({ type: 'jr-save', state: st }); });
    window.MoovJr.exit = function () { post({ type: 'jr-exit' }); };
    window.MoovJr.loaded = function () { post({ type: 'jr-loaded' }); };
    // Ngôn ngữ do trang cha chọn: không gửi (web cũ) thì tiếng Việt, giá trị lạ thì tiếng Anh. Đọc bởi Localization.js (patch 0004) và ScratchJr.js (patch 0005).
    var projectNames = { vi: 'Dự án', en: 'Project', zh: '项目', fr: 'Projet', es: 'Proyecto', id: 'Proyek' };
    var titles = { vi: 'Sân khấu Bé', en: 'Little Stage', zh: '小小舞台', fr: 'Petite scène', es: 'Mini escenario', id: 'Panggung Cilik' };
    var lang = opts.lang === undefined ? 'vi' : Object.prototype.hasOwnProperty.call(titles, opts.lang) ? opts.lang : 'en';
    var suffix = lang === 'vi' ? '' : '-' + lang;
    window.MoovJr.lang = lang;
    window.MoovJr.suffix = suffix;
    document.documentElement.lang = lang === 'zh' ? 'zh-CN' : lang;
    document.title = titles[lang];
    var look = opts.mode === 'look';
    var css = (suffix ? '.infoboxlogo {background-image:url("assets/moov-logo' + suffix + '.svg") !important}' : '') + (opts.home === false ? '.flipme{display:none !important}' : '') + (look ? '#full{display:none !important}' : '');
    if (css) {
      var st = document.createElement('style');
      st.textContent = css;
      document.head.appendChild(st);
    }
    window.MoovJr.present = look; // chỉ chơi: trình soạn tự vào toàn màn hình (patch 0005)
    // Trình soạn đọc dự án và chế độ từ địa chỉ (?pmd5=<id>&mode=edit|look)
    var id = window.MoovJr.ensureProject(projectNames[lang] + ' 1', 'iOSv01');
    history.replaceState(null, '', location.pathname + '?pmd5=' + encodeURIComponent(id) + '&mode=' + (look ? 'look' : 'edit'));
    window.addEventListener('message', function (e) {
      if (e.source !== parent || !e.data || e.data.type !== 'jr-flush' || e.data.sid !== sid) return;
      var done = function () { setTimeout(function () { post({ type: 'jr-flushed', id: e.data.id }); }, 0); };
      if (window.ScratchJr && typeof window.ScratchJr.saveProject === 'function') window.ScratchJr.saveProject(null, done);
      else done();
    });
    var s = document.createElement('script');
    s.src = 'app.bundle.js';
    // app.js gán window.onload. Nếu sự kiện load của trang ĐÃ qua thì phải gọi tay; nếu CHƯA (máy chậm: ảnh, font còn đang tải) thì trình duyệt
    // sẽ tự gọi, và gọi tay thêm lần nữa khởi động trình soạn HAI lần (giao diện nhân đôi, lưới chồng lên sân khấu: lỗi thấy trên máy tính bảng Android giả lập).
    s.onload = function () { if (document.readyState === 'complete' && typeof window.onload === 'function') window.onload(); };
    document.head.appendChild(s);
  }
  window.addEventListener('message', function (e) {
    if (e.source === parent && e.data && e.data.type === 'jr-init' && e.data.sid === sid) start(e.data.state, e.data.opts);
  });
  function ready() { post({ type: 'jr-ready' }); }
  var retry = setInterval(ready, 1000);
  ready();
})();

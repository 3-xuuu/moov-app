/* Sân khấu Bé (Moov): lớp thay cho giao diện native của ScratchJr (Android `AndroidInterface`) chạy trên web.
 * Định nghĩa window.AndroidInterface TRƯỚC khi nạp app.bundle.js: ScratchJr thấy nó là tự nhận
 * "đang chạy trên Android" (src/utils/lib.js) và gọi đồng bộ vào đây.
 * Kho dữ liệu nằm trong bộ nhớ; lưu bền qua `persist` (do bộ nạp nối với trang cha bằng postMessage).
 * Thu âm và camera tắt (io_getsettings trả "NO"). Bắt nguồn từ spike S0-Jr (8/12). */
(function () {
    'use strict';

    // Trang vào của bundle (bản gốc đặt bằng script inline trong editor.html; patch 0006 bỏ nó vì CSP của /jr/ không cho script inline).
    window.scratchJrPage = 'editor';

    // ---- MD5 (Java dùng MD5 của chuỗi base64 làm tên tệp) ----
    function md5(str) {
        var bytes = new TextEncoder().encode(str);
        function rl(x, c) { return (x << c) | (x >>> (32 - c)); }
        var K = [], S = [7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21], i;
        for (i = 0; i < 64; i++) K[i] = Math.floor(Math.abs(Math.sin(i + 1)) * 4294967296) >>> 0;
        var n = bytes.length, total = (((n + 8) >>> 6) + 1) << 6;
        var buf = new Uint8Array(total);
        buf.set(bytes); buf[n] = 0x80;
        var dv = new DataView(buf.buffer);
        dv.setUint32(total - 8, (n * 8) >>> 0, true);
        dv.setUint32(total - 4, Math.floor(n / 536870912), true);
        var a0 = 0x67452301, b0 = 0xefcdab89, c0 = 0x98badcfe, d0 = 0x10325476;
        for (var off = 0; off < total; off += 64) {
            var M = [];
            for (i = 0; i < 16; i++) M[i] = dv.getUint32(off + i * 4, true);
            var A = a0, B = b0, C = c0, D = d0;
            for (i = 0; i < 64; i++) {
                var F, g;
                if (i < 16) { F = (B & C) | (~B & D); g = i; }
                else if (i < 32) { F = (D & B) | (~D & C); g = (5 * i + 1) % 16; }
                else if (i < 48) { F = B ^ C ^ D; g = (3 * i + 5) % 16; }
                else { F = C ^ (B | ~D); g = (7 * i) % 16; }
                F = (F + A + K[i] + M[g]) >>> 0;
                A = D; D = C; C = B;
                B = (B + rl(F, S[(i >> 4) * 4 + (i % 4)])) >>> 0;
            }
            a0 = (a0 + A) >>> 0; b0 = (b0 + B) >>> 0; c0 = (c0 + C) >>> 0; d0 = (d0 + D) >>> 0;
        }
        var out = '';
        [a0, b0, c0, d0].forEach(function (v) {
            for (var k = 0; k < 4; k++) out += ('0' + ((v >>> (k * 8)) & 255).toString(16)).slice(-2);
        });
        return out;
    }

    // ---- Kho dữ liệu ----
    var COLS = {
        projects: ['id', 'ctime', 'mtime', 'name', 'json', 'thumbnail', 'deleted', 'version', 'gallery', 'isgift'],
        usershapes: ['id', 'ctime', 'md5', 'altmd5', 'version', 'scale', 'ext', 'name', 'width', 'height'],
        userbkgs: ['id', 'ctime', 'md5', 'altmd5', 'version', 'ext', 'width', 'height']
    };
    var state = { tables: { projects: [], usershapes: [], userbkgs: [] }, seq: { projects: 0, usershapes: 0, userbkgs: 0 }, files: Object.create(null) };
    var cfg = { persist: null };
    var timer = null;

    // Gửi ngay (gộp các ghi cùng một tick): trang có thể chuyển đi ngay sau khi ghi (bấm "+" mở editor)
    // và postMessage lúc pagehide không đáng tin. Bản thật nên gửi phần thay đổi thay vì cả state.
    function schedulePersist() {
        if (!cfg.persist || timer) return;
        timer = true;
        Promise.resolve().then(function () { timer = null; cfg.persist(state); });
    }

    function table(name) {
        name = String(name).toLowerCase();
        if (!state.tables[name]) throw new Error('no such table: ' + name);
        return name;
    }

    // ---- SQL tối thiểu: chỉ đúng các dạng câu ScratchJr dùng; dạng lạ là lỗi, không đoán ----
    function val(v) { return v === null || v === undefined ? null : String(v); }
    function need(values, n, stmt) {
        if (values.length < n) throw new Error('missing bind values (' + values.length + '/' + n + '): ' + stmt);
    }
    function parseCond(cond, values) {
        // 'a = ? AND b != ? AND c IS NULL', tách theo AND
        var vi = 0;
        var tests = cond.split(/\s+and\s+/i).map(function (part) {
            var m = /^\s*(\w+)\s*(=|!=|IS)\s*(\?|NULL)\s*$/i.exec(part);
            if (!m) throw new Error('unsupported condition: ' + part);
            var col = m[1].toLowerCase(), op = m[2].toUpperCase();
            if (m[3].toUpperCase() === 'NULL') {
                if (op !== 'IS') throw new Error('unsupported condition: ' + part);
                return function (r) { return r[col] === null || r[col] === undefined; };
            }
            if (vi >= values.length) throw new Error('missing bind value for: ' + part);
            var want = val(values[vi++]);
            if (op === 'IS') throw new Error('unsupported condition: ' + part);
            // so sánh kiểu SQL: NULL không bằng và không khác gì cả
            if (op === '!=') return function (r) { return r[col] != null && want !== null && String(r[col]) !== want; };
            return function (r) { return r[col] != null && want !== null && String(r[col]) === want; };
        });
        return function (r) { return tests.every(function (t) { return t(r); }); };
    }

    function runQuery(stmt, values) {
        var m = /^\s*select\s+(.+?)\s+from\s+(\w+)\s+where\s+(.+?)(?:\s+order\s+by\s+(\w+(?:\s+(?:asc|desc))?))?\s*$/i.exec(stmt);
        if (!m) throw new Error('unsupported query: ' + stmt);
        var t = table(m[2]), match = parseCond(m[3], values || []);
        var rows = state.tables[t].filter(match);
        if (m[4]) {
            var o = m[4].split(/\s+/), col = o[0].toLowerCase(), dir = /desc/i.test(o[1] || '') ? -1 : 1;
            rows = rows.slice().sort(function (a, b) {
                return (a[col] > b[col] ? 1 : a[col] < b[col] ? -1 : 0) * dir;
            });
        }
        var items = m[1].trim() === '*' ? COLS[t] : m[1].split(',').map(function (s) { return s.trim().toLowerCase(); });
        return rows.map(function (r) {
            var o2 = {};
            items.forEach(function (c) { if (r[c] !== null && r[c] !== undefined) o2[c] = r[c]; });
            return o2;
        });
    }

    function runStmt(stmt, values) {
        var m, vi = 0, t;
        values = values || [];
        if ((m = /^\s*insert\s+into\s+(\w+)\s*\((.+?)\)\s*values\s*\((.+)\)\s*$/i.exec(stmt))) {
            t = table(m[1]);
            var cols = m[2].split(',').map(function (s) { return s.trim().toLowerCase(); });
            var row = {};
            COLS[t].forEach(function (c) { row[c] = null; });
            if (!/^\s*\?(\s*,\s*\?)*\s*$/.test(m[3])) throw new Error('insert: only ? placeholders allowed: ' + stmt);
            if (m[3].split(',').length !== cols.length) throw new Error('insert: column/value count mismatch: ' + stmt);
            need(values, cols.length, stmt);
            cols.forEach(function (c) {
                if (COLS[t].indexOf(c) < 0) throw new Error('no such column: ' + c);
                row[c] = val(values[vi++]);
            });
            row.id = ++state.seq[t];
            row.ctime = row.ctime || new Date().toISOString().replace('T', ' ').slice(0, 19);
            if (t === 'projects') row.isgift = row.isgift || '0';
            state.tables[t].push(row);
            return String(row.id);
        }
        if ((m = /^\s*update\s+(\w+)\s+set\s+(.+?)\s+where\s+id\s*=\s*(\S+)\s*$/i.exec(stmt))) {
            t = table(m[1]);
            var sets = m[2].split(',').map(function (s) {
                var sm = /^\s*(\w+)\s*=\s*\?\s*$/.exec(s);
                if (!sm || COLS[t].indexOf(sm[1].toLowerCase()) < 0) throw new Error('unsupported assignment: ' + s);
                return sm[1].toLowerCase();
            });
            if (!/^(\?|\d+)$/.test(m[3])) throw new Error('update: unsupported id: ' + m[3]);
            need(values, sets.length + (m[3] === '?' ? 1 : 0), stmt);
            var id = m[3] === '?' ? values[sets.length] : m[3];
            var target = state.tables[t].filter(function (r) { return String(r.id) === String(id); })[0];
            if (target) sets.forEach(function (c) { target[c] = val(values[vi++]); });
            return String(target ? target.id : 0);
        }
        if ((m = /^\s*delete\s+from\s+(\w+)\s+where\s+id\s*=\s*\?\s*$/i.exec(stmt))) {
            t = table(m[1]);
            need(values, 1, stmt);
            state.tables[t] = state.tables[t].filter(function (r) { return String(r.id) !== String(values[0]); });
            return '0';
        }
        throw new Error('unsupported statement: ' + stmt);
    }

    // `write`: chỉ câu lệnh ghi mới gửi state cho trang cha; select không gửi (state kèm cả tệp base64, nặng).
    function guard(fn, write) {
        try { var r = fn(); if (write) schedulePersist(); return r; }
        catch (e) { return 'SQL error: ' + e.message; }
    }

    // ---- Tệp (base64) ----
    var mediaChunks = {};
    function setFileB64(name, b64) { state.files[name] = b64; schedulePersist(); return name; }

    // ---- Âm thanh ----
    var players = {}, nextPlayer = 1; // id → Audio; xoá khi phát xong hay lỗi
    function audioUrl(name, ui) {
        if (state.files[name]) { // tệp do em tạo (md5.wav...)
            var ext = (name.split('.').pop() || 'wav').toLowerCase();
            return 'data:audio/' + (ext === 'mp3' ? 'mpeg' : ext) + ';base64,' + state.files[name];
        }
        return ui ? 'sounds/' + name : name;
    }
    function playAudio(name, volume, ui) {
        try {
            var a = new Audio(audioUrl(name, ui));
            a.volume = volume == null ? 1 : volume;
            var id = nextPlayer++;
            players[id] = a;
            var drop = function () { delete players[id]; };
            a.addEventListener('ended', drop);
            a.addEventListener('error', drop);
            a.play().catch(drop);
            return id;
        } catch (e) { return 0; }
    }

    var AI = {
        log: function (m) { if (window.console) console.log('[jr]', m); },
        notifySplashDone: function () {}, notifyDoneLoading: function () {},
        // Trình soạn đã nạp xong dự án (Project.js gọi khi isAndroid): bộ nạp báo `jr-loaded` cho trang cha.
        notifyEditorDoneLoading: function () { if (window.MoovJr && typeof window.MoovJr.loaded === 'function') window.MoovJr.loaded(); },
        audio_sndfx: function (f) { playAudio(f, 1, true); },
        audio_sndfxwithvolume: function (f, v) { playAudio(f, v, true); },
        audio_play: function (f, v) { return playAudio(f, v); },
        audio_isplaying: function (id) { var a = players[id]; return !!a && !a.paused && !a.ended; },
        audio_stop: function (id) { var a = players[id]; if (a) { a.pause(); delete players[id]; } },

        database_query: function (json) { return guard(function () { var o = JSON.parse(json); return JSON.stringify(runQuery(o.stmt, o.values)); }); },
        database_stmt: function (json) { return guard(function () { var o = JSON.parse(json); return runStmt(o.stmt, o.values); }, true); },

        io_getmd5: function (s) { return md5(s); },
        io_getsettings: function () { return ',,NO,NO'; },
        io_cleanassets: function () {},
        io_setfile: function (name, b64) { return setFileB64(name, b64); },
        io_getfile: function (name) { return state.files[name] || ''; },
        io_setmedia: function (b64, ext) { return setFileB64(md5(b64) + '.' + ext, b64); },
        io_setmedianame: function (b64, key, ext) { return setFileB64(key + '.' + ext, b64); },
        io_getmedia: function (name) { return state.files[name] || '-1'; },
        io_getmedialen: function (file, key) { var v = state.files[file] || ''; mediaChunks[key] = v; return v.length; },
        io_getmediadata: function (key, off, len) { return (mediaChunks[key] || '').substr(off, len); },
        io_getmediadone: function (key) { delete mediaChunks[key]; return '1'; },
        io_remove: function (name) { var had = name in state.files; delete state.files[name]; schedulePersist(); return had ? '1' : '-1'; },

        recordsound_recordstart: function () { return 'NO'; }, recordsound_recordstop: function () { return '0'; },
        recordsound_volume: function () { return 0; }, recordsound_startplay: function () { return '0'; },
        recordsound_stopplay: function () { return '0'; }, recordsound_recordclose: function () { return '0'; },
        scratchjr_cameracheck: function () { return 'NO'; }, scratchjr_has_multiple_cameras: function () { return false; },
        scratchjr_startfeed: function () { return '0'; }, scratchjr_stopfeed: function () { return '0'; },
        scratchjr_choosecamera: function () { return '0'; }, scratchjr_captureimage: function () {},
        scratchjr_getgettingstartedvideopath: function () { return ''; }, scratchjr_stopserver: function () { return '0'; },
        scratchjr_setsoftkeyboardscrolllocation: function () {}, scratchjr_forceShowKeyboard: function () {}, scratchjr_forceHideKeyboard: function () {},

        deviceName: function () { return 'Moov'; },
        createZipForProject: function () { return ''; },
        registerLibraryAssets: function () {},
        duplicateAsset: function (path, fileName) {
            // Hình thư viện (svglibrary/) luôn nằm trong bản dựng nên KHÔNG chép vào dự án: máy chủ (JrInspector) chỉ nhận tệp đính kèm
            // tên 32 chữ số hex (hình em tự vẽ); dự án chỉ ghi tên thư viện (vd. moov-cat.svg).
            if (/^(\.\/)?svglibrary\//.test(path)) return;
            if (state.files[fileName]) return;
            try {
                var x = new XMLHttpRequest();
                x.open('GET', path.replace(/^\.\//, ''), false);
                x.overrideMimeType('text/plain; charset=x-user-defined');
                x.send(null);
                // Chỉ nhận 200 (hoặc 0 với file:): trang lỗi 404 mà lưu thành tài sản thì hỏng vĩnh viễn.
                if (x.status !== 200 && x.status !== 0) return;
                var bin = x.responseText, out = '';
                for (var i = 0; i < bin.length; i++) out += String.fromCharCode(bin.charCodeAt(i) & 255);
                state.files[fileName] = btoa(out); schedulePersist();
            } catch (e) { /* tài sản không tải được: bỏ qua, không lưu gì */ }
        },
        sendSjrUsingShareDialog: function () {},
        analyticsEvent: function () {}, setAnalyticsPlacePref: function () {}, setAnalyticsPref: function () {}
    };
    window.AndroidInterface = AI;

    // Origin mờ: ảnh tải từ URL (không phải data:) làm canvas bị "tainted" nên toDataURL (làm hình thu nhỏ) ném lỗi.
    // Đặt crossOrigin trước khi gán src (máy chủ /jr/ phải trả Access-Control-Allow-Origin).
    (function () {
        var d = Object.getOwnPropertyDescriptor(HTMLImageElement.prototype, 'src');
        if (!d || !d.set) return;
        Object.defineProperty(HTMLImageElement.prototype, 'src', {
            configurable: true, enumerable: d.enumerable, get: d.get,
            set: function (v) {
                if (typeof v === 'string' && !/^(data|blob):/i.test(v) && !this.crossOrigin) this.crossOrigin = 'anonymous';
                d.set.call(this, v);
            }
        });
    })();

    // Origin mờ (iframe sandbox) cấm document.cookie; ScratchJr dùng nó cho tuỳ chọn (src/utils/Cookie.js).
    // Thay bằng hũ trong bộ nhớ, lưu cùng state.
    try { void document.cookie; } catch (e) {
        Object.defineProperty(document, 'cookie', {
            configurable: true,
            get: function () {
                var c = state.cookies || {};
                return Object.keys(c).map(function (k) { return k + '=' + c[k]; }).join('; ');
            },
            set: function (s) {
                var kv = String(s).split(';')[0], i = kv.indexOf('=');
                if (i < 0) return;
                state.cookies = state.cookies || {};
                var k = kv.slice(0, i).trim(), v = kv.slice(i + 1);
                if (/expires=/i.test(s) && new Date(/expires=([^;]+)/i.exec(s)[1]).getTime() < Date.now()) delete state.cookies[k];
                else state.cookies[k] = v;
                schedulePersist();
            }
        });
    }

    // Cho trang bọc nạp trạng thái cũ và đăng ký nơi lưu.
    window.MoovJr = {
        init: function (saved, persist) {
            if (saved && typeof saved === 'object') {
                // Trộn lên mặc định: bản cũ hay hỏng thiếu bảng hay bộ đếm thì id mới thành NaN.
                var tables = saved.tables || {}, seq = saved.seq || {};
                Object.keys(COLS).forEach(function (t) {
                    state.tables[t] = Array.isArray(tables[t]) ? tables[t] : [];
                    var max = state.tables[t].reduce(function (m, r) { return Math.max(m, Number(r && r.id) || 0); }, 0);
                    state.seq[t] = Math.max(Number(seq[t]) || 0, max);
                });
                // Không có prototype: tên như `constructor` hay `toString` không tra ra thuộc tính của Object.
                state.files = Object.assign(Object.create(null), saved.files && typeof saved.files === 'object' ? saved.files : {});
                if (saved.cookies && typeof saved.cookies === 'object') state.cookies = saved.cookies;
            }
            cfg.persist = persist || null;
        },
        // Dự án để mở: bản chưa xoá có mtime mới nhất; chưa có thì tạo dự án trống (nhân vật mặc định do trình soạn tự thêm lúc mở).
        ensureProject: function (name, version) {
            var live = state.tables.projects.filter(function (r) { return r.deleted !== 'YES'; });
            if (live.length) {
                live.sort(function (a, b) { return Number(b.mtime || 0) - Number(a.mtime || 0) || Number(b.id) - Number(a.id); });
                return String(live[0].id);
            }
            var id = runStmt('insert into projects (name, version, deleted, mtime, isgift) values (?, ?, ?, ?, ?)',
                [name, version, 'NO', String(Date.now()), '0']);
            schedulePersist();
            return id;
        },
        snapshot: function () { return state; },
        md5: md5
    };
})();

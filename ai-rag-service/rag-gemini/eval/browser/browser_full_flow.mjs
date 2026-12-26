// Luồng đầy đủ trên môi trường THỬ cô lập (Java :18080 + pk_d8pkg_trial): đăng nhập → chat → mở đúng gói → giá dự kiến + chọn giờ →
// DỪNG trước "Xác nhận đặt lịch". Cần: Java thử :18080, chatbot :18000 (Gemini thật hoặc giả), web :15173 (vite.acceptance.config.js),
// Edge --remote-debugging-port=9333. Thông tin đăng nhập lấy từ BIẾN MÔI TRƯỜNG của tiến trình (PK_PATIENT_USER, PK_PATIENT_PASS); không in.
// Chạy qua run_full_flow.ps1. Dùng: node browser_full_flow.mjs <outDir> <nhãn LLM>
import fs from 'node:fs';
import path from 'node:path';

const OUT = process.argv[2];
const LLM_LABEL = process.argv[3] || '?';
const WEB = 'http://127.0.0.1:15173';
const JAVA = 'http://127.0.0.1:18080';
const CDP = 'http://127.0.0.1:9333';
const USER = process.env.PK_PATIENT_USER;
const PASS = process.env.PK_PATIENT_PASS;
fs.mkdirSync(OUT, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
if (!USER || !PASS) { console.log('NOT RUN: thiếu PK_PATIENT_USER/PK_PATIENT_PASS'); process.exit(2); }

const results = [];
const record = (id, name, result, detail) => {
    results.push({ id, name, result, detail });
    console.log(`${result} ${id} ${name}${detail ? ' — ' + detail : ''}`);
};
const guard = async (id, name, fn) => { try { record(id, name, 'PASS', await fn()); } catch (e) { record(id, name, 'FAIL', e.message); } };

// ---------- dữ liệu của môi trường thử (GET công khai) ----------
const jget = async (p) => (await fetch(JAVA + p)).json();
const pk = (await jget('/api/packages')).data;
const open = pk.filter((p) => p.salesOpen === true);
if (!open.length) { console.log('FAIL: môi trường thử không có gói đang bán'); process.exit(1); }
const target = open.find((p) => (p.name || '').split(/\s+/).filter((w) => w.length > 3).length >= 2) ?? open[0];
const fmt = (n) => Number(n).toLocaleString('vi-VN');
const hhmm = (t) => String(t).slice(0, 5);

// ---------- trình duyệt (CDP) ----------
const tab = await (await fetch(`${CDP}/json/new?about:blank`, { method: 'PUT' })).json();
const ws = new WebSocket(tab.webSocketDebuggerUrl);
await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
let seq = 0;
const pending = new Map();
const net = new Map();
const pageErrors = [];
ws.onmessage = (ev) => {
    const m = JSON.parse(ev.data);
    if (m.id && pending.has(m.id)) {
        const { res, rej } = pending.get(m.id); pending.delete(m.id);
        m.error ? rej(new Error(m.error.message)) : res(m.result);
    } else if (m.method === 'Network.requestWillBeSent') {
        net.set(m.params.requestId, { method: m.params.request.method, url: m.params.request.url, status: null });
    } else if (m.method === 'Network.responseReceived') {
        const r = net.get(m.params.requestId); if (r) r.status = m.params.response.status;
    } else if (m.method === 'Runtime.exceptionThrown') {
        pageErrors.push(m.params.exceptionDetails?.exception?.description?.slice(0, 200) ?? 'exception');
    }
};
const send = (method, params = {}) => new Promise((res, rej) => { const id = ++seq; pending.set(id, { res, rej }); ws.send(JSON.stringify({ id, method, params })); });
const ev = async (expr) => {
    const r = await send('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? 'evaluate lỗi');
    return r.result.value;
};
const waitFor = async (expr, ms = 20000, label = expr) => {
    const t0 = Date.now();
    for (;;) {
        try { const v = await ev(expr); if (v) return v; } catch { /* đang chuyển trang */ }
        if (Date.now() - t0 > ms) throw new Error(`hết thời gian chờ: ${label}`);
        await sleep(250);
    }
};
const shot = async (name) => fs.writeFileSync(path.join(OUT, name), Buffer.from((await send('Page.captureScreenshot', { format: 'png' })).data, 'base64'));
const navigate = async (url) => { await send('Page.navigate', { url }); await sleep(900); };
const typeInto = (selector, text) => ev(`(() => { const el = document.querySelector(${JSON.stringify(selector)});
    Object.getOwnPropertyDescriptor(el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype, 'value').set.call(el, ${JSON.stringify(text)});
    el.dispatchEvent(new Event('input', { bubbles: true })); })()`);
await send('Page.enable'); await send('Runtime.enable'); await send('Network.enable');
await send('Emulation.setDeviceMetricsOverride', { width: 1280, height: 1000, deviceScaleFactor: 1, mobile: false });

// ===== F1 đăng nhập (giao diện, tài khoản bệnh nhân thử) =====
await guard('F1', 'Đăng nhập bằng giao diện với tài khoản bệnh nhân thử (môi trường cô lập)', async () => {
    await navigate(WEB + '/login');
    await ev(`localStorage.clear()`);
    await navigate(WEB + '/login');
    await waitFor(`!!document.querySelector('#phone') && !!document.querySelector('#password')`, 20000, 'form đăng nhập');
    await typeInto('#phone', USER);
    await typeInto('#password', PASS);
    await sleep(200);
    await ev(`document.querySelector('form.auth-form button[type="submit"]').click()`);
    await waitFor(`!!localStorage.getItem('accessToken') && location.pathname !== '/login'`, 20000, 'đăng nhập xong');
    const role = await ev(`(() => { try { const u = JSON.parse(localStorage.getItem('user')); return u?.role ?? u?.roles ?? u?.roleName ?? null; } catch { return null; } })()`);
    const hasId = await ev(`(() => { try { return Number.isInteger(JSON.parse(localStorage.getItem('user')).id); } catch { return false; } })()`);
    if (!hasId) throw new Error('phiên đăng nhập thiếu user.id');
    const loginReq = [...net.values()].find((r) => r.method === 'POST' && r.url === JAVA + '/api/auth/login');
    if (!loginReq || loginReq.status !== 200) throw new Error('POST /api/auth/login không trả 200: ' + loginReq?.status);
    return `POST /api/auth/login 200, vai trò=${JSON.stringify(role)}, đã có phiên`;
});

// ===== F2 chat =====
let replySample = '';
await guard('F2', `Chat (${LLM_LABEL}): hỏi gói khám → thẻ gói, "giá dự kiến", không tự thêm ưu đãi`, async () => {
    await navigate(WEB + '/ai-chat');
    await waitFor(`!!document.querySelector('.ai-textarea')`, 20000, 'khung chat');
    await typeInto('.ai-textarea', `Cho tôi hỏi gói khám ${target.name}`);
    await sleep(200);
    await ev(`document.querySelector('.ai-send-button').click()`);
    await waitFor(`!!document.querySelector('[data-testid="ai-open-booking"]')`, 90000, 'thẻ gói + nút mở màn đặt');
    const bubble = await ev(`[...document.querySelectorAll('.ai-bubble-assistant')].pop()?.textContent ?? ''`);
    const cardText = await ev(`document.querySelector('.ai-doctors-section')?.textContent ?? ''`);
    const reply = bubble.split(/Chọn Dịch Vụ/i)[0];
    replySample = reply.replace(/\s+/g, ' ').trim().slice(0, 400);
    await shot('f2-chat-goi-kham.png');
    if (reply.trim().length < 20) throw new Error('câu trả lời rỗng/quá ngắn');
    if (/sự cố khi xử lý/i.test(reply)) throw new Error('chatbot trả thông báo lỗi LLM');
    if (!cardText.toLowerCase().includes(String(target.name).toLowerCase())) throw new Error('thẻ không đúng tên gói ' + target.name);
    if (!new RegExp(fmt(target.price).replace(/\./g, '\\.')).test(cardText)) throw new Error(`thẻ không có giá ${fmt(target.price)}`);
    if (!/dự kiến/i.test(cardText)) throw new Error('thẻ gói không ghi "dự kiến"');
    if (/ưu đãi|khuyến mãi|khuyến mại|giảm giá/i.test(bubble)) throw new Error('chat tự thêm ưu đãi/khuyến mãi: «' + replySample + '»');
    // mọi số tiền trong lời chat phải kèm "dự kiến" ở gần
    const amounts = [...reply.matchAll(/(\d{1,3}(?:[.,]\d{3})+|\d{4,})\s*(?:VNĐ|VND|vnđ|đồng|đ)(?!\w)/g)];
    const bad = amounts.filter((m) => !/dự kiến/i.test(reply.slice(Math.max(0, m.index - 60), m.index + m[0].length + 40)));
    if (bad.length) throw new Error('số tiền không kèm "dự kiến": ' + bad.map((m) => m[0]).join(', '));
    return `thẻ: ${fmt(target.price)} đ (dự kiến); lời chat ${amounts.length ? amounts.length + ' số tiền đều kèm "dự kiến"' : 'không nêu số tiền'}; không ưu đãi. Trả lời: «${replySample}»`;
});

// ===== F3 mở đúng gói =====
await guard('F3', 'Bấm nút trong chat → sang /goi-kham?goi=<ID gói đã hỏi>', async () => {
    await ev(`document.querySelector('[data-testid="ai-open-booking"]').click()`);
    await waitFor(`location.pathname === '/goi-kham' && location.search === '?goi=${target.id}'`, 15000, 'URL đúng');
    return await ev(`location.pathname + location.search`);
});

// ===== F4 trang gói: chọn sẵn + giá lấy từ backend =====
await guard('F4', 'Trang Gói Khám: chọn sẵn đúng gói, giá = giá backend thử, có ghi chú tải lại từ hệ thống', async () => {
    await waitFor(`!!document.querySelector('[data-testid="pk-detail"]')`, 30000, 'chi tiết gói');
    const detail = await ev(`document.querySelector('[data-testid="pk-detail"]').textContent`);
    const note = await ev(`document.querySelector('[data-testid="pk-preselect-note"]')?.textContent ?? ''`);
    if (!detail.toLowerCase().includes(String(target.name).toLowerCase())) throw new Error('chi tiết không phải gói đã hỏi');
    if (!detail.includes(fmt(target.price))) throw new Error(`không thấy giá ${fmt(target.price)}`);
    if (!/tải lại từ hệ thống/i.test(note)) throw new Error('thiếu ghi chú: ' + note);
    const pkgCalls = [...net.values()].filter((r) => r.url === JAVA + '/api/packages');
    if (pkgCalls.length < 2) throw new Error('trang không tải lại /api/packages sau chat');
    return `giá ${fmt(target.price)} đ khớp backend thử`;
});

// ===== F5 giờ trống + chọn giờ =====
let chosen = null;
await guard('F5', 'Đã đăng nhập: có người khám, giờ trống khớp service-availability của backend thử, chọn giờ → tóm tắt đúng giá', async () => {
    await waitFor(`!!document.querySelector('#pk-time') && !document.querySelector('#pk-time').disabled`, 30000, 'ô giờ được bật');
    const patients = await ev(`document.querySelectorAll('#pk-patient option').length`);
    if (patients < 1) throw new Error('không có người khám (hồ sơ liên kết)');
    const calls = [...net.values()].filter((r) => r.url.startsWith(JAVA + '/api/appointments/service-availability') && new RegExp(`serviceId=${target.id}(&|$)`).test(r.url));
    if (!calls.length) throw new Error('trang không gọi service-availability của gói');
    if (calls.some((c) => c.status !== 200)) throw new Error('service-availability mã ' + calls.map((c) => c.status));
    const direct = await (await fetch(calls[calls.length - 1].url)).json();
    const apiTimes = new Set((direct.data.groups || []).flatMap((g) => g.availableTimes).map(hhmm));
    if (!apiTimes.size) throw new Error('backend thử không có giờ trống cho ngày này');
    await ev(`document.querySelector('#pk-time').click()`);
    await waitFor(`document.querySelectorAll('.time-slot-btn').length > 0`, 10000, 'danh sách giờ');
    const shown = await ev(`[...document.querySelectorAll('.time-slot-btn')].map(b => b.textContent.trim())`);
    // modal có thể chia theo ca; gom tất cả nút giờ đang hiển thị, so với tập của API (hiển thị ⊆ API và không rỗng)
    const extra = shown.filter((t) => !apiTimes.has(t));
    if (extra.length) throw new Error('giờ hiển thị không có ở backend: ' + extra.join(','));
    chosen = shown[0];
    await ev(`document.querySelector('.time-slot-btn').click()`);
    await waitFor(`!!document.querySelector('[data-testid="pk-summary"]')`, 8000, 'tóm tắt');
    const summary = await ev(`document.querySelector('[data-testid="pk-summary"]').textContent`);
    const confirmEnabled = await ev(`(() => { const b = document.querySelector('.pk-btn-block'); return !!b && !b.disabled; })()`);
    await shot('f5-chon-gio-dung-truoc-xac-nhan.png');
    if (!summary.includes(fmt(target.price))) throw new Error('tóm tắt sai giá: ' + summary);
    if (!confirmEnabled) throw new Error('nút Xác nhận không sẵn sàng sau khi chọn giờ (dừng trước nút nhưng phải sẵn sàng)');
    return `${patients} hồ sơ; ${shown.length} giờ hiển thị đều có ở backend (API ${apiTimes.size}); chọn ${chosen}; tóm tắt có ${fmt(target.price)} đ; nút Xác nhận sẵn sàng nhưng KHÔNG bấm`;
});

// ===== F6 không có yêu cầu tạo lịch (phía trình duyệt) =====
await guard('F6', 'Không có yêu cầu tạo/sửa lịch hẹn nào từ trình duyệt (chỉ cho phép đăng nhập, lưu chat)', async () => {
    await sleep(1200);
    const toJava = [...net.values()].filter((r) => r.url.startsWith(JAVA));
    const writes = toJava.filter((r) => !['GET', 'OPTIONS', 'HEAD'].includes(r.method));
    const forbidden = writes.filter((r) => /\/api\/appointments/.test(new URL(r.url).pathname));
    if (forbidden.length) throw new Error('có yêu cầu ghi lịch hẹn: ' + forbidden.map((r) => `${r.method} ${new URL(r.url).pathname}`).join(', '));
    const unexpected = writes.filter((r) => !/\/api\/auth\/login$|\/api\/chat$|\/api\/conversations/.test(new URL(r.url).pathname));
    if (unexpected.length) throw new Error('có yêu cầu ghi ngoài dự kiến: ' + unexpected.map((r) => `${r.method} ${new URL(r.url).pathname}`).join(', '));
    const fail = toJava.filter((r) => r.status !== null && r.status >= 500);
    if (fail.length) throw new Error('lỗi 5xx: ' + fail.map((r) => `${r.status} ${new URL(r.url).pathname}`).join(', '));
    return `${toJava.length} request tới Java thử; ghi: ${writes.map((r) => `${r.method} ${new URL(r.url).pathname}`).join(' | ') || 'không'}; 0 yêu cầu tới /api/appointments ngoài GET`;
});
await guard('F7', 'Không có lỗi JavaScript chưa bắt', async () => {
    if (pageErrors.length) throw new Error(pageErrors.slice(0, 2).join(' | '));
    return '0';
});

fs.writeFileSync(path.join(OUT, 'browser-results.json'), JSON.stringify({
    llm: LLM_LABEL, target: { id: target.id, name: target.name, price: target.price }, chosenTime: chosen, replySample, results, pageErrors }, null, 2));
await fetch(`${CDP}/json/close/${tab.id}`).catch(() => {});
ws.close();
const failed = results.filter((r) => r.result === 'FAIL').length;
console.log(`TỔNG: ${results.length - failed}/${results.length} PASS`);
process.exit(failed ? 1 : 0);

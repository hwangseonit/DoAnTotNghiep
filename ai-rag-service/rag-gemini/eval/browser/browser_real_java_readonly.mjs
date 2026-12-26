// Vòng CHỈ ĐỌC với JAVA THẬT (pk_local, dữ liệu giả): chat (API) → mở đúng gói trên web thật → giá + giờ trống từ Java thật →
// DỪNG trước xác nhận. KHÔNG đăng nhập, KHÔNG ghi: mọi request không phải GET tới Java làm ca FAIL.
// Cần: Java thật :8080, web thật :5173 (vite.local.config.js, trỏ Java :8080), chatbot :18000 (eval/mock_chat_server.py --java http://127.0.0.1:8080),
//      Edge --remote-debugging-port=9333.  Chạy: node browser_real_java_readonly.mjs <outDir>
import fs from 'node:fs';
import path from 'node:path';

const OUT = process.argv[2];
const WEB = 'http://127.0.0.1:5173';
const JAVA = 'http://127.0.0.1:8080';
const BOT = 'http://127.0.0.1:18000';
const CDP = 'http://127.0.0.1:9333';
fs.mkdirSync(OUT, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const results = [];
const record = (id, name, result, detail) => {
    results.push({ id, name, result, detail });
    console.log(`${result} ${id} ${name}${detail ? ' — ' + detail : ''}`);
};
const guard = async (id, name, fn) => {
    try { record(id, name, 'PASS', await fn()); } catch (e) { record(id, name, 'FAIL', e.message); }
};

// ---------- dữ liệu thật từ Java (GET công khai) ----------
const jget = async (p) => (await fetch(JAVA + p)).json();
const pk = (await jget('/api/packages')).data;
const open = pk.filter((p) => p.salesOpen === true);
if (!open.length) { console.log('FAIL: Java thật không có gói nào đang bán'); process.exit(1); }
const target = open.find((p) => (p.name || '').split(/\s+/).filter((w) => w.length > 3).length >= 2) ?? open[0];
const closed = pk.filter((p) => p.salesOpen === false);
const fmt = (n) => Number(n).toLocaleString('vi-VN');

// ---------- trình duyệt ----------
const tab = await (await fetch(`${CDP}/json/new?about:blank`, { method: 'PUT' })).json();
const ws = new WebSocket(tab.webSocketDebuggerUrl);
await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
let seq = 0;
const pending = new Map();
const net = new Map();            // requestId -> {method,url,status}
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
await send('Page.enable'); await send('Runtime.enable'); await send('Network.enable');
await send('Emulation.setDeviceMetricsOverride', { width: 1280, height: 1000, deviceScaleFactor: 1, mobile: false });

// ===== R1: chat (API) trên catalog Java thật =====
let chat = null;
await guard('R1', 'Chat (chatbot thật, LLM giả, catalog từ Java thật): gợi ý đúng gói đang bán, giá = giá Java, không "ưu đãi"', async () => {
    const q = `Cho tôi hỏi gói khám ${target.name}`;
    const r = await fetch(`${BOT}/api/chat`, { method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ message: q, conversation_history: [], conversation_id: null, user_id: null, token: null }) });
    if (r.status !== 200) throw new Error('chatbot HTTP ' + r.status);
    chat = await r.json();
    const svc = (chat.recommended_services || []).find((s) => s.service_id === target.id);
    if (!svc) throw new Error(`chatbot không gợi ý gói ${target.id} (${(chat.recommended_services || []).map((s) => s.service_id)})`);
    if (svc.price !== Math.round(Number(target.price))) throw new Error(`giá chatbot ${svc.price} ≠ giá Java ${target.price}`);
    if (svc.kind !== 'package' || svc.booking_path !== '/goi-kham' || svc.sales_open !== true) throw new Error('kind/booking_path/sales_open sai');
    if (svc.promo_text !== null) throw new Error('có promo_text dù dữ liệu Java không có ưu đãi');
    if (closed.some((c) => (chat.recommended_services || []).some((s) => s.service_id === c.id))) throw new Error('gợi ý gói đang đóng bán');
    if (/ưu đãi|khuyến mãi|giảm giá/i.test(chat.response)) throw new Error('câu trả lời nói ưu đãi dù không có dữ liệu');
    if (!/giá dự kiến/i.test(chat.response)) throw new Error('câu trả lời không nêu "giá dự kiến"');
    return `gói #${target.id}, giá ${svc.price} khớp Java, slots_status=${svc.slots_status}, ${svc.available_slots.length} ngày có giờ`;
});

// ===== R2..R5: web thật, KHÔNG đăng nhập =====
await send('Page.navigate', { url: WEB + '/' });
await sleep(1500);
await ev(`localStorage.clear()`);   // không token: mọi request tới Java đều công khai
const netBefore = net.size;
await send('Page.navigate', { url: `${WEB}/goi-kham?goi=${target.id}` });

await guard('R2', `Web thật mở /goi-kham?goi=${target.id}: chọn sẵn đúng gói, có ghi chú "tải lại từ hệ thống"`, async () => {
    await waitFor(`!!document.querySelector('[data-testid="pk-detail"]')`, 30000, 'chi tiết gói');
    const detail = await ev(`document.querySelector('[data-testid="pk-detail"]').textContent`);
    const note = await ev(`document.querySelector('[data-testid="pk-preselect-note"]')?.textContent ?? ''`);
    await shot('r-01-goi-kham-chon-san.png');
    if (!detail.toLowerCase().includes(String(target.name).toLowerCase())) throw new Error('chi tiết không phải gói ' + target.id);
    if (!/tải lại từ hệ thống/i.test(note)) throw new Error('thiếu ghi chú: ' + note);
    return 'ok';
});
await guard('R3', 'Giá hiển thị trên web = giá Java thật', async () => {
    const detail = await ev(`document.querySelector('[data-testid="pk-detail"]').textContent`);
    if (!detail.includes(fmt(target.price))) throw new Error(`không thấy ${fmt(target.price)} trong chi tiết gói`);
    return `${fmt(target.price)} đ`;
});
let availUrl = null;
await guard('R4', 'Web gọi service-availability của gói tới Java thật (200) và giờ trống khớp lần gọi trực tiếp', async () => {
    await sleep(2500);
    const calls = [...net.values()].filter((r) => r.url.startsWith(JAVA + '/api/appointments/service-availability') && new RegExp(`serviceId=${target.id}(&|$)`).test(r.url));
    if (!calls.length) throw new Error('trang không gọi service-availability');
    if (calls.some((c) => c.status !== 200)) throw new Error('có lần trả mã ' + calls.map((c) => c.status));
    availUrl = new URL(calls[0].url);
    const direct = await (await fetch(availUrl.toString())).json();
    const times = (direct.data.groups || []).flatMap((g) => g.availableTimes);
    if (!times.length) throw new Error('Java thật không có giờ trống cho ngày ' + availUrl.searchParams.get('date'));
    if (Number(direct.data.price) !== Number(target.price)) throw new Error(`giá availability ${direct.data.price} ≠ danh mục ${target.price}`);
    return `ngày ${availUrl.searchParams.get('date')}: ${times.length} giờ trống (vd ${times[0].slice(0, 5)}); giá availability khớp danh mục`;
});
await guard('R5', 'Chưa đăng nhập: trang yêu cầu đăng nhập, KHÔNG có nút "Xác nhận đặt lịch" (dừng trước xác nhận)', async () => {
    const login = await ev(`!!document.querySelector('[data-testid="pk-login"]')`);
    const confirm = await ev(`[...document.querySelectorAll('button')].some(b => /Xác nhận đặt lịch/i.test(b.textContent))`);
    await shot('r-02-chua-dang-nhap-dung-truoc-xac-nhan.png');
    if (!login) throw new Error('không thấy yêu cầu đăng nhập');
    if (confirm) throw new Error('có nút Xác nhận đặt lịch');
    return 'có yêu cầu đăng nhập, không có nút xác nhận';
});
await guard('R6', 'Mọi request tới Java trong lượt này là GET (0 POST/PUT/DELETE, 0 POST /api/appointments)', async () => {
    const toJava = [...net.values()].filter((r) => r.url.startsWith(JAVA));
    const bad = toJava.filter((r) => r.method !== 'GET' && r.method !== 'OPTIONS');
    if (bad.length) throw new Error('có request ghi: ' + bad.map((b) => `${b.method} ${new URL(b.url).pathname}`).join(', '));
    const failed = toJava.filter((r) => r.status !== null && r.status >= 400);
    if (failed.length) throw new Error('có lỗi HTTP: ' + failed.map((b) => `${b.status} ${new URL(b.url).pathname}`).join(', '));
    return `${toJava.length} request tới Java, tất cả GET, không lỗi HTTP`;
});
await guard('R7', 'Không có lỗi JavaScript chưa bắt', async () => {
    if (pageErrors.length) throw new Error(pageErrors.slice(0, 2).join(' | '));
    return '0';
});

record('R8', 'Đăng nhập bệnh nhân thật → chat qua giao diện → chọn giờ → tóm tắt', 'NOT RUN', 'không có thông tin đăng nhập bệnh nhân trong môi trường; chat qua giao diện cần đăng nhập và sẽ ghi lịch sử hội thoại vào pk_local');
fs.writeFileSync(path.join(OUT, 'browser-results.json'), JSON.stringify({ target: { id: target.id, name: target.name, price: target.price }, results, pageErrors }, null, 2));
await fetch(`${CDP}/json/close/${tab.id}`).catch(() => {});
ws.close();
const failed = results.filter((r) => r.result === 'FAIL').length;
console.log(`TỔNG: ${results.filter((r) => r.result === 'PASS').length} PASS, ${failed} FAIL, 1 NOT RUN`);
process.exit(failed ? 1 : 0);

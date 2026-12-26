// Nghiệm thu trình duyệt (Edge headless qua CDP) — CHATBOT-LIVE-FLOW-1, dữ liệu giả, DỪNG TRƯỚC khi xác nhận đặt lịch.
// Chạy: node browser_accept.mjs <outDir> (hoặc dùng run_browser_flow.ps1) ; cần: Java giả :18080, chatbot (LLM giả/Gemini thật) :18000, web :15173, Edge --remote-debugging-port=9333.
import fs from 'node:fs';
import path from 'node:path';

const OUT = process.argv[2];
const WEB = 'http://127.0.0.1:15173';
const JAVA = 'http://127.0.0.1:18080';
const CDP = 'http://127.0.0.1:9333';
fs.mkdirSync(OUT, { recursive: true });

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const tab = await (await fetch(`${CDP}/json/new?about:blank`, { method: 'PUT' })).json();
const ws = new WebSocket(tab.webSocketDebuggerUrl);
await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
let seq = 0;
const pending = new Map();
const consoleErrors = [];
const pageErrors = [];
ws.onmessage = (ev) => {
    const m = JSON.parse(ev.data);
    if (m.id && pending.has(m.id)) {
        const { res, rej } = pending.get(m.id);
        pending.delete(m.id);
        m.error ? rej(new Error(m.error.message)) : res(m.result);
    } else if (m.method === 'Runtime.exceptionThrown') {
        pageErrors.push(m.params.exceptionDetails?.exception?.description?.slice(0, 200) ?? 'exception');
    } else if (m.method === 'Runtime.consoleAPICalled' && m.params.type === 'error') {
        consoleErrors.push((m.params.args?.[0]?.value ?? m.params.args?.[0]?.description ?? '').toString().slice(0, 160));
    }
};
const send = (method, params = {}) => new Promise((res, rej) => {
    const id = ++seq;
    pending.set(id, { res, rej });
    ws.send(JSON.stringify({ id, method, params }));
});
const ev = async (expr) => {
    const r = await send('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? 'evaluate lỗi');
    return r.result.value;
};
const waitFor = async (expr, ms = 20000, label = expr) => {
    const t0 = Date.now();
    for (;;) {
        try { const v = await ev(expr); if (v) return v; } catch { /* trang đang chuyển */ }
        if (Date.now() - t0 > ms) throw new Error(`hết thời gian chờ: ${label}`);
        await sleep(250);
    }
};
const shot = async (name) => {
    const r = await send('Page.captureScreenshot', { format: 'png' });
    fs.writeFileSync(path.join(OUT, name), Buffer.from(r.data, 'base64'));
};
const jget = async (p) => (await fetch(JAVA + p)).json();
const jpost = async (p, body) => (await fetch(JAVA + p, { method: 'POST', body: JSON.stringify(body), headers: { 'Content-Type': 'application/json' } })).json();

await send('Page.enable');
await send('Runtime.enable');
await send('Emulation.setDeviceMetricsOverride', { width: 1280, height: 1000, deviceScaleFactor: 1, mobile: false });

const results = [];
const record = (id, name, pass, detail) => {
    results.push({ id, name, result: pass ? 'PASS' : 'FAIL', detail });
    console.log(`${pass ? 'PASS' : 'FAIL'} ${id} ${name}${detail ? ' — ' + detail : ''}`);
};
const guard = async (id, name, fn) => {
    try { const d = await fn(); record(id, name, true, d); } catch (e) { record(id, name, false, e.message); }
};
const ask = async (text) => {
    await waitFor(`!!document.querySelector('.ai-textarea')`, 20000, 'khung chat');
    await ev(`(() => { const t = document.querySelector('.ai-textarea');
        Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set.call(t, ${JSON.stringify(text)});
        t.dispatchEvent(new Event('input', { bubbles: true })); })()`);
    await sleep(200);
    await ev(`document.querySelector('.ai-send-button').click()`);
};
const navigate = async (url) => { await send('Page.navigate', { url }); await sleep(800); };

await jpost('/__reset', {});

// --- đăng nhập giả: chỉ đặt localStorage (backend giả không kiểm token) ---
await navigate(WEB + '/');
await ev(`localStorage.setItem('accessToken', 'token-gia-nghiem-thu'); localStorage.setItem('user', JSON.stringify({ id: 1, fullName: 'Bệnh nhân giả', role: 'BENH_NHAN' }))`);

// ===== Ca 1: hỏi gói khám trong chat =====
let cardText = '';
let replySample = '';
await guard('B1', 'Chat: hỏi gói khám → thẻ gói gợi ý, giá dự kiến, giờ trống', async () => {
    await navigate(WEB + '/ai-chat');
    await ask('Cho tôi hỏi gói khám tổng quát nâng cao');
    await waitFor(`!!document.querySelector('[data-testid="ai-open-booking"]')`, 60000, 'nút mở màn đặt');
    cardText = await ev(`document.querySelector('.ai-doctors-section')?.textContent ?? ''`);
    const body = await ev(`document.body.textContent`);
    const slots = await ev(`document.querySelectorAll('.ai-time-slot').length`);
    await shot('01-chat-goi-kham.png');
    if (!/Gói khám tổng quát nâng cao/i.test(cardText)) throw new Error('thiếu tên gói trong thẻ');
    if (!/Gói khám sức khỏe/i.test(cardText)) throw new Error('thiếu nhãn loại "Gói khám sức khỏe"');
    if (!/270\.000/i.test(cardText) || !/dự kiến/i.test(cardText)) throw new Error('thiếu giá dự kiến 270.000');
    if (slots < 1) throw new Error('không có giờ trống nào');
    if (/Gói khám sức khỏe nhanh/i.test(body)) throw new Error('gói đóng bán (id 9) bị gợi ý');
    if (!/chưa giữ chỗ/i.test(body)) throw new Error('thiếu ghi chú giờ chỉ để tham khảo');
    // câu trả lời của LLM (thật hoặc giả) phải có nội dung và không phải thông báo lỗi
    const reply = await ev(`[...document.querySelectorAll('.ai-bubble-assistant')].pop()?.textContent ?? ''`);
    replySample = reply.replace(/\s+/g, ' ').trim().slice(0, 300);
    if (reply.trim().length < 20) throw new Error('câu trả lời của chatbot rỗng/quá ngắn');
    if (/sự cố khi xử lý/i.test(reply)) throw new Error('chatbot trả thông báo lỗi LLM: ' + replySample);
    const btn = await ev(`document.querySelector('[data-testid="ai-open-booking"]').textContent`);
    if (!/Gói khám/i.test(btn)) throw new Error('nhãn nút không nói trang Gói khám: ' + btn);
    return `${slots} ô giờ; nút "${btn.trim()}"; trả lời: «${replySample}»`;
});

// giá backend thay đổi sau khi chat đã hiển thị 270.000 → trang đặt phải hiện giá mới
await jpost('/__set', { id: 10, price: 300000 });
const logBefore = (await jget('/__log')).length;

await guard('B2', 'Bấm nút → sang /goi-kham?goi=10, chưa có request đặt lịch nào', async () => {
    await ev(`document.querySelector('[data-testid="ai-open-booking"]').click()`);
    await waitFor(`location.pathname === '/goi-kham' && location.search === '?goi=10'`, 15000, 'URL /goi-kham?goi=10');
    return await ev(`location.pathname + location.search`);
});

await guard('B3', 'Trang Gói Khám: chọn sẵn đúng gói 10, giá LẤY LẠI từ backend (300.000, không phải 270.000 của chat)', async () => {
    await waitFor(`!!document.querySelector('[data-testid="pk-detail"]')`, 20000, 'chi tiết gói');
    const detail = await ev(`document.querySelector('[data-testid="pk-detail"]').textContent`);
    const note = await ev(`document.querySelector('[data-testid="pk-preselect-note"]')?.textContent ?? ''`);
    await shot('02-goi-kham-chon-san.png');
    if (!/Gói khám tổng quát nâng cao/i.test(detail)) throw new Error('chi tiết không phải gói 10');
    if (!/300\.000/i.test(detail)) throw new Error('giá không lấy lại từ backend: ' + detail.slice(0, 120));
    if (/270\.000/i.test(detail)) throw new Error('còn giá cũ 270.000');
    if (!/tải lại từ hệ thống/i.test(note)) throw new Error('thiếu ghi chú chọn sẵn');
    return 'giá 300.000';
});

await guard('B4', 'Giờ trống tải từ service-availability của gói 10 sau khi chuyển trang', async () => {
    await waitFor(`!document.querySelector('#pk-time')?.disabled`, 20000, 'ô giờ được bật');
    const log = (await jget('/__log')).slice(logBefore);
    const avail = log.filter((l) => l.path === '/api/appointments/service-availability' && /serviceId=10(&|$)/i.test(l.query));
    const pk = log.filter((l) => l.path === '/api/packages');
    if (!pk.length) throw new Error('trang không gọi lại /api/packages');
    if (!avail.length) throw new Error('trang không gọi service-availability của gói 10');
    return `${pk.length} lần /api/packages, ${avail.length} lần service-availability sau khi chuyển trang`;
});

await guard('B5', 'Chưa có giờ chọn sẵn; chọn một giờ → có tóm tắt; DỪNG trước "Xác nhận đặt lịch"', async () => {
    const pre = await ev(`document.querySelector('#pk-time').value`);
    if (pre !== '') throw new Error('giờ đã được chọn sẵn: ' + pre);
    if (await ev(`!!document.querySelector('[data-testid="pk-summary"]')`)) throw new Error('có tóm tắt khi chưa chọn giờ');
    if (!(await ev(`document.querySelector('.pk-btn-block').disabled`))) throw new Error('nút xác nhận bật khi chưa chọn giờ');
    await ev(`document.querySelector('#pk-time').click()`);
    await waitFor(`document.querySelectorAll('.time-slot-btn').length > 0`, 8000, 'danh sách giờ');
    const n = await ev(`document.querySelectorAll('.time-slot-btn').length`);
    await ev(`document.querySelector('.time-slot-btn').click()`);
    await waitFor(`!!document.querySelector('[data-testid="pk-summary"]')`, 8000, 'tóm tắt');
    const summary = await ev(`document.querySelector('[data-testid="pk-summary"]').textContent`);
    await shot('03-goi-kham-da-chon-gio-dung-truoc-xac-nhan.png');
    if (!/300\.000/i.test(summary)) throw new Error('tóm tắt sai giá: ' + summary);
    // KHÔNG bấm "Xác nhận đặt lịch"
    return `${n} giờ trống; tóm tắt: ${summary.replace(/\s+/g, ' ').trim()}`;
});

await guard('B6', 'Backend giả không nhận POST /api/appointments nào (dừng trước xác nhận)', async () => {
    const log = await jget('/__log');
    const bad = log.filter((l) => l.method === 'POST' && l.path === '/api/appointments');
    if (bad.length) throw new Error(`${bad.length} request đặt lịch`);
    return `${log.length} request tổng, 0 POST /api/appointments`;
});

// ===== Ca 7: gói đóng bán SAU khi chat đã gợi ý (chat còn giữ cache cũ) =====
await jpost('/__set', { id: 10, price: 270000, salesOpen: true });
await guard('B7', 'Chat gợi ý gói; gói đóng bán trước khi bấm → trang báo tạm ngừng, không có form đặt', async () => {
    await navigate(WEB + '/ai-chat');
    await ask('Cho tôi hỏi gói khám tổng quát nâng cao');
    await waitFor(`!!document.querySelector('[data-testid="ai-open-booking"]')`, 60000, 'nút mở màn đặt');
    await jpost('/__set', { id: 10, salesOpen: false });
    await ev(`document.querySelector('[data-testid="ai-open-booking"]').click()`);
    await waitFor(`location.pathname === '/goi-kham' && location.search === '?goi=10'`, 15000, 'URL');
    await waitFor(`!!document.querySelector('[data-testid="pk-detail"]')`, 20000, 'chi tiết gói');
    await sleep(800);
    const detail = await ev(`document.querySelector('[data-testid="pk-detail"]').textContent`);
    const hasConfirm = await ev(`[...document.querySelectorAll('button')].some(b => /Xác nhận đặt lịch/i.test(b.textContent))`);
    await shot('04-goi-kham-dong-ban.png');
    if (!/tạm ngừng nhận đặt lịch/i.test(detail)) throw new Error('không báo tạm ngừng');
    if (hasConfirm) throw new Error('vẫn có nút Xác nhận đặt lịch');
    const log = await jget('/__log');
    if (log.some((l) => l.method === 'POST' && l.path === '/api/appointments')) throw new Error('có request đặt lịch');
    return 'báo tạm ngừng, không có nút xác nhận';
});

// ===== Ca 8: ID không tồn tại =====
await guard('B8', '/goi-kham?goi=999 (gói không còn) → báo rõ, không chọn gói nào', async () => {
    await navigate(WEB + '/goi-kham?goi=999');
    await waitFor(`!!document.querySelector('[data-testid="pk-preselect-note"]')`, 20000, 'ghi chú');
    const note = await ev(`document.querySelector('[data-testid="pk-preselect-note"]').textContent`);
    const hasDetail = await ev(`!!document.querySelector('[data-testid="pk-detail"]')`);
    if (!/không còn trong danh sách/i.test(note)) throw new Error('ghi chú sai: ' + note);
    if (hasDetail) throw new Error('đã chọn một gói');
    return 'ok';
});

record('B9', 'Lỗi JavaScript chưa bắt trong trang (exceptionThrown)', pageErrors.length === 0, pageErrors.length ? pageErrors.slice(0, 3).join(' | ') : '0');
fs.writeFileSync(path.join(OUT, 'browser-results.json'), JSON.stringify({ results, consoleErrors: consoleErrors.slice(0, 20), pageErrors }, null, 2));
await jpost('/__reset', {});
await fetch(`${CDP}/json/close/${tab.id}`).catch(() => {});
ws.close();
const failed = results.filter((r) => r.result === 'FAIL').length;
console.log(`TỔNG: ${results.length - failed}/${results.length} PASS`);
process.exit(failed ? 1 : 0);

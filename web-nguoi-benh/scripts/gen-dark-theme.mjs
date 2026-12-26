// Sinh src/assets/css/dark-theme.generated.css từ toàn bộ CSS của web bệnh nhân.
// Với mỗi quy tắc có màu nền sáng, chữ tối hoặc viền sáng, tạo quy tắc tương ứng dưới html[data-theme="dark"] với màu đã đảo sáng/tối.
// Màu thương hiệu (xanh lá, cam, xanh dương bão hòa), ảnh và màu đã tối được giữ nguyên.
// Chạy: node scripts/gen-dark-theme.mjs   (có thể chạy lại bất cứ lúc nào khi CSS gốc thay đổi; không sửa tay tệp sinh ra)
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import postcss from 'postcss';

const here = path.dirname(fileURLToPath(import.meta.url));
const srcDir = path.resolve(here, '../src');
const OUT = path.join(srcDir, 'assets/css/dark-theme.generated.css');
const PREFIX = 'html[data-theme="dark"]';

// ---------- màu ----------
const clamp = (v, lo = 0, hi = 1) => Math.min(hi, Math.max(lo, v));

function rgbToHsl(r, g, b) {
    r /= 255; g /= 255; b /= 255;
    const max = Math.max(r, g, b); const min = Math.min(r, g, b);
    let h = 0; let s = 0; const l = (max + min) / 2;
    const d = max - min;
    if (d !== 0) {
        s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
        if (max === r) h = (g - b) / d + (g < b ? 6 : 0);
        else if (max === g) h = (b - r) / d + 2;
        else h = (r - g) / d + 4;
        h /= 6;
    }
    return [h, s, l];
}

function hslToRgb(h, s, l) {
    if (s === 0) { const v = Math.round(l * 255); return [v, v, v]; }
    const q = l < 0.5 ? l * (1 + s) : l + s - l * s;
    const p = 2 * l - q;
    const f = (t) => {
        if (t < 0) t += 1; if (t > 1) t -= 1;
        if (t < 1 / 6) return p + (q - p) * 6 * t;
        if (t < 1 / 2) return q;
        if (t < 2 / 3) return p + (q - p) * (2 / 3 - t) * 6;
        return p;
    };
    return [f(h + 1 / 3), f(h), f(h - 1 / 3)].map((v) => Math.round(v * 255));
}

function parseColor(token) {
    const t = token.trim().toLowerCase();
    if (t === 'white') return { r: 255, g: 255, b: 255, a: 1 };
    let m = t.match(/^#([0-9a-f]{3,8})$/);
    if (m) {
        let hex = m[1];
        if (hex.length === 3 || hex.length === 4) hex = hex.split('').map((c) => c + c).join('');
        if (hex.length !== 6 && hex.length !== 8) return null;
        return { r: parseInt(hex.slice(0, 2), 16), g: parseInt(hex.slice(2, 4), 16), b: parseInt(hex.slice(4, 6), 16), a: hex.length === 8 ? parseInt(hex.slice(6, 8), 16) / 255 : 1 };
    }
    m = t.match(/^rgba?\(\s*([\d.]+)[\s,]+([\d.]+)[\s,]+([\d.]+)(?:[\s,/]+([\d.]+%?))?\s*\)$/);
    if (m) {
        let a = 1;
        if (m[4] !== undefined) a = m[4].endsWith('%') ? parseFloat(m[4]) / 100 : parseFloat(m[4]);
        return { r: +m[1], g: +m[2], b: +m[3], a };
    }
    return null;
}

const fmt = ({ r, g, b, a }) => (a < 1 ? `rgba(${r}, ${g}, ${b}, ${+a.toFixed(3)})` : `#${[r, g, b].map((v) => v.toString(16).padStart(2, '0')).join('')}`);

// mode: 'bg' | 'fg' | 'line'
function mapColor(c, mode) {
    const [h, s, l] = rgbToHsl(c.r, c.g, c.b);
    if (mode === 'bg') {
        if (l < 0.78) return null;
        const nl = 0.12 + (1 - l) * 0.6;
        const ns = s < 0.1 ? 0.2 : clamp(s * 0.45, 0, 0.3);
        const nh = s < 0.1 ? 210 / 360 : h;
        const [r, g, b] = hslToRgb(nh, ns, nl);
        return { r, g, b, a: c.a };
    }
    if (mode === 'fg') {
        // Chữ trung tính (xám, đen, xanh navy): đảo sang sáng. Càng đậm ở bản sáng thì càng sáng ở bản tối; xám nhạt/vừa (#888, #999)
        // cũng được nâng lên để đủ tương phản trên nền tối. Pha chút xanh lạnh cho hài hòa với nền.
        if (s <= 0.3) {
            if (l > 0.82) return null; // chữ vốn rất sáng (trắng, xám nhạt) giữ nguyên
            const nl = clamp(0.98 - l * 0.18, 0.88, 0.97);
            const [r, g, b] = hslToRgb(s < 0.08 ? 210 / 360 : h, clamp(s * 0.4, 0, 0.18), nl);
            return { r, g, b, a: c.a };
        }
        // Chữ có màu: xanh dương/tím/đỏ sẫm được nâng sáng; xanh lá và cam đã đủ tương phản thì giữ
        const isGreen = h > 0.22 && h < 0.5;
        const target = isGreen ? 0.4 : 0.64;
        if (l >= target) return null;
        const [r, g, b] = hslToRgb(h, clamp(s, 0, 0.9), target);
        return { r, g, b, a: c.a };
    }
    // line (viền)
    if (l < 0.7) return null;
    const [r, g, b] = hslToRgb(210 / 360, 0.15, 0.24);
    return { r, g, b, a: c.a };
}

// thay mọi mã màu trong giá trị (bỏ qua phần url(...))
const COLOR_RE = /#[0-9a-fA-F]{3,8}\b|rgba?\([^)]*\)|\bwhite\b/g;

function mapValue(value, mode) {
    const parts = value.split(/(url\([^)]*\))/g);
    let changed = false;
    const out = parts.map((part) => {
        if (part.startsWith('url(')) return part;
        return part.replace(COLOR_RE, (tok) => {
            const c = parseColor(tok);
            if (!c) return tok;
            const m = mapColor(c, mode);
            if (!m) return tok;
            changed = true;
            return fmt(m);
        });
    });
    return changed ? out.join('') : null;
}

const BG_PROPS = new Set(['background', 'background-color', 'background-image']);
const FG_PROPS = new Set(['color', 'fill', 'stroke', 'caret-color', 'text-decoration-color']);
const LINE_PROPS = /^(border(-(top|right|bottom|left|inline|block))?(-(color))?|outline(-color)?|column-rule(-color)?)$/;

// ---------- chọn bộ chọn ----------
function splitSelectors(sel) {
    const out = []; let depth = 0; let cur = '';
    for (const ch of sel) {
        if (ch === '(' || ch === '[') depth += 1;
        if (ch === ')' || ch === ']') depth -= 1;
        if (ch === ',' && depth === 0) { out.push(cur.trim()); cur = ''; } else cur += ch;
    }
    if (cur.trim()) out.push(cur.trim());
    return out;
}

function prefixSelector(sel) {
    if (sel.startsWith(':root')) return null; // biến toàn cục xử lý thủ công
    if (/^html\b/.test(sel)) return sel.replace(/^html/, PREFIX);
    return `${PREFIX} ${sel}`;
}

// ---------- duyệt ----------
function ruleOutput(rule) {
    const decls = [];
    rule.walkDecls((d) => {
        if (d.parent !== rule) return;
        const prop = d.prop.toLowerCase();
        let mapped = null;
        if (BG_PROPS.has(prop)) mapped = mapValue(d.value, 'bg');
        else if (FG_PROPS.has(prop)) mapped = mapValue(d.value, 'fg');
        else if (LINE_PROPS.test(prop)) mapped = mapValue(d.value, 'line');
        if (mapped) decls.push(`  ${d.prop}: ${mapped}${d.important ? ' !important' : ''};`);
    });
    if (!decls.length) return '';
    const selectors = splitSelectors(rule.selector).map(prefixSelector).filter(Boolean);
    if (!selectors.length) return '';
    return `${selectors.join(',\n')} {\n${decls.join('\n')}\n}\n`;
}

function walkContainer(container) {
    let out = '';
    container.each((node) => {
        if (node.type === 'rule') out += ruleOutput(node);
        else if (node.type === 'atrule' && /^(media|supports)$/i.test(node.name)) {
            const inner = walkContainer(node);
            if (inner) out += `@${node.name} ${node.params} {\n${inner.split('\n').map((l) => (l ? `  ${l}` : l)).join('\n')}}\n`;
        }
    });
    return out;
}

function listCss(dir) {
    return fs.readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
        const p = path.join(dir, e.name);
        if (e.isDirectory()) return listCss(p);
        return e.name.endsWith('.css') && !/dark-theme/.test(e.name) && !isSkipped(p) ? [p] : [];
    });
}

// CSS không đảo màu: banner trượt dùng ảnh có sẵn nền pastel (background-size: contain), đảo màu nền sẽ làm viền trên/dưới bị đen
const SKIP_FILES = new Set(['components/Carousel/Carousel.css']);
const isSkipped = (file) => SKIP_FILES.has(path.relative(srcDir, file).split(path.sep).join('/'));

const files = listCss(srcDir).sort((a, b) => {
    // main.css nạp sau cùng trong App.jsx nên đặt cuối để thứ tự ưu tiên giống bản sáng
    const am = a.endsWith(`${path.sep}main.css`) ? 1 : 0;
    const bm = b.endsWith(`${path.sep}main.css`) ? 1 : 0;
    return am - bm || a.localeCompare(b);
});

let css = '/* TẠO TỰ ĐỘNG bởi scripts/gen-dark-theme.mjs - không sửa tay. Chạy lại: node scripts/gen-dark-theme.mjs */\n';
let rules = 0;
for (const file of files) {
    const root = postcss.parse(fs.readFileSync(file, 'utf8'), { from: file });
    const body = walkContainer(root);
    if (body) {
        css += `\n/* ${path.relative(srcDir, file).replace(/\\/g, '/')} */\n${body}`;
        rules += (body.match(/\{/g) || []).length;
    }
}
fs.writeFileSync(OUT, css);
console.log(`Đã ghi ${path.relative(process.cwd(), OUT)}: ${files.length} tệp CSS, khoảng ${rules} khối, ${(css.length / 1024).toFixed(0)} KB`);

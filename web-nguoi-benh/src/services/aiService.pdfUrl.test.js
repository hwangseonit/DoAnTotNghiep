import { describe, it, expect } from 'vitest';
import { AI_API_BASE_URL, buildAiPdfUrl } from './aiService';

describe('buildAiPdfUrl (link PDF nguồn chatbot)', () => {
    it('dùng URL AI đã cấu hình và mở đúng trang', () => {
        expect(buildAiPdfUrl('DaiThaoDuong_BYT.pdf', 21)).toBe(`${AI_API_BASE_URL}/api/pdfs/DaiThaoDuong_BYT.pdf#page=21`);
    });

    it('mã hóa tên file có ký tự tiếng Việt/khoảng trắng', () => {
        const url = buildAiPdfUrl('HDĐT-CoXuongKhop-BYT.pdf', 124);
        expect(url).toContain('/api/pdfs/HD%C4%90T-CoXuongKhop-BYT.pdf#page=124');
        expect(buildAiPdfUrl('a b.pdf', 2)).toContain('/a%20b.pdf#page=2');
    });

    it('không gắn #page khi thiếu số trang', () => {
        expect(buildAiPdfUrl('x.pdf')).toBe(`${AI_API_BASE_URL}/api/pdfs/x.pdf`);
    });

    it('không gắn cứng localhost:8000 trong mã trang chat', async () => {
        const fs = await import('node:fs');
        const src = fs.readFileSync('src/components/AIAssistant/AIChatPanel.jsx', 'utf8');
        expect(src).not.toMatch(/localhost:8000\/api\/pdfs/);
    });
});

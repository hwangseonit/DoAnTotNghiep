// CHATBOT-RETRIEVAL-FIX-1 (15/11/2026): tách "Nguồn được trích" / "Tài liệu liên quan"; nút dịch vụ chatbot mở đúng màn đặt.
import { describe, it, expect } from 'vitest';
import { buildServiceBookingTarget, sourcePdfFilename, splitSources } from './aiService';

const S = (id, cited) => ({ id, cited, document_name: `Tai_lieu_${id}`, page: 3, pdf_filename: `${id}.pdf` });

describe('splitSources', () => {
    it('có trích dẫn hợp lệ: sources là nguồn được trích, retrieved là tài liệu liên quan', () => {
        const r = splitSources({ sources: [S('S1', true)], retrieved: [S('S2', false), S('S3', false)] });
        expect(r.legacy).toBe(false);
        expect(r.cited.map((s) => s.id)).toEqual(['S1']);
        expect(r.related.map((s) => s.id)).toEqual(['S2', 'S3']);
    });
    it('có căn cứ nhưng LLM không trích / LLM lỗi: không có nguồn được trích, chỉ có tài liệu liên quan', () => {
        const r = splitSources({ sources: [], retrieved: [S('S1', false), S('S2', false)] });
        expect(r.cited).toEqual([]);
        expect(r.related.map((s) => s.id)).toEqual(['S1', 'S2']);
    });
    it('thiếu căn cứ: cả hai rỗng', () => {
        const r = splitSources({ sources: [], retrieved: [] });
        expect(r).toEqual({ legacy: false, cited: [], related: [] });
    });
    it('backend mới lỡ để nguồn cited=false trong sources: chuyển sang tài liệu liên quan, không gọi là được trích', () => {
        const r = splitSources({ sources: [S('S1', true), S('S2', false)], retrieved: [] });
        expect(r.cited.map((s) => s.id)).toEqual(['S1']);
        expect(r.related.map((s) => s.id)).toEqual(['S2']);
    });
    it('backend cũ (không có retrieved): giữ hành vi cũ, mọi sources hiện chung', () => {
        const r = splitSources({ sources: [S('S1', false), S('S2', false)] });
        expect(r.legacy).toBe(true);
        expect(r.cited.map((s) => s.id)).toEqual(['S1', 'S2']);
        expect(r.related).toEqual([]);
    });
    it('tin nhắn tải lại từ lịch sử (không có sources): không vỡ', () => {
        expect(splitSources({})).toEqual({ legacy: true, cited: [], related: [] });
        expect(splitSources(undefined)).toEqual({ legacy: true, cited: [], related: [] });
    });
});

describe('sourcePdfFilename', () => {
    it('ưu tiên pdf_filename, nếu không suy từ document_name', () => {
        expect(sourcePdfFilename({ pdf_filename: 'a.pdf', document_name: 'x' })).toBe('a.pdf');
        expect(sourcePdfFilename({ document_name: 'Tim_BYT_structure' })).toBe('Tim_BYT.pdf');
    });
});

describe('buildServiceBookingTarget', () => {
    it('gói khám → trang Gói khám, chọn sẵn theo ID gói, không mang giá/giờ của chat', () => {
        const t = buildServiceBookingTarget({
            kind: 'package', service_id: 7, version_id: 70, price: 1, available_slots: [{ date: '2099-01-01' }], sales_open: false,
        });
        expect(t).toEqual({ path: '/goi-kham?goi=7' });
    });
    it('backend cũ không có kind nhưng có version_id → gói khám', () => {
        expect(buildServiceBookingTarget({ service_id: 7, version_id: 70 }).path).toBe('/goi-kham?goi=7');
    });
    it('gói thiếu/sai ID → /goi-kham trần, không chọn sẵn', () => {
        expect(buildServiceBookingTarget({ kind: 'package', service_id: null }).path).toBe('/goi-kham');
        expect(buildServiceBookingTarget({ kind: 'package', service_id: 'abc' }).path).toBe('/goi-kham');
    });
    it('dịch vụ khám → /dat-lich chọn sẵn đúng mục { id, type, code, name }', () => {
        const t = buildServiceBookingTarget({
            kind: 'service', service_id: 3, service_type: 'DICH_VU', code: 'DV3', service_name: 'Khám dinh dưỡng',
        });
        expect(t).toEqual({
            path: '/dat-lich',
            state: { selectedService: { id: 3, type: 'DICH_VU', code: 'DV3', name: 'Khám dinh dưỡng' } },
        });
    });
    it('xét nghiệm → /dat-lich với type XET_NGHIEM', () => {
        const t = buildServiceBookingTarget({ kind: 'lab', service_id: 4, service_type: 'XET_NGHIEM', service_name: 'Glucose' });
        expect(t.path).toBe('/dat-lich');
        expect(t.state.selectedService).toEqual({ id: 4, type: 'XET_NGHIEM', code: null, name: 'Glucose' });
    });
});

// CHATBOT-BGE-M3-FIX (15/11/2026): dòng "Chưa tìm thấy căn cứ…" chỉ hiện khi thiếu căn cứ VÀ câu hỏi cần căn cứ y khoa.
import { describe, it, expect } from 'vitest';
import { showNoEvidenceNotice } from './aiService';

describe('showNoEvidenceNotice', () => {
    it('câu hỏi y khoa thiếu căn cứ: hiện', () => {
        expect(showNoEvidenceNotice({ role: 'assistant', grounded: false, evidenceExpected: true })).toBe(true);
    });
    it('hỏi bác sĩ/dịch vụ/đặt lịch/chào hỏi (không cần căn cứ): không hiện', () => {
        expect(showNoEvidenceNotice({ role: 'assistant', grounded: false, evidenceExpected: false })).toBe(false);
    });
    it('có căn cứ: không hiện', () => {
        expect(showNoEvidenceNotice({ role: 'assistant', grounded: true, evidenceExpected: true })).toBe(false);
    });
    it('backend cũ chưa trả evidence_expected: giữ hành vi cũ (hiện khi thiếu căn cứ)', () => {
        expect(showNoEvidenceNotice({ role: 'assistant', grounded: false })).toBe(true);
    });
    it('tin nhắn của người dùng: không bao giờ hiện', () => {
        expect(showNoEvidenceNotice({ role: 'user', grounded: false })).toBe(false);
    });
});

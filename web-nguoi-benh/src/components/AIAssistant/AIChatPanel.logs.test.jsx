// CHATBOT-HISTORY-FIX6: /ai-chat không log câu hỏi, lịch sử, phản hồi AI (kể cả nguồn, bác sĩ/dịch vụ gợi ý, lịch trống) và danh sách hội thoại.
// Dữ liệu GIẢ có bác sĩ/dịch vụ gợi ý (môi trường thử với LLM giả không sinh gợi ý nên ca này kiểm riêng ở mức thành phần).
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

const m = vi.hoisted(() => ({ sendChatMessage: vi.fn(), getAIConversations: vi.fn(), getAIMessages: vi.fn() }));
vi.mock('react-router-dom', () => ({ useNavigate: () => vi.fn() }));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn(), info: vi.fn(), warning: vi.fn() } }));
vi.mock('../../contexts/AuthContext', () => ({ useAuth: () => ({ isAuthenticated: true, loading: false }) }));
vi.mock('../../services/appointmentService', () => ({ default: { getPatients: vi.fn(async () => ({ data: [] })) } }));
vi.mock('../Profile/AddFamilyMemberModal', () => ({ default: () => null }));
vi.mock('../../services/chatService', () => ({ default: { getAIConversations: m.getAIConversations, getAIMessages: m.getAIMessages } }));
vi.mock('../../services/aiService', async (orig) => ({ ...(await orig()), default: { sendChatMessage: m.sendChatMessage, clearDoctorCache: vi.fn() } }));
import AIChatPanel from './AIChatPanel';

const BI_MAT = ['CAU-HOI-GIA-1', 'CAU-HOI-GIA-2', 'PHAN-HOI-GIA-AI', 'LICH-SU-GIA-NGUOI-DUNG', 'LICH-SU-GIA-AI', 'TEN-HOI-THOAI-GIA', 'BAC-SI-GIA-NGUYEN-VAN-A', 'DICH-VU-GIA-XET-NGHIEM', 'NGUON-GIA.pdf'];
let spies;
const consoleText = () => spies.flatMap((s) => s.mock.calls).map((args) => args.map((a) => {
    try { return typeof a === 'string' ? a : JSON.stringify(a, Object.getOwnPropertyNames(Object(a))); } catch { return String(a); }
}).join(' ')).join('\n');

beforeEach(() => {
    spies = ['log', 'warn', 'error', 'info', 'debug'].map((k) => vi.spyOn(console, k).mockImplementation(() => { }));
    HTMLElement.prototype.scrollIntoView = vi.fn();
    m.getAIConversations.mockResolvedValue([{ id: 7, patientName: 'TEN-HOI-THOAI-GIA', responder: 'AI' }]);
    m.getAIMessages.mockResolvedValue({ messages: [
        { id: 1, senderId: 3, message: 'LICH-SU-GIA-NGUOI-DUNG' },
        { id: 2, senderId: null, message: 'LICH-SU-GIA-AI', sources: ['NGUON-GIA.pdf'], recommendedDoctors: [{ doctor_id: 1, doctor_name: 'BAC-SI-GIA-NGUYEN-VAN-A', specialty: 'Nội', available_slots: [] }], recommendedServices: [] },
    ] });
    m.sendChatMessage.mockResolvedValue({
        response: 'PHAN-HOI-GIA-AI', conversation_id: 7, conversation_name: 'TEN-HOI-THOAI-GIA', sources: ['NGUON-GIA.pdf'], needs_appointment: true,
        recommended_doctors: [{ doctor_id: 1, doctor_name: 'BAC-SI-GIA-NGUYEN-VAN-A', specialty: 'Nội', confidence: 0.9, available_slots: [{ date: '2026-12-01', shift: 'SANG', total_slots: 3, available_times: ['08:00'], invalidTimes: [], available: true }] }],
        recommended_services: [{ service_id: 5, service_name: 'DICH-VU-GIA-XET-NGHIEM', service_type: 'XET_NGHIEM', price: 1000, confidence: 0.8, available_slots: [{ date: '2026-12-01', total_slots: 2, available_times: ['09:00'] }] }],
    });
});
afterEach(() => vi.restoreAllMocks());

it('mở lại lịch sử và gửi câu mới có gợi ý bác sĩ/dịch vụ: giao diện vẫn hiện đủ, console không chứa câu hỏi, lịch sử, phản hồi AI, gợi ý, tên hội thoại', async () => {
    const { container } = render(<AIChatPanel onClose={() => {}} />);
    // mở lại lịch sử (khung nổi: mở danh sách bằng nút Lịch sử)
    fireEvent.click(screen.getByRole('button', { name: 'Lịch sử trò chuyện' }));
    fireEvent.click(await screen.findByText('TEN-HOI-THOAI-GIA'));
    expect(await screen.findByText('LICH-SU-GIA-NGUOI-DUNG')).toBeTruthy();
    expect(container.textContent).toContain('LICH-SU-GIA-AI');
    // gửi câu mới
    fireEvent.change(container.querySelector('.ai-textarea'), { target: { value: 'CAU-HOI-GIA-1' } });
    fireEvent.click(container.querySelector('.ai-send-button'));
    await waitFor(() => expect(container.textContent).toContain('PHAN-HOI-GIA-AI'));
    // lịch sử gửi sang AI vẫn đầy đủ (hành vi không đổi)
    expect(m.sendChatMessage).toHaveBeenCalledWith('CAU-HOI-GIA-1', expect.arrayContaining([expect.objectContaining({ content: 'LICH-SU-GIA-NGUOI-DUNG' })]), 7);
    expect(container.textContent).toContain('BAC-SI-GIA-NGUYEN-VAN-A');
    const text = consoleText();
    for (const x of BI_MAT) expect(text, `console chứa "${x}"`).not.toContain(x);
});

it('lỗi gửi câu hỏi: chỉ log thông điệp lỗi, không log câu hỏi', async () => {
    m.sendChatMessage.mockRejectedValue(new Error('AI request failed: Bad Gateway'));
    const { container } = render(<AIChatPanel onClose={() => {}} />);
    fireEvent.change(await waitFor(() => { const e = container.querySelector('.ai-textarea'); if (!e) throw new Error('chờ'); return e; }), { target: { value: 'CAU-HOI-GIA-2' } });
    fireEvent.click(container.querySelector('.ai-send-button'));
    await waitFor(() => expect(spies[2]).toHaveBeenCalled());
    const text = consoleText();
    expect(text).toContain('AI request failed: Bad Gateway');
    expect(text).not.toContain('CAU-HOI-GIA-2');
});

// WEB-AI-WIDGET: nút trợ lý AI nổi, khung chat mở/đóng, đường dẫn cũ /ai-chat, ẩn nguồn và mã trích dẫn, lời mời đăng nhập.
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';

const m = vi.hoisted(() => ({ auth: { isAuthenticated: true, loading: false, user: { id: 3 } }, chat: { isChatOpen: false, isChatPopupOpen: false }, send: vi.fn() }));
vi.mock('../../contexts/AuthContext', () => ({ useAuth: () => m.auth }));
vi.mock('../../contexts/ChatContext', () => ({ useChat: () => m.chat }));
vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }));
vi.mock('../../services/appointmentService', () => ({ default: { getPatients: vi.fn(async () => ({ data: [] })) } }));
vi.mock('../Profile/AddFamilyMemberModal', () => ({ default: () => null }));
vi.mock('../../services/chatService', () => ({ default: { getAIConversations: vi.fn(async () => []), getAIMessages: vi.fn() } }));
vi.mock('../../services/aiService', async (orig) => ({ ...(await orig()), default: { sendChatMessage: m.send } }));

import { AIAssistantProvider } from './AIAssistantContext';
import AIAssistantWidget, { AIChatRedirect } from './AIAssistantWidget';

const app = (path = '/') => render(
    <MemoryRouter initialEntries={[path]}>
        <AIAssistantProvider>
            <AIAssistantWidget />
            <Routes>
                <Route path="/" element={<div>Trang chủ</div>} />
                <Route path="/login" element={<div>Trang đăng nhập</div>} />
                <Route path="/ai-chat" element={<AIChatRedirect />} />
            </Routes>
        </AIAssistantProvider>
    </MemoryRouter>,
);

beforeEach(() => {
    m.auth = { isAuthenticated: true, loading: false, user: { id: 3 } };
    m.chat = { isChatOpen: false, isChatPopupOpen: false };
    m.send.mockReset();
    HTMLElement.prototype.scrollIntoView = vi.fn();
});

it('nút nổi mở khung chat; đóng bằng nút X hoặc Esc; đóng/mở lại vẫn giữ cuộc trò chuyện', async () => {
    m.send.mockResolvedValue({ response: 'Bạn nên đi khám để bác sĩ đánh giá [S1].', sources: [{ id: 'S1', document_name: 'TAI_LIEU', page: 2, cited: true }], retrieved: [{ document_name: 'TAI_LIEU_KHAC', page: 5 }], recommended_doctors: [], recommended_services: [], conversation_id: 9 });
    const { container } = app();
    expect(screen.getByRole('button', { name: 'Mở trợ lý AI tư vấn' })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Mở trợ lý AI tư vấn' }));
    expect(screen.getByRole('dialog', { name: 'Trợ lý AI tư vấn' })).toBeTruthy();
    expect(container.textContent).toContain('Phòng Khám Đa Khoa Thông Minh');
    expect(container.textContent).not.toMatch(/Thái Hà/);
    expect(screen.queryByRole('button', { name: 'Mở trợ lý AI tư vấn' })).toBeNull();

    fireEvent.change(container.querySelector('.ai-textarea'), { target: { value: 'đau đầu' } });
    fireEvent.click(container.querySelector('.ai-send-button'));
    await waitFor(() => expect(container.textContent).toContain('Bạn nên đi khám để bác sĩ đánh giá'));
    // không hiện mã trích dẫn và danh sách nguồn
    expect(container.textContent).not.toContain('[S1]');
    expect(container.textContent).not.toContain('TAI_LIEU');

    fireEvent.click(screen.getByRole('button', { name: 'Đóng trợ lý AI' }));
    expect(container.querySelector('.aiw-root.is-closed')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Mở trợ lý AI tư vấn' }));
    expect(container.textContent).toContain('Bạn nên đi khám để bác sĩ đánh giá');
    act(() => { window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' })); });
    expect(container.querySelector('.aiw-root.is-closed')).toBeTruthy();
});

it('gợi ý câu hỏi bằng nút "+": chọn gợi ý thì điền vào ô nhập', () => {
    const { container } = app();
    fireEvent.click(screen.getByRole('button', { name: 'Mở trợ lý AI tư vấn' }));
    fireEvent.click(screen.getByRole('button', { name: 'Gợi ý câu hỏi' }));
    fireEvent.click(screen.getByRole('button', { name: 'Phòng khám có những gói khám nào?' }));
    expect(container.querySelector('.ai-textarea').value).toBe('Phòng khám có những gói khám nào?');
});

it('chưa đăng nhập: khung hiện lời mời đăng nhập, không gọi AI', () => {
    m.auth = { isAuthenticated: false, loading: false, user: null };
    app();
    fireEvent.click(screen.getByRole('button', { name: 'Mở trợ lý AI tư vấn' }));
    expect(screen.getByText('Đăng nhập để trò chuyện với trợ lý AI')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập' }));
    expect(screen.getByText('Trang đăng nhập')).toBeTruthy();
    expect(m.send).not.toHaveBeenCalled();
});

it('đường dẫn cũ /ai-chat: mở khung trợ lý và về trang chủ', async () => {
    app('/ai-chat');
    await waitFor(() => expect(screen.getByText('Trang chủ')).toBeTruthy());
    expect(screen.getByRole('dialog', { name: 'Trợ lý AI tư vấn' })).toBeTruthy();
});

it('ẩn nút nổi khi đang mở chat lễ tân, và ở trang đăng nhập', () => {
    m.chat = { isChatOpen: false, isChatPopupOpen: true };
    const { unmount } = app();
    expect(screen.queryByRole('button', { name: 'Mở trợ lý AI tư vấn' })).toBeNull();
    unmount();
    m.chat = { isChatOpen: false, isChatPopupOpen: false };
    app('/login');
    expect(screen.queryByRole('button', { name: 'Mở trợ lý AI tư vấn' })).toBeNull();
});

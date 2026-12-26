// CHATBOT-HISTORY-FIX5: ChatContext — cách ly phiên (dọn dữ liệu, bỏ phản hồi REST đến muộn) và đăng ký theo mục đích ('nen' / 'phong').
import { act, render } from '@testing-library/react';
import { useEffect, useState } from 'react';
import { beforeEach, expect, it, vi } from 'vitest';

const m = vi.hoisted(() => ({
    regs: [],          // { id, purpose, cb, active }
    getConversations: vi.fn(),
    getMessages: vi.fn(),
    setUser: null,
}));

vi.mock('../services/chatService', () => ({
    default: {
        getConversations: m.getConversations,
        getMessages: m.getMessages,
        loadMoreMessages: vi.fn(),
        markConversationAsRead: vi.fn(() => Promise.resolve(null)),
    },
}));
vi.mock('../services/websocketService', () => ({
    default: {
        isConnected: () => true,
        onStatus: () => () => { },
        connect: vi.fn(),
        endSession: vi.fn(),
        sendChatMessage: vi.fn(),
        subscribeToChatConversation: (id, cb, purpose) => {
            const r = { id, purpose, cb, active: true };
            m.regs.push(r);
            return () => { r.active = false; };
        },
    },
}));
vi.mock('./AuthContext', () => ({
    useAuth: () => {
        const [user, setUser] = useState({ id: 3 });
        m.setUser = setUser;
        return { user };
    },
}));

import { ChatProvider, useChat } from './ChatContext';
import { endClientSession } from '../services/sessionLifecycle';

let ctx;
const Probe = () => { ctx = useChat(); return null; };
const active = (purpose) => m.regs.filter((r) => r.active && r.purpose === purpose).map((r) => r.id).sort();
const deferred = () => { let resolve; const p = new Promise((r) => { resolve = r; }); return { p, resolve }; };
const flush = () => act(async () => { await Promise.resolve(); await Promise.resolve(); });

beforeEach(() => {
    m.regs.length = 0;
    m.getConversations.mockReset();
    m.getMessages.mockReset();
});

it('đăng ký nền cho mọi phòng; đăng ký phòng chỉ khi đang mở và khung chat hiển thị; rời trang chat → hủy đăng ký phòng, giữ nền', async () => {
    m.getConversations.mockResolvedValue([{ id: 1, newMessage: false }, { id: 2, newMessage: false }]);
    m.getMessages.mockResolvedValue({ messages: [{ id: 10, conversationId: 1, senderId: 2, message: 'cũ' }], lastReadId: 10 });
    render(<ChatProvider><Probe /></ChatProvider>);
    await flush();
    expect(active('nen')).toEqual([1, 2]);
    expect(active('phong')).toEqual([]);
    act(() => { ctx.setIsChatOpen(true); ctx.selectConversation({ id: 1 }); });
    await flush();
    expect(active('phong')).toEqual([1]);
    // tin tới phòng đang mở qua đăng ký 'phong' → thêm vào khung, không trùng
    const phong = m.regs.find((r) => r.active && r.purpose === 'phong');
    act(() => { phong.cb({ id: 11, conversationId: 1, senderId: 2, message: 'mới' }); phong.cb({ id: 11, conversationId: 1, senderId: 2, message: 'mới' }); });
    expect(ctx.messages.map((x) => x.id)).toEqual([10, 11]);
    // đổi sang phòng 2 → hủy 'phong' của phòng 1
    act(() => ctx.selectConversation({ id: 2 }));
    await flush();
    expect(active('phong')).toEqual([2]);
    // rời trang chat → không còn đăng ký 'phong', vẫn còn nền
    act(() => ctx.setIsChatOpen(false));
    expect(active('phong')).toEqual([]);
    expect(active('nen')).toEqual([1, 2]);
});

it('kết thúc phiên: dọn dữ liệu chat; phản hồi REST của phiên cũ về muộn bị bỏ qua; phiên mới tải dữ liệu riêng', async () => {
    m.getConversations.mockResolvedValueOnce([{ id: 1, newMessage: false }]);
    const tinA = deferred();
    m.getMessages.mockReturnValueOnce(tinA.p);
    render(<ChatProvider><Probe /></ChatProvider>);
    await flush();
    act(() => { ctx.setIsChatOpen(true); ctx.selectConversation({ id: 1 }); });   // yêu cầu tin của A đang treo
    expect(ctx.conversations.map((c) => c.id)).toEqual([1]);

    // A đăng xuất (luồng dùng chung) rồi B đăng nhập trong cùng tab
    act(() => endClientSession());
    expect(ctx.conversations).toEqual([]);
    expect(ctx.activeConversation).toBeNull();
    expect(ctx.messages).toEqual([]);
    const tinCuaB = deferred();
    m.getConversations.mockReturnValueOnce(tinCuaB.p);
    act(() => m.setUser({ id: 4 }));
    // phản hồi tin của A về muộn
    await act(async () => { tinA.resolve({ messages: [{ id: 99, conversationId: 1, senderId: 3, message: 'của A' }], lastReadId: 99 }); await tinA.p; });
    expect(ctx.messages).toEqual([]);
    await act(async () => { tinCuaB.resolve([{ id: 7, newMessage: true }]); await tinCuaB.p; });
    expect(ctx.conversations.map((c) => c.id)).toEqual([7]);
    expect(active('nen')).toEqual([7]);
    expect(active('phong')).toEqual([]);
});

it('tải thẳng trang chat (người dùng có sau lần render đầu): khung chat vẫn được tính là đang mở → có đăng ký phòng', async () => {
    m.getConversations.mockResolvedValue([{ id: 1, newMessage: false }]);
    m.getMessages.mockResolvedValue({ messages: [], lastReadId: null });
    const TrangChat = () => { const c = useChat(); ctx = c; const { setIsChatOpen } = c; useEffect(() => { setIsChatOpen(true); return () => setIsChatOpen(false); }, [setIsChatOpen]); return null; };
    render(<ChatProvider><TrangChat /></ChatProvider>);
    act(() => m.setUser(null));
    await flush();
    act(() => m.setUser({ id: 3 }));
    await flush();
    act(() => ctx.selectConversation({ id: 1 }));
    await flush();
    expect(ctx.isChatOpen).toBe(true);
    expect(active('phong')).toEqual([1]);
});

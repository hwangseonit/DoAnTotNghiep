import { createContext, useContext, useState, useEffect, useCallback, useRef } from 'react';
import chatService from '../services/chatService';
import websocketService from '../services/websocketService';
import { onSessionEnd } from '../services/sessionLifecycle';
import { useAuth } from './AuthContext';

const ChatContext = createContext();

/**
 * CHATBOT-HISTORY-FIX5:
 * - Cách ly phiên: khi kết thúc/đổi phiên (sessionLifecycle) hoặc đổi người dùng → dọn toàn bộ dữ liệu chat và tăng "thế hệ";
 *   mọi phản hồi REST bắt đầu ở thế hệ cũ (hoặc cho phòng không còn đang mở) bị bỏ qua khi về muộn.
 * - Đăng ký WebSocket theo mục đích, mỗi phòng một subscription STOMP:
 *     'nen'   — mọi phòng trong danh sách: cập nhật tin cuối + đánh dấu tin mới (biểu tượng/badge), giữ cả khi đóng chat;
 *     'phong' — phòng đang mở VÀ khung chat đang hiển thị: thêm tin vào khung. Rời phòng (đổi phòng, rời trang chat, đóng popup)
 *               → hủy đăng ký 'phong', kể cả khi đăng ký đang chờ vì socket đang kết nối lại.
 * - Không log nội dung tin nhắn, đối tượng hội thoại, URL đính kèm hay thông tin người bệnh.
 */
export const ChatProvider = ({ children }) => {
    const { user } = useAuth();
    const userId = user?.id ?? null;
    const [conversations, setConversations] = useState([]);
    const [activeConversation, setActiveConversation] = useState(null);
    const [messages, setMessages] = useState([]);
    const [lastReadId, setLastReadId] = useState(null);
    const [hasMoreOld, setHasMoreOld] = useState(false);
    const [loading, setLoading] = useState(false);
    const [wsConnected, setWsConnected] = useState(websocketService.isConnected());
    // Theo dõi trạng thái chat room đang mở (cho page route)
    const [isChatOpen, setIsChatOpen] = useState(false);
    // Theo dõi trạng thái chat popup
    const [isChatPopupOpen, setIsChatPopupOpen] = useState(false);

    // thế hệ dữ liệu phiên: tăng khi dọn → phản hồi/callback của thế hệ cũ bị bỏ qua
    const genRef = useRef(0);
    // phòng đang tải tin gần nhất (bỏ phản hồi muộn của phòng đã rời)
    const loadingRoomRef = useRef(null);

    // Sử dụng ref để lưu trữ giá trị mới nhất của state mà không trigger re-subscribe
    const chatStateRef = useRef({
        activeConversation: null,
        isChatPopupOpen: false,
        isChatOpen: false,
        userId: null
    });

    // Cập nhật ref mỗi khi state thay đổi
    useEffect(() => {
        chatStateRef.current = {
            activeConversation,
            isChatPopupOpen,
            isChatOpen,
            userId
        };
    }, [activeConversation, isChatPopupOpen, isChatOpen, userId]);

    const resetChatState = useCallback(() => {
        genRef.current += 1;
        loadingRoomRef.current = null;
        chatStateRef.current = { activeConversation: null, isChatPopupOpen: false, isChatOpen: false, userId: null };
        setIsChatPopupOpen(false);
        setActiveConversation(null);
        setConversations([]);
        setMessages([]);
        setLastReadId(null);
        setHasMoreOld(false);
        setLoading(false);
    }, []);

    // Kết thúc phiên (đăng xuất ở bất kỳ nút nào, 401, đổi tài khoản) → dọn dữ liệu chat ngay
    useEffect(() => onSessionEnd(() => resetChatState()), [resetChatState]);

    // Trạng thái kết nối cho giao diện
    useEffect(() => websocketService.onStatus((value) => setWsConnected(value)), []);

    // Tin mới cho danh sách phòng (mục đích 'nen')
    const handleBackgroundMessage = useCallback((message) => {
        const currentState = chatStateRef.current;
        setConversations((prev) => prev.map((conv) => {
            if (conv.id !== message.conversationId) return conv;
            const isNotMyMessage = message.senderId !== currentState.userId;
            const isActiveConversation = currentState.activeConversation?.id === message.conversationId;
            const isChatVisible = currentState.isChatPopupOpen || currentState.isChatOpen;
            // Đánh dấu mới nếu không phải tin của mình VÀ (chat đang đóng HOẶC đang xem phòng khác)
            const shouldMarkAsNew = isNotMyMessage && (!isChatVisible || !isActiveConversation);
            const finalNewMessage = shouldMarkAsNew || (conv.newMessage && !isActiveConversation);
            return {
                ...conv,
                lastMessage: message.message,
                lastMessageTime: message.sentTime,
                newMessage: finalNewMessage
            };
        }));
    }, []);

    // Tin của phòng đang mở (mục đích 'phong')
    const handleRoomMessage = useCallback((message) => {
        const currentState = chatStateRef.current;
        if (currentState.activeConversation?.id !== message.conversationId) return;
        setMessages((prev) => (message.id != null && prev.some((m) => m.id === message.id) ? prev : [...prev, message]));
        if (message.senderId === currentState.userId) {
            setLastReadId(message.id);
        }
    }, []);

    // Load danh sách conversations (không subscribe ở đây)
    const loadConversations = useCallback(async () => {
        const gen = genRef.current;
        try {
            setLoading(true);
            const data = await chatService.getConversations();
            if (gen !== genRef.current) return;   // phản hồi của phiên cũ
            const list = Array.isArray(data) ? data : [];
            console.log('[ChatContext] Loaded conversations:', list.length);

            // Merge với state hiện tại để giữ trạng thái newMessage đã được đánh dấu đọc ở frontend
            setConversations((prevConversations) => list.map((backendConv) => {
                const existingConv = prevConversations.find((c) => c.id === backendConv.id);
                if (existingConv && existingConv.newMessage === false) {
                    return { ...backendConv, newMessage: false };
                }
                return backendConv;
            }));
        } catch (error) {
            if (gen === genRef.current) console.error('Failed to load conversations:', (error && error.message) || 'error');
        } finally {
            if (gen === genRef.current) setLoading(false);
        }
    }, []);

    // Kết nối WebSocket khi có người dùng; đổi người dùng → dọn dữ liệu của người trước
    useEffect(() => {
        resetChatState();
        // KHÔNG đặt isChatOpen ở đây: trang /chat tự đặt khi mount/unmount (khi tải thẳng /chat, người dùng còn null ở lần render đầu)
        if (userId == null) {
            return undefined;
        }
        websocketService.connect(
            () => console.log('Chat WebSocket connected'),
            (error) => console.error('Chat WebSocket error:', (error && error.code) || 'WS_ERROR')
        );
        loadConversations();
        return undefined;
    }, [userId, loadConversations, resetChatState]);

    // Đăng ký nền cho mọi phòng trong danh sách (một lần cho mỗi tập phòng)
    const roomIdsKey = conversations.map((c) => c.id).join(',');
    useEffect(() => {
        if (userId == null || !roomIdsKey) return undefined;
        const huy = roomIdsKey.split(',').map((id) =>
            websocketService.subscribeToChatConversation(Number(id), handleBackgroundMessage, 'nen'));
        return () => huy.forEach((fn) => fn());
    }, [roomIdsKey, userId, handleBackgroundMessage]);

    // Đăng ký phòng đang mở khi khung chat đang hiển thị; rời phòng → hủy (kể cả đăng ký đang chờ)
    const activeId = activeConversation?.id ?? null;
    const isChatVisible = isChatOpen || isChatPopupOpen;
    const roomLeftRef = useRef(null);   // phòng vừa rời khi khung chat ẩn → tải lại tin khi quay lại
    const loadMessagesRef = useRef(null);
    useEffect(() => {
        if (userId == null || activeId == null || !isChatVisible) return undefined;
        if (roomLeftRef.current === activeId && loadMessagesRef.current) {
            loadMessagesRef.current(activeId);   // tin đến lúc đã rời phòng không được thêm vào khung → tải lại
        }
        roomLeftRef.current = null;
        const huy = websocketService.subscribeToChatConversation(activeId, handleRoomMessage, 'phong');
        return () => {
            huy();
            roomLeftRef.current = activeId;
        };
    }, [activeId, isChatVisible, userId, handleRoomMessage]);

    // Load messages của một conversation
    const loadMessages = useCallback(async (conversationId) => {
        const gen = genRef.current;
        loadingRoomRef.current = conversationId;
        const conHieuLuc = () => gen === genRef.current && loadingRoomRef.current === conversationId;
        try {
            setLoading(true);
            const data = await chatService.getMessages(conversationId);
            if (!conHieuLuc()) return;   // phiên cũ hoặc đã chuyển phòng khác
            const loadedMessages = data.messages || [];
            setMessages(loadedMessages);

            // Nếu lastReadId là 0 hoặc null và có tin nhắn, cập nhật lastReadId
            // thành ID của tin nhắn mới nhất để tránh hiển thị divider không cần thiết
            if ((data.lastReadId === 0 || data.lastReadId === null) && loadedMessages.length > 0) {
                setLastReadId(Math.max(...loadedMessages.map((m) => m.id)));
            } else {
                setLastReadId(data.lastReadId || null);
            }

            setHasMoreOld(data.hasMoreOld || false);

            // Đánh dấu conversation đã đọc đến tin nhắn cuối cùng (API mark-read xử lý riêng)
            if (loadedMessages.length > 0) {
                const latestMessageId = Math.max(...loadedMessages.map((m) => m.id));
                chatService.markConversationAsRead(conversationId, latestMessageId).catch(() => {
                    console.warn('[Load Messages] Failed to mark as read');
                });
            }
        } catch (error) {
            if (conHieuLuc()) console.error('Failed to load messages:', (error && error.message) || 'error');
        } finally {
            if (gen === genRef.current) setLoading(false);
        }
    }, []);
    loadMessagesRef.current = loadMessages;

    // Load more old messages
    const loadMoreOldMessages = useCallback(async (conversationId) => {
        if (!hasMoreOld) {
            console.log('[Load More] Blocked: hasMoreOld is false');
            return;
        }

        if (loading) {
            console.log('[Load More] Blocked: already loading');
            return;
        }

        const gen = genRef.current;
        try {
            setLoading(true);

            // Xác định tin nhắn cũ nhất dựa vào ID (ID nhỏ hơn = tin nhắn cũ hơn)
            const allIds = messages.map((m) => m.id).filter((id) => id);
            const minId = Math.min(...allIds);
            const oldestMessage = messages.find((m) => m.id === minId);

            if (!oldestMessage || !oldestMessage.id) {
                console.log('[Load More] No oldest message found');
                setLoading(false);
                return;
            }

            const beforeId = oldestMessage.id;
            const data = await chatService.loadMoreMessages(conversationId, beforeId);
            if (gen !== genRef.current || chatStateRef.current.activeConversation?.id !== conversationId) return;

            // Lọc: 1) ID phải < beforeId (backend có thể trả sai), 2) Chưa tồn tại
            const existingIds = new Set(messages.map((m) => m.id).filter((id) => id));
            const newMessages = (data.messages || []).filter((m) => m.id && m.id < beforeId && !existingIds.has(m.id));
            console.log('[Load More] New messages:', newMessages.length);

            if (newMessages.length > 0) {
                setMessages((prev) => [...newMessages, ...prev]);
            }

            // Cập nhật hasMoreOld dựa trên response từ backend
            setHasMoreOld(data.hasMoreOld || false);
        } catch (error) {
            if (gen === genRef.current) console.error('Failed to load more messages:', (error && error.message) || 'error');
        } finally {
            if (gen === genRef.current) setLoading(false);
        }
    }, [messages, hasMoreOld, loading]);

    // Send message
    const sendMessage = useCallback(async (messageText, urls = []) => {
        if (!user) return;

        // Nếu chưa có activeConversation, tạo conversation mới hoặc lấy conversation đầu tiên
        let conversationToUse = activeConversation;

        if (!conversationToUse) {
            if (conversations.length > 0) {
                conversationToUse = conversations[0];
                setActiveConversation(conversationToUse);
                await loadMessages(conversationToUse.id);
            } else {
                // Nếu không có conversation nào, backend sẽ tự tạo mới khi gửi tin nhắn
                conversationToUse = { id: 0 }; // ID 0 để backend biết cần tạo mới
            }
        }

        const messageDTO = {
            conversationId: parseInt(conversationToUse.id),
            senderId: user.id,
            message: messageText,
            sentTime: new Date().toISOString(),
            urls: urls,
        };

        try {
            websocketService.sendChatMessage(messageDTO);

            // Sau khi gửi, load lại conversations nếu là conversation mới
            if (conversationToUse.id === 0) {
                setTimeout(() => loadConversations(), 500);
            }
        } catch (error) {
            console.error('Failed to send message:', (error && error.message) || 'error');
            throw error;
        }
    }, [activeConversation, user, conversations, loadMessages, loadConversations]);

    // Select active conversation
    const selectConversation = useCallback((conversation) => {
        setActiveConversation(conversation);
        if (conversation) {
            loadMessages(conversation.id);

            // Xóa badge "Mới" khi chọn conversation
            if (conversation.newMessage) {
                setConversations((prev) =>
                    prev.map((conv) =>
                        conv.id === conversation.id
                            ? { ...conv, newMessage: false }
                            : conv
                    )
                );
            }
        } else {
            loadingRoomRef.current = null;
            setMessages([]);
        }
    }, [loadMessages]);

    // Toggle chat popup
    const openChatPopup = useCallback(() => {
        setIsChatPopupOpen(true);

        // Nếu chưa có conversations, load trước
        if (conversations.length === 0) {
            loadConversations();
            // Logic chọn conversation đầu tiên sẽ được xử lý bởi useEffect bên dưới
        } else if (!activeConversation && conversations.length > 0) {
            selectConversation(conversations[0]);
        }
    }, [conversations, activeConversation, loadConversations, selectConversation]);

    // Auto-select first conversation when popup opens and conversations are loaded
    useEffect(() => {
        if (isChatPopupOpen && conversations.length > 0 && !activeConversation) {
            selectConversation(conversations[0]);
        }
    }, [isChatPopupOpen, conversations, activeConversation, selectConversation]);

    const closeChatPopup = useCallback(() => {
        setIsChatPopupOpen(false);
        // Khi đóng popup, KHÔNG xóa activeConversation để giữ trạng thái
    }, []);

    const toggleChatPopup = useCallback(() => {
        if (isChatPopupOpen) {
            closeChatPopup();
        } else {
            openChatPopup();
        }
    }, [isChatPopupOpen, openChatPopup, closeChatPopup]);

    const value = {
        conversations,
        activeConversation,
        messages,
        lastReadId,
        hasMoreOld,
        loading,
        wsConnected,
        loadConversations,
        loadMessages,
        loadMoreOldMessages,
        sendMessage,
        selectConversation,
        isChatOpen,
        setIsChatOpen,
        isChatPopupOpen,
        openChatPopup,
        closeChatPopup,
        toggleChatPopup,
    };

    return <ChatContext.Provider value={value}>{children}</ChatContext.Provider>;
};

export const useChat = () => {
    const context = useContext(ChatContext);
    if (!context) {
        throw new Error('useChat must be used within ChatProvider');
    }
    return context;
};

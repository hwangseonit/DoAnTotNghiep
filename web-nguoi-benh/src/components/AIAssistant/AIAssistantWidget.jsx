import { useEffect, useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../../contexts/AuthContext';
import { useChat } from '../../contexts/ChatContext';
import { useAIAssistant } from './useAIAssistant';
import AIChatPanel from './AIChatPanel';
import './AIAssistantWidget.css';

const HIDDEN_PATHS = ['/login', '/register', '/zalo'];

/**
 * WEB-AI-WIDGET: nút "Trợ lý AI tư vấn" nổi ở góc phải dưới + khung chat trượt ra (thay trang /ai-chat riêng).
 * Khung được giữ trong bộ nhớ sau lần mở đầu (đóng chỉ ẩn), nên đóng/mở lại không mất cuộc trò chuyện; đổi tài khoản thì
 * dựng lại khung (key theo người dùng) để không lộ hội thoại của phiên trước.
 */
export default function AIAssistantWidget() {
    const { isOpen, open, close } = useAIAssistant();
    const { user } = useAuth();
    const { isChatOpen, isChatPopupOpen } = useChat();
    const location = useLocation();
    const [mounted, setMounted] = useState(false);

    useEffect(() => {
        if (isOpen) setMounted(true);
    }, [isOpen]);

    // Esc để đóng
    useEffect(() => {
        if (!isOpen) return undefined;
        const onKey = (e) => { if (e.key === 'Escape') close(); };
        window.addEventListener('keydown', onKey);
        return () => window.removeEventListener('keydown', onKey);
    }, [isOpen, close]);

    if (HIDDEN_PATHS.includes(location.pathname)) return null;
    const showLauncher = !isOpen && !isChatOpen && !isChatPopupOpen;

    return (
        <>
            {showLauncher && (
                <button type="button" className="aiw-launcher" onClick={open} aria-label="Mở trợ lý AI tư vấn" data-testid="aiw-launcher">
                    <span className="aiw-launcher-label">Trợ lý AI tư vấn</span>
                    <span className="aiw-launcher-avatar" aria-hidden="true">
                        <i className="bi bi-robot"></i>
                        <span className="aiw-online"></span>
                    </span>
                </button>
            )}
            {mounted && (
                <div className={`aiw-root ${isOpen ? 'is-open' : 'is-closed'}`} aria-hidden={!isOpen}>
                    <AIChatPanel key={user?.id ?? 'khach'} onClose={close} />
                </div>
            )}
        </>
    );
}

/** Đường dẫn cũ /ai-chat: mở khung trợ lý rồi quay lại trang trước (hoặc trang chủ). */
export function AIChatRedirect() {
    const { open } = useAIAssistant();
    const navigate = useNavigate();
    useEffect(() => {
        open();
        const idx = window.history.state && window.history.state.idx;
        if (typeof idx === 'number' && idx > 0) navigate(-1);
        else navigate('/', { replace: true });
    }, [open, navigate]);
    return null;
}

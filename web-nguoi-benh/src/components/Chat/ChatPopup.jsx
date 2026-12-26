import { useChat } from '../../contexts/ChatContext';
import ChatWindow from './ChatWindow';
import './ChatPopup.css';

const ChatPopup = () => {
    const { isChatPopupOpen, closeChatPopup } = useChat();

    if (!isChatPopupOpen) return null;

    return (
        <div className="chat-popup-container">
            <div className="chat-popup-window">
                <div className="chat-popup-header">
                    <div className="chat-popup-title">
                        <span className="chat-popup-avatar" aria-hidden="true">
                            <i className="bi bi-headset"></i>
                        </span>
                        <div className="chat-popup-title-text">
                            <h3>Hỗ Trợ Khách Hàng</h3>
                            <small>Phòng Khám Đa Khoa Thông Minh</small>
                        </div>
                    </div>
                    <div className="chat-popup-header-actions">
                        <button
                            className="chat-popup-action-btn"
                            title="Thu nhỏ"
                            onClick={closeChatPopup}
                        >
                            <i className="bi bi-dash-lg"></i>
                        </button>
                        <button
                            className="chat-popup-action-btn"
                            onClick={closeChatPopup}
                            title="Đóng"
                        >
                            <i className="bi bi-x-lg"></i>
                        </button>
                    </div>
                </div>
                <div className="chat-popup-body">
                    <ChatWindow />
                </div>
            </div>
        </div>
    );
};

export default ChatPopup;

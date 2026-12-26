import { useState, useEffect, useRef } from 'react';
import { useAuth } from '../../contexts/AuthContext';
import notificationService from '../../services/notificationService';
import websocketService from '../../services/websocketService';
import './NotificationBell.css';

function normalize(notification) {
    return {
        ...notification,
        isUserRead: notification.isUserRead ?? notification.is_user_read ?? false,
    };
}

function newestFirst(notifications) {
    const unique = new Map(notifications.map(item => [String(item.id), item]));
    // The API sends ISO LocalDateTime. Compare it without truncating fractional seconds.
    return [...unique.values()].sort((a, b) =>
        (b.time ?? '').localeCompare(a.time ?? '') || b.id - a.id
    );
}

const NotificationBell = () => {
    const { user } = useAuth();
    const [{ notifications, unreadCount }, setInbox] = useState({ notifications: [], unreadCount: 0 });
    const [showDropdown, setShowDropdown] = useState(false);
    const [loading, setLoading] = useState(false);
    const dropdownRef = useRef(null);
    const scopeRef = useRef(null);

    useEffect(() => {
        if (!user?.id) return;
        const scope = {};
        scopeRef.current = scope;
        setInbox({ notifications: [], unreadCount: 0 });
        setShowDropdown(false);
        fetchNotifications(scope);
        // CHATBOT-HISTORY-FIX5: đăng ký qua websocketService.listen — được đăng ký lại sau khi kết nối lại,
        // bị dọn khi kết thúc/đổi phiên; khi chưa kết nối thì là đăng ký đang chờ.
        let unsubscribe;
        const subscribe = () => {
            if (scopeRef.current !== scope || unsubscribe) return;
            try {
                unsubscribe = websocketService.listen(
                    `/topic/notifications/book.${user.id}`,
                    'thong-bao',
                    (message) => {
                        if (scopeRef.current !== scope) return;
                        try {
                            const notification = normalize(JSON.parse(message.body));
                            const id = String(notification.id);
                            scope.pending?.set(id, notification);
                            setInbox(previous => {
                                if (previous.notifications.some(item => String(item.id) === id)) return previous;
                                return {
                                    notifications: newestFirst([...previous.notifications, notification]),
                                    unreadCount: previous.unreadCount + Number(!notification.isUserRead),
                                };
                            });
                        } catch (error) {
                            console.error('Error reading notification:', error);
                        }
                    }
                );
            } catch (error) {
                console.error('Error subscribing to notifications:', error);
            }
        };
        subscribe();
        if (!websocketService.isConnected()) websocketService.connect();

        return () => {
            scopeRef.current = null;
            unsubscribe?.();
        };
    }, [user?.id]);

    useEffect(() => {
        const handleClickOutside = (event) => {
            if (dropdownRef.current && !dropdownRef.current.contains(event.target)) {
                setShowDropdown(false);
            }
        };
        document.addEventListener('mousedown', handleClickOutside);
        return () => document.removeEventListener('mousedown', handleClickOutside);
    }, []);

    async function fetchNotifications(scope) {
        const pending = new Map();
        scope.pending = pending;
        setLoading(true);
        try {
            const response = await notificationService.getNotifications();
            if (scopeRef.current !== scope || scope.pending !== pending || !response?.data) return;
            const items = (response.data.notifications || []).map(normalize);
            const ids = new Set(items.map(item => String(item.id)));
            const missed = [...pending.values()].filter(item => !ids.has(String(item.id)));
            setInbox({
                notifications: newestFirst([...items, ...missed]),
                unreadCount: (response.data.unreadCount || 0) + missed.filter(item => !item.isUserRead).length,
            });
        } catch (error) {
            console.error('Error fetching notifications:', error);
        } finally {
            if (scopeRef.current === scope && scope.pending === pending) {
                scope.pending = null;
                setLoading(false);
            }
        }
    }

    const handleBellClick = async () => {
        setShowDropdown(!showDropdown);
        const scope = scopeRef.current;
        if (!showDropdown && unreadCount > 0 && scope) {
            try {
                await notificationService.markAsRead();
                if (scopeRef.current === scope) await fetchNotifications(scope);
            } catch (error) {
                console.error('Error marking notifications as read:', error);
            }
        }
    };

    const formatTime = (timeString) => {
        try {
            const date = new Date(timeString);
            const now = new Date();
            const diffMs = now - date;
            const diffMins = Math.floor(diffMs / 60000);
            const diffHours = Math.floor(diffMs / 3600000);
            const diffDays = Math.floor(diffMs / 86400000);

            if (diffMins < 1) return 'Vừa xong';
            if (diffMins < 60) return `${diffMins} phút trước`;
            if (diffHours < 24) return `${diffHours} giờ trước`;
            if (diffDays < 7) return `${diffDays} ngày trước`;

            return date.toLocaleDateString('vi-VN', {
                day: '2-digit',
                month: '2-digit',
                year: 'numeric',
                hour: '2-digit',
                minute: '2-digit'
            });
        } catch (error) {
            return timeString;
        }
    };

    if (!user) return null;

    return (
        <div className="notification-bell-container" ref={dropdownRef}>
            <button
                className="notification-bell-btn"
                onClick={handleBellClick}
                aria-label="Thông báo"
                title={`Unread count: ${unreadCount}`}
            >
                <i className="bi bi-bell"></i>
                {unreadCount > 0 && (
                    <span className="notification-badge">{unreadCount > 99 ? '99+' : unreadCount}</span>
                )}
            </button>

            {showDropdown && (
                <div className="notification-dropdown">
                    <div className="notification-header">
                        <h3>Thông báo</h3>
                        {notifications.length > 0 && (
                            <span className="notification-count">
                                {notifications.length} thông báo
                            </span>
                        )}
                    </div>

                    <div className="notification-list">
                        {loading ? (
                            <div className="notification-loading">
                                <i className="bi bi-hourglass-split"></i>
                                <span>Đang tải...</span>
                            </div>
                        ) : notifications.length === 0 ? (
                            <div className="notification-empty">
                                <i className="bi bi-bell-slash"></i>
                                <span>Không có thông báo</span>
                            </div>
                        ) : (
                            notifications.map((notification) => (
                                <div
                                    key={notification.id}
                                    className={`notification-item ${!notification.isUserRead ? 'unread' : ''}`}
                                >
                                    <div className="notification-icon">
                                        <i className={`bi ${notification.type === 'DAT_LICH'
                                                ? 'bi-calendar-check'
                                                : 'bi-info-circle'
                                            }`}></i>
                                    </div>
                                    <div className="notification-content">
                                        <p className="notification-title">{notification.title}</p>
                                        <span className="notification-time">
                                            {formatTime(notification.time)}
                                        </span>
                                    </div>
                                    {!notification.isUserRead && (
                                        <div className="notification-unread-dot"></div>
                                    )}
                                </div>
                            ))
                        )}
                    </div>

                    {notifications.length > 0 && (
                        <div className="notification-footer">
                            <button
                                className="view-all-btn"
                                onClick={() => {
                                    setShowDropdown(false);
                                    // Navigate to notifications page if exists
                                }}
                            >
                                Xem tất cả
                            </button>
                        </div>
                    )}
                </div>
            )}
        </div>
    );
};

export default NotificationBell;

import { useSyncExternalStore } from 'react';
import { getTheme, setTheme, subscribe } from './themeStore';
import './ThemeToggle.css';

// Công tắc gạt chế độ Sáng / Tối. Trạng thái dùng chung giữa mọi vị trí hiển thị (bản đầy đủ ở đầu trang và bản gọn trên màn hình nhỏ).
const ThemeToggle = ({ className = '' }) => {
    const theme = useSyncExternalStore(subscribe, getTheme, () => 'light');
    const isDark = theme === 'dark';

    return (
        <button
            type="button"
            role="switch"
            aria-checked={isDark}
            aria-label="Chế độ tối"
            title={isDark ? 'Chuyển sang chế độ sáng' : 'Chuyển sang chế độ tối'}
            className={`theme-toggle ${isDark ? 'is-dark' : ''} ${className}`.trim()}
            onClick={() => setTheme(isDark ? 'light' : 'dark')}
        >
            <span className="theme-toggle-track">
                <i className="bi bi-sun-fill theme-toggle-sun" aria-hidden="true"></i>
                <i className="bi bi-moon-stars-fill theme-toggle-moon" aria-hidden="true"></i>
                <span className="theme-toggle-knob"></span>
            </span>
        </button>
    );
};

export default ThemeToggle;

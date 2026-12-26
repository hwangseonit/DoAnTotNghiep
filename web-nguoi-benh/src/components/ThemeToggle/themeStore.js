// Kho trạng thái chế độ Sáng / Tối dùng chung cho mọi công tắc. Lưu trong localStorage ('theme') và áp lên
// <html data-theme="dark|light" data-bs-theme="dark|light"> (data-bs-theme để Bootstrap đổi màu theo).
const STORAGE_KEY = 'theme';
const listeners = new Set();

const readStored = () => {
    try {
        return localStorage.getItem(STORAGE_KEY) === 'dark' ? 'dark' : 'light';
    } catch {
        return 'light';
    }
};

let current = readStored();

const apply = (theme) => {
    const root = document.documentElement;
    root.setAttribute('data-theme', theme);
    root.setAttribute('data-bs-theme', theme);
};

apply(current);

export const getTheme = () => current;

export const setTheme = (theme) => {
    current = theme === 'dark' ? 'dark' : 'light';
    apply(current);
    try {
        localStorage.setItem(STORAGE_KEY, current);
    } catch {
        // bỏ qua: trình duyệt chặn lưu trữ, giao diện vẫn đổi trong phiên hiện tại
    }
    listeners.forEach((fn) => fn());
};

export const subscribe = (fn) => {
    listeners.add(fn);
    return () => listeners.delete(fn);
};

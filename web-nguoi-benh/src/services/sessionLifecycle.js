import websocketService from './websocketService';

/**
 * CHATBOT-HISTORY-FIX5: luồng kết thúc phiên DÙNG CHUNG của web bệnh nhân.
 * Mọi đường đăng xuất (nút ở Header, nút ở trang hồ sơ, phiên hết hạn 401) và mọi lần đổi tài khoản đều đi qua đây:
 * đóng socket của phiên cũ, xóa mọi đăng ký WebSocket (đang hoạt động lẫn đang chờ) rồi báo cho các nơi giữ dữ liệu phiên
 * (vd. ChatContext) dọn dữ liệu và bỏ qua phản hồi đến muộn.
 */
const listeners = new Set();
let generation = 0;

/** Số thế hệ phiên hiện tại; tăng sau mỗi lần kết thúc phiên. */
export const currentGeneration = () => generation;

/** Đăng ký nghe sự kiện kết thúc phiên. Trả về hàm hủy. */
export const onSessionEnd = (fn) => {
    listeners.add(fn);
    return () => listeners.delete(fn);
};

/** Kết thúc phiên trong bộ nhớ (socket + dữ liệu phiên). Không đụng localStorage. */
export const endClientSession = () => {
    generation += 1;
    websocketService.endSession();
    listeners.forEach((fn) => {
        try { fn(generation); } catch { /* một nơi lỗi không chặn nơi khác */ }
    });
};

/** Đăng xuất: xóa token/người dùng đã lưu rồi kết thúc phiên trong bộ nhớ. */
export const clearStoredSession = () => {
    localStorage.removeItem('accessToken');
    localStorage.removeItem('user');
    endClientSession();
};

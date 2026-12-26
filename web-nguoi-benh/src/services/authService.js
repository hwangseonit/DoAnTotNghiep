import apiRequest from './api';
import { clearStoredSession } from './sessionLifecycle';

// Authentication Service
const authService = {
    // Đăng nhập bằng mật khẩu
    loginWithPassword: async (username, password) => {
        const response = await apiRequest('/auth/login', 'POST', {
            username,
            password,
            type: 'PASSWORD',
        }, false); // Không cần token khi đăng nhập

        if (response.data.accessToken) {
            localStorage.setItem('accessToken', response.data.accessToken);
            localStorage.setItem('user', JSON.stringify(response.data.userResponse));
        }

        return response;
    },

    // OTP-1-fix1: chỉ GỬI xác minh OTP, KHÔNG ghi phiên. Nơi gọi kiểm ngữ cảnh còn hiện hành rồi mới saveSession.
    // Bắt buộc challengeId của lần xin mã hiện hành (không gửi thiếu).
    requestOtpLogin: async (username, password, challengeId) => {
        return apiRequest('/auth/login', 'POST', {
            username,
            password,
            type: 'OTP',
            challengeId,
        }, false); // Không cần token khi đăng nhập
    },

    // OTP-1-fix1: ghi phiên (token + user) từ response đăng nhập; chỉ gọi khi response còn thuộc ngữ cảnh hiện hành
    saveSession: (response) => {
        if (response && response.data && response.data.accessToken) {
            localStorage.setItem('accessToken', response.data.accessToken);
            localStorage.setItem('user', JSON.stringify(response.data.userResponse));
        }
    },

    // Đăng nhập bằng OTP (gửi + ghi phiên ngay). Giữ cho tương thích; Login dùng requestOtpLogin + saveSession.
    loginWithOTP: async (username, password, challengeId) => {
        const response = await authService.requestOtpLogin(username, password, challengeId);
        authService.saveSession(response);
        return response;
    },

    // Gửi OTP đăng nhập. OTP-1: response.data = { challengeId, resendAfterSeconds, expiresInSeconds }
    sendLoginOTP: async (phone) => {
        return await apiRequest('/auth/send-otp', 'POST', { to: phone }, false);
    },

    // Gửi OTP đăng ký
    sendRegisterOTP: async (phone) => {
        return await apiRequest('/auth/register-otp', 'POST', { to: phone }, false);
    },

    // Xác thực OTP
    verifyOTP: async (phone, otp) => {
        return await apiRequest('/auth/verify-otp', 'POST', { phone, otp }, false);
    },

    // Đăng ký tài khoản
    register: async (userData) => {
        const response = await apiRequest('/auth/register', 'POST', userData, false); // Không cần token khi đăng ký

        // Sau khi đăng ký thành công, tự động đăng nhập
        if (response.data.accessToken) {
            localStorage.setItem('accessToken', response.data.accessToken);
            localStorage.setItem('user', JSON.stringify(response.data.userResponse));
        }

        return response;
    },

    // Đăng xuất
    // CHATBOT-HISTORY-FIX5: luồng kết thúc phiên dùng chung (xóa token, đóng socket, dọn đăng ký và dữ liệu chat)
    logout: () => {
        clearStoredSession();
    },

    // Lấy thông tin user hiện tại
    getCurrentUser: () => {
        const user = localStorage.getItem('user');
        return user ? JSON.parse(user) : null;
    },

    // Kiểm tra đã đăng nhập
    isAuthenticated: () => {
        return !!localStorage.getItem('accessToken');
    },

    // Đổi mật khẩu
    changePassword: async (userId, oldPassword, newPassword, confirmPassword) => {
        return await apiRequest('/auth/reset-password', 'POST', {
            userId,
            oldPassword,
            password: newPassword,
            confirmPassword,
        });
    },
};

export default authService;

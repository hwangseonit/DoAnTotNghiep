import { createContext, useContext, useState, useEffect } from 'react';
import authService from '../services/authService';
import { endClientSession } from '../services/sessionLifecycle';

const AuthContext = createContext(null);

export const AuthProvider = ({ children }) => {
    const [user, setUser] = useState(null);
    const [loading, setLoading] = useState(true);

    useEffect(() => {
        // Kiểm tra token khi component mount
        const currentUser = authService.getCurrentUser();
        if (currentUser) {
            setUser(currentUser);
        }
        setLoading(false);
    }, []);

    // OTP-1: đăng nhập OTP truyền thêm challengeId của lần xin mã hiện hành.
    // OTP-1-fix1: với OTP, response chỉ được commit (localStorage + setUser) nếu isCurrent() còn đúng NGAY trước khi ghi;
    // response thuộc ngữ cảnh đã bỏ → trả null, không đụng phiên hiện có.
    // CHATBOT-HISTORY-FIX5: đăng nhập thành công khi đang có phiên khác (đổi tài khoản trong cùng tab) → kết thúc phiên cũ
    // (đóng socket, dọn đăng ký/dữ liệu chat) TRƯỚC khi phiên mới được dùng.
    const login = async (username, password, type = 'PASSWORD', challengeId = undefined, isCurrent = () => true) => {
        try {
            let response;
            if (type === 'PASSWORD') {
                response = await authService.loginWithPassword(username, password);
                endClientSession();
            } else {
                response = await authService.requestOtpLogin(username, password, challengeId);
                if (!isCurrent()) {
                    return null;
                }
                endClientSession();
                authService.saveSession(response);
            }
            setUser(response.data.userResponse);
            return response;
        } catch (error) {
            throw error;
        }
    };

    const register = async (userData) => {
        try {
            const response = await authService.register(userData);
            endClientSession();
            setUser(response.data.userResponse);
            return response;
        } catch (error) {
            throw error;
        }
    };

    const logout = () => {
        authService.logout();
        setUser(null);
    };

    const value = {
        user,
        login,
        register,
        logout,
        loading,
        isAuthenticated: !!user,
    };

    return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
};

export const useAuth = () => {
    const context = useContext(AuthContext);
    if (!context) {
        throw new Error('useAuth must be used within AuthProvider');
    }
    return context;
};

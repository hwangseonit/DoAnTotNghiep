import { clearStoredSession, currentGeneration } from './sessionLifecycle';

// API Base Configuration
const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api';

/**
 * Lỗi gọi API, giữ nguyên `message` như trước để các nơi gọi cũ không đổi hành vi, và bổ sung:
 * - kind: 'http' (máy chủ đã trả HTTP lỗi), 'network' (không nhận được phản hồi),
 *         'decode' (đã nhận phản hồi nhưng không đọc được nội dung);
 * - status: mã HTTP (null nếu không có phản hồi);
 * - code: mã lỗi nghiệp vụ backend trong trường `data` (vd. APPT_409_DOCTOR), null nếu không có;
 * - retryAfterSeconds: số giây từ header Retry-After (vd. 429 khi xin OTP), null nếu không có/không hợp lệ.
 */
export class ApiError extends Error {
    constructor(message, { kind, status = null, code = null, data = null, retryAfterSeconds = null, cause } = {}) {
        super(message);
        this.name = 'ApiError';
        this.kind = kind;
        this.status = status;
        this.code = code;
        this.data = data;
        this.retryAfterSeconds = retryAfterSeconds;
        if (cause !== undefined) {
            this.cause = cause;
        }
    }
}

const errorCodeOf = (data) => (data && typeof data.data === 'string' ? data.data : null);

// Retry-After dạng số giây nguyên dương; dạng ngày giờ hoặc giá trị lạ → null (không đoán)
const retryAfterOf = (response) => {
    const raw = response.headers.get('Retry-After');
    if (!raw || !/^\d+$/.test(raw.trim())) return null;
    const seconds = Number(raw.trim());
    return seconds > 0 ? seconds : null;
};

const readJson = async (response) => {
    try {
        return { ok: true, value: await response.json() };
    } catch (cause) {
        return { ok: false, cause };
    }
};

// Helper function to handle API responses
// CHATBOT-HISTORY-FIX5: phien = { gen, coToken } lúc GỬI — 401 của phiên cũ / yêu cầu không token không kết thúc phiên hiện tại
const handleResponse = async (response, phien = null) => {
    // Kiểm tra xem response có phải JSON không
    const contentType = response.headers.get('content-type');
    const isJson = Boolean(contentType && contentType.includes('application/json'));

    // Xử lý lỗi 401 - Unauthorized
    if (response.status === 401) {
        let code = null;
        if (isJson) {
            const parsed = await readJson(response);
            const data = parsed.ok ? parsed.value : null;
            code = errorCodeOf(data);

            // Nếu là lỗi đăng nhập (AUTH_401), không xóa token và redirect
            if (data && data.data === 'AUTH_401') {
                throw new ApiError(data.message || 'Đăng nhập thất bại', { kind: 'http', status: 401, code, data });
            }
        }

        // Các lỗi 401 khác -> Phiên hết hạn: dùng chung luồng kết thúc phiên (xóa token, đóng socket, dọn dữ liệu chat).
        // CHATBOT-HISTORY-FIX5: chỉ khi yêu cầu mang token của PHIÊN HIỆN TẠI; phản hồi đến muộn của phiên cũ không đăng xuất phiên mới.
        if (!phien || (phien.coToken && phien.gen === currentGeneration())) {
            clearStoredSession();

            // Không hiển thị toast, chỉ redirect
            setTimeout(() => {
                window.location.href = '/login';
            }, 100);
        }

        throw new ApiError('Phiên đăng nhập đã hết hạn.', { kind: 'http', status: 401, code });
    }

    if (isJson) {
        const parsed = await readJson(response);

        if (!response.ok) {
            const data = parsed.ok ? parsed.value : null;
            throw new ApiError((data && data.message) || 'API request failed',
                { kind: 'http', status: response.status, code: errorCodeOf(data), data, retryAfterSeconds: retryAfterOf(response) });
        }

        if (!parsed.ok) {
            // HTTP 2xx nhưng không đọc được nội dung: KHÔNG phải lỗi nghiệp vụ, kết quả chưa xác định
            throw new ApiError('Không đọc được phản hồi từ máy chủ',
                { kind: 'decode', status: response.status, cause: parsed.cause });
        }

        return parsed.value;
    } else {
        // Nếu không phải JSON, xử lý như text
        if (!response.ok) {
            let text = '';
            try {
                text = await response.text();
            } catch {
                text = '';
            }
            throw new ApiError(text || 'API request failed',
                { kind: 'http', status: response.status, retryAfterSeconds: retryAfterOf(response) });
        }

        return null;
    }
};

// Helper function to make API requests
const apiRequest = async (endpoint, method = 'GET', body = null, requireAuth = true) => {
    const token = localStorage.getItem('accessToken');
    const phien = { gen: currentGeneration(), coToken: !!(requireAuth && token) };

    const config = {
        method: method,
        headers: {
            // Chỉ gửi token nếu requireAuth = true
            ...(requireAuth && token && { Authorization: `Bearer ${token}` }),
        },
    };

    // Kiểm tra nếu body là FormData thì không set Content-Type (browser tự động set với boundary)
    if (body instanceof FormData) {
        config.body = body;
    } else {
        // Với JSON data
        config.headers['Content-Type'] = 'application/json';
        if (body && method !== 'GET') {
            config.body = JSON.stringify(body);
        }
    }

    let response;
    try {
        response = await fetch(`${API_BASE_URL}${endpoint}`, config);
    } catch (cause) {
        // Không nhận được phản hồi (mất mạng, CORS, máy chủ không chạy...); giữ message gốc như trước
        throw new ApiError((cause && cause.message) || 'Không thể kết nối tới máy chủ', { kind: 'network', cause });
    }
    return handleResponse(response, phien);
};

export { apiRequest };
export default apiRequest;

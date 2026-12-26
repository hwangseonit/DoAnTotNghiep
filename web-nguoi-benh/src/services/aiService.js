export const AI_API_BASE_URL = import.meta.env.VITE_AI_API_BASE_URL || 'http://localhost:8000';

/**
 * Link mở PDF nguồn của chatbot đúng trang (cùng URL AI đã cấu hình, không gắn cứng localhost).
 * @param {string} pdfFilename tên file PDF do backend AI trả về
 * @param {number} [page] số trang 1-based
 */
/**
 * Có hiện dòng "Chưa tìm thấy căn cứ…" dưới câu trả lời không: chỉ khi backend báo thiếu căn cứ VÀ câu hỏi cần căn cứ y khoa
 * (hỏi bác sĩ, dịch vụ, gói khám, đặt lịch hay chào hỏi thì không). Backend cũ chưa trả evidence_expected: giữ hành vi cũ.
 * @param {{ role?: string, grounded?: boolean, evidenceExpected?: boolean }} msg
 */
export const showNoEvidenceNotice = (msg) => (
    msg?.role === 'assistant' && msg.grounded === false && msg.evidenceExpected !== false
);

/**
 * Tách nguồn hiển thị dưới câu trả lời (CHATBOT-RETRIEVAL-FIX-1):
 * - backend mới trả `retrieved` (mảng): `cited` = nguồn được câu trả lời trích mã [S#]; `related` = tài liệu chỉ được tìm thấy;
 * - backend cũ chưa có `retrieved`: giữ hành vi cũ, mọi `sources` hiện chung dưới nhãn "Nguồn tham khảo" (`legacy`).
 * @param {{ sources?: Array, retrieved?: Array }} msg
 * @returns {{ legacy: boolean, cited: Array, related: Array }}
 */
export const splitSources = (msg) => {
    const sources = Array.isArray(msg?.sources) ? msg.sources : [];
    if (!Array.isArray(msg?.retrieved)) {
        return { legacy: true, cited: sources, related: [] };
    }
    return {
        legacy: false,
        cited: sources.filter((s) => s && s.cited !== false),
        related: [...sources.filter((s) => s && s.cited === false), ...msg.retrieved.filter(Boolean)],
    };
};

/**
 * Màn đặt lịch cho một dịch vụ chatbot gợi ý (CHATBOT-RETRIEVAL-FIX-1, hợp đồng BAN_GIAO mục CHATBOT-BGE-M3-FIX):
 * khung chat KHÔNG tạo lịch hẹn; chỉ chuyển trang.
 * - gói khám (kind=package hoặc có version_id) → /goi-kham;
 * - dịch vụ khám / xét nghiệm → /dat-lich với state.selectedService { id, type, code, name } (form tự chọn đúng loại và
 *   chọn sẵn mục nếu đang nhận đặt).
 * Backend cũ chưa có kind/booking_path: suy theo version_id, mặc định /dat-lich.
 * @returns {{ path: string, state?: object }}
 */
export const buildServiceBookingTarget = (service) => {
    const isPackage = service?.kind === 'package' || (service?.kind == null && service?.version_id != null);
    if (isPackage) {
        // Chỉ gửi ID gói (?goi=ID): trang Gói Khám tự tải lại trạng thái bán, giá và giờ trống từ backend, không dùng số liệu của chat
        const id = Number(service?.service_id);
        return { path: Number.isInteger(id) && id > 0 ? `/goi-kham?goi=${id}` : '/goi-kham' };
    }
    return {
        path: '/dat-lich',
        state: {
            selectedService: {
                id: service?.service_id,
                type: service?.service_type,
                code: service?.code ?? null,
                name: service?.service_name,
            },
        },
    };
};

/** Tên file PDF của một nguồn (backend cũ có thể chỉ có document_name). */
export const sourcePdfFilename = (source) => (
    source?.pdf_filename || `${String(source?.document_name || '').replace(/_structure$/, '')}.pdf`
);

export const buildAiPdfUrl = (pdfFilename, page) => {
    const base = `${AI_API_BASE_URL}/api/pdfs/${encodeURIComponent(pdfFilename)}`;
    return page ? `${base}#page=${page}` : base;
};

const aiService = {
    /**
     * Clear schedule cache for a specific doctor after booking
     * @param {number} doctorId - ID of the doctor
     */
    clearDoctorScheduleCache: async (doctorId) => {
        try {
            const response = await fetch(`${AI_API_BASE_URL}/api/clear-schedule-cache/${doctorId}`, {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json'
                }
            });

            if (!response.ok) {
                throw new Error(`Failed to clear cache: ${response.statusText}`);
            }

            const data = await response.json();
            return data;
        } catch (error) {
            console.error(`[AI Service] Error clearing cache for doctor ${doctorId}:`, (error && error.message) || 'error');
            throw error;
        }
    },

    /**
     * Clear all schedule cache after booking
     */
    clearAllScheduleCache: async () => {
        try {
            const response = await fetch(`${AI_API_BASE_URL}/api/clear-all-schedule-cache`, {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json'
                }
            });

            if (!response.ok) {
                throw new Error(`Failed to clear all cache: ${response.statusText}`);
            }

            const data = await response.json();
            return data;
        } catch (error) {
            console.error('[AI Service] Error clearing all cache:', (error && error.message) || 'error');
            throw error;
        }
    },

    /**
     * Send chat message to AI
     * @param {string} message - User message
     * @param {Array} conversationHistory - Previous messages
     * @param {number|null} conversationId - ID of the conversation (null for new chat)
     */
    sendChatMessage: async (message, conversationHistory = [], conversationId = null) => {
        try {
            const token = localStorage.getItem('accessToken');
            const userStr = localStorage.getItem('user');
            const user = userStr ? JSON.parse(userStr) : null;
            const userId = user?.id;


            if (!userId) {
                throw new Error('User not logged in');
            }

            const response = await fetch(`${AI_API_BASE_URL}/api/chat`, {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json'
                },
                body: JSON.stringify({
                    message,
                    conversation_history: conversationHistory,
                    conversation_id: conversationId,
                    user_id: userId,
                    token: token
                })
            });

            if (!response.ok) {
                throw new Error(`AI request failed: ${response.statusText}`);
            }

            const data = await response.json();
            // Response should include: response, sources, needs_appointment, recommended_doctors
            // And for chat history: conversation_id, conversation_name
            return data;
        } catch (error) {
            console.error('[AI Service] Error sending chat message:', (error && error.message) || 'error');
            throw error;
        }
    }
};

export default aiService;

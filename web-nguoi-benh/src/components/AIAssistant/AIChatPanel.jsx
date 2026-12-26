import React, { useState, useRef, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { toast } from 'sonner';
import { useAuth } from '../../contexts/AuthContext';
import appointmentService from '../../services/appointmentService';
import aiService, { buildServiceBookingTarget, showNoEvidenceNotice } from '../../services/aiService';
import chatService from '../../services/chatService';
import AddFamilyMemberModal from '../Profile/AddFamilyMemberModal';
import './AIChatPanel.css';
import '../Appointment/Appointment.css'; // Import appointment styles
import 'bootstrap-icons/font/bootstrap-icons.css';

// Lời chào mặc định của khung chat (tên phòng khám đúng nhận diện mới)
const GREETING = 'Xin chào! Tôi là trợ lý AI của Phòng Khám Đa Khoa Thông Minh. Tôi có thể giúp bạn:\n- Tư vấn về triệu chứng bệnh\n- Cung cấp kiến thức y học\n- Gợi ý bác sĩ, dịch vụ hoặc gói khám phù hợp\n\nBạn đang gặp vấn đề gì về sức khỏe?';

// Gợi ý câu hỏi nhanh (nút "+")
const SUGGESTIONS = ['Tôi bị đau đầu, sốt nhẹ 2 ngày nay', 'Phòng khám có những gói khám nào?', 'Tôi muốn đặt lịch khám tổng quát', 'Xét nghiệm máu cần nhịn ăn không?'];

/**
 * WEB-AI-WIDGET: khung chat trợ lý AI dạng nổi (thay trang /ai-chat). Giữ nguyên logic cũ: lịch sử hội thoại AI, gửi câu hỏi,
 * gợi ý bác sĩ (chọn giờ → chọn người khám → tạo lịch → trang thanh toán), gợi ý dịch vụ/gói (mở đúng màn đặt).
 */
function AIChatPanel({ onClose }) {
    const navigate = useNavigate();
    const { isAuthenticated, loading: authLoading } = useAuth();

    // AI Conversation states
    const [conversations, setConversations] = useState([]);
    const [activeConversation, setActiveConversation] = useState(null);
    const [conversationsLoading, setConversationsLoading] = useState(false);

    const [messages, setMessages] = useState([
        {
            role: 'assistant',
            content: GREETING
        }
    ]);
    const [input, setInput] = useState('');
    const [loading, setLoading] = useState(false);
    const [selectedSlot, setSelectedSlot] = useState(null);
    const [selectedDoctorPerMessage, setSelectedDoctorPerMessage] = useState({}); // Track selected doctor for each message
    const [selectedDatePerMessage, setSelectedDatePerMessage] = useState({}); // Track selected date for each message
    const [historyOpen, setHistoryOpen] = useState(false);
    const [suggestOpen, setSuggestOpen] = useState(false);
    const [showBookingModal, setShowBookingModal] = useState(false);
    const [bookingData, setBookingData] = useState(null);
    const [showAddMemberModal, setShowAddMemberModal] = useState(false);

    // Form states
    const [patients, setPatients] = useState([]);
    const [selectedPatient, setSelectedPatient] = useState(null);
    const [symptoms, setSymptoms] = useState('');
    const [formLoading, setFormLoading] = useState(false);

    const messagesEndRef = useRef(null);

    const scrollToBottom = () => {
        messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
    };

    // Hàm chuyển **text** thành <strong>text</strong>
    const formatBoldText = (raw) => {
        const text = String(raw || '').replace(/\s*\[S\d+\]/g, '');
        const parts = text.split(/(\*\*.*?\*\*)/g);
        return parts.map((part, index) => {
            if (part.startsWith('**') && part.endsWith('**')) {
                return <strong key={index}>{part.slice(2, -2)}</strong>;
            }
            return part;
        });
    };

    // Always scroll to bottom when messages change
    useEffect(() => {
        scrollToBottom();
    }, [messages]);

    // Load AI conversations on mount
    useEffect(() => {
        if (isAuthenticated) {
            loadAIConversations();
        }
    }, [isAuthenticated]);

    const loadAIConversations = async () => {
        try {
            setConversationsLoading(true);

            // Try to load from API
            try {
                // CHATBOT-HISTORY-FIX6: không log danh sách hội thoại (tên hội thoại lấy từ câu hỏi của người dùng)
                const data = await chatService.getAIConversations();
                setConversations(data || []);
            } catch (apiError) {
                console.warn('[AI Chat] API not available, using empty array:', (apiError && apiError.message) || 'error');
                // If API fails, just use empty array (no conversations yet)
                setConversations([]);
            }
        } catch (error) {
            console.error('[AI Chat] Failed to load conversations:', (error && error.message) || 'error');
            setConversations([]);
        } finally {
            setConversationsLoading(false);
        }
    };

    const handleNewChat = () => {
        // Reset to new conversation
        setActiveConversation(null);
        setMessages([
            {
                role: 'assistant',
                content: GREETING
            }
        ]);
        setSelectedSlot(null);
        setHistoryOpen(false);
    };

    const handleSelectConversation = async (conversation) => {
        try {
            setLoading(true);
            setActiveConversation(conversation);
            setHistoryOpen(false);

            // Load messages from backend
            // CHATBOT-HISTORY-FIX6: không log lịch sử tin nhắn
            const data = await chatService.getAIMessages(conversation.id);

            // Convert backend messages to component format
            const loadedMessages = (data.messages || []).map(msg => ({
                role: msg.senderId ? 'user' : 'assistant', // Adjust based on your backend structure
                content: msg.message,
                sources: msg.sources,
                needsAppointment: msg.needsAppointment,
                recommendedDoctors: msg.recommendedDoctors || [],
                recommendedServices: msg.recommendedServices || []
            }));

            setMessages(loadedMessages.length > 0 ? loadedMessages : [
                {
                    role: 'assistant',
                    content: GREETING
                }
            ]);
        } catch (error) {
            console.error('Failed to load conversation messages:', (error && error.message) || 'error');
            // Không hiển thị toast khi load dữ liệu thất bại
        } finally {
            setLoading(false);
        }
    };

    const sendMessage = async () => {
        if (!input.trim() || loading) return;

        const userMessage = { role: 'user', content: input };
        setMessages(prev => [...prev, userMessage]);
        const currentInput = input;
        setInput('');
        setSuggestOpen(false);
        setLoading(true);

        try {
            // Send conversationId (null for new chat, or existing conversation id)
            const data = await aiService.sendChatMessage(
                currentInput,
                messages,
                activeConversation?.id || null
            );

            // CHATBOT-HISTORY-FIX6: không log câu hỏi, lịch sử gửi đi, phản hồi AI, nguồn, bác sĩ/dịch vụ gợi ý và lịch trống

            // Update or create conversation
            if (data.conversation_id && !activeConversation) {
                // New conversation created by backend
                const newConversation = {
                    id: data.conversation_id,
                    patientName: data.conversation_name || 'New Chat',
                    responder: 'AI'
                };
                setActiveConversation(newConversation);

                // Add to conversations list
                setConversations(prev => [newConversation, ...prev]);
            }

            setMessages(prev => [...prev, {
                role: 'assistant',
                content: data.response,
                sources: data.sources,
                retrieved: data.retrieved, // undefined với backend cũ → splitSources giữ hành vi cũ
                needsAppointment: data.needs_appointment,
                recommendedDoctors: data.recommended_doctors || [],
                recommendedServices: data.recommended_services || [],
                grounded: data.grounded !== false,
                evidenceExpected: data.evidence_expected !== false
            }]);

        } catch (error) {
            console.error('API Error:', (error && error.message) || 'error');
            setMessages(prev => [...prev, {
                role: 'assistant',
                content: 'Xin lỗi, trợ lý AI đang tạm thời không phản hồi. Bạn vui lòng thử lại sau ít phút.',
                error: true
            }]);
        } finally {
            setLoading(false);
        }
    };

    const handleKeyPress = (e) => {
        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            sendMessage();
        }
    };

    const handleSlotSelection = (messageIdx, doctorId, date, shift, time, doctorName) => {
        const slotKey = `${messageIdx}_${doctorId}_${date}_${shift}_${time}`;
        setSelectedSlot({
            key: slotKey,
            messageIndex: messageIdx,
            doctorId,
            doctorName,
            date,
            shift,
            time
        });
    };

    const handleBookAppointment = (doctor, messageIdx) => {
        const slotInfo = selectedSlot;
        if (!slotInfo || slotInfo.messageIndex !== messageIdx || slotInfo.doctorId !== doctor.doctor_id) {
            alert('⚠️ Vui lòng chọn khung giờ khám trước!');
            return;
        }

        // Mở modal với thông tin đã chọn
        setBookingData({
            doctor,
            slot: slotInfo
        });
        setShowBookingModal(true);
        loadPatients(); // Load danh sách bệnh nhân
    };

    const handleBookService = (service) => {
        // CHATBOT-RETRIEVAL-FIX-1: khung chat KHÔNG tạo lịch hẹn cho gói/dịch vụ/xét nghiệm — chỉ mở đúng màn đặt
        // (gói → /goi-kham; dịch vụ khám, xét nghiệm → /dat-lich chọn sẵn mục). Giờ trống trong chat chỉ để tham khảo.
        const { path, state } = buildServiceBookingTarget(service);
        navigate(path, state ? { state } : undefined);
    };

    const loadPatients = async () => {
        try {
            setFormLoading(true);
            const response = await appointmentService.getPatients();

            // Xử lý cả hai trường hợp: response.data hoặc response trực tiếp
            const patientsList = response.data || response || [];

            setPatients(patientsList);
        } catch (error) {
            // Không hiển thị toast khi load dữ liệu thất bại
            console.error('Load patients error:', (error && error.message) || 'error');
        } finally {
            setFormLoading(false);
        }
    };

    const handleConfirmBooking = async () => {

        if (!selectedPatient) {
            console.error('❌ No patient selected!');
            toast.error('Vui lòng chọn bệnh nhân');
            return;
        }

        try {
            setFormLoading(true);

            // Debug: Log booking data

            // Chuẩn bị dữ liệu
            const appointmentData = {
                patientId: selectedPatient.id,
                date: bookingData.slot.date,
                time: bookingData.slot.time,
                symptoms: symptoms || ''
            };

            // Modal trong khung chat chỉ còn nhánh BÁC SĨ (luồng cũ). Gói/dịch vụ/xét nghiệm đặt ở màn đặt riêng
            // (handleBookService), không gửi healthPlanId từ đây.
            appointmentData.doctorId = bookingData.doctor.doctor_id;
            appointmentData.healthPlanId = null;


            // Tạo lịch hẹn
            const appointmentResponse = await appointmentService.createAppointment(appointmentData);
            const appointmentId = appointmentResponse.data.id;

            // Gửi email thông báo đặt lịch thành công (không block flow nếu lỗi)
            try {
                await appointmentService.sendEmailSuccess(appointmentId);
            } catch (emailErr) {
                console.warn('Failed to send appointment success email:', (emailErr && emailErr.message) || 'error');
            }

            // Clear cache lịch khám của bác sĩ trong AI chatbot
            try {
                await aiService.clearDoctorScheduleCache(bookingData.doctor.doctor_id);
            } catch (cacheError) {
                // Không fail nếu clear cache thất bại, chỉ log warning
                console.warn('⚠️ Failed to clear AI cache:', (cacheError && cacheError.message) || 'error');
            }

            toast.success('✅ Đặt lịch thành công!');

            // Reset states
            setSelectedSlot(null);
            setSelectedPatient(null);
            setSymptoms('');
            setShowBookingModal(false);

            // Chuyển sang trang thanh toán
            navigate(`/dat-lich/thanh-toan/${appointmentId}`);
        } catch (error) {
            toast.error(error.response?.data?.message || (error.code && error.message) || 'Đặt lịch thất bại. Vui lòng thử lại!');
            console.error('Error:', (error && error.message) || 'error');
        } finally {
            setFormLoading(false);
        }
    };

    const handleAddMemberSuccess = async () => {
        // Reload patients list after adding new member
        await loadPatients();
        setShowAddMemberModal(false);
    };

    const header = (
        <div className="aiw-header">
            <div className="aiw-header-avatar" aria-hidden="true"><i className="bi bi-robot"></i><span className="aiw-online"></span></div>
            <div className="aiw-header-text">
                <h2 className="aiw-title">Trợ lý AI tư vấn</h2>
                <p className="aiw-subtitle">Phòng Khám Đa Khoa Thông Minh</p>
            </div>
            <div className="aiw-header-actions">
                {isAuthenticated && (
                    <>
                        <button type="button" className={`aiw-icon-btn ${historyOpen ? 'active' : ''}`} onClick={() => setHistoryOpen((v) => !v)} aria-label="Lịch sử trò chuyện" title="Lịch sử trò chuyện">
                            <i className="bi bi-clock-history"></i>
                        </button>
                        <button type="button" className="aiw-icon-btn" onClick={handleNewChat} aria-label="Cuộc trò chuyện mới" title="Cuộc trò chuyện mới">
                            <i className="bi bi-arrow-clockwise"></i>
                        </button>
                    </>
                )}
                <button type="button" className="aiw-icon-btn aiw-close" onClick={onClose} aria-label="Đóng trợ lý AI" title="Đóng">
                    <i className="bi bi-x-lg"></i>
                </button>
            </div>
        </div>
    );

    if (authLoading || !isAuthenticated) {
        return (
            <div className="aiw-panel" role="dialog" aria-label="Trợ lý AI tư vấn">
                {header}
                <div className="aiw-guest">
                    <div className="aiw-guest-icon" aria-hidden="true"><i className="bi bi-chat-heart"></i></div>
                    {authLoading ? (
                        <p>Đang kiểm tra đăng nhập...</p>
                    ) : (
                        <>
                            <p className="aiw-guest-title">Đăng nhập để trò chuyện với trợ lý AI</p>
                            <p className="aiw-guest-text">Trợ lý giúp bạn tìm hiểu triệu chứng, gợi ý bác sĩ, dịch vụ và gói khám phù hợp, đồng thời lưu lại lịch sử trò chuyện.</p>
                            <button type="button" className="aiw-login-btn" onClick={() => { onClose?.(); navigate('/login'); }}>Đăng nhập</button>
                        </>
                    )}
                </div>
            </div>
        );
    }

    return (
        <div className="aiw-panel" role="dialog" aria-label="Trợ lý AI tư vấn">
                    {header}
                    {historyOpen && (
                        <div className="aiw-history">
                            <div className="aiw-history-head">
                                <span>Lịch sử trò chuyện</span>
                                <button type="button" className="aiw-history-new" onClick={handleNewChat}><i className="bi bi-plus-lg"></i> Cuộc trò chuyện mới</button>
                            </div>
                            {conversationsLoading ? (
                                <p className="aiw-history-empty">Đang tải...</p>
                            ) : conversations.length === 0 ? (
                                <p className="aiw-history-empty">Chưa có lịch sử trò chuyện</p>
                            ) : (
                                conversations.map((conversation) => (
                                    <button
                                        type="button"
                                        key={conversation.id}
                                        className={`aiw-history-item ${activeConversation?.id === conversation.id ? 'active' : ''}`}
                                        onClick={() => handleSelectConversation(conversation)}
                                    >
                                        <i className="bi bi-chat-left-text"></i>
                                        <span>{conversation.patientName || 'Trò chuyện với AI'}</span>
                                    </button>
                                ))
                            )}
                        </div>
                    )}

                    {/* Messages */}
                    <div className="ai-messages-container">
                        <div className="ai-messages-wrapper">
                            {messages.map((msg, idx) => (
                                <div
                                    key={idx}
                                    className={`ai-message ${msg.role === 'user' ? 'ai-message-user' : ''}`}
                                >
                                    {/* Avatar */}
                                    <div className={`ai-avatar ${msg.role === 'user'
                                        ? 'ai-avatar-user'
                                        : msg.error
                                            ? 'ai-avatar-error'
                                            : 'ai-avatar-bot'
                                        }`}>
                                        {msg.role === 'user' ? (
                                            <i className="bi bi-person-fill avatar-icon"></i>
                                        ) : (
                                            <i className="bi bi-robot avatar-icon"></i>
                                        )}
                                    </div>

                                    {/* Message Content */}
                                    <div className={`ai-message-content-wrapper ${msg.role === 'user' ? 'text-right' : ''}`}>
                                        <div className={`ai-message-bubble ${msg.role === 'user'
                                            ? 'ai-bubble-user'
                                            : msg.error
                                                ? 'ai-bubble-error'
                                                : 'ai-bubble-assistant'
                                            }`}>
                                            <p className="ai-message-text">
                                                {msg.role === 'assistant' ? formatBoldText(msg.content) : msg.content}
                                            </p>

                                            {/* Appointment Badge
                                            {msg.needsAppointment && (
                                                <div className="ai-appointment-badge">
                                                    <i className="bi bi-calendar-check badge-icon"></i>
                                                    <span>Nên đặt lịch khám</span>
                                                </div>
                                            )} */}

                                            {/* Sources */}
                                            {showNoEvidenceNotice(msg) && (
                                                <p className="ai-sources-label" data-testid="ai-no-evidence">
                                                    <i className="bi bi-info-circle"></i> Chưa tìm thấy căn cứ trong tài liệu tham khảo của phòng khám cho nội dung này.
                                                </p>
                                            )}
                                            {/* Recommended Doctors - Display in message (only if no services) */}
                                            {msg.recommendedDoctors && msg.recommendedDoctors.length > 0 && (!msg.recommendedServices || msg.recommendedServices.length === 0) && (
                                                <div className="ai-doctors-section">
                                                    <h3 className="ai-doctors-section-title">
                                                        Chọn Bác Sĩ
                                                    </h3>
                                                    <p className="ai-booking-date">Ngày khám: {
                                                        msg.recommendedDoctors[0]?.available_slots?.[0]?.date
                                                            ? new Date(msg.recommendedDoctors[0].available_slots[0].date).toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' })
                                                            : new Date().toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' })
                                                    }</p>

                                                    {/* Danh sách bác sĩ ngang */}
                                                    <div className="ai-doctors-horizontal-scroll">
                                                        {msg.recommendedDoctors.map((doctor, doctorIdx) => {
                                                            const messageKey = `msg${idx}`;
                                                            const isSelected = selectedDoctorPerMessage[messageKey] === doctorIdx ||
                                                                (selectedDoctorPerMessage[messageKey] === undefined && doctorIdx === 0);

                                                            return (
                                                                <div
                                                                    key={doctorIdx}
                                                                    className={`ai-doctor-card-horizontal ${isSelected ? 'selected' : ''}`}
                                                                    onClick={() => {
                                                                        setSelectedDoctorPerMessage(prev => ({
                                                                            ...prev,
                                                                            [messageKey]: doctorIdx
                                                                        }));
                                                                        // Reset selected slot when changing doctor
                                                                        setSelectedSlot(null);
                                                                    }}
                                                                >
                                                                    <div className="ai-doctor-avatar">
                                                                        {doctor.gender === 'FEMALE' ? '👩‍⚕️' : '👨‍⚕️'}
                                                                    </div>
                                                                    <div className="ai-doctor-details">
                                                                        <h4 className="ai-doctor-name-horizontal">
                                                                            {doctor.position || 'BS.'} {doctor.doctor_name}
                                                                        </h4>
                                                                        <p className="ai-doctor-specialty-horizontal">{doctor.specialty}</p>
                                                                    </div>
                                                                </div>
                                                            );
                                                        })}
                                                    </div>

                                                    {/* Chọn Giờ Khám - Only show for selected doctor */}
                                                    {(() => {
                                                        const messageKey = `msg${idx}`;
                                                        const selectedDoctorIdx = selectedDoctorPerMessage[messageKey] ?? 0; // Default to first doctor
                                                        const selectedDoctor = msg.recommendedDoctors[selectedDoctorIdx];

                                                        if (!selectedDoctor) return null;

                                                        return (
                                                            <div className="ai-time-selection-section">
                                                                <h3 className="ai-time-section-title">
                                                                    Chọn Giờ Khám - {selectedDoctor.position || 'BS.'} {selectedDoctor.doctor_name}
                                                                </h3>

                                                                {selectedDoctor.available_slots && selectedDoctor.available_slots.length > 0 && (() => {
                                                                    // Group slots by date
                                                                    const slotsByDate = {};
                                                                    selectedDoctor.available_slots.forEach(slot => {
                                                                        if (!slotsByDate[slot.date]) {
                                                                            slotsByDate[slot.date] = [];
                                                                        }
                                                                        slotsByDate[slot.date].push(slot);
                                                                    });

                                                                    const availableDates = Object.keys(slotsByDate);
                                                                    const selectedDateKey = `${messageKey}_date`;
                                                                    const currentSelectedDate = selectedDatePerMessage[selectedDateKey] || availableDates[0];
                                                                    const shiftsForDate = slotsByDate[currentSelectedDate] || [];

                                                                    return (
                                                                        <>
                                                                            {/* Date Selector */}
                                                                            <div className="ai-date-selector">
                                                                                {availableDates.map((date, dateIdx) => {
                                                                                    const dateObj = new Date(date);
                                                                                    const dayOfWeek = dateObj.toLocaleDateString('vi-VN', { weekday: 'short' });
                                                                                    const dayOfMonth = dateObj.getDate();
                                                                                    const month = dateObj.getMonth() + 1;
                                                                                    const isSelected = date === currentSelectedDate;

                                                                                    return (
                                                                                        <button
                                                                                            key={dateIdx}
                                                                                            onClick={() => {
                                                                                                setSelectedDatePerMessage(prev => ({
                                                                                                    ...prev,
                                                                                                    [selectedDateKey]: date
                                                                                                }));
                                                                                                // Reset selected slot when changing date
                                                                                                setSelectedSlot(null);
                                                                                            }}
                                                                                            className={`ai-date-button ${isSelected ? 'selected' : ''}`}
                                                                                        >
                                                                                            <div className="ai-date-month">{month}/{dayOfMonth}</div>
                                                                                            <div className="ai-date-day">{dayOfWeek}</div>
                                                                                        </button>
                                                                                    );
                                                                                })}
                                                                            </div>

                                                                            <div className="ai-shifts-container">
                                                                                {shiftsForDate.map((shift, shiftIdx) => {
                                                                                    const shiftIcon = shift.shift === 'SANG' ? '🌅' :
                                                                                        shift.shift === 'CHIEU' ? '☀️' : '🌙';
                                                                                    const shiftName = shift.shift === 'SANG' ? 'Ca Sáng' :
                                                                                        shift.shift === 'CHIEU' ? 'Ca Chiều' : 'Ca Tối';

                                                                                    return (
                                                                                        <div key={shiftIdx} className="ai-shift-section">
                                                                                            <div className="ai-shift-header">
                                                                                                <span className="ai-shift-icon">{shiftIcon}</span>
                                                                                                <span className="ai-shift-name">{shiftName}</span>
                                                                                            </div>

                                                                                            {shift.available_times && shift.available_times.length > 0 && (
                                                                                                <div className="ai-time-slots-grid">
                                                                                                    {shift.available_times
                                                                                                        .filter(time => {
                                                                                                            // Lọc bỏ các giờ trong invalidTimes
                                                                                                            if (shift.invalidTimes && Array.isArray(shift.invalidTimes) && shift.invalidTimes.length > 0) {
                                                                                                                return !shift.invalidTimes.includes(time);
                                                                                                            }
                                                                                                            return true;
                                                                                                        })
                                                                                                        .map((time, timeIdx) => {
                                                                                                            const slotKey = `${idx}_${selectedDoctor.doctor_id}_${currentSelectedDate}_${shift.shift}_${time}`;
                                                                                                            const isSelected = selectedSlot?.key === slotKey;

                                                                                                            return (
                                                                                                                <button
                                                                                                                    key={timeIdx}
                                                                                                                    onClick={() => handleSlotSelection(idx, selectedDoctor.doctor_id, currentSelectedDate, shift.shift, time, selectedDoctor.doctor_name)}
                                                                                                                    className={`ai-time-slot ${isSelected ? 'selected' : ''}`}
                                                                                                                >
                                                                                                                    {time}
                                                                                                                </button>
                                                                                                            );
                                                                                                        })}
                                                                                                </div>
                                                                                            )}
                                                                                        </div>
                                                                                    );
                                                                                })}
                                                                            </div>
                                                                        </>
                                                                    );
                                                                })()}

                                                                {/* Book Appointment Button */}
                                                                <button
                                                                    onClick={() => handleBookAppointment(selectedDoctor, idx)}
                                                                    className={`ai-book-appointment-btn ${selectedSlot?.messageIndex === idx && selectedSlot?.doctorId === selectedDoctor.doctor_id ? 'has-selection' : ''}`}
                                                                >
                                                                    <i className="bi bi-calendar-check"></i>
                                                                    {selectedSlot?.messageIndex === idx && selectedSlot?.doctorId === selectedDoctor.doctor_id
                                                                        ? `Đặt lịch: ${selectedSlot.time} - ${new Date(selectedSlot.date).toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit' })}`
                                                                        : 'Chọn giờ để đặt lịch'
                                                                    }
                                                                </button>
                                                            </div>
                                                        );
                                                    })()}
                                                </div>
                                            )}

                                            {/* Recommended Services - Display in message */}
                                            {msg.recommendedServices && msg.recommendedServices.length > 0 && (
                                                <div className="ai-doctors-section">
                                                    <h3 className="ai-doctors-section-title">
                                                        Chọn Dịch Vụ
                                                    </h3>

                                                    {/* Danh sách dịch vụ ngang */}
                                                    <div className="ai-doctors-horizontal-scroll">
                                                        {msg.recommendedServices.map((service, serviceIdx) => {
                                                            const messageKey = `msg${idx}_service`;
                                                            const isSelected = selectedDoctorPerMessage[messageKey] === serviceIdx ||
                                                                (selectedDoctorPerMessage[messageKey] === undefined && serviceIdx === 0);

                                                            return (
                                                                <div
                                                                    key={serviceIdx}
                                                                    className={`ai-doctor-card-horizontal ${isSelected ? 'selected' : ''}`}
                                                                    onClick={() => {
                                                                        setSelectedDoctorPerMessage(prev => ({
                                                                            ...prev,
                                                                            [messageKey]: serviceIdx
                                                                        }));
                                                                        // Reset selected slot when changing service
                                                                        setSelectedSlot(null);
                                                                    }}
                                                                >
                                                                    <div className="ai-doctor-avatar">
                                                                        💊
                                                                    </div>
                                                                    <div className="ai-doctor-details">
                                                                        <h4 className="ai-doctor-name-horizontal">
                                                                            {service.service_name}
                                                                        </h4>
                                                                        {service.kind_label && (
                                                                            <p className="ai-doctor-specialty-horizontal">{service.kind_label}</p>
                                                                        )}
                                                                        <p className="ai-doctor-specialty-horizontal">
                                                                            {service.price?.toLocaleString('vi-VN')}đ{service.kind_label ? ' (dự kiến)' : ''}
                                                                        </p>
                                                                    </div>
                                                                </div>
                                                            );
                                                        })}
                                                    </div>

                                                    {/* Chọn Giờ Khám - Only show for selected service */}
                                                    {(() => {
                                                        const messageKey = `msg${idx}_service`;
                                                        const selectedServiceIdx = selectedDoctorPerMessage[messageKey] ?? 0; // Default to first service
                                                        const selectedService = msg.recommendedServices[selectedServiceIdx];

                                                        if (!selectedService) return null;

                                                        return (
                                                            <div className="ai-time-selection-section">
                                                                <h3 className="ai-time-section-title">
                                                                    Chọn Giờ - {selectedService.service_name}
                                                                </h3>

                                                                {selectedService.available_slots && selectedService.available_slots.length > 0 && (() => {
                                                                    const availableDates = selectedService.available_slots.map(s => s.date);
                                                                    const selectedDateKey = `${messageKey}_date`;
                                                                    const currentSelectedDate = selectedDatePerMessage[selectedDateKey] || availableDates[0];
                                                                    const currentSlot = selectedService.available_slots.find(s => s.date === currentSelectedDate);

                                                                    return (
                                                                        <>
                                                                            {/* Date Selector */}
                                                                            <div className="ai-date-selector">
                                                                                {selectedService.available_slots.map((slot, dateIdx) => {
                                                                                    const dateObj = new Date(slot.date);
                                                                                    const dayOfWeek = dateObj.toLocaleDateString('vi-VN', { weekday: 'short' });
                                                                                    const dayOfMonth = dateObj.getDate();
                                                                                    const month = dateObj.getMonth() + 1;
                                                                                    const isSelected = slot.date === currentSelectedDate;

                                                                                    return (
                                                                                        <button
                                                                                            key={dateIdx}
                                                                                            onClick={() => {
                                                                                                setSelectedDatePerMessage(prev => ({
                                                                                                    ...prev,
                                                                                                    [selectedDateKey]: slot.date
                                                                                                }));
                                                                                                // Reset selected slot when changing date
                                                                                                setSelectedSlot(null);
                                                                                            }}
                                                                                            className={`ai-date-button ${isSelected ? 'selected' : ''}`}
                                                                                        >
                                                                                            <div className="ai-date-month">{month}/{dayOfMonth}</div>
                                                                                            <div className="ai-date-day">{dayOfWeek}</div>
                                                                                        </button>
                                                                                    );
                                                                                })}
                                                                            </div>

                                                                            {/* Time Slots */}
                                                                            <div className="ai-shifts-container">
                                                                                <div className="ai-shift-section">
                                                                                    <div className="ai-shift-header">
                                                                                        <span className="ai-shift-icon">⏰</span>
                                                                                        <span className="ai-shift-name">Giờ khám</span>
                                                                                    </div>

                                                                                    {currentSlot?.available_times && currentSlot.available_times.length > 0 && (
                                                                                        <div className="ai-time-slots-grid">
                                                                                            {currentSlot.available_times.map((time, timeIdx) => {
                                                                                                const slotKey = `${idx}_service_${selectedService.service_id}_${currentSelectedDate}_${time}`;
                                                                                                const isSelected = selectedSlot?.key === slotKey;

                                                                                                return (
                                                                                                    <button
                                                                                                        key={timeIdx}
                                                                                                        onClick={() => {
                                                                                                            setSelectedSlot({
                                                                                                                key: slotKey,
                                                                                                                messageIndex: idx,
                                                                                                                serviceId: selectedService.service_id,
                                                                                                                serviceName: selectedService.service_name,
                                                                                                                date: currentSelectedDate,
                                                                                                                time
                                                                                                            });
                                                                                                        }}
                                                                                                        className={`ai-time-slot ${isSelected ? 'selected' : ''}`}
                                                                                                    >
                                                                                                        {time}
                                                                                                    </button>
                                                                                                );
                                                                                            })}
                                                                                        </div>
                                                                                    )}
                                                                                </div>
                                                                            </div>
                                                                        </>
                                                                    );
                                                                })()}

                                                                {selectedService.slots_status === 'closed' && (
                                                                    <p className="ai-sources-label" data-testid="ai-service-closed">
                                                                        <i className="bi bi-info-circle"></i> Mục này đang tạm ngừng nhận đặt trực tuyến.
                                                                    </p>
                                                                )}
                                                                {selectedService.slots_status === 'error' && (
                                                                    <p className="ai-sources-label">
                                                                        <i className="bi bi-info-circle"></i> Chưa tải được giờ còn trống; bạn có thể xem giờ ở màn đặt lịch.
                                                                    </p>
                                                                )}
                                                                <p className="ai-sources-label">
                                                                    <i className="bi bi-clock"></i> Giờ hiển thị để tham khảo, chưa giữ chỗ. Chọn giờ và đặt ở màn đặt lịch.
                                                                </p>

                                                                {/* CHATBOT-RETRIEVAL-FIX-1: mở đúng màn đặt, không tạo lịch hẹn trong khung chat */}
                                                                {selectedService.slots_status !== 'closed' && (
                                                                    <button
                                                                        onClick={() => handleBookService(selectedService)}
                                                                        className="ai-book-appointment-btn has-selection"
                                                                        data-testid="ai-open-booking"
                                                                    >
                                                                        <i className="bi bi-calendar-check"></i>
                                                                        {buildServiceBookingTarget(selectedService).path.startsWith('/goi-kham')
                                                                            ? 'Mở trang Gói khám để đặt'
                                                                            : 'Mở màn đặt lịch'}
                                                                    </button>
                                                                )}
                                                            </div>
                                                        );
                                                    })()}
                                                </div>
                                            )}
                                        </div>
                                    </div>
                                </div>
                            ))}

                            {loading && (
                                <div className="ai-message">
                                    <div className="ai-avatar ai-avatar-bot">
                                        <i className="bi bi-robot avatar-icon"></i>
                                    </div>
                                    <div className="ai-message-content-wrapper">
                                        <div className="ai-message-bubble ai-bubble-assistant">
                                            <div className="ai-loading-dots">
                                                <div className="ai-dot"></div>
                                                <div className="ai-dot"></div>
                                                <div className="ai-dot"></div>
                                            </div>
                                        </div>
                                    </div>
                                </div>
                            )}

                            <div ref={messagesEndRef} />
                        </div>
                    </div>

                    {/* Input Area */}
                    <div className="ai-input-container aiw-input">
                        {suggestOpen && (
                            <div className="aiw-suggest">
                                {SUGGESTIONS.map((q) => (
                                    <button type="button" key={q} className="aiw-chip" onClick={() => { setInput(q); setSuggestOpen(false); }}>{q}</button>
                                ))}
                            </div>
                        )}
                        <div className="aiw-input-pill">
                            <button type="button" className={`aiw-plus ${suggestOpen ? 'active' : ''}`} onClick={() => setSuggestOpen((v) => !v)} aria-label="Gợi ý câu hỏi" title="Gợi ý câu hỏi">
                                <i className="bi bi-plus-lg"></i>
                            </button>
                            <textarea
                                value={input}
                                onChange={(e) => {
                                    setInput(e.target.value);
                                    // tự giãn theo nội dung (tối đa ~4 dòng)
                                    e.target.style.height = 'auto';
                                    e.target.style.height = `${Math.min(e.target.scrollHeight, 110)}px`;
                                }}
                                onKeyPress={handleKeyPress}
                                placeholder="Nhập nội dung bạn muốn hỏi hoặc cần tư vấn..."
                                className="ai-textarea"
                                rows="1"
                                aria-label="Nội dung câu hỏi"
                            />
                            <button
                                onClick={sendMessage}
                                disabled={!input.trim() || loading}
                                className="ai-send-button"
                                aria-label="Gửi"
                                title="Gửi"
                            >
                                <i className="bi bi-send-fill send-icon"></i>
                            </button>
                        </div>
                        <p className="aiw-disclaimer">Thông tin chỉ mang tính tham khảo, không thay thế chẩn đoán của bác sĩ.</p>
                    </div>

            {/* Booking Modal */}
            {showBookingModal && bookingData && (
                <div className="ai-booking-modal-overlay" onClick={() => setShowBookingModal(false)}>
                    <div className="ai-booking-modal" onClick={(e) => e.stopPropagation()}>
                        <div className="ai-booking-modal-header">
                            <h2 style={{ color: '#1e88e5', fontSize: '24px', fontWeight: '700', margin: 0 }}>
                                <i className="bi bi-calendar-check-fill"></i> Đăng Ký Khám Bệnh
                            </h2>
                            <button className="ai-modal-close" onClick={() => setShowBookingModal(false)}>
                                <i className="bi bi-x-lg"></i>
                            </button>
                        </div>

                        <div className="ai-booking-modal-body">
                            {/* Chọn bệnh nhân */}
                            <div className="form-section">
                                <div className="form-group">
                                    <label>
                                        Chọn bệnh nhân <span className="required">*</span>
                                        <span style={{ marginLeft: '10px', color: '#666', fontSize: '12px' }}>
                                            (Tổng: {patients?.length || 0} bệnh nhân)
                                        </span>
                                    </label>
                                    <div style={{ display: 'flex', gap: '10px', alignItems: 'flex-start' }}>
                                        <select
                                            className="form-control"
                                            value={selectedPatient?.id || ''}
                                            onChange={(e) => {
                                                const patient = patients.find(p => p.id === parseInt(e.target.value));
                                                setSelectedPatient(patient);
                                            }}
                                            required
                                            style={{ flex: 1 }}
                                        >
                                            <option value="">-- Chọn bệnh nhân --</option>
                                            {patients.map((patient) => (
                                                <option key={patient.id} value={patient.id}>
                                                    {patient.fullName} - {patient.code}
                                                </option>
                                            ))}
                                        </select>
                                        <button
                                            type="button"
                                            className="btn btn-primary"
                                            onClick={() => setShowAddMemberModal(true)}
                                            style={{
                                                padding: '8px 16px',
                                                whiteSpace: 'nowrap',
                                                display: 'flex',
                                                alignItems: 'center',
                                                gap: '6px',
                                                backgroundColor: '#1e88e5',
                                                border: 'none',
                                                borderRadius: '6px',
                                                color: 'white',
                                                fontSize: '14px',
                                                fontWeight: '500',
                                                cursor: 'pointer',
                                                transition: 'all 0.3s ease'
                                            }}
                                            onMouseEnter={(e) => e.target.style.backgroundColor = '#1976d2'}
                                            onMouseLeave={(e) => e.target.style.backgroundColor = '#1e88e5'}
                                        >
                                            <i className="bi bi-person-plus-fill"></i>
                                            Thêm thành viên
                                        </button>
                                    </div>
                                </div>
                            </div>

                            {/* Thông tin bệnh nhân */}
                            {selectedPatient && (
                                <div className="form-section" style={{ marginTop: '15px' }}>
                                    <div className="row">
                                        <div className="col-md-6">
                                            <div className="form-group">
                                                <label>Họ và tên</label>
                                                <input
                                                    type="text"
                                                    className="form-control"
                                                    value={selectedPatient.fullName || ''}
                                                    readOnly
                                                />
                                            </div>
                                        </div>
                                        <div className="col-md-6">
                                            <div className="form-group">
                                                <label>Ngày sinh</label>
                                                <input
                                                    type="text"
                                                    className="form-control"
                                                    value={selectedPatient.birth ? new Date(selectedPatient.birth).toLocaleDateString('vi-VN') : ''}
                                                    readOnly
                                                />
                                            </div>
                                        </div>
                                        <div className="col-md-6">
                                            <div className="form-group">
                                                <label>Giới tính</label>
                                                <input
                                                    type="text"
                                                    className="form-control"
                                                    value={selectedPatient.gender === 'NAM' ? 'Nam' : selectedPatient.gender === 'NU' ? 'Nữ' : ''}
                                                    readOnly
                                                />
                                            </div>
                                        </div>
                                        <div className="col-md-6">
                                            <div className="form-group">
                                                <label>Email</label>
                                                <input
                                                    type="email"
                                                    className="form-control"
                                                    value={selectedPatient.email || ''}
                                                    readOnly
                                                />
                                            </div>
                                        </div>
                                    </div>
                                </div>
                            )}

                            {/* Thông tin đặt lịch */}
                            <div className="form-section" style={{ marginTop: '15px' }}>
                                <div className="row">
                                    <div className="col-md-12">
                                        <div className="form-group">
                                            <label>Loại khám</label>
                                            <input
                                                type="text"
                                                className="form-control"
                                                value={bookingData.isService ? "Khám dịch vụ" : "Khám chuyên khoa"}
                                                readOnly
                                            />
                                        </div>
                                    </div>
                                    {bookingData.isService ? (
                                        <>
                                            <div className="col-md-12">
                                                <div className="form-group">
                                                    <label>Dịch vụ</label>
                                                    <input
                                                        type="text"
                                                        className="form-control"
                                                        value={bookingData.service.service_name}
                                                        readOnly
                                                    />
                                                </div>
                                            </div>
                                            <div className="col-md-6">
                                                <div className="form-group">
                                                    <label>Loại dịch vụ</label>
                                                    <input
                                                        type="text"
                                                        className="form-control"
                                                        value={bookingData.service.service_type}
                                                        readOnly
                                                    />
                                                </div>
                                            </div>
                                            <div className="col-md-6">
                                                <div className="form-group">
                                                    <label>Giá dịch vụ</label>
                                                    <input
                                                        type="text"
                                                        className="form-control"
                                                        value={`${bookingData.service.price?.toLocaleString('vi-VN')} VNĐ`}
                                                        readOnly
                                                        style={{ fontWeight: 'bold', color: '#1e88e5' }}
                                                    />
                                                </div>
                                            </div>
                                        </>
                                    ) : (
                                        <>
                                            <div className="col-md-12">
                                                <div className="form-group">
                                                    <label>Bác sĩ</label>
                                                    <input
                                                        type="text"
                                                        className="form-control"
                                                        value={bookingData.doctor.doctor_name}
                                                        readOnly
                                                    />
                                                </div>
                                            </div>
                                            <div className="col-md-6">
                                                <div className="form-group">
                                                    <label>Chuyên khoa</label>
                                                    <input
                                                        type="text"
                                                        className="form-control"
                                                        value={bookingData.doctor.specialty}
                                                        readOnly
                                                    />
                                                </div>
                                            </div>
                                            <div className="col-md-6">
                                                <div className="form-group">
                                                    <label>Phí khám</label>
                                                    <input
                                                        type="text"
                                                        className="form-control"
                                                        value={`${bookingData.doctor.examination_fee?.toLocaleString('vi-VN')} VNĐ`}
                                                        readOnly
                                                        style={{ fontWeight: 'bold', color: '#1e88e5' }}
                                                    />
                                                </div>
                                            </div>
                                        </>
                                    )}
                                    <div className="col-md-4">
                                        <div className="form-group">
                                            <label>Ngày khám</label>
                                            <input
                                                type="text"
                                                className="form-control"
                                                value={new Date(bookingData.slot.date).toLocaleDateString('vi-VN')}
                                                readOnly
                                            />
                                        </div>
                                    </div>
                                    <div className="col-md-4">
                                        <div className="form-group">
                                            <label>{bookingData.isService ? "Giờ khám" : "Ca khám"}</label>
                                            <input
                                                type="text"
                                                className="form-control"
                                                value={bookingData.isService
                                                    ? bookingData.slot.time
                                                    : (bookingData.slot.shift === 'SANG' ? 'Sáng' : bookingData.slot.shift === 'CHIEU' ? 'Chiều' : 'Tối')
                                                }
                                                readOnly
                                                style={bookingData.isService ? { fontWeight: 'bold', color: '#1e88e5' } : {}}
                                            />
                                        </div>
                                    </div>
                                    {!bookingData.isService && (
                                        <div className="col-md-4">
                                            <div className="form-group">
                                                <label>Giờ khám</label>
                                                <input
                                                    type="text"
                                                    className="form-control"
                                                    value={bookingData.slot.time}
                                                    readOnly
                                                    style={{ fontWeight: 'bold', color: '#1e88e5' }}
                                                />
                                            </div>
                                        </div>
                                    )}
                                    <div className="col-md-12">
                                        <div className="form-group">
                                            <label>Lý do khám</label>
                                            <textarea
                                                className="form-control"
                                                rows="3"
                                                placeholder="Nhập triệu chứng hoặc lý do khám..."
                                                value={symptoms}
                                                onChange={(e) => setSymptoms(e.target.value)}
                                            />
                                        </div>
                                    </div>
                                </div>
                            </div>
                        </div>

                        <div className="ai-booking-modal-footer">
                            <button
                                className="ai-modal-btn ai-modal-btn-cancel"
                                onClick={() => {
                                    setShowBookingModal(false);
                                    setSelectedPatient(null);
                                    setSymptoms('');
                                }}
                                disabled={formLoading}
                            >
                                <i className="bi bi-x-circle"></i> Hủy
                            </button>
                            <button
                                className="ai-modal-btn ai-modal-btn-confirm"
                                onClick={handleConfirmBooking}
                                disabled={formLoading || !selectedPatient}
                            >
                                {formLoading ? (
                                    <>
                                        <span className="spinner-border spinner-border-sm me-2"></span>
                                        Đang xử lý...
                                    </>
                                ) : (
                                    <>
                                        <i className="bi bi-check-circle-fill"></i> Xác nhận đặt lịch
                                    </>
                                )}
                            </button>
                        </div>
                    </div>
                </div>
            )}

            {/* Add Family Member Modal */}
            <AddFamilyMemberModal
                isOpen={showAddMemberModal}
                onClose={() => setShowAddMemberModal(false)}
                onSuccess={handleAddMemberSuccess}
            />
        </div>
    );
}

export default AIChatPanel;

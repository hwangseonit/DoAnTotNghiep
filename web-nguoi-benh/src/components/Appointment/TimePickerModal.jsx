import { useEffect, useState } from 'react';
import './TimePickerModal.css';

const SHIFT_ICONS = { SANG: 'bi-sunrise', CHIEU: 'bi-sun', TOI: 'bi-moon-stars' };

/**
 * Hai chế độ:
 * - `groups` (nhánh bác sĩ): tab và giờ lấy từ dữ liệu backend đã gom theo ca
 *   [{ key, label, rangeLabel, slots: [{ value, label }] }]; chỉ hiện ca có giờ (kể cả ca tối),
 *   tự chọn ca chứa giờ đang chọn hoặc ca đầu tiên có giờ; `emptyText` khi không có giờ.
 *   Nhánh dịch vụ cũng dùng chế độ này (giờ đến tiếp nhận) với `title`/`hint` riêng.
 * - không có `groups`: giữ nguyên hành vi cũ với lưới cố định và isTimeSlotAvailable.
 */
const TimePickerModal = ({
    isOpen,
    onClose,
    onSelectTime,
    morningSlots,
    afternoonSlots,
    isTimeSlotAvailable,
    selectedTime,
    groups,
    emptyText,
    title = 'Chọn giờ khám',
    hint
}) => {
    const [activeShift, setActiveShift] = useState('morning');
    const [activeGroup, setActiveGroup] = useState(null);
    const groupMode = Array.isArray(groups);

    // Mỗi lần mở hoặc dữ liệu đổi: chọn ca chứa giờ đang chọn, nếu không thì ca đầu tiên có giờ.
    // Bên gọi phải truyền `groups` ổn định (giữ trong state) để không reset tab mỗi lần render.
    useEffect(() => {
        if (!isOpen || !Array.isArray(groups)) return;
        const withSelected = groups.find((g) => g.slots.some((s) => s.value === selectedTime));
        setActiveGroup(withSelected ? withSelected.key : (groups[0] ? groups[0].key : null));
    }, [isOpen, groups, selectedTime]);

    if (!isOpen) return null;

    const handleTimeSelect = (timeValue) => {
        onSelectTime(timeValue);
        onClose();
    };

    const renderButtons = (slots) => slots.map((slot) => {
        const isSelected = selectedTime === slot.value;
        return (
            <button
                key={slot.value}
                type="button"
                className={`time-slot-btn ${isSelected ? 'selected' : ''}`}
                onClick={() => handleTimeSelect(slot.value)}
            >
                {slot.label}
            </button>
        );
    });

    const renderTimeSlots = (slots, shift) => {
        return renderButtons(slots.filter((slot) => {
            // Chỉ hiển thị các slot khả dụng, ẩn hoàn toàn các slot không hợp lệ
            const isAvailable = isTimeSlotAvailable(slot.value, shift);
            return isAvailable;
        }));
    };

    const currentGroup = groupMode ? groups.find((g) => g.key === activeGroup) : null;

    return (
        <div className="time-picker-overlay" onClick={onClose}>
            <div className="time-picker-modal" onClick={(e) => e.stopPropagation()}>
                <div className="time-picker-header">
                    <h3>{title}</h3>
                    <button className="btn-close-modal" onClick={onClose}>
                        <i className="bi bi-x-lg"></i>
                    </button>
                </div>

                <div className="time-picker-body">
                    {hint && <p className="time-picker-hint text-muted small" data-testid="time-picker-hint">{hint}</p>}
                    {groupMode ? (
                        groups.length === 0 ? (
                            <p className="time-picker-empty" role="status">{emptyText || 'Không còn giờ trống.'}</p>
                        ) : (
                            <>
                                <div className="shift-tabs" role="tablist">
                                    {groups.map((group) => (
                                        <button
                                            key={group.key}
                                            type="button"
                                            role="tab"
                                            aria-selected={group.key === activeGroup}
                                            className={`shift-tab ${group.key === activeGroup ? 'active' : ''}`}
                                            onClick={() => setActiveGroup(group.key)}
                                        >
                                            <i className={`bi ${SHIFT_ICONS[group.key] || 'bi-clock'}`}></i>
                                            <span>{group.label}</span>
                                            <small>{group.rangeLabel}</small>
                                        </button>
                                    ))}
                                </div>
                                <div className="time-slots-container">
                                    <div className="time-slots-grid">
                                        {currentGroup ? renderButtons(currentGroup.slots) : null}
                                    </div>
                                </div>
                            </>
                        )
                    ) : (
                        <>
                            {/* Shift Selector */}
                            <div className="shift-tabs">
                                <button
                                    type="button"
                                    className={`shift-tab ${activeShift === 'morning' ? 'active' : ''}`}
                                    onClick={() => setActiveShift('morning')}
                                >
                                    <i className="bi bi-sunrise"></i>
                                    <span>Buổi sáng</span>
                                    <small>7:00 - 12:00</small>
                                </button>
                                <button
                                    type="button"
                                    className={`shift-tab ${activeShift === 'afternoon' ? 'active' : ''}`}
                                    onClick={() => setActiveShift('afternoon')}
                                >
                                    <i className="bi bi-sun"></i>
                                    <span>Buổi chiều</span>
                                    <small>13:00 - 17:00</small>
                                </button>
                                {/* Ẩn buổi tối */}
                                {/* <button
                                    type="button"
                                    className={`shift-tab ${activeShift === 'evening' ? 'active' : ''}`}
                                    onClick={() => setActiveShift('evening')}
                                >
                                    <i className="bi bi-moon-stars"></i>
                                    <span>Buổi tối</span>
                                    <small>17:00 - 23:00</small>
                                </button> */}
                            </div>

                            {/* Time Slots */}
                            <div className="time-slots-container">
                                {activeShift === 'morning' && (
                                    <div className="time-slots-grid">
                                        {renderTimeSlots(morningSlots, 'SANG')}
                                    </div>
                                )}
                                {activeShift === 'afternoon' && (
                                    <div className="time-slots-grid">
                                        {renderTimeSlots(afternoonSlots, 'CHIEU')}
                                    </div>
                                )}
                                {/* Ẩn buổi tối */}
                                {/* {activeShift === 'evening' && (
                                    <div className="time-slots-grid">
                                        {renderTimeSlots(eveningSlots, 'TOI')}
                                    </div>
                                )} */}
                            </div>
                        </>
                    )}
                </div>

                <div className="time-picker-footer">
                    <button
                        type="button"
                        className="btn-cancel"
                        onClick={onClose}
                    >
                        Đóng
                    </button>
                </div>
            </div>
        </div>
    );
};

export default TimePickerModal;

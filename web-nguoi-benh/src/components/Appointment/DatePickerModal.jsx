import './TimePickerModal.css';
import { addDays, formatYmd, listDates, todayInClinic } from './doctorBooking';

/**
 * Chọn ngày theo ngày lịch 'YYYY-MM-DD' (minDate, maxDate, selectedDate, today đều là chuỗi ngày lịch).
 * Không tạo Date theo múi giờ máy: danh sách, thứ và nhãn "Hôm nay/Ngày mai" tính theo lịch phòng khám.
 */
const DatePickerModal = ({
    isOpen,
    onClose,
    onSelectDate,
    selectedDate,
    minDate,
    maxDate,
    today
}) => {
    if (!isOpen) return null;

    const clinicToday = today || todayInClinic();
    const tomorrow = addDays(clinicToday, 1);

    const formatDateDisplay = (ymd) => {
        const plain = formatYmd(ymd, { withWeekday: false });
        if (ymd === clinicToday) {
            return `Hôm nay - ${plain}`;
        } else if (ymd === tomorrow) {
            return `Ngày mai - ${plain}`;
        }
        return formatYmd(ymd);
    };

    const handleDateSelect = (ymd) => {
        onSelectDate(ymd);
        onClose();
    };

    const dateOptions = listDates(minDate, maxDate);

    return (
        <div className="time-picker-overlay" onClick={onClose}>
            <div className="time-picker-modal date-picker-modal" onClick={(e) => e.stopPropagation()}>
                <div className="time-picker-header">
                    <h3>Chọn ngày khám</h3>
                    <button className="btn-close-modal" onClick={onClose}>
                        <i className="bi bi-x-lg"></i>
                    </button>
                </div>

                <div className="time-picker-body">
                    <div className="date-list">
                        {dateOptions.map((dateValue) => {
                            const isSelected = selectedDate === dateValue;

                            return (
                                <button
                                    key={dateValue}
                                    type="button"
                                    className={`date-option-btn ${isSelected ? 'selected' : ''}`}
                                    onClick={() => handleDateSelect(dateValue)}
                                >
                                    <i className="bi bi-calendar3"></i>
                                    <span>{formatDateDisplay(dateValue)}</span>
                                </button>
                            );
                        })}
                    </div>
                </div>

                <div className="time-picker-footer">
                    <button
                        type="button"
                        className="btn-cancel"
                        onClick={onClose}
                    >
                        Hủy
                    </button>
                </div>
            </div>
        </div>
    );
};

export default DatePickerModal;

import { useState, useEffect, useRef, useCallback } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { isD8PkgEnabled } from '../../d8pkg/featureFlag';
import { toast } from 'sonner';
import appointmentService from '../../services/appointmentService';
import AddFamilyMemberModal from '../Profile/AddFamilyMemberModal';
import TimePickerModal from './TimePickerModal';
import DatePickerModal from './DatePickerModal';
import {
    UNKNOWN_OUTCOME_MESSAGE,
    bookingWindow,
    buildDoctorBookingPayload,
    classifyBookingError,
    extractDoctorDay,
    formatFee,
    formatYmd,
    isDateInWindow,
    slotLabel,
} from './doctorBooking';
import {
    COUNTER_EXAM_CODE,
    PACKAGE_ONLINE_CLOSED,
    SERVICE_BOOKING_ONLINE,
    SERVICE_TYPES,
    SPECIALTY_TYPE,
    LAB_TYPE,
    ONLINE_SERVICE_TYPES,
    catalogTypeOf,
    arrivalDisplay,
    buildServiceBookingPayload,
    classifyServiceBookingError,
    extractServiceAvailability,
} from './serviceBooking';
import { useRequestGuard } from './useRequestGuard';
import AppointmentSuccessDialog from './AppointmentSuccessDialog';
import './Appointment.css';

const APPOINTMENT_TYPES = [
    { value: 'CHUYEN_KHOA', label: 'Khám chuyên khoa', icon: 'bi-hospital' },
    { value: SPECIALTY_TYPE, label: 'Khám theo dịch vụ', icon: 'bi-clipboard2-heart' },
    { value: 'XET_NGHIEM', label: 'Xét nghiệm', icon: 'bi-clipboard-pulse' },
    { value: 'DICH_VU', label: 'Gói khám', icon: 'bi-boxes' },
];

// Nhánh bác sĩ: trạng thái lịch của (bác sĩ, ngày) đang chọn
const EMPTY_GROUPS = [];
const IDLE_DAY = { status: 'idle', key: null, groups: EMPTY_GROUPS, bookable: new Set(), fee: null, message: '', scheduled: false };
// Nhánh dịch vụ: giờ đến tiếp nhận còn chỗ của (dịch vụ, ngày) đang chọn — nguồn duy nhất là service-availability
const IDLE_SERVICE_DAY = { status: 'idle', key: null, groups: EMPTY_GROUPS, bookable: new Set(), price: null, message: '' };
const SERVICE_TIME_HINT = 'Vui lòng đến quầy tiếp nhận đúng giờ đã chọn.';

const AppointmentForm = () => {
    const navigate = useNavigate();
    const location = useLocation();
    const [catalogLoading, setCatalogLoading] = useState(false);
    const [doctorsLoading, setDoctorsLoading] = useState(false);
    const [submitting, setSubmitting] = useState(false);
    const submittingRef = useRef(false);
    const [showConfirmModal, setShowConfirmModal] = useState(false);
    const [confirmSnapshot, setConfirmSnapshot] = useState(null);
    const [showTimePickerModal, setShowTimePickerModal] = useState(false);
    const [showDatePickerModal, setShowDatePickerModal] = useState(false);
    const [showAddMemberModal, setShowAddMemberModal] = useState(false);
    // Popup "Đặt lịch thành công": chỉ mở sau khi API xác nhận; đóng popup không gửi lại yêu cầu
    const [showSuccessDialog, setShowSuccessDialog] = useState(false);
    const pageTopRef = useRef(null);   // điểm trả focus dự phòng khi đóng popup

    // Kết quả POST (cả hai nhánh): { status: 'created', id, appointment } | { status: 'unknown' }
    const [bookingOutcome, setBookingOutcome] = useState(null);
    const outcomeRef = useRef(null);

    // Step 1: Chọn bệnh nhân
    const [patients, setPatients] = useState([]);
    const [selectedPatient, setSelectedPatient] = useState(null);

    // Step 2: Chọn loại khám
    const [appointmentType, setAppointmentType] = useState('');
    const [departments, setDepartments] = useState([]);
    const [selectedDepartment, setSelectedDepartment] = useState(null);
    const [doctors, setDoctors] = useState([]);
    const [services, setServices] = useState([]);
    const [selectedDoctor, setSelectedDoctor] = useState(null);
    const [selectedService, setSelectedService] = useState(null);

    // Step 3: Chọn ngày giờ
    // Ngày mặc định là trống (không chọn)
    const [selectedDate, setSelectedDate] = useState('');
    const [selectedTime, setSelectedTime] = useState('');
    const [doctorDay, setDoctorDay] = useState(IDLE_DAY);     // Nhánh bác sĩ: giờ từ availableTimes
    const [slotReloadNonce, setSlotReloadNonce] = useState(0);
    const [serviceDay, setServiceDay] = useState(IDLE_SERVICE_DAY); // Nhánh dịch vụ: giờ đến tiếp nhận
    const [serviceReloadNonce, setServiceReloadNonce] = useState(0);
    const [dateWindow, setDateWindow] = useState(() => bookingWindow());

    // Triệu chứng
    const [symptoms, setSymptoms] = useState('');

    const slotGuard = useRequestGuard();
    const doctorsGuard = useRequestGuard();
    const patientsGuard = useRequestGuard();
    const serviceSlotGuard = useRequestGuard();
    const servicesGuard = useRequestGuard();

    const isDoctorBranch = appointmentType === 'CHUYEN_KHOA';
    const doctorId = selectedDoctor ? selectedDoctor.id : null;
    const doctorKey = isDoctorBranch && doctorId != null && selectedDate ? `${doctorId}|${selectedDate}` : null;
    const dayReady = doctorKey !== null && doctorDay.status === 'ready' && doctorDay.key === doctorKey;
    const isServiceBranch = ONLINE_SERVICE_TYPES.includes(appointmentType) || (SERVICE_BOOKING_ONLINE && SERVICE_TYPES.includes(appointmentType));
    // Dịch vụ cần chọn sẵn khi đến từ trang chi tiết dịch vụ (chọn sau khi danh mục của loại tải xong)
    const pendingServiceIdRef = useRef(null);
    const serviceId = selectedService ? selectedService.id : null;
    const serviceKey = isServiceBranch && serviceId != null && selectedDate ? `${serviceId}|${selectedDate}` : null;
    const serviceDayReady = serviceKey !== null && serviceDay.status === 'ready' && serviceDay.key === serviceKey;
    const bookingBranch = isDoctorBranch || isServiceBranch;
    const selectionLocked = submitting || bookingOutcome !== null;

    // Load danh sách bệnh nhân khi component mount
    useEffect(() => {
        loadPatients();
    }, []);

    // Auto-select doctor if coming from doctor card
    useEffect(() => {
        if (location.state?.selectedDoctor) {
            const doctor = location.state.selectedDoctor;
            // Tự động chọn loại khám chuyên khoa
            setAppointmentType('CHUYEN_KHOA');

            // Nếu bác sĩ có thông tin khoa, tự động chọn khoa
            if (doctor.departmentResponse) {
                setSelectedDepartment(doctor.departmentResponse);
            }

            // Tự động chọn bác sĩ
            setSelectedDoctor(doctor);
        }
    }, [location.state]);

    // Auto-select service if coming from service detail page
    useEffect(() => {
        if (location.state?.selectedService) {
            const service = location.state.selectedService;
            if (service.type === LAB_TYPE) {
                // Xét nghiệm lẻ: đặt trực tuyến, chọn sẵn xét nghiệm khi danh mục tải xong (nếu đang nhận đặt)
                pendingServiceIdRef.current = service.id;
                setAppointmentType(LAB_TYPE);
            } else if (service.type === 'CHUYEN_KHOA') {
                setAppointmentType('CHUYEN_KHOA');
            } else if (service.versionId != null && isD8PkgEnabled()) {
                // Gói khám: đặt ở trang Gói Khám
                navigate('/goi-kham');
            } else if (service.type === 'DICH_VU' || service.code === COUNTER_EXAM_CODE) {
                pendingServiceIdRef.current = service.id;
                setAppointmentType(SPECIALTY_TYPE);
            } else {
                toast.info(`${service.name}: ${PACKAGE_ONLINE_CLOSED.toLowerCase()}.`);
            }
        }
    }, [location.state, navigate]);

    // CTA "Khám theo khoa" (trang chi tiết dịch vụ) mở sẵn nhánh khám chuyên khoa
    useEffect(() => {
        if (location.state?.appointmentType === 'CHUYEN_KHOA' && !location.state?.selectedDoctor) {
            setAppointmentType('CHUYEN_KHOA');
        }
    }, [location.state]);

    const loadPatients = async () => {
        const token = patientsGuard.begin();
        try {
            const response = await appointmentService.getPatients();
            if (!patientsGuard.isCurrent(token)) return;
            setPatients(response.data || []);
        } catch (error) {
            if (!patientsGuard.isCurrent(token)) return;
            toast.error('Không thể tải danh sách bệnh nhân');
            console.error(error);
        }
    };

    const handleAddMemberSuccess = async () => {
        // Reload patients list after adding new member
        await loadPatients();
        setShowAddMemberModal(false);
    };

    const closeConfirm = () => {
        setShowConfirmModal(false);
        setConfirmSnapshot(null);
    };

    // Vô hiệu hóa ngay dữ liệu giờ của nhánh bác sĩ và tải lại (dùng sau lỗi đặt lịch)
    const reloadDoctorSlots = () => {
        slotGuard.invalidate();
        setDoctorDay((prev) => ({ ...IDLE_DAY, status: 'loading', key: prev.key }));
        setSlotReloadNonce((n) => n + 1);
    };

    // Nhánh dịch vụ: vô hiệu hóa ngay giờ đã tải và tải lại (sau lỗi đặt lịch hoặc người dùng bấm Tải lại)
    const reloadServiceSlots = () => {
        serviceSlotGuard.invalidate();
        setServiceDay((prev) => ({ ...IDLE_SERVICE_DAY, status: 'loading', key: prev.key }));
        setServiceReloadNonce((n) => n + 1);
    };

    // Bỏ mọi dữ liệu/request giờ dịch vụ hiện có (đổi dịch vụ/ngày/loại khám)
    const resetServiceDay = () => {
        serviceSlotGuard.invalidate();
        setServiceDay(IDLE_SERVICE_DAY);
    };

    const loadDepartments = async () => {
        try {
            setCatalogLoading(true);
            const response = await appointmentService.getDepartments();
            setDepartments(response || []);
        } catch (error) {
            toast.error('Không thể tải danh sách chuyên khoa');
            console.error(error);
        } finally {
            setCatalogLoading(false);
        }
    };

    // Load doctors when department is selected OR when coming from doctor card.
    // Response của khoa cũ (đã đổi khoa/loại khám, unmount) bị bỏ qua.
    useEffect(() => {
        if (!(appointmentType === 'CHUYEN_KHOA' && selectedDepartment && departments.length > 0)) {
            return undefined;
        }
        const token = doctorsGuard.begin();
        setDoctorsLoading(true);
        appointmentService.getDoctorsByDepartment(selectedDepartment.id)
            .then((response) => {
                if (!doctorsGuard.isCurrent(token)) return;
                // API trả về array trực tiếp, không có wrapper data
                setDoctors(Array.isArray(response) ? response : []);
            })
            .catch((error) => {
                if (!doctorsGuard.isCurrent(token)) return;
                toast.error('Không thể tải danh sách bác sĩ');
                console.error(error);
                setDoctors([]);
            })
            .finally(() => {
                if (doctorsGuard.isCurrent(token)) setDoctorsLoading(false);
            });
        return () => {
            doctorsGuard.invalidate();
            setDoctorsLoading(false);
        };
    }, [selectedDepartment, appointmentType, departments, doctorsGuard]);

    // Danh sách dịch vụ theo loại: response của loại cũ (đổi loại khám, unmount) bị bỏ qua ở success/catch/finally.
    // useCallback với guard ổn định: identity không đổi giữa các lần render, nên effect chỉ chạy khi đổi loại khám.
    const loadServices = useCallback(async (type) => {
        const token = servicesGuard.begin();
        try {
            setCatalogLoading(true);
            // Khám theo dịch vụ và xét nghiệm: danh mục đặt trực tuyến của backend (đã loại gói khám, dịch vụ không phòng),
            // chỉ hiện mục ĐANG nhận đặt lịch; danh mục cũ chưa có trường type được coi là dịch vụ khám
            const online = ONLINE_SERVICE_TYPES.includes(type);
            const response = online
                ? await appointmentService.getSpecialtyServices()
                : await appointmentService.getServices(type);
            if (!servicesGuard.isCurrent(token)) return;
            // Handle response structure - could be array or object with data property
            let processedData = Array.isArray(response) ? response : (response?.data || []);
            const filteredServices = online
                ? processedData.filter(service => (service.type ?? 'DICH_VU') === catalogTypeOf(type) && service.salesOpen !== false)
                : processedData.filter(service => service.type === type);
            setServices(filteredServices);
            const wanted = pendingServiceIdRef.current;
            pendingServiceIdRef.current = null;
            if (wanted != null) {
                const match = filteredServices.find(service => service.id === wanted);
                if (match) setSelectedService(match);
            }
        } catch (error) {
            if (!servicesGuard.isCurrent(token)) return;
            toast.error('Không thể tải danh sách dịch vụ');
            console.error(error);
        } finally {
            if (servicesGuard.isCurrent(token)) setCatalogLoading(false);
        }
    }, [servicesGuard]);

    // Load danh sách bác sĩ hoặc dịch vụ khi chọn loại khám (khai báo sau loadServices để dùng được trong deps)
    useEffect(() => {
        if (appointmentType === 'CHUYEN_KHOA') {
            loadDepartments();
        } else if (appointmentType) {
            loadServices(appointmentType);
        }
    }, [appointmentType, loadServices]);

    // Nhánh bác sĩ: tải lịch của ĐÚNG (bác sĩ, ngày) đang chọn; mọi response cũ (A → B → A, bỏ chọn,
    // đổi loại khám, unmount) bị bỏ qua ở cả success lẫn lỗi.
    useEffect(() => {
        if (!isDoctorBranch || doctorId == null || !selectedDate) {
            setDoctorDay(IDLE_DAY);
            return undefined;
        }
        const key = `${doctorId}|${selectedDate}`;
        const date = selectedDate;
        const token = slotGuard.begin();
        setDoctorDay({ ...IDLE_DAY, status: 'loading', key });
        appointmentService.getAvailableSchedules({ startDate: date, endDate: date, doctorId })
            .then((response) => {
                if (!slotGuard.isCurrent(token)) return;
                const result = extractDoctorDay(response, { date, doctorId });
                if (result.ok) {
                    setDoctorDay({ status: 'ready', key, groups: result.groups, bookable: result.bookable, fee: result.fee, message: '', scheduled: result.scheduled });
                } else {
                    setDoctorDay({ ...IDLE_DAY, status: 'invalid', key, message: result.reason });
                    toast.error('Dữ liệu lịch khám không hợp lệ, tạm thời chưa thể đặt lịch với bác sĩ này.');
                }
            })
            .catch((error) => {
                if (!slotGuard.isCurrent(token)) return;
                console.error('Error loading available schedules:', error);
                setDoctorDay({ ...IDLE_DAY, status: 'error', key, message: 'Không tải được lịch khám của bác sĩ.' });
            });
        return () => {
            slotGuard.invalidate();
        };
    }, [isDoctorBranch, doctorId, selectedDate, slotReloadNonce, slotGuard]);

    // Nhánh bác sĩ: sau mỗi lần tải lịch mới, xóa giờ đã chọn nếu không còn khả dụng
    useEffect(() => {
        if (!dayReady || !selectedTime) return;
        if (!doctorDay.bookable.has(selectedTime)) {
            toast.warning(`Khung giờ ${selectedTime.substring(0, 5)} không còn khả dụng. Vui lòng chọn khung giờ khác.`);
            setSelectedTime('');
        }
    }, [dayReady, doctorDay, selectedTime]);

    // Nhánh dịch vụ: tải giờ đến tiếp nhận của ĐÚNG (dịch vụ, ngày) đang chọn từ service-availability; mọi response cũ
    // (A → B → A, đổi dịch vụ/ngày/loại khám, unmount) bị bỏ qua ở cả success lẫn lỗi. Lỗi/payload sai: không có giờ nào.
    useEffect(() => {
        if (!isServiceBranch || serviceId == null || !selectedDate) {
            setServiceDay(IDLE_SERVICE_DAY);
            return undefined;
        }
        const key = `${serviceId}|${selectedDate}`;
        const date = selectedDate;
        const token = serviceSlotGuard.begin();
        setServiceDay({ ...IDLE_SERVICE_DAY, status: 'loading', key });
        appointmentService.getServiceAvailability(serviceId, date)
            .then((response) => {
                if (!serviceSlotGuard.isCurrent(token)) return;
                const result = extractServiceAvailability(response, { serviceId, date });
                if (result.ok) {
                    setServiceDay({ status: 'ready', key, groups: result.groups, bookable: result.bookable, price: result.price, message: '' });
                } else {
                    setServiceDay({ ...IDLE_SERVICE_DAY, status: 'invalid', key, message: result.reason });
                    toast.error('Dữ liệu giờ tiếp nhận không hợp lệ, tạm thời chưa thể đặt lịch dịch vụ này.');
                }
            })
            .catch((error) => {
                if (!serviceSlotGuard.isCurrent(token)) return;
                console.error('Error loading service availability:', error);
                const code = error && error.code;
                const message = code === 'APPT_409_SERVICE_NOT_ON_SALE' || code === 'APPT_409_PACKAGE_NOT_ON_SALE'
                    ? 'Dịch vụ này đang tạm ngừng nhận đặt lịch trực tuyến. Vui lòng chọn dịch vụ khác hoặc đặt khám với bác sĩ.'
                    : code === 'APPT_400_SERVICE' || code === 'EXAM_FEE_400' || code === 'HP_500_PKG'
                    ? 'Dịch vụ này hiện không nhận đặt lịch. Vui lòng chọn dịch vụ khác.'
                    : 'Không tải được giờ tiếp nhận của dịch vụ.';
                setServiceDay({ ...IDLE_SERVICE_DAY, status: 'error', key, message });
            });
        return () => {
            serviceSlotGuard.invalidate();
        };
    }, [isServiceBranch, serviceId, selectedDate, serviceReloadNonce, serviceSlotGuard]);

    // Nhánh dịch vụ: sau mỗi lần tải giờ mới, xóa giờ đã chọn nếu không còn trong danh sách
    useEffect(() => {
        if (!serviceDayReady || !selectedTime) return;
        if (!serviceDay.bookable.has(selectedTime)) {
            toast.warning(`Giờ đến ${selectedTime.substring(0, 5)} không còn chỗ. Vui lòng chọn giờ khác.`);
            setSelectedTime('');
        }
    }, [serviceDayReady, serviceDay, selectedTime]);

    // Kiểm tra lại ngày theo lịch phòng khám (gọi khi mở picker và khi xác nhận, phòng trường hợp qua nửa đêm)
    const ensureDateStillValid = () => {
        const range = bookingWindow();
        setDateWindow(range);
        if (selectedDate && !isDateInWindow(selectedDate, range)) {
            toast.warning('Ngày khám đã chọn không còn trong khoảng được đặt. Vui lòng chọn lại ngày.');
            setSelectedDate('');
            setSelectedTime('');
            closeConfirm();
            return false;
        }
        return true;
    };

    // Cả hai nhánh: backend chỉ cho bệnh nhân đặt cho hồ sơ có liên kết đã xác thực
    const UNVERIFIED_MESSAGE = 'Bệnh nhân này chưa được xác thực liên kết với tài khoản, chưa thể đặt lịch.';

    const doctorSelectionProblem = () => {
        if (selectedPatient && selectedPatient.verified !== true) {
            return UNVERIFIED_MESSAGE;
        }
        if (doctorKey === null) return null;
        if (doctorDay.key !== doctorKey || doctorDay.status === 'loading' || doctorDay.status === 'idle') {
            return 'Đang tải lịch khám của bác sĩ. Vui lòng đợi.';
        }
        if (doctorDay.status === 'error' || doctorDay.status === 'invalid') {
            return doctorDay.message || 'Không có dữ liệu lịch khám hợp lệ.';
        }
        if (selectedTime && !doctorDay.bookable.has(selectedTime)) {
            return 'Khung giờ đã chọn không còn khả dụng. Vui lòng chọn khung giờ khác.';
        }
        return null;
    };

    const serviceSelectionProblem = () => {
        if (selectedPatient && selectedPatient.verified !== true) {
            return UNVERIFIED_MESSAGE;
        }
        if (serviceKey === null) return null;
        if (serviceDay.key !== serviceKey || serviceDay.status === 'loading' || serviceDay.status === 'idle') {
            return 'Đang tải giờ tiếp nhận của dịch vụ. Vui lòng đợi.';
        }
        if (serviceDay.status === 'error' || serviceDay.status === 'invalid') {
            return serviceDay.message || 'Không có dữ liệu giờ tiếp nhận hợp lệ.';
        }
        if (selectedTime && !serviceDay.bookable.has(selectedTime)) {
            return 'Giờ đến đã chọn không còn chỗ. Vui lòng chọn giờ khác.';
        }
        return null;
    };

    const handleSubmit = () => {
        if (selectionLocked) return;
        // Validation
        if (!selectedPatient) {
            toast.error('Vui lòng chọn bệnh nhân');
            return;
        }
        if (!appointmentType) {
            toast.error('Vui lòng chọn loại khám');
            return;
        }
        if (isDoctorBranch) {
            if (!selectedDepartment) {
                toast.error('Vui lòng chọn chuyên khoa');
                return;
            }
            if (!selectedDoctor) {
                toast.error('Vui lòng chọn bác sĩ');
                return;
            }
        }
        if (!isDoctorBranch && !selectedService) {
            toast.error('Vui lòng chọn dịch vụ');
            return;
        }
        if (!selectedDate) {
            toast.error('Vui lòng chọn ngày khám');
            return;
        }
        if (!selectedTime) {
            toast.error('Vui lòng chọn giờ khám');
            return;
        }

        if (isDoctorBranch) {
            if (!ensureDateStillValid()) return;
            const problem = doctorSelectionProblem();
            if (problem) {
                toast.error(problem);
                return;
            }
            // Snapshot đúng nội dung người dùng xác nhận
            setConfirmSnapshot({
                patientId: selectedPatient.id,
                patientName: selectedPatient.fullName,
                doctorId: selectedDoctor.id,
                doctorName: selectedDoctor.fullName,
                date: selectedDate,
                time: selectedTime,
                symptoms: symptoms || '',
                fee: doctorDay.fee,
                dayKey: doctorDay.key,
            });
        } else {
            if (!ensureDateStillValid()) return;
            const problem = serviceSelectionProblem();
            if (problem) {
                toast.error(problem);
                return;
            }
            // Snapshot đúng nội dung người dùng xác nhận (giá là dự kiến từ GET)
            setConfirmSnapshot({
                branch: 'service',
                patientId: selectedPatient.id,
                patientName: selectedPatient.fullName,
                healthPlanId: selectedService.id,
                serviceName: selectedService.name,
                serviceType: appointmentType,
                date: selectedDate,
                time: selectedTime,
                symptoms: symptoms || '',
                price: serviceDay.price,
                dayKey: serviceDay.key,
            });
        }

        setShowConfirmModal(true);
    };

    const markUnknownOutcome = () => {
        outcomeRef.current = { status: 'unknown' };
        setBookingOutcome(outcomeRef.current);
        toast.error(UNKNOWN_OUTCOME_MESSAGE);
    };

    /**
     * Xử lý lỗi POST cho cả hai nhánh: 'unknown' → trạng thái chưa xác định (không cho gửi lại ngay);
     * 'rejected' → thông báo theo mã backend và làm mới dữ liệu liên quan. Không nhánh nào tự POST lại.
     */
    const handleBookingError = (error, { classify, reloadSlots }) => {
        const result = classify(error);
        if (result.type === 'unknown') {
            markUnknownOutcome();
            return;
        }
        toast.error(result.message);
        switch (result.action) {
            case 'reloadClearTime':
                setSelectedTime('');
                reloadSlots();
                break;
            case 'clearTime':
                setSelectedTime('');
                break;
            case 'lockRetry':
                // Giữ lựa chọn nhưng chỉ cho đặt lại khi dữ liệu mới tải xong và giờ vẫn còn
                reloadSlots();
                break;
            case 'reloadPatients':
                setSelectedTime('');
                loadPatients();
                break;
            case 'reloadServices':
                // Dịch vụ không còn được đặt: bỏ lựa chọn và tải lại danh sách dịch vụ của loại khám hiện tại
                setSelectedTime('');
                setSelectedService(null);
                resetServiceDay();
                if (appointmentType) loadServices(appointmentType);
                break;
            default:
                break;
        }
    };

    const handleDoctorBookingError = (error) => handleBookingError(error, {
        classify: classifyBookingError,
        reloadSlots: reloadDoctorSlots,
    });

    const handleServiceBookingError = (error) => handleBookingError(error, {
        classify: classifyServiceBookingError,
        reloadSlots: reloadServiceSlots,
    });

    /**
     * POST đã trả về: ghi nhận kết quả NGAY (trước email/toast/điều hướng) để không thể gửi lại cùng yêu cầu.
     * 2xx không có ID hợp lệ → chưa xác định. Email một lần, best effort, không chờ; lỗi email/toast/điều hướng
     * không đổi kết quả đã tạo.
     */
    const finishBookingResponse = (response) => {
        const created = response && response.data;
        const appointmentId = created && created.id;
        if (!Number.isInteger(appointmentId) || appointmentId <= 0) {
            submittingRef.current = false;
            setSubmitting(false);
            markUnknownOutcome();
            return;
        }

        outcomeRef.current = { status: 'created', id: appointmentId, appointment: created };
        setBookingOutcome(outcomeRef.current);
        submittingRef.current = false;
        setSubmitting(false);

        try {
            Promise.resolve(appointmentService.sendEmailSuccess(appointmentId)).catch((emailErr) => {
                console.warn('Failed to send appointment success email:', emailErr);
            });
        } catch (emailErr) {
            console.warn('Failed to send appointment success email:', emailErr);
        }
        try {
            toast.success(`Đặt lịch thành công (mã #${appointmentId}).`);
        } catch (toastErr) {
            console.warn(toastErr);
        }
        // Ở lại trang Đặt lịch, hiện popup xác nhận bằng dữ liệu của lịch vừa tạo (không điều hướng sang trang riêng)
        setShowSuccessDialog(true);
    };

    const confirmDoctorAppointment = async () => {
        const snapshot = confirmSnapshot;
        const range = bookingWindow();
        const stillValid = snapshot !== null
            && selectedPatient && snapshot.patientId === selectedPatient.id && selectedPatient.verified === true
            && selectedDoctor && snapshot.doctorId === selectedDoctor.id
            && snapshot.date === selectedDate && snapshot.time === selectedTime
            && snapshot.symptoms === (symptoms || '')
            && dayReady && doctorDay.key === snapshot.dayKey && doctorDay.bookable.has(snapshot.time)
            && isDateInWindow(snapshot.date, range);
        if (!stillValid) {
            closeConfirm();
            if (snapshot && !isDateInWindow(snapshot.date, range)) {
                ensureDateStillValid();
            } else {
                toast.warning('Thông tin đặt lịch đã thay đổi hoặc không còn hợp lệ. Vui lòng kiểm tra và bấm đặt lịch lại.');
            }
            return;
        }

        submittingRef.current = true;
        setSubmitting(true);
        setShowConfirmModal(false);

        let response;
        try {
            response = await appointmentService.createAppointment(buildDoctorBookingPayload(snapshot));
        } catch (error) {
            submittingRef.current = false;
            setSubmitting(false);
            console.error(error);
            handleDoctorBookingError(error);
            return;
        }

        finishBookingResponse(response);
    };

    // Nhánh dịch vụ: lịch hẹn tiếp nhận, thu tại quầy; thành công chuyển tới trang thành công (không qua thanh toán)
    const confirmServiceAppointment = async () => {
        const snapshot = confirmSnapshot;
        const range = bookingWindow();
        const stillValid = snapshot !== null && snapshot.branch === 'service'
            && selectedPatient && snapshot.patientId === selectedPatient.id && selectedPatient.verified === true
            && selectedService && snapshot.healthPlanId === selectedService.id && snapshot.serviceType === appointmentType
            && snapshot.date === selectedDate && snapshot.time === selectedTime
            && snapshot.symptoms === (symptoms || '')
            && serviceDayReady && serviceDay.key === snapshot.dayKey && serviceDay.bookable.has(snapshot.time)
            && isDateInWindow(snapshot.date, range);
        if (!stillValid) {
            closeConfirm();
            if (snapshot && !isDateInWindow(snapshot.date, range)) {
                ensureDateStillValid();
            } else {
                toast.warning('Thông tin đặt lịch đã thay đổi hoặc không còn hợp lệ. Vui lòng kiểm tra và bấm đặt lịch lại.');
            }
            return;
        }

        submittingRef.current = true;
        setSubmitting(true);
        setShowConfirmModal(false);

        let response;
        try {
            response = await appointmentService.createAppointment(buildServiceBookingPayload(snapshot));
        } catch (error) {
            submittingRef.current = false;
            setSubmitting(false);
            console.error(error);
            handleServiceBookingError(error);
            return;
        }
        finishBookingResponse(response);
    };

    const handleConfirmAppointment = async () => {
        // Chặn gửi lặp đồng bộ (trước cả lần render kế tiếp) và chặn mọi POST sau khi đã có kết quả
        if (submittingRef.current || outcomeRef.current) return;
        if (isDoctorBranch) {
            await confirmDoctorAppointment();
        } else {
            await confirmServiceAppointment();
        }
    };

    const handleSelectTime = (timeValue) => {
        if (selectionLocked) return;

        if (isDoctorBranch) {
            if (!dayReady || !doctorDay.bookable.has(timeValue)) {
                toast.warning('Khung giờ này không khả dụng cho bác sĩ đã chọn. Vui lòng chọn khung giờ khác.');
                return;
            }
            closeConfirm();
            setSelectedTime(timeValue);
            return;
        }

        // Nhánh dịch vụ: chỉ nhận giờ có trong availability hiện tại của đúng (dịch vụ, ngày)
        if (!serviceDayReady || !serviceDay.bookable.has(timeValue)) {
            toast.warning('Giờ đến này không còn chỗ cho dịch vụ đã chọn. Vui lòng chọn giờ khác.');
            return;
        }
        closeConfirm();
        setSelectedTime(timeValue);
    };

    const openTimePicker = () => {
        if (selectionLocked) return;
        if (isDoctorBranch && (!selectedDoctor || !selectedDate)) {
            toast.info('Vui lòng chọn bác sĩ và ngày khám trước.');
            return;
        }
        if (isServiceBranch && (!selectedService || !selectedDate)) {
            toast.info('Vui lòng chọn dịch vụ và ngày trước.');
            return;
        }
        if (!bookingBranch) {
            toast.info('Vui lòng chọn loại khám trước.');
            return;
        }
        setShowTimePickerModal(true);
    };

    const openDatePicker = () => {
        if (selectionLocked) return;
        ensureDateStillValid();
        setShowDatePickerModal(true);
    };

    const resetUnknownOutcome = () => {
        outcomeRef.current = null;
        setBookingOutcome(null);
        setSelectedTime('');
        if (doctorKey !== null) reloadDoctorSlots();
        if (serviceKey !== null) reloadServiceSlots();
    };

    const displayTimeLabel = (time) => {
        if (!time) return '';
        return isDoctorBranch ? slotLabel(time) : arrivalDisplay(time);
    };

    const doctorSlotStatusText = () => {
        if (!isDoctorBranch || doctorKey === null) return null;
        if (doctorDay.key !== doctorKey || doctorDay.status === 'loading' || doctorDay.status === 'idle') {
            return 'Đang tải lịch khám của bác sĩ…';
        }
        if (doctorDay.status === 'error' || doctorDay.status === 'invalid') {
            return doctorDay.message;
        }
        if (doctorDay.groups.length === 0) {
            return doctorDay.scheduled
                ? 'Bác sĩ không còn giờ trống trong ngày này.'
                : 'Bác sĩ không có lịch khám trong ngày này. Vui lòng chọn ngày khác hoặc bác sĩ khác.';
        }
        return null;
    };

    const serviceSlotStatusText = () => {
        if (!isServiceBranch || serviceKey === null) return null;
        if (serviceDay.key !== serviceKey || serviceDay.status === 'loading' || serviceDay.status === 'idle') {
            return 'Đang tải giờ tiếp nhận của dịch vụ…';
        }
        if (serviceDay.status === 'error' || serviceDay.status === 'invalid') {
            return serviceDay.message;
        }
        if (serviceDay.groups.length === 0) {
            return 'Dịch vụ không còn giờ tiếp nhận trống trong ngày này.';
        }
        return null;
    };

    const slotStatus = doctorSlotStatusText();
    const slotFailed = isDoctorBranch && doctorKey !== null && doctorDay.key === doctorKey
        && (doctorDay.status === 'error' || doctorDay.status === 'invalid');
    const feeText = dayReady ? formatFee(doctorDay.fee) : null;
    const serviceStatus = serviceSlotStatusText();
    const serviceFailed = isServiceBranch && serviceKey !== null && serviceDay.key === serviceKey
        && (serviceDay.status === 'error' || serviceDay.status === 'invalid');
    const priceText = serviceDayReady ? formatFee(serviceDay.price) : null;

    return (
        <section id="dat-lich" className="appointment section pt-0">
            <div className="appointment-page">
                <div className="container">
                    <div className="appointment-header" ref={pageTopRef} tabIndex={-1} style={{ outline: 'none' }}>
                        <h1 style={{ color: '#f58220', fontSize: '28px', fontWeight: '700', marginBottom: '10px' }}>
                            Đăng Ký Khám Bệnh
                        </h1>
                        <p style={{ fontSize: '14px', color: '#666', marginBottom: '30px' }}>
                            Quý khách hàng có nhu cầu đặt hẹn khám tại Hệ thống quản lý phòng khám đa khoa thông minh
                        </p>
                    </div>

                    <div className="appointment-form-container">
                        {bookingOutcome?.status === 'created' && (
                            <div className="alert alert-success" role="status" style={{ maxWidth: '700px', margin: '0 auto 16px' }}>
                                Đã đặt lịch thành công (mã #{bookingOutcome.id}).{' '}
                                <button type="button" className="btn btn-link p-0 align-baseline"
                                    onClick={() => navigate(`/dat-lich/thanh-cong/${bookingOutcome.id}`)}>
                                    Xem chi tiết lịch hẹn
                                </button>
                            </div>
                        )}
                        {bookingOutcome?.status === 'unknown' && (
                            <div className="alert alert-warning" role="alert" style={{ maxWidth: '700px', margin: '0 auto 16px' }}>
                                <p className="mb-2"><strong>{UNKNOWN_OUTCOME_MESSAGE}</strong></p>
                                <p className="mb-2">
                                    Hãy kiểm tra lịch hẹn theo ngày, bác sĩ/dịch vụ và giờ đã chọn trước khi đặt lại. Giờ hiển thị
                                    còn trống, hoặc không thấy lịch ở một trang danh sách, chưa chứng minh yêu cầu chưa được lưu.
                                    Trang Hồ sơ hiện chỉ hiển thị lịch của hồ sơ bệnh nhân gắn với tài khoản; lịch đặt cho
                                    người thân chưa tra cứu được tại đó — vui lòng liên hệ phòng khám nếu cần.
                                </p>
                                <button type="button" className="btn btn-outline-primary btn-sm me-2" onClick={() => navigate('/profile')}>
                                    Xem lịch hẹn của tôi
                                </button>
                                <button type="button" className="btn btn-outline-secondary btn-sm" onClick={resetUnknownOutcome}>
                                    Tôi đã kiểm tra, đặt lịch lại
                                </button>
                            </div>
                        )}
                        <form className="appointment-form" style={{ padding: '30px', maxWidth: '700px', margin: '0 auto' }}>
                            {/* Chọn bệnh nhân */}
                            <div className="form-section">
                                <div className="form-group">
                                    <label htmlFor="appointment-patient">Chọn bệnh nhân <span className="required">*</span></label>
                                    <div style={{ display: 'flex', gap: '10px', alignItems: 'flex-start' }}>
                                        <select
                                            id="appointment-patient"
                                            className="form-control"
                                            value={selectedPatient?.id || ''}
                                            onChange={(e) => {
                                                const patient = patients.find(p => p.id === parseInt(e.target.value));
                                                setSelectedPatient(patient);
                                                closeConfirm();
                                                if (bookingBranch) {
                                                    // Xung đột lịch riêng của bệnh nhân không có trong GET giờ (bác sĩ/dịch vụ): chọn lại giờ
                                                    setSelectedTime('');
                                                }
                                            }}
                                            required
                                            disabled={selectionLocked}
                                            style={{ flex: 1 }}
                                        >
                                            <option value="">-- Chọn bệnh nhân --</option>
                                            {patients.map((patient) => {
                                                const blocked = bookingBranch && patient.verified !== true;
                                                return (
                                                    <option key={patient.id} value={patient.id} disabled={blocked}>
                                                        {patient.fullName} - {patient.code}{blocked ? ' (chưa xác thực)' : ''}
                                                    </option>
                                                );
                                            })}
                                        </select>
                                        <button
                                            type="button"
                                            className="btn btn-primary"
                                            onClick={() => setShowAddMemberModal(true)}
                                            disabled={selectionLocked}
                                            style={{
                                                padding: '8px 16px',
                                                whiteSpace: 'nowrap',
                                                display: 'flex',
                                                alignItems: 'center',
                                                gap: '6px',
                                                backgroundColor: '#f58220',
                                                border: 'none',
                                                borderRadius: '6px',
                                                color: 'white',
                                                fontSize: '14px',
                                                fontWeight: '500',
                                                cursor: 'pointer',
                                                transition: 'all 0.3s ease',
                                                height: '38px'
                                            }}
                                            onMouseEnter={(e) => e.target.style.backgroundColor = '#d96d10'}
                                            onMouseLeave={(e) => e.target.style.backgroundColor = '#f58220'}
                                        >
                                            <i className="bi bi-person-plus-fill"></i>
                                            Thêm thành viên
                                        </button>
                                    </div>
                                    {bookingBranch && selectedPatient && selectedPatient.verified !== true && (
                                        <small className="text-danger" role="alert">
                                            {UNVERIFIED_MESSAGE}
                                        </small>
                                    )}
                                </div>
                            </div>

                            {/* Thông tin bệnh nhân - Hiển thị luôn */}
                            <div className="form-section" style={{ marginTop: '20px' }}>

                                <div className="row">
                                    <div className="col-md-6">
                                        <div className="form-group">
                                            <label>Họ và tên</label>
                                            <input
                                                type="text"
                                                className="form-control"
                                                placeholder="Họ & tên"
                                                value={selectedPatient?.fullName || ''}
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
                                                placeholder="Ngày sinh"
                                                value={selectedPatient?.birth ? formatYmd(String(selectedPatient.birth).slice(0, 10), { withWeekday: false }) : ''}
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
                                                placeholder="Giới tính"
                                                value={selectedPatient?.gender === 'NAM' ? 'Nam' : selectedPatient?.gender === 'NU' ? 'Nữ' : ''}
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
                                                placeholder="Email"
                                                value={selectedPatient?.email || ''}
                                                readOnly
                                            />
                                        </div>
                                    </div>
                                </div>
                            </div>

                            {/* Chọn loại khám - Hiển thị luôn */}
                            <div className="form-section">
                                <div className="form-group">
                                    <label htmlFor="appointment-type">Chọn loại khám <span className="required">*</span></label>
                                    <select
                                        id="appointment-type"
                                        className="form-control"
                                        value={appointmentType}
                                        onChange={(e) => {
                                            const newType = e.target.value;
                                            // Gói khám có trang riêng (chọn gói, xem nội dung từng gói)
                                            if (newType === 'DICH_VU') {
                                                navigate('/goi-kham');
                                                return;
                                            }
                                            setAppointmentType(newType);
                                            // Người dùng đổi loại khám: luôn bỏ khoa/bác sĩ đã chọn (auto-select chỉ lúc khởi tạo)
                                            setSelectedDoctor(null);
                                            setSelectedDepartment(null);
                                            setDoctors([]);
                                            setDoctorDay(IDLE_DAY);
                                            setSelectedService(null);
                                            setServices([]);
                                            resetServiceDay();
                                            // Đổi loại khám: giờ cũ không còn giá trị; ngày giữ nguyên như trước
                                            setSelectedTime('');
                                            closeConfirm();
                                            slotGuard.invalidate();
                                            doctorsGuard.invalidate();
                                            servicesGuard.invalidate();
                                        }}
                                        required
                                        disabled={selectionLocked}
                                    >
                                        <option value="">-- Chọn loại khám --</option>
                                        {APPOINTMENT_TYPES.filter((type) => type.value !== 'DICH_VU' || isD8PkgEnabled()).map((type) => (
                                            <option key={type.value} value={type.value}>
                                                {type.label}
                                            </option>
                                        ))}
                                    </select>
                                </div>

                                {/* Chọn chuyên khoa (only for CHUYEN_KHOA) */}
                                {isDoctorBranch && (
                                    <div className="form-group">
                                        <label htmlFor="appointment-department">Chọn chuyên khoa <span className="required">*</span></label>
                                        <select
                                            id="appointment-department"
                                            className="form-control"
                                            value={selectedDepartment?.id || ''}
                                            onChange={(e) => {
                                                const dept = departments.find(d => d.id === parseInt(e.target.value));
                                                setSelectedDepartment(dept);
                                                // Người dùng đổi khoa: luôn bỏ bác sĩ, giờ và lịch đã tải (kể cả khi quay lại
                                                // khoa của thẻ bác sĩ ban đầu); auto-select từ thẻ chỉ áp dụng lúc khởi tạo.
                                                setSelectedDoctor(null);
                                                setDoctors([]); // Reset doctors list to reload
                                                setSelectedTime('');
                                                closeConfirm();
                                                doctorsGuard.invalidate();
                                                slotGuard.invalidate();
                                                setDoctorDay(IDLE_DAY);
                                            }}
                                            required
                                            disabled={selectionLocked}
                                        >
                                            <option value="">-- Chọn chuyên khoa --</option>
                                            {departments.map((dept) => (
                                                <option key={dept.id} value={dept.id}>
                                                    {dept.name}
                                                </option>
                                            ))}
                                        </select>
                                    </div>
                                )}

                                {/* Chọn bác sĩ hoặc dịch vụ - Hiển thị luôn */}
                                <div className="form-group">
                                    <label htmlFor="appointment-target">
                                        {isDoctorBranch ? 'Chọn bác sĩ' :
                                            appointmentType === 'XET_NGHIEM' ? 'Chọn xét nghiệm' :
                                                appointmentType === 'DICH_VU' ? 'Chọn gói khám' :
                                                    appointmentType === SPECIALTY_TYPE ? 'Chọn dịch vụ khám' :
                                                        'Chọn dịch vụ'}
                                        <span className="required">*</span>
                                    </label>
                                    {isDoctorBranch ? (
                                        <select
                                            id="appointment-target"
                                            className="form-control"
                                            value={selectedDoctor?.id || ''}
                                            onChange={(e) => {
                                                const value = e.target.value;
                                                setSelectedTime('');
                                                closeConfirm();

                                                // Nếu chọn "-- Chọn bác sĩ --" (value = "")
                                                if (!value) {
                                                    setSelectedDoctor(null);
                                                    slotGuard.invalidate();
                                                    return;
                                                }

                                                const doctor = doctors.find(d => d.id === parseInt(value));
                                                setSelectedDoctor(doctor || null);
                                            }}
                                            required
                                            disabled={selectionLocked || !appointmentType || (isDoctorBranch && !selectedDepartment) || doctorsLoading}
                                        >
                                            <option value="">{doctorsLoading ? '-- Đang tải bác sĩ --' : '-- Chọn bác sĩ --'}</option>
                                            {doctors.map((doctor) => (
                                                <option
                                                    key={doctor.id}
                                                    value={doctor.id}
                                                >
                                                    {doctor.fullName} - {doctor.position}
                                                </option>
                                            ))}
                                        </select>
                                    ) : (
                                        <select
                                            id="appointment-target"
                                            className="form-control"
                                            value={selectedService?.id || ''}
                                            onChange={(e) => {
                                                const service = services.find(s => s.id === parseInt(e.target.value));
                                                // Đổi dịch vụ: bỏ giờ, snapshot và giờ/request của dịch vụ cũ ngay
                                                setSelectedService(service || null);
                                                setSelectedTime('');
                                                closeConfirm();
                                                resetServiceDay();
                                            }}
                                            required
                                            disabled={selectionLocked || !appointmentType || isDoctorBranch}
                                        >
                                            <option value="">
                                                {appointmentType === 'XET_NGHIEM' ? '-- Chọn xét nghiệm --' :
                                                    appointmentType === 'DICH_VU' ? '-- Chọn gói khám --' :
                                                        appointmentType === SPECIALTY_TYPE ? '-- Chọn dịch vụ khám --' :
                                                            '-- Chọn dịch vụ --'}
                                            </option>
                                            {services.map((service) => {
                                                const where = appointmentType === SPECIALTY_TYPE && service.departmentName ? ` — ${service.departmentName}` : '';
                                                return (
                                                    <option key={service.id} value={service.id}>
                                                        {service.name}{where}
                                                    </option>
                                                );
                                            })}
                                        </select>
                                    )}
                                    {ONLINE_SERVICE_TYPES.includes(appointmentType) && !catalogLoading && services.length === 0 && (
                                        <small className="form-text text-muted" data-testid="specialty-empty">
                                            {appointmentType === LAB_TYPE
                                                ? 'Hiện chưa có xét nghiệm nhận đặt lịch trực tuyến. Vui lòng liên hệ phòng khám hoặc đặt khám với bác sĩ.'
                                                : 'Hiện chưa có dịch vụ khám nhận đặt lịch trực tuyến. Bạn có thể chọn Khám chuyên khoa để đặt lịch với bác sĩ.'}
                                        </small>
                                    )}
                                    {appointmentType === SPECIALTY_TYPE && (
                                        <small className="form-text text-muted d-block" data-testid="specialty-note">
                                            Bạn không cần chọn bác sĩ; bác sĩ trong khoa sẽ khám khi bạn đến. Thanh toán tại quầy tiếp nhận.
                                        </small>
                                    )}
                                    {appointmentType === LAB_TYPE && (
                                        <small className="form-text text-muted d-block" data-testid="lab-note">
                                            Với xét nghiệm đường huyết, vui lòng nhịn ăn ít nhất 8 giờ trước khi đến (vẫn được uống nước lọc). Thanh toán tại quầy tiếp nhận.
                                        </small>
                                    )}
                                    {feeText !== null && (
                                        <small className="text-muted" data-testid="doctor-fee-estimate">
                                            Phí khám: {feeText}
                                        </small>
                                    )}
                                    {isServiceBranch && priceText !== null && (
                                        <small className="text-muted d-block" data-testid="service-price-estimate">
                                            Giá: {priceText}
                                        </small>
                                    )}
                                </div>
                            </div>

                            {/* Chọn ngày và giờ khám - Hiển thị luôn */}
                            <div className="form-section">
                                <div className="row">
                                    <div className="col-md-6">
                                        <div className="form-group">
                                            <label htmlFor="appointment-date">Ngày khám</label>
                                            <input
                                                id="appointment-date"
                                                type="text"
                                                className="form-control"
                                                placeholder="-- Chọn ngày khám --"
                                                value={selectedDate ? formatYmd(selectedDate) : ''}
                                                readOnly
                                                disabled={selectionLocked}
                                                style={{ cursor: 'pointer' }}
                                                onClick={openDatePicker}
                                            />
                                        </div>
                                    </div>

                                    <div className="col-md-6">
                                        <div className="form-group">
                                            <label htmlFor="appointment-time">{isServiceBranch ? 'Giờ hẹn' : 'Giờ khám'}</label>
                                            <input
                                                id="appointment-time"
                                                type="text"
                                                className="form-control"
                                                placeholder={isServiceBranch ? '-- Chọn giờ hẹn --' : '-- Chọn giờ khám --'}
                                                value={displayTimeLabel(selectedTime)}
                                                readOnly
                                                disabled={selectionLocked}
                                                style={{ cursor: 'pointer' }}
                                                onClick={openTimePicker}
                                            />
                                            {slotStatus && (
                                                <small className={slotFailed ? 'text-danger' : 'text-muted'} role="status" data-testid="doctor-slot-status">
                                                    {slotStatus}{' '}
                                                    {slotFailed && (
                                                        <button type="button" className="btn btn-link btn-sm p-0 align-baseline" onClick={reloadDoctorSlots} disabled={selectionLocked}>
                                                            Tải lại
                                                        </button>
                                                    )}
                                                </small>
                                            )}
                                            {serviceStatus && (
                                                <small className={serviceFailed ? 'text-danger' : 'text-muted'} role="status" data-testid="service-slot-status">
                                                    {serviceStatus}{' '}
                                                    {serviceFailed && (
                                                        <button type="button" className="btn btn-link btn-sm p-0 align-baseline" onClick={reloadServiceSlots} disabled={selectionLocked}>
                                                            Tải lại
                                                        </button>
                                                    )}
                                                </small>
                                            )}
                                        </div>
                                    </div>
                                </div>
                            </div>

                            {/* Nhập vấn đề sức khỏe - Hiển thị luôn */}
                            <div className="form-section">
                                <div className="form-group">
                                    <label htmlFor="appointment-symptoms">Nhập vấn đề sức khỏe cần khám</label>
                                    <textarea
                                        id="appointment-symptoms"
                                        className="form-control"
                                        rows="5"
                                        placeholder="Nhập tình trạng sức khỏe của bạn"
                                        value={symptoms}
                                        onChange={(e) => {
                                            setSymptoms(e.target.value);
                                            closeConfirm();
                                        }}
                                        disabled={selectionLocked}
                                        style={{ resize: 'vertical', minHeight: '120px' }}
                                    ></textarea>
                                </div>
                            </div>

                            {/* Submit button */}
                            <div className="form-actions" style={{ marginTop: '30px' }}>
                                <button
                                    type="button"
                                    className="btn btn-primary btn-lg w-100"
                                    onClick={handleSubmit}
                                    disabled={catalogLoading || selectionLocked}
                                    style={{
                                        backgroundColor: '#f58220',
                                        border: 'none',
                                        padding: '14px',
                                        fontSize: '15px',
                                        fontWeight: '600',
                                        textTransform: 'capitalize',
                                        borderRadius: '4px',
                                        cursor: (catalogLoading || selectionLocked) ? 'not-allowed' : 'pointer',
                                        opacity: (catalogLoading || selectionLocked) ? 0.6 : 1
                                    }}
                                >
                                    {submitting ? 'Đang xử lý...' : 'Đặt Lịch'}
                                </button>
                            </div>
                        </form>
                    </div>
                </div>

                {/* Popup đặt lịch thành công (lớp phủ tối trên trang Đặt lịch) */}
                {showSuccessDialog && bookingOutcome?.status === 'created' && (
                    <AppointmentSuccessDialog
                        appointment={bookingOutcome.appointment}
                        onClose={() => setShowSuccessDialog(false)}
                        onNavigate={(path) => navigate(path)}
                        fallbackFocusRef={pageTopRef}
                    />
                )}

                {/* Confirmation Modal */}
                {showConfirmModal && (
                    <div className="modal-overlay" onClick={() => !submitting && closeConfirm()}>
                        <div className="modal-content" role="dialog" aria-label="Xác nhận đặt lịch" onClick={(e) => e.stopPropagation()}>
                            <div className="modal-header">
                                <h3>Xác nhận đặt lịch</h3>
                                <button className="btn-close" onClick={closeConfirm} disabled={submitting}>
                                    <i className="bi bi-x-lg"></i>
                                </button>
                            </div>
                            <div className="modal-body">
                                {isDoctorBranch && confirmSnapshot ? (
                                    <div className="confirm-info">
                                        <div className="confirm-item">
                                            <strong>Bệnh nhân:</strong>
                                            <span>{confirmSnapshot.patientName}</span>
                                        </div>
                                        <div className="confirm-item">
                                            <strong>Loại khám:</strong>
                                            <span>{APPOINTMENT_TYPES.find(t => t.value === 'CHUYEN_KHOA')?.label}</span>
                                        </div>
                                        <div className="confirm-item">
                                            <strong>Bác sĩ:</strong>
                                            <span>{confirmSnapshot.doctorName}</span>
                                        </div>
                                        <div className="confirm-item">
                                            <strong>Ngày khám:</strong>
                                            <span>{formatYmd(confirmSnapshot.date)}</span>
                                        </div>
                                        <div className="confirm-item">
                                            <strong>Giờ khám:</strong>
                                            <span>{slotLabel(confirmSnapshot.time)}</span>
                                        </div>
                                        <div className="confirm-item">
                                            <strong>Phí khám dự kiến:</strong>
                                            <span>{formatFee(confirmSnapshot.fee) ?? 'Sẽ xác nhận khi đặt lịch'}</span>
                                        </div>
                                        {confirmSnapshot.symptoms && (
                                            <div className="confirm-item">
                                                <strong>Triệu chứng:</strong>
                                                <span>{confirmSnapshot.symptoms}</span>
                                            </div>
                                        )}
                                    </div>
                                ) : confirmSnapshot && confirmSnapshot.branch === 'service' ? (
                                    <div className="confirm-info">
                                        <div className="confirm-item">
                                            <strong>Bệnh nhân:</strong>
                                            <span>{confirmSnapshot.patientName}</span>
                                        </div>
                                        <div className="confirm-item">
                                            <strong>Loại khám:</strong>
                                            <span>{APPOINTMENT_TYPES.find(t => t.value === confirmSnapshot.serviceType)?.label}</span>
                                        </div>
                                        <div className="confirm-item">
                                            <strong>Dịch vụ:</strong>
                                            <span>{confirmSnapshot.serviceName}</span>
                                        </div>
                                        <div className="confirm-item">
                                            <strong>Ngày:</strong>
                                            <span>{formatYmd(confirmSnapshot.date)}</span>
                                        </div>
                                        <div className="confirm-item">
                                            <strong>Giờ hẹn:</strong>
                                            <span>{arrivalDisplay(confirmSnapshot.time)}</span>
                                        </div>
                                        <div className="confirm-item">
                                            <strong>Giá:</strong>
                                            <span>{formatFee(confirmSnapshot.price) ?? 'Sẽ xác nhận khi đặt lịch'}</span>
                                        </div>
                                        {confirmSnapshot.symptoms && (
                                            <div className="confirm-item">
                                                <strong>Triệu chứng:</strong>
                                                <span>{confirmSnapshot.symptoms}</span>
                                            </div>
                                        )}
                                        <p className="text-muted small mb-0" data-testid="service-confirm-note">
                                            Vui lòng đến quầy tiếp nhận đúng giờ hẹn. Thanh toán tại quầy khi tiếp nhận.
                                        </p>
                                    </div>
                                ) : null}
                            </div>
                            <div className="modal-footer">
                                <button
                                    className="btn btn-secondary"
                                    onClick={closeConfirm}
                                    disabled={submitting}
                                >
                                    Hủy
                                </button>
                                <button
                                    className="btn btn-primary"
                                    onClick={handleConfirmAppointment}
                                    disabled={submitting || bookingOutcome !== null}
                                >
                                    {submitting ? 'Đang xử lý...' : 'Xác nhận'}
                                </button>
                            </div>
                        </div>
                    </div>
                )}

                {/* Time Picker Modal */}
                <TimePickerModal
                    isOpen={showTimePickerModal}
                    onClose={() => setShowTimePickerModal(false)}
                    onSelectTime={handleSelectTime}
                    selectedTime={selectedTime}
                    groups={isDoctorBranch
                        ? (dayReady ? doctorDay.groups : EMPTY_GROUPS)
                        : (serviceDayReady ? serviceDay.groups : EMPTY_GROUPS)}
                    emptyText={isDoctorBranch
                        ? (slotStatus || 'Không còn giờ trống.')
                        : (serviceStatus || 'Không còn giờ tiếp nhận trống.')}
                    title={isServiceBranch ? 'Chọn giờ hẹn' : undefined}
                    hint={isServiceBranch ? SERVICE_TIME_HINT : undefined}
                />

                {/* Date Picker Modal */}
                <DatePickerModal
                    isOpen={showDatePickerModal}
                    onClose={() => setShowDatePickerModal(false)}
                    onSelectDate={(date) => {
                        if (date !== selectedDate) {
                            closeConfirm();
                            if (bookingBranch) {
                                setSelectedTime('');
                            }
                            if (isServiceBranch) {
                                resetServiceDay();
                            }
                        }
                        setSelectedDate(date);
                    }}
                    selectedDate={selectedDate}
                    minDate={dateWindow.min}
                    maxDate={dateWindow.max}
                    today={dateWindow.today}
                />

                {/* Add Family Member Modal */}
                <AddFamilyMemberModal
                    isOpen={showAddMemberModal}
                    onClose={() => setShowAddMemberModal(false)}
                    onSuccess={handleAddMemberSuccess}
                />
            </div>
        </section>
    );
};

export default AppointmentForm;

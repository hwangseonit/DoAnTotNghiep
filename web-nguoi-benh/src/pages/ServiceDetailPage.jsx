import { useState, useEffect } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import appointmentService from '../services/appointmentService';
import Header from '../components/Header';
import Footer from '../components/Footer';
import { PageBanner } from '../components/ui';
import departmentImg from '../assets/images/departments-1.jpg';
import { servicePhotoOf } from '../components/servicePhotos';
import { isD8PkgEnabled } from '../d8pkg/featureFlag';
import { NO_ROOM_TEXT, buildServiceSections, packageComponents, packageSteps, serviceAction, serviceKind } from './serviceDetailContent';

const ServiceDetailPage = () => {
    const { id } = useParams();
    const navigate = useNavigate();
    const [result, setResult] = useState(null);

    useEffect(() => {
        let active = true;
        appointmentService.getServiceDetail(id)
            .then((response) => {
                if (active) setResult({ id, data: response?.data ?? null });
            })
            .catch(() => {
                if (active) setResult({ id, data: null });
            });
        return () => { active = false; };
    }, [id]);

    const loading = result?.id !== id;
    const service = loading ? null : result.data;
    const components = service?.type === 'DICH_VU'
        ? packageComponents(service)
        : (Array.isArray(service?.subPlans) ? service.subPlans.filter((item) => item?.name?.trim()) : []);
    const roomLabel = (name, number) => [name, number && !name?.includes(number) ? number : null].filter(Boolean).join(' - ');
    // Gói không có phòng cấp gói (API trả trống, vd. gói dùng chung phòng với dịch vụ khác): lấy phòng của bước Khám trong quy trình.
    const examStep = service?.type === 'DICH_VU' ? packageSteps(service).filter((step) => step.type === 'KHAM').pop() : null;
    const room = roomLabel(service?.roomName, service?.roomNumber) || (examStep ? roomLabel(examStep.roomName, examStep.roomNumber) : '');

    const formatCurrency = (amount) => {
        if (!Number.isFinite(amount) || amount < 0) return 'Chưa có thông tin giá';
        return new Intl.NumberFormat('vi-VN').format(amount) + ' đ';
    };

    const getServiceTypeLabel = (type) => {
        const typeMap = {
            'DICH_VU': 'Dịch vụ khám',
            'XET_NGHIEM': 'Xét nghiệm',
            'CHUYEN_KHOA': 'Chuyên khoa',
        };
        return typeMap[type] || type;
    };

    // CATALOG-STAFF-BOOKING: nhãn/đích nút và nội dung theo loại + mã dịch vụ từ API (serviceDetailContent)
    const kind = serviceKind(service);
    const isSpecialist = kind === 'specialist';
    // Có phiên bản gói là gói (dù dùng khung nội dung nào); còn lại, dịch vụ khám lẻ không phải gói
    const isPackage = service?.type === 'DICH_VU' && (service?.versionId != null || (kind !== 'counterExam' && kind !== 'consult'));
    // Gói đặt trực tuyến (có phiên bản gói) có nút sang trang Gói Khám; gói chưa đặt trực tuyến chỉ giới thiệu
    const showAction = !isPackage || (service?.versionId != null && service?.salesOpen !== false && isD8PkgEnabled());
    const action = service ? serviceAction(service) : null;
    const handleBookAppointment = () => {
        if (action?.target) navigate(action.target.path, action.target.state ? { state: action.target.state } : undefined);
    };

    if (loading) {
        return (
            <>
                <Header />
                <div className="container py-5" style={{ minHeight: 'calc(60vh * var(--vh-fix))' }}>
                    <div className="text-center py-5">
                        <div className="spinner-border text-primary" role="status" style={{ width: '3rem', height: '3rem' }}>
                            <span className="visually-hidden">Đang tải...</span>
                        </div>
                        <p className="mt-3 text-muted fs-5">Đang tải thông tin dịch vụ...</p>
                    </div>
                </div>
                <Footer />
            </>
        );
    }

    if (!service) {
        return (
            <>
                <Header />
                <div className="container py-5" style={{ minHeight: 'calc(60vh * var(--vh-fix))' }}>
                    <div className="alert alert-danger text-center" role="alert">
                        <i className="fas fa-exclamation-circle me-2 fs-3"></i>
                        <p className="mb-3">Không tải được thông tin dịch vụ.</p>
                        <button
                            className="btn btn-primary"
                            onClick={() => navigate('/services')}
                        >
                            <i className="fas fa-arrow-left me-2"></i>
                            Quay lại danh sách dịch vụ
                        </button>
                    </div>
                </div>
                <Footer />
            </>
        );
    }

    return (
        <div className="index-page">
            <Header />
            <main className="main">
                <section className="service-detail-section section">
                    {/* Page Banner with Breadcrumb */}
                    <PageBanner
                        breadcrumbs={[
                            { label: 'Trang chủ', link: '/' },
                            { label: 'Dịch vụ y tế', link: '/services' },
                            { label: 'Chi tiết' }
                        ]}
                        title={service.name}
                    />

                    <div className="container" style={{ maxWidth: '1500px' }}>
                        <div className="row gy-4">
                            {/* Left Column - Image and Quick Info */}
                            <div className="col-lg-4">
                                <div className="card mb-4" style={{ boxShadow: '0 4px 15px rgba(0, 0, 0, 0.08)', borderRadius: '12px', overflow: 'hidden' }}>
                                    <div style={{ overflow: 'hidden', height: '300px', border: 'none' }}>
                                        <img
                                            src={servicePhotoOf(service.code) || departmentImg}
                                            className="card-img-top"
                                            alt={service.name}
                                            style={{
                                                height: '100%',
                                                width: '100%',
                                                objectFit: 'cover',
                                                transition: 'transform 0.3s ease',
                                                cursor: 'pointer'
                                            }}
                                            onMouseEnter={(e) => e.target.style.transform = 'scale(1.1)'}
                                            onMouseLeave={(e) => e.target.style.transform = 'scale(1)'}
                                        />
                                    </div>
                                    <div className="card-body">


                                    </div>
                                </div>

                                {/* Quick Info Card */}
                                <div className="card" style={{ boxShadow: '0 4px 15px rgba(0, 0, 0, 0.08)', borderRadius: '12px', overflow: 'hidden', border: 'none' }}>
                                    <div className="card-body">
                                        <h5 className="card-title mb-3"
                                            style={{ fontWeight: '600' }}>
                                            <i className="fas fa-info-circle text-primary me-2"></i>
                                            Thông tin dịch vụ
                                        </h5>
                                        <ul className="list-unstyled mb-0">
                                            <li className="mb-2">
                                                <i className="fas fa-tag text-muted me-2"></i>
                                                <strong>Mã dịch vụ:</strong> {service.code}
                                            </li>
                                            <li className="mb-2">
                                                <i className="fas fa-money-bill-wave text-muted me-2"></i>
                                                <strong>Giá:</strong> {isSpecialist ? 'Theo bác sĩ được chọn' : formatCurrency(service.price)}
                                            </li>
                                            <li className="mb-2">
                                                <i className="fas fa-clipboard-list text-muted me-2"></i>
                                                <strong>Loại:</strong> {getServiceTypeLabel(service.type)}
                                            </li>
                                            <li className="mb-2">
                                                <i className="fas fa-location-dot text-muted me-2" aria-hidden="true"></i>
                                                <strong>{isPackage ? 'Phòng của gói:' : 'Phòng:'}</strong> {room || NO_ROOM_TEXT}
                                            </li>
                                        </ul>
                                        {/* Gói khám chỉ được giới thiệu ở đây; việc chọn gói, hồ sơ và suất đặt lịch nằm ở mục "Gói Khám" */}
                                        {showAction && (
                                            <button
                                                className="btn btn-primary w-100 btn-lg"
                                                onClick={handleBookAppointment}
                                                disabled={!action.target}
                                            >
                                                <i className="fas fa-calendar-check me-2"></i>
                                                {action.label}
                                            </button>
                                        )}
                                    </div>
                                </div>
                            </div>

                            {/* Right Column - Detailed Information */}
                            <div className="col-lg-8">
                                {/* Service Description */}
                                <div className="card mb-4" style={{ boxShadow: '0 4px 15px rgba(0, 0, 0, 0.08)', borderRadius: '12px', overflow: 'hidden', border: 'none' }}>
                                    <div className="card-body p-4">
                                        <h4 className="card-title mb-3"
                                            style={{ fontWeight: '600' }}>
                                            <i className="fas fa-file-medical text-primary me-2"></i>
                                            Mô tả dịch vụ
                                        </h4>
                                        <div className="service-description" style={{ lineHeight: '2' }}>
                                            {buildServiceSections({ service, room, components, formatCurrency, d8Online: isD8PkgEnabled() }).map((section) => (
                                                <section key={section.title} aria-label={section.title}>
                                                    <h5>{section.title}</h5>
                                                    {section.body}
                                                </section>
                                            ))}
                                        </div>
                                    </div>
                                </div>
                            </div>
                        </div>

                    </div>
                </section>
            </main>
            <Footer />
            <a
                href="#"
                className="scroll-top d-flex align-items-center justify-content-center active"
                onClick={(e) => {
                    e.preventDefault();
                    window.scrollTo({ top: 0, behavior: 'smooth' });
                }}
            >
                <i className="bi bi-arrow-up-short"></i>
            </a>
        </div>
    );
};

export default ServiceDetailPage;

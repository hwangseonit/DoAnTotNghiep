import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import Header from '../components/Header';
import Footer from '../components/Footer';
import { PageBanner } from '../components/ui';
import TimePickerModal from '../components/Appointment/TimePickerModal';
import DatePickerModal from '../components/Appointment/DatePickerModal';
import { addDays, formatYmd, todayInClinic } from '../components/Appointment/doctorBooking';
import appointmentService from '../services/appointmentService';
import apiRequest from '../services/api';
import { PREPARATION_NOTE, describePackage, explainError, money } from './packageContent';
import './packages.css';

/** Bệnh nhân đặt từ ngày mai đến 8 ngày tới, tính theo lịch phòng khám (máy chủ vẫn là bên quyết định cuối cùng). */
const bookableWindow = (today = todayInClinic()) => ({ today, min: addDays(today, 1), max: addDays(today, 8) });
const dayLabel = (ymd) => formatYmd(ymd);
const SHIFT_RANGE = { SANG: '07:00 - 12:00', CHIEU: '13:00 - 17:00' };
const unwrap = (res) => (Array.isArray(res) ? res : res?.data ?? []);
/** Khoảng giá của bộ lọc (đồng/gói). */
const PRICE_RANGES = {
    under400: { label: 'Dưới 400.000 đ', test: (p) => p < 400000 },
    '400-700': { label: '400.000 - 700.000 đ', test: (p) => p >= 400000 && p <= 700000 },
    over700: { label: 'Trên 700.000 đ', test: (p) => p > 700000 },
};
const stripAccents = (s) => String(s ?? '').normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/đ/g, 'd').replace(/Đ/g, 'D').toLowerCase();
const isLoggedIn = () => Boolean(localStorage.getItem('accessToken'));
/** ID gói được chọn sẵn từ chatbot (?goi=ID); không hợp lệ → null. Chỉ ID, KHÔNG nhận giá/giờ/trạng thái từ bên ngoài. */
const wantedPackageId = (params) => {
    const raw = params.get('goi');
    return raw && /^\d+$/.test(raw) ? Number(raw) : null;
};

/** Gói Khám: chọn gói, hồ sơ người khám, ngày và giờ bằng luồng đặt dịch vụ hiện có. Giờ khả dụng và chống trùng do máy chủ quyết định. */
export default function PackageBookingPage() {
    const [searchParams] = useSearchParams();
    const wantedId = wantedPackageId(searchParams);
    const preselectDone = useRef(false);
    const [preselectNote, setPreselectNote] = useState(null);
    const [packages, setPackages] = useState(null);
    const [loadError, setLoadError] = useState(null);
    const [selectedId, setSelectedId] = useState(null);
    const [patients, setPatients] = useState([]);
    const [patientId, setPatientId] = useState('');
    const win = useMemo(() => bookableWindow(), []);
    const [date, setDate] = useState(win.min);
    const [showDatePicker, setShowDatePicker] = useState(false);
    const [showTimePicker, setShowTimePicker] = useState(false);
    const [times, setTimes] = useState(null);
    const [timeError, setTimeError] = useState(null);
    const [time, setTime] = useState('');
    const [symptoms, setSymptoms] = useState('');
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState(null);
    const [booked, setBooked] = useState(null);
    const [keyword, setKeyword] = useState('');
    const [category, setCategory] = useState('');
    const [priceRange, setPriceRange] = useState('');

    useEffect(() => {
        let alive = true;
        apiRequest('/packages', 'GET')
            .then((res) => alive && setPackages(unwrap(res)))
            .catch((err) => {
                if (!alive) return;
                setPackages([]);
                setLoadError(explainError(err));
            });
        return () => {
            alive = false;
        };
    }, []);

    useEffect(() => {
        if (!isLoggedIn()) return undefined;
        let alive = true;
        appointmentService
            .getPatients()
            .then((res) => {
                if (!alive) return;
                const list = unwrap(res).map((p) => ({ id: p.id, name: p.fullName ?? `Hồ sơ #${p.id}` }));
                setPatients(list);
                setPatientId((cur) => cur || String(list[0]?.id ?? ''));
            })
            .catch(() => alive && setPatients([]));
        return () => {
            alive = false;
        };
    }, []);

    const selected = (packages ?? []).find((p) => p.id === selectedId) ?? null;

    // Chọn sẵn gói được chatbot chuyển sang (?goi=ID) SAU KHI danh sách gói vừa tải xong từ backend: trạng thái bán và giá
    // lấy từ danh sách đó, giờ trống lấy từ service-availability ở effect bên dưới (theo gói và ngày đang chọn).
    useEffect(() => {
        if (preselectDone.current || wantedId === null || packages === null) return;
        preselectDone.current = true;
        const found = packages.find((p) => p.id === wantedId);
        if (!found) {
            setPreselectNote({ kind: 'missing', text: 'Gói bạn chọn trong trò chuyện không còn trong danh sách gói khám. Vui lòng chọn gói khác bên dưới.' });
            return;
        }
        setPreselectNote({ kind: 'found', text: found.salesOpen
            ? 'Đã chọn sẵn gói bạn vừa xem trong trò chuyện. Giá và giờ trống bên dưới được tải lại từ hệ thống; bạn kiểm tra lại trước khi đặt.'
            : 'Gói bạn vừa xem trong trò chuyện hiện đang tạm ngừng nhận đặt lịch.' });
        setSelectedId(found.id);
        setTimeout(() => document.getElementById('pk-detail')?.scrollIntoView?.({ behavior: 'smooth', block: 'start' }), 50);
    }, [packages, wantedId]);

    useEffect(() => {
        if (!selected || !selected.salesOpen) return undefined;
        let alive = true;
        setTimes(null);
        setTimeError(null);
        setTime('');
        appointmentService
            .getServiceAvailability(selected.id, date)
            .then((res) => {
                if (!alive) return;
                const groups = res?.data?.groups ?? [];
                setTimes(groups.flatMap((g) => g.availableTimes ?? []).map((t) => t.slice(0, 5)));
            })
            .catch((err) => {
                if (!alive) return;
                setTimes([]);
                setTimeError(explainError(err));
            });
        return () => {
            alive = false;
        };
    }, [selected, date]);

    const choose = (pkg) => {
        setError(null);
        setBooked(null);
        setSelectedId(pkg.id);
        setTimeout(() => document.getElementById('pk-detail')?.scrollIntoView?.({ behavior: 'smooth', block: 'start' }), 50);
    };

    const submit = async () => {
        if (!selected || !time || !patientId) return;
        setBusy(true);
        setError(null);
        try {
            const res = await appointmentService.createAppointment({
                patientId: Number(patientId),
                healthPlanId: selected.id,
                date,
                time: `${time}:00`,
                symptoms: symptoms || undefined,
            });
            setBooked({ ...(res?.data ?? {}), packageName: selected.name, date, time, price: selected.price });
            setTime('');
            // làm mới giờ khả dụng: giờ vừa đặt có thể đã hết chỗ
            const refreshed = await appointmentService.getServiceAvailability(selected.id, date).catch(() => null);
            if (refreshed) setTimes((refreshed.data?.groups ?? []).flatMap((g) => g.availableTimes ?? []).map((t) => t.slice(0, 5)));
        } catch (err) {
            setError(explainError(err));
        } finally {
            setBusy(false);
        }
    };

    const categories = useMemo(
        () => [...new Set((packages ?? []).map((p) => describePackage(p).category))],
        [packages],
    );
    const shown = useMemo(() => {
        const q = stripAccents(keyword.trim());
        return (packages ?? []).filter((p) => {
            const d = describePackage(p);
            if (category && d.category !== category) return false;
            if (priceRange && !PRICE_RANGES[priceRange].test(Number(p.price))) return false;
            return !q || stripAccents(`${p.name} ${d.category} ${d.tagline}`).includes(q);
        });
    }, [packages, keyword, category, priceRange]);
    const filtering = Boolean(keyword || category || priceRange);
    const resetFilters = () => {
        setKeyword('');
        setCategory('');
        setPriceRange('');
    };

    const timeGroups = useMemo(() => {
        const list = times ?? [];
        const group = (key, label, keep) => ({ key, label, rangeLabel: SHIFT_RANGE[key], slots: list.filter(keep).map((t) => ({ value: t, label: t })) });
        return [group('SANG', 'Buổi sáng', (t) => t < '12:00'), group('CHIEU', 'Buổi chiều', (t) => t >= '12:00')].filter((g) => g.slots.length);
    }, [times]);
    const openOn = (setter) => ({
        onClick: () => setter(true),
        onKeyDown: (e) => {
            if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                setter(true);
            }
        },
    });
    const timeStatus = times === null ? 'Đang tải giờ khả dụng…' : timeError ? null : !times.length ? 'Ngày này đã hết chỗ. Vui lòng chọn ngày khác.' : null;

    const detail = selected ? describePackage(selected) : null;
    const loggedIn = isLoggedIn();

    return (
        <div className="index-page">
            <Header />
            <main className="main">
                <section id="goi-kham" className="services section has-page-banner pk-packages">
                    <PageBanner breadcrumbs={[{ label: 'Trang chủ', link: '/' }, { label: 'Gói Khám', link: '/goi-kham' }]} title="Gói Khám" />
                    <div className="container mb-4" style={{ maxWidth: '1500px' }} data-testid="pk-filters">
                        <div className="card-body">
                            <div className="row g-3">
                                <div className="col-md-4">
                                    <label className="form-label fw-bold" htmlFor="pk-search">
                                        <i className="fas fa-search me-2"></i>
                                        Tìm kiếm gói khám
                                    </label>
                                    <input id="pk-search" type="text" className="form-control" placeholder="Nhập tên gói khám..." value={keyword} onChange={(e) => setKeyword(e.target.value)} />
                                </div>
                                <div className="col-md-3">
                                    <label className="form-label fw-bold" htmlFor="pk-category">
                                        <i className="fas fa-filter me-2"></i>
                                        Loại gói
                                    </label>
                                    <select id="pk-category" className="form-select" value={category} onChange={(e) => setCategory(e.target.value)}>
                                        <option value="">Tất cả loại gói</option>
                                        {categories.map((c) => (
                                            <option key={c} value={c}>{c}</option>
                                        ))}
                                    </select>
                                </div>
                                <div className="col-md-3">
                                    <label className="form-label fw-bold" htmlFor="pk-price">
                                        <i className="fas fa-dollar-sign me-2"></i>
                                        Khoảng giá
                                    </label>
                                    <select id="pk-price" className="form-select" value={priceRange} onChange={(e) => setPriceRange(e.target.value)}>
                                        <option value="">Tất cả mức giá</option>
                                        {Object.entries(PRICE_RANGES).map(([key, r]) => (
                                            <option key={key} value={key}>{r.label}</option>
                                        ))}
                                    </select>
                                </div>
                                <div className="col-md-2 d-flex align-items-end">
                                    <button type="button" className="btn btn-outline-secondary w-100" onClick={resetFilters}>
                                        <i className="fas fa-redo me-1"></i>
                                        Đặt lại
                                    </button>
                                </div>
                            </div>
                            {filtering ? (
                                <div className="mt-3">
                                    <small className="text-muted">
                                        <i className="fas fa-info-circle me-1"></i>
                                        Tìm thấy <strong>{shown.length}</strong> gói khám
                                    </small>
                                </div>
                            ) : null}
                        </div>
                    </div>

                    <div className="container" style={{ maxWidth: '1500px' }} data-testid="pk-booking">
                        {preselectNote ? (
                            <div className={`pk-alert ${preselectNote.kind === 'missing' ? 'is-error' : 'is-info'}`} role="status" data-testid="pk-preselect-note">{preselectNote.text}</div>
                        ) : null}
                        {packages === null ? <p className="pk-muted text-center" style={{ color: '#fff' }}>Đang tải danh sách gói khám…</p> : null}
                        {loadError ? <div className="pk-alert is-error" role="alert">{loadError}</div> : null}
                        {packages && !packages.length && !loadError ? (
                            <div className="pk-alert is-info">Hiện chưa có gói khám nào. Vui lòng quay lại sau hoặc liên hệ phòng khám.</div>
                        ) : null}
                        {packages && packages.length && !shown.length ? (
                            <div className="pk-alert is-info" data-testid="pk-nomatch">Không tìm thấy gói khám phù hợp với tiêu chí tìm kiếm.</div>
                        ) : null}
                        <div className="row gy-4">
                            {shown.map((pkg) => {
                                const d = describePackage(pkg);
                                return (
                                    <div className="col-lg-4 col-md-6" key={pkg.id}>
                                        <article
                                            className={`service-card-modern pk-card ${pkg.id === selectedId ? 'is-selected' : ''}`}
                                            data-package-id={pkg.id}
                                            onClick={() => choose(pkg)}
                                        >
                                            <div className="service-card-image">
                                                {d.photo ? (
                                                    <img src={d.photo} alt={pkg.name} loading="lazy" />
                                                ) : (
                                                    <div className="service-card-icon-wrapper">
                                                        <div className="service-card-icon"><i className="fas fa-notes-medical" /></div>
                                                    </div>
                                                )}
                                                <span className={`pk-flag ${pkg.salesOpen ? '' : 'is-closed'}`}>{pkg.salesOpen ? 'Đang nhận đặt lịch' : 'Tạm ngừng nhận đặt lịch'}</span>
                                            </div>
                                            <div className="service-card-body">
                                                <div className="pk-card-cat">{d.category}</div>
                                                <h4 className="service-card-title">{pkg.name}</h4>
                                                <p className="pk-card-tag">{d.tagline}</p>
                                                <div className="pk-card-meta">
                                                    {d.labs.length ? `${d.labs.length} xét nghiệm` : 'Không có xét nghiệm'} · {(pkg.steps ?? []).length} bước
                                                </div>
                                                <div className="pk-card-price">
                                                    <small>Giá gói</small>
                                                    <strong>{money(pkg.price)}</strong>
                                                </div>
                                                <div className="pk-card-actions">
                                                    <button type="button" className="pk-btn" disabled={!pkg.salesOpen} onClick={(e) => { e.stopPropagation(); choose(pkg); }}>
                                                        {pkg.salesOpen ? 'Đặt lịch' : 'Chưa nhận đặt lịch'}
                                                    </button>
                                                    <button type="button" className="pk-btn-icon" aria-label={`Xem chi tiết ${pkg.name}`} onClick={(e) => { e.stopPropagation(); choose(pkg); }}>
                                                        <i className="fas fa-info" />
                                                    </button>
                                                </div>
                                            </div>
                                        </article>
                                    </div>
                                );
                            })}
                        </div>

                                {selected && detail ? (
                                    <div className="pk-detail" id="pk-detail" data-testid="pk-detail">
                                        <div className="pk-detail-head">
                                            {detail.photo ? <img className="pk-detail-photo" src={detail.photo} alt="" /> : null}
                                            <div className="pk-detail-title">
                                                <span className="pk-detail-cat">{detail.category}</span>
                                                <h3>{selected.name}</h3>
                                                <p className="pk-detail-tag">{detail.tagline}</p>
                                            </div>
                                            <div className="pk-detail-price">
                                                <small>Giá gói</small>
                                                <strong>{money(selected.price)}</strong>
                                            </div>
                                            <button type="button" className="pk-detail-close" aria-label="Đóng chi tiết gói" onClick={() => setSelectedId(null)}>
                                                <i className="fas fa-times" />
                                            </button>
                                        </div>

                                        <div className="row g-4">
                                            <div className="col-lg-7">
                                                <section className="pk-sec">
                                                    <h5><i className="fas fa-user-doctor" /> Lượt khám</h5>
                                                    <p>{detail.visit}</p>
                                                    {detail.suitable ? <p className="pk-muted">Phù hợp: {detail.suitable}</p> : null}
                                                </section>
                                                <section className="pk-sec">
                                                    <h5><i className="fas fa-vials" /> Xét nghiệm thành phần</h5>
                                                    {detail.labs.length ? (
                                                        <ul className="pk-checks">
                                                            {detail.labs.map((l) => (
                                                                <li key={l.name}>
                                                                    {l.name}
                                                                    {l.room ? ` (phòng ${l.room})` : ''}
                                                                </li>
                                                            ))}
                                                        </ul>
                                                    ) : (
                                                        <p>Gói không gồm xét nghiệm.</p>
                                                    )}
                                                </section>
                                                <section className="pk-sec">
                                                    <h5><i className="fas fa-route" /> Quy trình trong ngày khám</h5>
                                                    <ol className="pk-steps">
                                                        {detail.process.map((st) => (
                                                            <li key={st.order}>
                                                                <span className="pk-step-no">{st.order}</span>
                                                                <span className="pk-step-text">
                                                                    {st.name}
                                                                    {st.room ? ` — phòng ${st.room}` : ''}
                                                                </span>
                                                            </li>
                                                        ))}
                                                    </ol>
                                                    <p>{detail.reception}</p>
                                                </section>
                                                <section className="pk-sec">
                                                    <h5><i className="fas fa-receipt" /> Cách tính phí</h5>
                                                    <p>{detail.fee}</p>
                                                </section>
                                                <div className="pk-note"><i className="fas fa-circle-info" /> {PREPARATION_NOTE}</div>
                                            </div>

                                            <div className="col-lg-5" data-testid="pk-form">
                                                <div className="pk-book">
                                                    <h4 className="pk-book-title"><i className="far fa-calendar-check" /> Đặt lịch</h4>
                                                    {!selected.salesOpen ? (
                                                        <div className="pk-alert is-info">Gói này đang tạm ngừng nhận đặt lịch. Vui lòng chọn gói khác hoặc liên hệ phòng khám.</div>
                                                    ) : !loggedIn ? (
                                                        <div className="pk-alert is-info" data-testid="pk-login">
                                                            Bạn cần <Link to="/login">đăng nhập</Link> để đặt lịch gói khám.
                                                        </div>
                                                    ) : (
                                                        <>
                                                            <div className="pk-field">
                                                                <label className="pk-label" htmlFor="pk-patient">Người khám</label>
                                                                <select id="pk-patient" className="form-select" value={patientId} onChange={(e) => setPatientId(e.target.value)}>
                                                                    {patients.map((pt) => (
                                                                        <option key={pt.id} value={pt.id}>{pt.name}</option>
                                                                    ))}
                                                                </select>
                                                                {!patients.length ? (
                                                                    <p className="pk-muted mt-1">Chưa có hồ sơ người khám. Vui lòng cập nhật hồ sơ ở trang <Link to="/profile">Hồ sơ</Link> rồi quay lại.</p>
                                                                ) : null}
                                                            </div>
                                                            <div className="pk-field">
                                                                <label className="pk-label" htmlFor="pk-date">Ngày khám</label>
                                                                <div className="pk-input-icon">
                                                                    <input id="pk-date" type="text" className="form-control" placeholder="-- Chọn ngày khám --" value={dayLabel(date)} readOnly {...openOn(setShowDatePicker)} />
                                                                    <i className="far fa-calendar" aria-hidden="true" />
                                                                </div>
                                                            </div>
                                                            <div className="pk-field">
                                                                <label className="pk-label" htmlFor="pk-time">Giờ đến</label>
                                                                <div className="pk-input-icon">
                                                                    <input
                                                                        id="pk-time"
                                                                        type="text"
                                                                        className="form-control"
                                                                        placeholder={times === null ? 'Đang tải giờ khả dụng…' : '-- Chọn giờ đến --'}
                                                                        value={time}
                                                                        readOnly
                                                                        disabled={times === null}
                                                                        {...openOn(setShowTimePicker)}
                                                                    />
                                                                    <i className="far fa-clock" aria-hidden="true" />
                                                                </div>
                                                                {timeError ? <div className="pk-alert is-error" role="alert">{timeError}</div> : null}
                                                                {timeStatus && times !== null ? <span className="pk-muted" data-testid="pk-no-times">{timeStatus}</span> : null}
                                                            </div>
                                                            <div className="pk-field">
                                                                <label className="pk-label" htmlFor="pk-symptoms">Triệu chứng hoặc ghi chú</label>
                                                                <textarea id="pk-symptoms" className="form-control" rows={2} value={symptoms} onChange={(e) => setSymptoms(e.target.value)} />
                                                            </div>
                                                            {time ? (
                                                                <div className="pk-summary" data-testid="pk-summary">
                                                                    <i className="fas fa-circle-check" />
                                                                    <span>{dayLabel(date)} lúc <strong>{time}</strong> · {money(selected.price)}</span>
                                                                </div>
                                                            ) : null}
                                                            <button type="button" className="pk-btn pk-btn-block" disabled={busy || !time || !patientId} onClick={submit}>
                                                                {busy ? 'Đang đặt lịch…' : 'Xác nhận đặt lịch'}
                                                            </button>
                                                            <p className="pk-muted mt-2">Thanh toán tiền mặt tại quầy tiếp nhận khi đến khám.</p>
                                                        </>
                                                    )}
                                                    {error ? <div className="pk-alert is-error" role="alert" data-testid="pk-error">{error}</div> : null}
                                                    {booked ? (
                                                        <div className="pk-alert is-ok" data-testid="pk-booked">
                                                            Đặt lịch thành công: {booked.packageName}, {dayLabel(booked.date)} lúc {booked.time}. Hãy đến quầy tiếp nhận đúng ngày hẹn.{' '}
                                                            <Link to="/goi-kham/lich-cua-toi">Xem lịch gói của tôi</Link>
                                                        </div>
                                                    ) : null}
                                                </div>
                                            </div>
                                        </div>
                                    </div>
                                ) : null}
                    </div>
                </section>
            </main>
            <TimePickerModal
                isOpen={showTimePicker}
                onClose={() => setShowTimePicker(false)}
                onSelectTime={setTime}
                selectedTime={time}
                groups={timeGroups}
                emptyText={timeError || 'Ngày này đã hết chỗ. Vui lòng chọn ngày khác.'}
                title="Chọn giờ đến"
                hint="Giờ đến quầy tiếp nhận. Bạn thanh toán tại quầy khi đến khám."
            />
            <DatePickerModal
                isOpen={showDatePicker}
                onClose={() => setShowDatePicker(false)}
                onSelectDate={setDate}
                selectedDate={date}
                minDate={win.min}
                maxDate={win.max}
                today={win.today}
            />
            <Footer />
        </div>
    );
}

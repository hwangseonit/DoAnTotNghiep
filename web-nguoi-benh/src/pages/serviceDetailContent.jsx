// CATALOG-STAFF-BOOKING: nội dung khung "Mô tả dịch vụ" theo từng mã. Giá, phòng, thành phần, mô tả tổng quan lấy từ API
// (tham số service/room/components); không ghi cứng dữ liệu danh mục, không nêu yêu cầu nhịn ăn, thời gian trả kết quả
// hay cam kết y khoa.
import { PACKAGE_ONLINE_CLOSED } from '../components/Appointment/serviceBooking';
import {
    CBC_CODE,
    COUNTER_EXAM_CODE,
    COUNTER_PACKAGE_CODES,
    CREATININ_CODE,
    GLUCOSE_CODE,
    KSK_PACKAGE_CODE,
    LEGACY_PACKAGE_CODE,
    NUTRITION_CONSULT_CODE,
} from './serviceDetailConfig';

export const NO_ROOM_TEXT = 'Chưa có thông tin phòng';

/** Loại khung nội dung của một dịch vụ (theo loại + mã từ API). */
export const serviceKind = (service) => {
    if (!service) return 'unknown';
    const { type, code } = service;
    if (type === 'XET_NGHIEM') {
        if (code === CBC_CODE) return 'cbc';
        if (code === GLUCOSE_CODE) return 'glucose';
        if (code === CREATININ_CODE) return 'creatinin';
        return 'lab';
    }
    if (type === 'CHUYEN_KHOA') return 'specialist';
    if (type === 'DICH_VU') {
        if (code === COUNTER_EXAM_CODE) return 'counterExam';
        if (code === LEGACY_PACKAGE_CODE) return 'legacyPackage';
        if (code === KSK_PACKAGE_CODE) return 'kskPackage';
        if (code === NUTRITION_CONSULT_CODE) return 'consult';
        // Dịch vụ khám lẻ (không thành phần, không phiên bản gói) dùng khung nội dung dịch vụ khám
        const hasParts = Array.isArray(service.subPlans) && service.subPlans.length > 0;
        if (service.versionId == null && !hasParts) return 'consult';
        return 'package';
    }
    return 'other';
};

/** Nút trên cột trái: nhãn, đích (null = khóa). Xét nghiệm và dịch vụ khám mở sẵn đúng mục ở trang Đặt lịch; gói khám sang trang Gói Khám. */
export const serviceAction = (service) => {
    const kind = serviceKind(service);
    const book = (label) => ({ label, target: { path: '/dat-lich', state: { selectedService: service } } });
    if (service?.type === 'DICH_VU' && service.versionId != null) { // gói: kể cả mã có khung nội dung riêng
        return { label: 'Xem và đặt gói khám', target: { path: '/goi-kham' } };
    }
    switch (kind) {
        case 'cbc':
        case 'glucose':
        case 'creatinin':
        case 'lab':
            return book('Đặt lịch xét nghiệm');
        case 'counterExam':
        case 'consult':
            return book('Đặt lịch khám');
        case 'specialist':
            return { label: 'Đặt lịch với bác sĩ', target: { path: '/doctors' } };
        case 'legacyPackage':
            return { label: 'Ngừng cung cấp', target: null };
        default:
            if (service?.type === 'DICH_VU' && COUNTER_PACKAGE_CODES.includes(service.code)) {
                return { label: 'Đăng ký tại quầy lễ tân', target: null };
            }
            return { label: PACKAGE_ONLINE_CLOSED, target: null };
    }
};

const recordLookup = (withResult = true) => (
    <ol>
        <li>Vào Tài khoản → Hồ sơ khám bệnh, mở đúng phiếu khám.</li>
        <li>Mục &ldquo;Dịch vụ y tế&rdquo; của phiếu hiện các khoản phí và trạng thái thanh toán.</li>
        {withResult && <li>Khi xét nghiệm đã hoàn thành, chọn &ldquo;Xem kết quả&rdquo; để xem chỉ số, đơn vị và khoảng tham chiếu.</li>}
    </ol>
);

const labSections = ({ service, room, price, includes, overview }) => [
    {
        title: 'Tổng quan',
        body: (
            <>
                <p>{service.description || 'Chưa có mô tả từ danh mục.'}</p>
                {overview && <p>{overview}</p>}
                <p>Bạn có thể đặt lịch xét nghiệm trực tuyến, hoặc làm xét nghiệm theo chỉ định của bác sĩ khi khám.</p>
            </>
        ),
    },
    { title: 'Dịch vụ bao gồm những gì', body: includes },
    {
        title: 'Cách tính phí',
        body: (
            <ul>
                <li>Đặt lịch xét nghiệm: {price}, thanh toán tại quầy khi tiếp nhận.</li>
                <li>Khi bác sĩ chỉ định trong lượt khám: {price}, tính riêng với phí khám.</li>
                <li>Khi xét nghiệm nằm trong gói khám: đã gồm trong giá gói, không thu thêm.</li>
            </ul>
        ),
    },
    { title: 'Nơi thực hiện', body: <p>{room || NO_ROOM_TEXT}</p> },
    {
        title: 'Các bước sử dụng',
        body: (
            <ol>
                <li>Chọn &ldquo;Đặt lịch xét nghiệm&rdquo;, chọn ngày và giờ hẹn.</li>
                <li>Đến quầy tiếp nhận đúng giờ hẹn và thanh toán tại quầy.</li>
                <li>Thực hiện xét nghiệm tại phòng ghi ở mục Nơi thực hiện; kết quả có trong hồ sơ khám bệnh của bạn.</li>
            </ol>
        ),
    },
    { title: 'Cách xem kết quả và hóa đơn', body: recordLookup() },
];

const componentList = (components, { prefix } = {}) => (
    <ul>
        {components.map((item, index) => (
            <li key={`${item.id}-${index}`}>
                {item.name}{item.roomName ? ` — ${prefix || ''}${item.roomName}` : ''}
            </li>
        ))}
    </ul>
);

/** Các bước của gói từ API (GET /services/optional/{id} → steps), theo thứ tự; rỗng nếu dịch vụ không phải gói đặt trực tuyến. */
export const packageSteps = (service) => (
    Array.isArray(service?.steps)
        ? [...service.steps].filter((step) => step?.name?.trim()).sort((a, b) => (a.order ?? 0) - (b.order ?? 0))
        : []
);

/** Thành phần gói: subPlans của API; nếu trống thì các bước xét nghiệm trong quy trình của gói (cũng từ API). */
export const packageComponents = (service) => {
    const subPlans = Array.isArray(service?.subPlans) ? service.subPlans.filter((item) => item?.name?.trim()) : [];
    if (subPlans.length > 0) return subPlans;
    return packageSteps(service)
        .filter((step) => step.type === 'XET_NGHIEM')
        .map((step) => ({ id: step.id, name: step.name, roomName: step.roomName }));
};

const stepRoom = (step) => [step.roomName, step.roomNumber && !step.roomName?.includes(step.roomNumber) ? step.roomNumber : null]
    .filter(Boolean).join(' - ');

/** Mục "Quy trình khám của gói": tên bước, bắt buộc hay không, phòng, thời điểm và thời lượng dự kiến, tất cả từ API. */
const processSection = (steps) => ({
    title: 'Quy trình khám của gói',
    body: (
        <ol>
            {steps.map((step) => {
                const room = stepRoom(step);
                const timing = [
                    Number.isFinite(step.offsetMinutes) && step.offsetMinutes > 0 ? `sau giờ đến khoảng ${step.offsetMinutes} phút` : null,
                    Number.isFinite(step.durationMinutes) && step.durationMinutes > 0 ? `thực hiện khoảng ${step.durationMinutes} phút` : null,
                ].filter(Boolean).join(', ');
                return (
                    <li key={`${step.id}-${step.order}`}>
                        {step.name}{step.required === false ? ' (không bắt buộc)' : ''}
                        {room ? ` — ${room}` : ''}{timing ? ` — ${timing}` : ''}
                    </li>
                );
            })}
        </ol>
    ),
});

/**
 * Ghi chú đặt lịch của gói (chỉ văn bản, không có nút): khi tính năng Gói Khám bật và gói đặt trực tuyến được
 * (API trả versionId) thì chỉ dẫn sang mục "Gói Khám"; ngược lại giữ nội dung cũ.
 */
const onlineNote = ({ service, d8Online }) => {
    if (!d8Online || service?.versionId == null) return null;
    return service.salesOpen === false
        ? 'Gói đang tạm ngừng nhận đặt lịch trực tuyến.'
        : 'Bấm “Xem và đặt gói khám” (hoặc mục “Gói Khám” trên thanh menu) để chọn gói, người khám, ngày và giờ hẹn.';
};

/** Danh sách mục {title, body} cho khung "Mô tả dịch vụ". */
export const buildServiceSections = ({ service, room, components, formatCurrency, d8Online = false }) => {
    const sections = buildBaseSections({ service, room, components, formatCurrency, d8Online });
    const steps = packageSteps(service);
    if (service?.type !== 'DICH_VU' || steps.length === 0) return sections;
    // Gói có quy trình từ API: thêm mục quy trình trước mục cuối (tra cứu/hướng dẫn); chỉ đi kèm khi API có steps.
    const extra = processSection(steps);
    const at = Math.max(sections.length - 1, 1);
    return [...sections.slice(0, at), extra, ...sections.slice(at)];
};

const buildBaseSections = ({ service, room, components, formatCurrency, d8Online }) => {
    const kind = serviceKind(service);
    const note = onlineNote({ service, d8Online });
    const price = formatCurrency(service.price);

    if (kind === 'cbc') {
        return labSections({
            service, room, price,
            overview: 'Xét nghiệm cung cấp thông tin về các tế bào máu để bác sĩ đánh giá cùng triệu chứng và kết quả khám.',
            includes: (
                <>
                    <p>Năm chỉ số công thức máu:</p>
                    <ul>
                        <li><strong>RBC:</strong> Số lượng hồng cầu.</li>
                        <li><strong>WBC:</strong> Số lượng bạch cầu.</li>
                        <li><strong>PLT:</strong> Số lượng tiểu cầu.</li>
                        <li><strong>Hb:</strong> Lượng huyết sắc tố.</li>
                        <li><strong>Hct:</strong> Tỷ lệ thể tích hồng cầu trong máu.</li>
                    </ul>
                    <p>Đơn vị và khoảng tham chiếu của từng chỉ số hiển thị trên phiếu kết quả.</p>
                </>
            ),
        });
    }
    if (kind === 'glucose') {
        return labSections({
            service, room, price,
            overview: 'Xét nghiệm đo nồng độ glucose (đường) trong máu. Bác sĩ sử dụng kết quả cùng thông tin khám để đánh giá.',
            includes: <p>Một chỉ số glucose máu. Đơn vị và khoảng tham chiếu hiển thị trên phiếu kết quả.</p>,
        });
    }
    if (kind === 'creatinin') {
        return labSections({
            service, room, price,
            overview: 'Xét nghiệm định lượng creatinin trong máu. Bác sĩ sử dụng kết quả cùng thông tin khám để đánh giá.',
            includes: <p>Một chỉ số creatinin máu. Đơn vị và khoảng tham chiếu hiển thị trên phiếu kết quả.</p>,
        });
    }
    if (kind === 'lab') {
        return labSections({
            service, room, price,
            includes: components.length > 0
                ? componentList(components)
                : <p>Chưa có danh sách chỉ số hoặc thành phần trong danh mục.</p>,
        });
    }

    if (kind === 'counterExam') {
        return [
            {
                title: 'Tổng quan',
                body: (
                    <>
                        <p>{service.description || 'Chưa có mô tả từ danh mục.'}</p>
                        <p>Bạn không cần chọn bác sĩ trước: bác sĩ trong khoa sẽ khám khi bạn đến.</p>
                    </>
                ),
            },
            {
                title: 'Dịch vụ bao gồm những gì',
                body: (
                    <ul>
                        <li>Một lượt khám với bác sĩ của khoa.</li>
                        <li>Xét nghiệm (nếu bác sĩ chỉ định) tính phí riêng.</li>
                    </ul>
                ),
            },
            {
                title: 'Cách tính phí',
                body: (
                    <ul>
                        <li>Giá dịch vụ: {price}, thanh toán tại quầy khi tiếp nhận.</li>
                    </ul>
                ),
            },
            { title: 'Nơi thực hiện', body: <p>{room || NO_ROOM_TEXT}</p> },
            {
                title: 'Các bước sử dụng',
                body: (
                    <>
                        <ol>
                            <li>Chọn &ldquo;Đặt lịch khám&rdquo;, chọn ngày và giờ hẹn.</li>
                            <li>Đến quầy tiếp nhận đúng giờ hẹn và thanh toán tại quầy.</li>
                            <li>Khám tại phòng được hướng dẫn.</li>
                        </ol>
                    </>
                ),
            },
            { title: 'Cách xem kết quả và hóa đơn', body: recordLookup() },
        ];
    }

    if (kind === 'legacyPackage') {
        return [
            { title: 'Tổng quan', body: <p>{service.description || 'Gói khám chưa mở đăng ký.'}</p> },
            {
                title: 'Dịch vụ bao gồm những gì',
                body: components.length > 0 ? componentList(components) : <p>Chưa công bố thành phần gói.</p>,
            },
            {
                title: 'Cách tính phí',
                body: <p>Gói chưa mở đăng ký. Giá trong danh mục được giữ để đối chiếu các phiếu đã sử dụng gói này trước đây.</p>,
            },
            { title: 'Nơi thực hiện', body: <p>{room || NO_ROOM_TEXT}</p> },
            { title: 'Các bước sử dụng', body: <p>Gói chưa mở đăng ký.</p> },
            {
                title: 'Cách xem kết quả và hóa đơn',
                body: (
                    <>
                        <p>Phiếu khám đã dùng gói này trước đây vẫn được tra cứu như sau:</p>
                        {recordLookup()}
                    </>
                ),
            },
        ];
    }

    if (kind === 'kskPackage') {
        const accepted = COUNTER_PACKAGE_CODES.includes(service.code);
        return [
            {
                title: 'Tổng quan',
                body: (
                    <>
                        <p>{service.description || 'Chưa có mô tả từ danh mục.'}</p>
                        <p>Gói gồm một lượt khám và các xét nghiệm thành phần, thu một lần theo giá gói.</p>
                    </>
                ),
            },
            {
                title: 'Gói bao gồm',
                body: (
                    <>
                        <ul>
                            <li>Một lượt khám tại phòng của gói: {room || NO_ROOM_TEXT}.</li>
                        </ul>
                        {components.length > 0
                            ? (
                                <>
                                    <p>Các xét nghiệm trong gói và phòng thực hiện:</p>
                                    {componentList(components, { prefix: 'thực hiện tại ' })}
                                </>
                            )
                            : <p>Chưa có thành phần gói trong danh mục.</p>}
                        <p>Phòng của gói là nơi khám; mỗi xét nghiệm thực hiện tại phòng ghi bên cạnh xét nghiệm đó.</p>
                    </>
                ),
            },
            {
                title: 'Chi phí',
                body: (
                    <ul>
                        <li>Giá trọn gói: {price}, gồm lượt khám và các xét nghiệm trong gói.</li>
                        <li>Không thu thêm phí khám hay phí các xét nghiệm trong gói.</li>
                        <li>Xét nghiệm khác do bác sĩ chỉ định thêm (nếu có) tính phí riêng.</li>
                    </ul>
                ),
            },
            {
                title: 'Quy trình và tra cứu',
                body: (
                    <>
                        {note ? (
                            <p>{note}</p>
                        ) : accepted ? (
                            <p>
                                Đến quầy lễ tân để đăng ký gói khám. Nhân viên sẽ xác nhận thông tin,
                                hướng dẫn thanh toán và chỉ dẫn phòng thực hiện.
                            </p>
                        ) : (
                            <p><strong>{PACKAGE_ONLINE_CLOSED}.</strong> Hướng dẫn đăng ký sẽ được cập nhật khi gói sẵn sàng.</p>
                        )}
                        <p>Tra cứu sau khi sử dụng gói:</p>
                        {recordLookup()}
                    </>
                ),
            },
        ];
    }

    if (kind === 'consult') {
        // Dịch vụ khám lẻ: mọi thông tin lấy từ API; không ghi cứng giá, phòng hay cam kết y khoa
        return [
            { title: 'Tổng quan', body: <p>{service.description || 'Chưa có mô tả từ danh mục.'}</p> },
            ...(components.length > 0
                ? [{ title: 'Dịch vụ bao gồm những gì', body: componentList(components, { prefix: 'thực hiện tại ' }) }]
                : []),
            {
                title: 'Chi phí',
                body: (
                    <ul>
                        <li>Giá dịch vụ: {price}.</li>
                        <li>Thanh toán tại quầy; xét nghiệm hoặc dịch vụ khác do bác sĩ chỉ định thêm (nếu có) tính phí riêng.</li>
                    </ul>
                ),
            },
            { title: 'Nơi thực hiện', body: <p>{room || NO_ROOM_TEXT}</p> },
            {
                title: 'Cách đăng ký',
                body: (
                    <>
                        {note ? (
                            <p>{note}</p>
                        ) : service.versionId != null ? (
                            <p><strong>{PACKAGE_ONLINE_CLOSED}.</strong> Vui lòng liên hệ phòng khám hoặc đến quầy lễ tân để được hướng dẫn đăng ký.</p>
                        ) : (
                            <p>Chọn &ldquo;Đặt lịch khám&rdquo;, chọn ngày và giờ hẹn; bác sĩ trong khoa sẽ khám khi bạn đến. Thanh toán tại quầy tiếp nhận.</p>
                        )}
                        <p>Tra cứu sau khi sử dụng dịch vụ:</p>
                        {recordLookup(false)}
                    </>
                ),
            },
        ];
    }

    if (kind === 'specialist') {
        return [
            { title: 'Tổng quan', body: <p>{service.description || 'Chưa có mô tả từ danh mục.'}</p> },
            { title: 'Cách tính phí', body: <p>Phí khám theo bác sĩ được chọn.</p> },
            { title: 'Các bước sử dụng', body: <p>Chọn bác sĩ và giờ khám, sau đó đến tiếp nhận theo lịch hẹn.</p> },
        ];
    }

    // Gói/dịch vụ khác chưa có nội dung riêng: chỉ hiện dữ liệu từ API
    return [
        { title: 'Tổng quan', body: <p>{service.description || 'Chưa có mô tả từ danh mục.'}</p> },
        {
            title: 'Dịch vụ bao gồm những gì',
            body: components.length > 0
                ? componentList(components)
                : <p>{service.type === 'DICH_VU' ? 'Chưa có thành phần gói trong danh mục.' : 'Chưa có danh sách chỉ số hoặc thành phần trong danh mục.'}</p>,
        },
        { title: 'Các bước sử dụng', body: <p>{note ?? `${PACKAGE_ONLINE_CLOSED}. Liên hệ phòng khám để biết thêm thông tin.`}</p> },
    ];
};

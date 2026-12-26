import { useNavigate } from 'react-router-dom';
import { CONTACT_INFO, telHref } from '../config/contactInfo';
import './ZaloPage.css';

// Trang giới thiệu tài khoản Zalo của phòng khám (bố cục theo trang Zalo Official Account).
// Mã QR dưới đây chỉ là hình MINH HỌA tạo ngẫu nhiên cố định, chưa trỏ tới tài khoản Zalo thật.
const QR_SIZE = 33;

const buildQrModules = () => {
    const grid = Array.from({ length: QR_SIZE }, () => Array(QR_SIZE).fill(false));
    let seed = 20261109;
    const rand = () => {
        seed = (seed * 1664525 + 1013904223) % 4294967296;
        return seed / 4294967296;
    };
    for (let y = 0; y < QR_SIZE; y += 1) {
        for (let x = 0; x < QR_SIZE; x += 1) {
            grid[y][x] = rand() > 0.52;
        }
    }
    const finder = (ox, oy) => {
        for (let y = -1; y <= 7; y += 1) {
            for (let x = -1; x <= 7; x += 1) {
                const gx = ox + x;
                const gy = oy + y;
                if (gx < 0 || gy < 0 || gx >= QR_SIZE || gy >= QR_SIZE) continue;
                const edge = x === -1 || y === -1 || x === 7 || y === 7;
                const ring = x === 0 || y === 0 || x === 6 || y === 6;
                const core = x >= 2 && x <= 4 && y >= 2 && y <= 4;
                grid[gy][gx] = !edge && (ring || core);
            }
        }
    };
    finder(0, 0);
    finder(QR_SIZE - 7, 0);
    finder(0, QR_SIZE - 7);
    // Chừa ô trống ở giữa cho logo
    const mid = Math.floor(QR_SIZE / 2);
    for (let y = mid - 4; y <= mid + 4; y += 1) {
        for (let x = mid - 4; x <= mid + 4; x += 1) {
            grid[y][x] = false;
        }
    }
    return grid;
};

const QR_MODULES = buildQrModules();

const SampleQr = () => (
    <div className="zalo-qr-frame">
        <svg
            className="zalo-qr"
            viewBox={`0 0 ${QR_SIZE} ${QR_SIZE}`}
            shapeRendering="crispEdges"
            role="img"
            aria-label="Mã QR minh họa"
        >
            <rect width={QR_SIZE} height={QR_SIZE} fill="#ffffff" />
            {QR_MODULES.flatMap((row, y) =>
                row.map((dark, x) => (dark ? <rect key={`${x}-${y}`} x={x} y={y} width="1" height="1" fill="#000000" /> : null))
            )}
        </svg>
        <span className="zalo-qr-logo">Zalo</span>
    </div>
);

const ZaloPage = () => {
    const navigate = useNavigate();

    return (
        <div className="zalo-page">
            <header className="zalo-topbar">
                <button type="button" className="zalo-wordmark" onClick={() => navigate('/')} aria-label="Về trang chủ">
                    Zalo
                </button>
                <span className="zalo-lang">
                    Ngôn ngữ: <strong>Tiếng Việt</strong> <i className="bi bi-chevron-down"></i>
                </span>
            </header>

            <main className="zalo-main">
                <section className="zalo-card">
                    <div className="zalo-card-info">
                        <div className="zalo-profile">
                            <img className="zalo-avatar" src="/logo_only.png" alt="" />
                            <div>
                                <h1 className="zalo-name">
                                    Phòng Khám Đa Khoa Thông Minh <i className="bi bi-patch-check-fill zalo-verified" aria-label="Đã xác thực"></i>
                                </h1>
                                <p className="zalo-category">Y tế &amp; Dược phẩm</p>
                            </div>
                        </div>

                        <a className="zalo-message-btn" href={`https://zalo.me/${CONTACT_INFO.hotline}`} target="_blank" rel="noopener noreferrer">
                            <i className="bi bi-chat-dots"></i> Nhắn tin
                        </a>

                        <h2 className="zalo-section-title">Thông tin chi tiết</h2>
                        <ul className="zalo-details">
                            <li>
                                <i className="bi bi-geo-alt"></i>
                                <span>{CONTACT_INFO.address}</span>
                            </li>
                            <li>
                                <i className="bi bi-telephone"></i>
                                <a href={telHref(CONTACT_INFO.hotline)}>{CONTACT_INFO.hotline}</a>
                            </li>
                            <li>
                                <i className="bi bi-clock"></i>
                                <span className="zalo-open">Tiếp nhận đặt lịch khám trực tuyến</span>
                            </li>
                            <li>
                                <i className="bi bi-house-door"></i>
                                <a href="/">{window.location.origin}</a>
                            </li>
                        </ul>

                        <hr className="zalo-divider" />
                        <p className="zalo-description">
                            Phòng Khám Đa Khoa Thông Minh số hóa quy trình khám ngoại trú, giúp người bệnh đặt lịch theo bác sĩ,
                            theo dõi lịch hẹn, hồ sơ và kết quả khám thuận tiện hơn. Đội ngũ bác sĩ và nhân viên luôn sẵn sàng
                            hỗ trợ bạn qua Zalo.
                        </p>
                    </div>

                    <aside className="zalo-card-qr">
                        <SampleQr />
                        <p className="zalo-qr-caption">Mở Zalo, bấm quét QR để quét và xem trên điện thoại</p>
                    </aside>
                </section>
            </main>
        </div>
    );
};

export default ZaloPage;

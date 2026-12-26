// Khách hàng nói gì: tiêu đề căn giữa phía trên, các đánh giá chạy tự động từ phải sang trái và lặp vô tận.
// Nhấp chuột vào dải thì dừng; rời chuột khỏi dải (hoặc nhấp ra ngoài trên màn hình cảm ứng) thì chạy tiếp.
// Danh sách được render hai lần liên tiếp; CSS dịch cả dải 50% nên điểm nối không bị giật. Nội dung đánh giá là dữ liệu mẫu của dự án học tập.
import { useEffect, useRef, useState } from 'react';

const AVATAR_COLORS = ['#f58220', '#00a651', '#e8833a', '#8b5cf6', '#0e8096', '#d9467a'];

const testimonials = [
    {
        id: 1,
        name: 'Chị Tố Diệp',
        position: 'Nhân viên văn phòng',
        rating: 5,
        content: 'Mình ấn tượng vì chưa từng khám bệnh ở đâu có sự chuyên nghiệp như phòng khám đa khoa thông minh. Đội ngũ bác sĩ tận tâm, trang thiết bị hiện đại. Cảm ơn phòng khám!',
    },
    {
        id: 2,
        name: 'Cô Hoàng T. Nga',
        position: 'Nội trợ, hưu trí',
        rating: 5,
        content: 'Chất lượng khám tại phòng khám rất tốt, tôi theo dõi bệnh lý mạn tính và khám sức khỏe tổng quát định kỳ thường xuyên. Mọi quy trình đều rõ ràng, nhân viên nhiệt tình.',
    },
    {
        id: 3,
        name: 'Anh Long Nguyễn',
        position: 'Nhân viên lập trình',
        rating: 5,
        content: 'Dịch vụ đặt lịch online thật sự tiện lợi, giúp tôi và gia đình tiết kiệm thời gian. Đặt lịch nhanh chóng qua website, theo dõi lịch hẹn dễ dàng.',
    },
    {
        id: 4,
        name: 'Anh Phạm Quốc Bảo',
        position: 'Kỹ sư xây dựng',
        rating: 5,
        content: 'Đặt lịch khám theo bác sĩ trên website rất nhanh, đến nơi chỉ cần xác nhận là được khám, không phải xếp hàng lâu. Bác sĩ giải thích kỹ kết quả xét nghiệm nên tôi yên tâm hơn nhiều.',
    },
    {
        id: 5,
        name: 'Chị Lê Thị Mai Hương',
        position: 'Giáo viên tiểu học',
        rating: 5,
        content: 'Đưa con đi khám nhi ở đây tôi rất hài lòng. Bác sĩ nhẹ nhàng, không gian sạch sẽ, nhân viên thân thiện nên bé không còn sợ đi khám. Email nhắc lịch hẹn rất tiện.',
    },
    {
        id: 6,
        name: 'Bác Trần Văn Hùng',
        position: 'Hưu trí',
        rating: 5,
        content: 'Tôi khám tim mạch định kỳ ở đây hơn một năm nay. Hồ sơ bệnh án được lưu trên hệ thống, tra cứu kết quả và đơn thuốc ngay trên điện thoại rất thuận tiện cho người lớn tuổi.',
    },
    {
        id: 7,
        name: 'Chị Nguyễn Hải Yến',
        position: 'Kế toán',
        rating: 5,
        content: 'Gói khám sức khỏe tổng quát có quy trình rõ ràng, từng bước đều có nhân viên hướng dẫn. Có kết quả nhanh và được bác sĩ tư vấn chi tiết, đúng như mong đợi.',
    },
    {
        id: 8,
        name: 'Anh Đỗ Minh Khôi',
        position: 'Nhân viên kinh doanh',
        rating: 5,
        content: 'Lần đầu dùng đặt lịch online mà thao tác rất dễ. Khung giờ trống hiển thị rõ ràng, chọn đúng bác sĩ mình cần. Mình sẽ giới thiệu cho đồng nghiệp.',
    },
    {
        id: 9,
        name: 'Cô Vũ Thị Lan',
        position: 'Giáo viên về hưu',
        rating: 5,
        content: 'Lễ tân nhiệt tình, hỏi han chu đáo. Khoa nội tiết khám kỹ lưỡng, theo dõi đường huyết đều đặn, tôi thấy tình trạng sức khỏe ổn định hơn trước.',
    },
    {
        id: 10,
        name: 'Chị Phan Thu Trang',
        position: 'Nhà thiết kế',
        rating: 5,
        content: 'Mình khám răng hàm mặt ở đây, bác sĩ tư vấn rõ ràng về chi phí trước khi thực hiện, không phát sinh ngoài dự kiến. Rất đáng tin cậy.',
    },
    {
        id: 11,
        name: 'Anh Bùi Đức Anh',
        position: 'Tài xế công nghệ',
        rating: 5,
        content: 'Xét nghiệm máu có kết quả trong ngày và xem được trực tuyến. Quy trình gọn gàng, tiết kiệm thời gian cho người bận rộn như mình.',
    },
];

const initialOf = (name) => {
    const parts = name.trim().split(/\s+/);
    return parts[parts.length - 1].charAt(0).toUpperCase();
};

const ReviewCard = ({ review, hidden }) => (
    <article className="review-card" aria-hidden={hidden || undefined}>
        <div className="review-bubble">
            <div className="review-stars" aria-label={`${review.rating} trên 5 sao`}>
                {[...Array(review.rating)].map((_, index) => (
                    <i key={index} className="fas fa-star"></i>
                ))}
            </div>
            <p>{review.content}</p>
        </div>
        <div className="review-author">
            <span className="review-avatar" style={{ backgroundColor: AVATAR_COLORS[review.id % AVATAR_COLORS.length] }}>
                {initialOf(review.name)}
            </span>
            <div className="review-author-info">
                <strong>{review.name}</strong>
                <span>{review.position}</span>
            </div>
        </div>
    </article>
);

const Testimonials = () => {
    const [paused, setPaused] = useState(false);
    const marqueeRef = useRef(null);

    // Màn hình cảm ứng không có "rời chuột": đang dừng thì nhấp/chạm ra ngoài dải sẽ chạy tiếp
    useEffect(() => {
        if (!paused) return undefined;
        const onOutside = (event) => {
            if (marqueeRef.current && !marqueeRef.current.contains(event.target)) setPaused(false);
        };
        document.addEventListener('pointerdown', onOutside);
        return () => document.removeEventListener('pointerdown', onOutside);
    }, [paused]);

    return (
    <section id="testimonials" className="testimonials section">
        <div className="container">
            <div className="section-header">
                <h2>Khách hàng nói gì về <span style={{ color: '#f58220', textTransform: 'none' }}>Phòng Khám Đa Khoa Thông Minh</span></h2>
            </div>
        </div>

        <div
            ref={marqueeRef}
            className={`reviews-marquee${paused ? ' is-paused' : ''}`}
            onClick={() => setPaused(true)}
            onMouseLeave={() => setPaused(false)}
        >
            <div className="reviews-track">
                {testimonials.map((review) => (
                    <ReviewCard key={review.id} review={review} />
                ))}
                {testimonials.map((review) => (
                    <ReviewCard key={`copy-${review.id}`} review={review} hidden />
                ))}
            </div>
        </div>
    </section>
    );
};

export default Testimonials;

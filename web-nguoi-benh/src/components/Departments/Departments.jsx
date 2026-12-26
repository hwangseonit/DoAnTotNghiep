import './Departments.css';

// Hình minh họa hiện khi rê chuột: Microsoft Fluent Emoji 3D (MIT), tải về src/assets/images/departments/. Khóa = id khoa.
const hoverImages = import.meta.glob('../../assets/images/departments/*.png', { eager: true, query: '?url', import: 'default' });
const hoverImage = (name) => hoverImages[`../../assets/images/departments/${name}.png`];
const HOVER_IMAGES = {
    1: 'noi', 2: 'ung-buou', 3: 'san-phu-khoa', 4: 'chan-doan-hinh-anh', 5: 'xet-nghiem',
    6: 'ngoai', 7: 'tieu-hoa', 8: 'noi-tiet', 9: 'tim-mach', 10: 'nam-khoa',
    11: 'co-xuong-khop', 12: 'truyen-nhiem', 13: 'than-kinh', 14: 'nhi-khoa', 15: 'mat',
    16: 'tai-mui-hong', 17: 'da-lieu', 18: 'rang-ham-mat'
};

const Departments = () => {
    const departments = [
        {
            id: 1,
            name: 'Chuyên khoa Nội',
            icon: 'fas fa-lungs',
            link: '/chuyen-khoa/noi'
        },
        {
            id: 2,
            name: 'Ung bướu',
            icon: 'fas fa-virus',
            link: '/chuyen-khoa/ung-buou'
        },
        {
            id: 3,
            name: 'Chuyên Khoa Sản Phụ Khoa',
            icon: 'fas fa-baby',
            link: '/chuyen-khoa/san-phu-khoa'
        },
        {
            id: 4,
            name: 'Chẩn đoán hình ảnh',
            icon: 'fas fa-x-ray',
            link: '/chuyen-khoa/chan-doan-hinh-anh'
        },
        {
            id: 5,
            name: 'Trung tâm xét nghiệm',
            icon: 'fas fa-vial',
            link: '/chuyen-khoa/trung-tam-xet-nghiem',
            isExternal: false,
            isHighlight: true
        },
        {
            id: 6,
            name: 'Khoa ngoại',
            icon: 'dept-svg-icon dept-svg-surgery', // fa-scalpel chỉ có ở Font Awesome Pro → biểu tượng Healthicons (CC0)
            link: '/chuyen-khoa/ngoai'
        },
        {
            id: 7,
            name: 'Tiêu hóa',
            icon: 'dept-svg-icon dept-svg-stomach', // fa-stomach chỉ có ở Font Awesome Pro → biểu tượng Healthicons (CC0)
            link: '/chuyen-khoa/tieu-hoa'
        },
        {
            id: 8,
            name: 'Nội tiết',
            icon: 'fas fa-disease',
            link: '/chuyen-khoa/noi-tiet'
        },
        {
            id: 9,
            name: 'Tim mạch',
            icon: 'fas fa-heart-pulse',
            link: '/chuyen-khoa/tim-mach'
        },
        {
            id: 10,
            name: 'Nam khoa',
            icon: 'fas fa-male',
            link: '/chuyen-khoa/nam-khoa',
            isExternal: false,
            isHighlight: true
        },
        {
            id: 11,
            name: 'Chuyên khoa Cơ xương khớp',
            icon: 'fas fa-bone',
            link: '/chuyen-khoa/co-xuong-khop'
        },
        {
            id: 12,
            name: 'Truyền nhiễm',
            icon: 'fas fa-virus-covid',
            link: '/chuyen-khoa/truyen-nhiem'
        },
        {
            id: 13,
            name: 'Thần kinh',
            icon: 'fas fa-brain',
            link: '/chuyen-khoa/than-kinh'
        },
        {
            id: 14,
            name: 'Nhi khoa',
            icon: 'fas fa-child',
            link: '/chuyen-khoa/nhi-khoa'
        },
        {
            id: 15,
            name: 'Mắt',
            icon: 'fas fa-eye',
            link: '/chuyen-khoa/mat'
        },
        {
            id: 16,
            name: 'Tai mũi họng',
            icon: 'fas fa-ear-listen',
            link: '/chuyen-khoa/tai-mui-hong'
        },
        {
            id: 17,
            name: 'Da liễu',
            icon: 'fas fa-hand-dots',
            link: '/chuyen-khoa/da-lieu'
        },
        {
            id: 18,
            name: 'Răng hàm mặt',
            icon: 'fas fa-tooth',
            link: '/chuyen-khoa/rang-ham-mat'
        }
    ];

    const handleDepartmentClick = (department) => {
        if (department.isExternal) {
            window.open(department.link, '_blank');
        } else {
            // Handle internal navigation
            window.location.href = department.link;
        }
    };

    return (
        <section className="departments-section">
            <div className="container">
                <div className="section-header">
                    <h2>Các Chuyên Khoa Y Tế Tại <span style={{ color: '#f58220', textTransform: 'none' }}>Phòng Khám Đa Khoa Thông Minh</span></h2>
                </div>

                <div className="departments-grid">
                    {departments.map((department) => (
                        <div
                            key={department.id}
                            className={`department-item ${department.isHighlight ? 'highlight' : ''}`}
                            onClick={() => handleDepartmentClick(department)}
                        >
                            <div className="department-icon">
                                <i className={department.icon}></i>
                                <img className="department-hover-img" src={hoverImage(HOVER_IMAGES[department.id])} alt="" aria-hidden="true" loading="lazy" />
                            </div>
                            <h4 className="department-name">{department.name}</h4>
                            {department.isHighlight && (
                                <div className="department-arrow">
                                    <i className="fas fa-arrow-right"></i>
                                </div>
                            )}
                        </div>
                    ))}
                </div>
            </div>
        </section>
    );
};

export default Departments;

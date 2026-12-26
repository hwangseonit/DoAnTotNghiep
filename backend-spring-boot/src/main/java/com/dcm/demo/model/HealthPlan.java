package com.dcm.demo.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "dich_vu_kham")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class HealthPlan {
    /** Mã nghiệp vụ cố định của mục phí nội bộ "Phí khám bệnh" (khám theo bác sĩ). Không nhận diện theo ID. */
    public static final String EXAM_FEE_CODE = "KB001";

    /** Nhận diện mục phí khám nội bộ theo mã; an toàn với null, không phụ thuộc ID hay status. */
    public static boolean isExamFee(HealthPlan healthPlan) {
        return healthPlan != null && isExamFeeCode(healthPlan.getCode());
    }

    /** So mã không phân biệt hoa thường, khớp collation utf8mb4_0900_ai_ci của cột ma_dich_vu. */
    public static boolean isExamFeeCode(String code) {
        return code != null && EXAM_FEE_CODE.equalsIgnoreCase(code);
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_dich_vu")
    private Integer id;

    @Column(name = "ma_dich_vu", unique = true, length = 50)
    private String code;

    @Column(name = "ten_dich_vu", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "loai")
    private ServiceType type = ServiceType.DICH_VU;

    @Column(name = "gia", precision = 15, scale = 2)
    private BigDecimal price = BigDecimal.ZERO;

    @Column(name = "mo_ta", columnDefinition = "TEXT")
    private String description;

    @Column(name = "trang_thai")
    private Boolean status = true;

    @OneToOne
    @JoinColumn(name = "id_phong")
    private Room room;

//    danh sach chi tiet cua goi kham
    @OneToMany(mappedBy = "service", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<healthPlanDetail> healthPlanDetails = new ArrayList<>();

//    danh sach xet nghiep thuoc cac goi kham nao
    @OneToMany(mappedBy = "serviceDetail")
    private List<healthPlanDetail> belongHealthPlan = new ArrayList<>();

    @OneToMany(mappedBy = "healthPlan", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<HealthPlanParam> healthPlanParams = new ArrayList<>();

    public enum ServiceType {
        DICH_VU, XET_NGHIEM, CHUAN_DOAN_HINH_ANH, KHAC, CHUYEN_KHOA
    }
    @Override
    public String toString() {
        return "";
    }
}

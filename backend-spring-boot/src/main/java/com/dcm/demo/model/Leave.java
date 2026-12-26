package com.dcm.demo.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Entity
@Table(name = "nghi_phep")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Leave {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_bac_si")
    private Doctor doctor;

    @Column(name = "ngay_nghi")
    private LocalDate date;

    @Column(name = "bat_dau")
    private LocalTime startTime;

    @Column(name = "ket_thuc")
    private LocalTime endTime;

    @Column(name = "ly_do_nghi")
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "trang_thai_nghi")
    private Leave.leaveStatus leaveStatus;

    @Column(name = "ngay_gui")
    private LocalDate submitDate;

    /** Người xử lý đơn (duyệt hoặc từ chối). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "nguoi_duyet")
    private User approver;

    /**
     * DOCTOR-SCHEDULE-LEAVE: admin chủ động tạm ngừng nhận lịch mới theo đơn còn chờ. Đơn chặn đặt lịch khi
     * DA_DUYET, hoặc CHO_DUYET và tam_khoa = 1 (xem {@link #isBlocking()}).
     */
    @Column(name = "tam_khoa", nullable = false)
    private Boolean suspended = false;

    @Column(name = "thoi_diem_tam_khoa")
    private LocalDateTime suspendedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "nguoi_tam_khoa")
    private User suspendedBy;

    @Column(name = "ly_do_tu_choi", length = 500)
    private String rejectReason;

    /** Thời điểm duyệt hoặc từ chối. */
    @Column(name = "thoi_diem_xu_ly")
    private LocalDateTime decidedAt;

    /** Đơn đang chặn nhận lịch mới: đã duyệt, hoặc còn chờ và đang tạm khóa. */
    public boolean isBlocking() {
        String status = leaveStatus == null ? null : leaveStatus.name(); // tên trường che tên kiểu enum
        return "DA_DUYET".equals(status)
                || ("CHO_DUYET".equals(status) && Boolean.TRUE.equals(suspended));
    }

    @Override
    public String toString() {
        return "";
    }

    public enum type {
        SANG, CHIEU, TOI
    }

    public enum leaveStatus {
        CHO_DUYET, DA_DUYET, TU_CHOI
    }
}

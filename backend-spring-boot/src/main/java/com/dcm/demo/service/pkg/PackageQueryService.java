package com.dcm.demo.service.pkg;

import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.booking.BookingPatientAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Các API liệt kê đã chốt với A (local-dev/D8_PKG_API_CHOT_CHO_A.md mục 2): lịch gói, phiếu gói, tiến trình phiếu, suất và
 * nguồn lực quản trị. Chỉ đọc. Quyền: lịch gói — BN (hồ sơ có liên kết đã xác thực), LT, AD; BS 403. Phiếu gói — LT, BS, AD;
 * BN 403. Tiến trình một phiếu — BN (phiếu của mình), LT, BS, AD. Quản trị — AD (ADM_403_FORBIDDEN).
 */
@Service
@RequiredArgsConstructor
public class PackageQueryService {
    private final BookingActorResolver actorResolver;
    private final BookingPatientAccess patientAccess;
    private final PackageStore store;
    private final PackageReceptionCommand receptionCommand;
    private final PackageAdminService adminService;
    private final PackageViews views;
    private final PackageRecordAccess recordAccess;
    private final PackageStepAccess stepAccess;
    private final AppointmentRepository appointmentRepository;
    private final JdbcTemplate jdbcTemplate;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    public List<PackageViews.AppointmentDto> appointments(Appointment.AppointmentStatus status, LocalDate date) {
        return read(() -> {
            User actor = actorResolver.requireActor();
            NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
            MapSqlParameterSource p = new MapSqlParameterSource().addValue("st", status == null ? null : status.name())
                    .addValue("d", date).addValue("u", actor.getId());
            String sql = "SELECT a.id_dat_lich FROM dat_lich_kham a WHERE a.id_phien_ban_goi IS NOT NULL"
                    + " AND (:st IS NULL OR a.trang_thai = :st) AND (:d IS NULL OR a.ngay_kham = :d)";
            switch (actor.getRole()) {
                case LE_TAN, ADMIN -> {
                }
                case BENH_NHAN -> sql += " AND a.id_benh_nhan IN (SELECT l.id_benh_nhan FROM lien_ket_benh_nhan l"
                        + " WHERE l.id_nguoi_dung = :u AND l.da_xac_thuc = b'1')";
                default -> throw new AppException(ErrorCode.APPOINTMENT_FORBIDDEN);
            }
            List<Integer> ids = jdbc.queryForList(sql + " ORDER BY a.ngay_kham, a.gio_kham, a.id_dat_lich", p, Integer.class);
            List<PackageViews.AppointmentDto> result = new ArrayList<>();
            for (Appointment a : appointmentRepository.findAllById(ids)) {
                result.add(views.appointment(a));
            }
            result.sort(java.util.Comparator.comparing(PackageViews.AppointmentDto::date)
                    .thenComparing(PackageViews.AppointmentDto::time).thenComparing(PackageViews.AppointmentDto::id));
            return result;
        });
    }

    /** Phiếu gói của ngày (mặc định hôm nay): LE_TAN, BAC_SI, ADMIN. */
    public List<ReceptionResponse> records(LocalDate date) {
        return read(() -> {
            User actor = actorResolver.requireActor();
            if (actor.getRole() == User.Role.BENH_NHAN) {
                throw new AppException(ErrorCode.STEP_FORBIDDEN);
            }
            LocalDate day = date == null ? LocalDate.now(clock) : date;
            if (actor.getRole() == User.Role.BAC_SI) {
                activeDoctorId(actor);   // bác sĩ không hoạt động: STEP_403
            }
            String sql = "SELECT r.id_phieu_kham FROM phieu_kham_benh r LEFT JOIN dat_lich_kham a ON a.id_dat_lich=r.id_dat_lich"
                    + " WHERE (a.id_phien_ban_goi IS NOT NULL AND a.ngay_kham=?) OR (r.id_dat_lich IS NULL"
                    + " AND r.ngay_kham>=? AND r.ngay_kham<? AND EXISTS(SELECT 1 FROM phien_ban_goi v WHERE v.id_dich_vu=r.id_goi_kham))"
                    + " ORDER BY COALESCE(TIMESTAMP(a.ngay_kham,a.gio_kham),r.ngay_kham),r.id_phieu_kham";
            List<ReceptionResponse> result = new ArrayList<>();
            for (Integer recordId : jdbcTemplate.queryForList(sql, Integer.class, day, day.atStartOfDay(), day.plusDays(1).atStartOfDay())) {
                if (actor.getRole() == User.Role.BAC_SI && !recordAccess.canRead(actor, recordId)) continue;
                PackageRecordAccess.Route route = recordAccess.requireRead(actor, recordId);
                ReceptionResponse response = route.appointmentId() == null ? receptionCommand.findDirect(recordId) : receptionCommand.find(route.appointmentId());
                // D8-PKG-REVIEW3: bác sĩ chỉ thấy phiếu theo phân công thực tế; quyền từng bước theo người xem cho mọi vai trò
                if (actor.getRole() == User.Role.BAC_SI && !recordAccess.canRead(actor, response.getRecordId())) {
                    continue;
                }
                stepAccess.decorate(response, actor);
                result.add(response);
            }
            return result;
        });
    }

    /** Tiến trình: quyền xem theo {@link PackageRecordAccess} (dùng chung với đăng ký WebSocket). */
    public ReceptionResponse recordSteps(Integer recordId) {
        return read(() -> {
            User actor = actorResolver.requireActor();
            PackageRecordAccess.Route row = recordAccess.requireRead(actor, recordId);
            ReceptionResponse response = row.appointmentId() == null ? receptionCommand.findDirect(recordId) : receptionCommand.find(row.appointmentId());
            stepAccess.decorate(response, actor);   // D8-PKG-STEP-ACCESS: quyền theo từng bước của người đang xem
            return response;
        });
    }

    private Integer activeDoctorId(User actor) {
        return store.doctorOfUser(actor.getId()).filter(PackageStore.DoctorInfo::active)
                .map(PackageStore.DoctorInfo::id).orElseThrow(() -> new AppException(ErrorCode.STEP_FORBIDDEN));
    }

    public List<PackageAdminService.SlotView> adminSlots(Integer packageId, LocalDate date) {
        return adminService.listSlots(packageId, date);
    }

    public List<PackageAdminService.ResourceView> adminResources() {
        return adminService.listResources();
    }

    private <T> T read(java.util.function.Supplier<T> work) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        template.setName("package-query");
        return template.execute(status -> work.get());
    }
}

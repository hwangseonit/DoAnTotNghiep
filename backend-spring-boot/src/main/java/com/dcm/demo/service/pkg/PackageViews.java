package com.dcm.demo.service.pkg;

import com.dcm.demo.model.Appointment;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

/** Dựng {@code AppointmentDto} phẳng của lịch gói (kiểu đã chốt với A) trong transaction của caller. */
@Component
@RequiredArgsConstructor
public class PackageViews {
    public record AppointmentDto(Integer id, Integer patientId, String patientName, Integer healthPlanId, String packageName,
                                 LocalDate date, LocalTime time, Appointment.AppointmentStatus status, String symptoms,
                                 Integer slotId, Integer packageVersionId, BigDecimal lockedPrice, Integer recordId,
                                 String cancelReason) {
    }

    private final JdbcTemplate jdbcTemplate;

    public AppointmentDto appointment(Appointment a) {
        Integer recordId = jdbcTemplate.query("SELECT id_phieu_kham FROM phieu_kham_benh WHERE id_dat_lich = ?",
                rs -> rs.next() ? rs.getInt(1) : null, a.getId());
        Integer[] slot = new Integer[1];
        Integer[] version = new Integer[1];
        String[] cancel = new String[1];
        jdbcTemplate.query("SELECT id_suat, id_phien_ban_goi, ly_do_huy FROM dat_lich_kham WHERE id_dat_lich = ?", rs -> {
            slot[0] = (Integer) rs.getObject(1);
            version[0] = (Integer) rs.getObject(2);
            cancel[0] = rs.getString(3);
        }, a.getId());
        return new AppointmentDto(a.getId(), a.getPatient() == null ? null : a.getPatient().getId(),
                a.getPatient() == null ? null : a.getPatient().getFullName(),
                a.getHealthPlan() == null ? null : a.getHealthPlan().getId(),
                a.getHealthPlan() == null ? null : a.getHealthPlan().getName(), a.getDate(), a.getTime(), a.getStatus(),
                a.getSymptoms(), slot[0], version[0], a.getTotalAmount(), recordId, cancel[0]);
    }
}

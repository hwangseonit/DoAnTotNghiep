package com.dcm.demo.service.schedule;

import com.dcm.demo.model.Appointment;
import com.dcm.demo.model.Leave;
import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.service.schedule.ScheduleImpact.Item;
import com.dcm.demo.service.schedule.ScheduleImpact.Report;
import com.dcm.demo.service.schedule.ScheduleImpact.Span;
import com.dcm.demo.service.schedule.ScheduleImpact.View;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * DOCTOR-SCHEDULE-LEAVE: phép kiểm DÙNG CHUNG cho sửa/xóa ca tuần, xem trước và duyệt nghỉ — lịch hẹn còn hiệu lực
 * của bác sĩ (DA_XAC_NHAN hoặc NULL cũ, mỗi lịch chiếm 30 phút từ giờ hẹn) và dòng phân bổ bác sĩ vào nhóm nhân lực gói
 * (khung 30 phút) giao phần giờ bị mất, chưa qua so với giờ phòng khám. Chỉ đọc; caller gọi trong giao dịch ghi SAU khi
 * đã khóa dòng bác sĩ (READ COMMITTED) để kết quả là trạng thái hiện hành.
 */
@Component
@RequiredArgsConstructor
public class ScheduleImpactQuery {
    public static final int SLOT_MINUTES = 30;
    private static final int END_OF_DAY = 24 * 60;

    private final AppointmentRepository appointments;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    /** Ảnh hưởng của một khoảng nghỉ (đúng bác sĩ, đúng ngày, đúng giờ; giờ NULL = cả phần ngày đó). */
    public Report forLeave(Leave leave, View view) {
        return forDay(leave.getDoctor().getId(), leave.getDate(), List.of(spanOf(leave.getStartTime(), leave.getEndTime())), view);
    }

    public Report forDay(Integer doctorId, LocalDate date, List<Span> lost, View view) {
        return collect(doctorId, date, date, d -> d.equals(date), lost, view);
    }

    /** Ảnh hưởng khi bỏ các khoảng {@code lost} khỏi ca tuần {@code day}: mọi lần lặp tương lai của thứ đó. */
    public Report forWeekly(Integer doctorId, DayOfWeek day, List<Span> lost, View view) {
        LocalDate today = LocalDate.now(clock);
        return collect(doctorId, today, null, d -> d.getDayOfWeek() == day, lost, view);
    }

    public static Span spanOf(LocalTime start, LocalTime end) {
        int s = start == null ? 0 : minute(start);
        int e = end == null || end.equals(LocalTime.MIDNIGHT) ? END_OF_DAY : minute(end);
        return new Span(s, e);
    }

    /** Khoảng cũ trừ khoảng mới (đổi thứ thì mất toàn bộ khoảng cũ). */
    public static List<Span> lost(Span old, Span kept) {
        if (kept == null || !old.overlaps(kept.start(), kept.end())) {
            return List.of(old);
        }
        List<Span> result = new ArrayList<>();
        if (old.start() < kept.start()) {
            result.add(new Span(old.start(), kept.start()));
        }
        if (kept.end() < old.end()) {
            result.add(new Span(kept.end(), old.end()));
        }
        return result;
    }

    private Report collect(Integer doctorId, LocalDate from, LocalDate to, java.util.function.Predicate<LocalDate> dayMatches,
                           List<Span> lost, View view) {
        if (lost.isEmpty()) {
            return Report.of(List.of());
        }
        LocalDateTime now = LocalDateTime.now(clock);
        List<Item> items = new ArrayList<>();
        LocalDate upper = to == null ? LocalDate.of(9999, 12, 31) : to;
        for (Appointment a : appointments.findActiveByDoctorBetween(doctorId, from, upper)) {
            if (a.getDate() == null || a.getTime() == null || !dayMatches.test(a.getDate())) {
                continue;
            }
            int start = minute(a.getTime());
            if (!hits(lost, start) || !LocalDateTime.of(a.getDate(), a.getTime()).plusMinutes(SLOT_MINUTES).isAfter(now)) {
                continue;
            }
            boolean full = view == View.FULL;
            var patient = a.getPatient();
            items.add(new Item(ScheduleImpact.APPOINTMENT, a.getId(), a.getDate(), a.getTime(), a.getTime().plusMinutes(SLOT_MINUTES),
                    a.getStatus() == null ? null : a.getStatus().name(),
                    a.getHealthPlan() == null ? null : a.getHealthPlan().getName(),
                    patient == null ? null : patient.getId(),
                    full && patient != null ? patient.getCode() : null,
                    full && patient != null ? patient.getFullName() : null,
                    full && patient != null ? patient.getPhone() : null,
                    null, null, "LE_TAN"));
        }
        String sql = "SELECT p.id, p.ngay, p.khung, p.id_nguon_luc, n.ten FROM phan_bo_bac_si p"
                + " LEFT JOIN nguon_luc n ON n.id_nguon_luc = p.id_nguon_luc WHERE p.id_bac_si = ? AND p.ngay >= ?"
                + (to == null ? "" : " AND p.ngay <= ?") + " ORDER BY p.ngay, p.khung, p.id";
        Object[] args = to == null ? new Object[]{doctorId, from} : new Object[]{doctorId, from, to};
        jdbc.query(sql, rs -> {
            LocalDate date = rs.getObject(2, LocalDate.class);
            LocalTime bucket = rs.getObject(3, LocalTime.class);
            if (date == null || bucket == null || !dayMatches.test(date)) {
                return;
            }
            if (!hits(lost, minute(bucket)) || !LocalDateTime.of(date, bucket).plusMinutes(SLOT_MINUTES).isAfter(now)) {
                return;
            }
            items.add(new Item(ScheduleImpact.PACKAGE_ALLOCATION, rs.getInt(1), date, bucket, bucket.plusMinutes(SLOT_MINUTES),
                    null, null, null, null, null, null, rs.getObject(4, Integer.class), rs.getString(5), "ADMIN"));
        }, args);
        items.sort(Comparator.comparing(Item::date).thenComparing(Item::startTime).thenComparing(Item::type).thenComparing(Item::id));
        return Report.of(items);
    }

    private static boolean hits(List<Span> lost, int start) {
        return lost.stream().anyMatch(span -> span.overlaps(start, start + SLOT_MINUTES));
    }

    private static int minute(LocalTime time) {
        return time.getHour() * 60 + time.getMinute();
    }
}

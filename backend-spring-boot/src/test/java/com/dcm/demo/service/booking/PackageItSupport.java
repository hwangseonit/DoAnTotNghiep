package com.dcm.demo.service.booking;

import com.dcm.demo.dto.request.AppointmentRequest;
import com.dcm.demo.dto.request.ReceptionRequest;
import com.dcm.demo.dto.response.AppointmentResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.service.interfaces.AppointmentService;
import com.dcm.demo.service.pkg.PackageAdminService;
import com.dcm.demo.service.pkg.PackageCancelCommand;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Hỗ trợ chung cho MySQL IT gói khám: đăng nhập theo luồng, gọi lệnh thật và quy kết quả về mã lỗi hợp đồng, chạy đua
 * nhiều luồng có đảo thứ tự xuất phát theo số vòng (vòng chẵn luồng 0 xuất phát trước, vòng lẻ đảo lại).
 */
abstract class PackageItSupport {
    static final String OK = "OK";
    static final int ROUNDS = 50;
    static final Duration RACE_TIMEOUT = Duration.ofSeconds(40);

    @Autowired
    AppointmentService appointmentService;
    @Autowired
    AppointmentReceptionService receptionService;
    @Autowired
    PackageCancelCommand cancelCommand;
    @Autowired
    PackageAdminService adminService;
    @Autowired
    PackageItFixture fixture;
    @Autowired
    Clock clock;

    /** Kết quả một lệnh: {@code code} = OK hoặc mã lỗi; {@code value} = giá trị trả về khi OK. */
    record Result(String code, Object value) {
        boolean ok() {
            return OK.equals(code);
        }
    }

    static Result as(Integer userId, String role, Callable<Object> work) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(String.valueOf(userId), null,
                "ROLE_" + role));
        try {
            return new Result(OK, work.call());
        } catch (AppException e) {
            return new Result(e.getErrorCode().getCode(), e);
        } catch (Exception e) {
            return new Result("EXCEPTION:" + e.getClass().getSimpleName() + ":" + e.getMessage(), e);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    Result book(PackageItFixture.World w, Integer actor, Integer patient, Integer pkg, LocalDate date, LocalTime time) {
        AppointmentRequest request = new AppointmentRequest();
        request.setPatientId(patient);
        request.setHealthPlanId(pkg);
        request.setDate(date);
        request.setTime(time);
        request.setSymptoms("IT PKG");
        return as(actor, "LE_TAN", () -> appointmentService.createAppointment(request));
    }

    Integer bookOk(PackageItFixture.World w, Integer patient, Integer pkg, LocalDate date, LocalTime time) {
        Result r = book(w, w.staffId(), patient, pkg, date, time);
        assertEquals(OK, r.code(), "đặt lịch chuẩn bị phải thành công");
        return ((AppointmentResponse) r.value()).getId();
    }

    Result receive(Integer actor, Integer appointment, Boolean paid) {
        ReceptionRequest request = new ReceptionRequest();
        request.setPaymentCollected(paid);
        return as(actor, "LE_TAN", () -> receptionService.receive(appointment, request));
    }

    Result cancel(Integer actor, String role, Integer appointment, String reason) {
        return as(actor, role, () -> cancelCommand.cancel(appointment, reason));
    }

    Result admin(PackageItFixture.World w, Callable<Object> work) {
        return as(w.adminId(), "ADMIN", work);
    }

    LocalDate today() {
        return LocalDate.now(clock);
    }

    LocalDate tomorrow() {
        return today().plusDays(1);
    }

    /** Đầu khung 30' đầu tiên cách bây giờ ≥ 40 phút; bỏ qua (assume) nếu không còn đủ trong ngày cho bước cuối. */
    LocalTime nextTodayBucket() {
        LocalDateTime earliest = LocalDateTime.now(clock).plusMinutes(40);
        int minutes = earliest.getHour() * 60 + earliest.getMinute();
        int bucket = ((minutes + 29) / 30) * 30;
        assumeTrue(earliest.toLocalDate().equals(today()) && bucket <= 22 * 60 + 30,
                "không còn khung hôm nay đủ cho ca tiếp nhận (chạy lại trước 22:00 giờ VN)");
        return LocalTime.of(bucket / 60, bucket % 60);
    }

    /** Chạy đua các lệnh; luồng i trễ ngẫu nhiên nhỏ, vòng chẵn/lẻ đảo luồng xuất phát trước. */
    static List<Result> race(ExecutorService pool, int round, List<Callable<Result>> tasks) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        Random random = new Random(round * 7919L);
        List<Future<Result>> futures = new ArrayList<>();
        for (int i = 0; i < tasks.size(); i++) {
            Callable<Result> task = tasks.get(i);
            int leader = round % tasks.size();
            long delayMicros = i == leader ? 0 : 200 + random.nextInt(1500);
            futures.add(pool.submit(() -> {
                start.await();
                if (delayMicros > 0) {
                    TimeUnit.MICROSECONDS.sleep(delayMicros);
                }
                return task.call();
            }));
        }
        start.countDown();
        List<Result> results = new ArrayList<>();
        for (Future<Result> f : futures) {
            results.add(f.get(RACE_TIMEOUT.toSeconds(), TimeUnit.SECONDS));
        }
        return results;
    }

    static ExecutorService pool(int threads) {
        return Executors.newFixedThreadPool(threads);
    }

    static long count(List<Result> results, String code) {
        return results.stream().filter(r -> code.equals(r.code())).count();
    }
}

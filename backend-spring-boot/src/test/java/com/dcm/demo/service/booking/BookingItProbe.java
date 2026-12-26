package com.dcm.demo.service.booking;

import com.dcm.demo.repository.AppointmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.PatientRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Đầu dò khóa cho IT: bọc DoctorRepository/PatientRepository/ExaminationServiceRepository/AppointmentRepository để ghi
 * thời điểm từng luồng vào/ra lockById và mức
 * isolation của transaction ngay sau khi lấy được khóa. Dùng để chứng minh luồng thứ hai thực sự chờ khóa.
 */
public class BookingItProbe {
    public enum Phase { ENTER, EXIT, FAIL }

    public record Event(String thread, String target, Phase phase, long nanos, String isolation, Failure failure) {
    }

    /** Nguồn lỗi tại lời gọi khóa, phân biệt từ chuỗi exception (không giữ message để tránh lộ SQL/dữ liệu). */
    public enum Source {
        /** Hết hạn transaction/truy vấn phía ứng dụng (timeout Spring → JDBC cancel). */
        APPLICATION_TIMEOUT,
        /** MySQL tự hết thời gian chờ khóa (ER_LOCK_WAIT_TIMEOUT 1205). */
        MYSQL_LOCK_WAIT_TIMEOUT,
        /** MySQL chọn làm nạn nhân deadlock (1213). */
        DEADLOCK,
        OTHER
    }

    /** Chỉ tên lớp trong chuỗi cause, SQLState và mã lỗi nhà cung cấp — không có message, URL hay credential. */
    public record Failure(List<String> chain, String sqlState, Integer vendorCode, Source source) {
    }

    static Failure diagnose(Throwable error) {
        List<String> chain = new java.util.ArrayList<>();
        String sqlState = null;
        Integer vendorCode = null;
        for (Throwable t = error; t != null && chain.size() < 12; t = t.getCause() == t ? null : t.getCause()) {
            chain.add(t.getClass().getName());
            if (t instanceof java.sql.SQLException sql && sqlState == null) {
                sqlState = sql.getSQLState();
                vendorCode = sql.getErrorCode();
            }
        }
        Source source;
        if (Integer.valueOf(1205).equals(vendorCode)) {
            source = Source.MYSQL_LOCK_WAIT_TIMEOUT;
        } else if (Integer.valueOf(1213).equals(vendorCode)) {
            source = Source.DEADLOCK;
        } else if (Integer.valueOf(1317).equals(vendorCode) || "70100".equals(sqlState)
                || chain.stream().anyMatch(c -> c.endsWith("SQLTimeoutException") || c.endsWith("MySQLTimeoutException")
                || c.endsWith(".QueryTimeoutException") || c.endsWith("TransactionTimedOutException"))) {
            source = Source.APPLICATION_TIMEOUT;
        } else {
            source = Source.OTHER;
        }
        return new Failure(List.copyOf(chain), sqlState, vendorCode, source);
    }

    @PersistenceContext
    private EntityManager entityManager;

    private final List<Event> events = new CopyOnWriteArrayList<>();

    void clear() {
        events.clear();
    }

    List<Event> events() {
        return List.copyOf(events);
    }

    private void record(String target, Phase phase, String isolation) {
        record(target, phase, isolation, null);
    }

    private void record(String target, Phase phase, String isolation, Failure failure) {
        events.add(new Event(Thread.currentThread().getName(), target, phase, System.nanoTime(), isolation, failure));
    }

    private String currentIsolation() {
        return String.valueOf(entityManager.createNativeQuery("SELECT @@transaction_isolation").getSingleResult());
    }

    Optional<Event> find(String thread, String target, Phase phase) {
        return events.stream()
                .filter(e -> e.thread().equals(thread) && e.target().equals(target) && e.phase() == phase)
                .findFirst();
    }

    /** Chờ (thăm dò điều kiện, có hạn) tới khi mọi luồng đã vào lockById của target. */
    boolean awaitEntered(String target, Collection<String> threads, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (threads.stream().allMatch(t -> find(t, target, Phase.ENTER).isPresent())) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }

    /** true nếu trong khoảng chờ có luồng nào đã ra khỏi lockById của target (tức là KHÔNG bị chặn). */
    boolean anyLeftWithin(String target, Collection<String> threads, Duration window) throws InterruptedException {
        long deadline = System.nanoTime() + window.toNanos();
        while (System.nanoTime() < deadline) {
            if (threads.stream().anyMatch(t -> find(t, target, Phase.EXIT).isPresent()
                    || find(t, target, Phase.FAIL).isPresent())) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }

    /**
     * BeanPostProcessor bọc các repository có phương thức khóa: bác sĩ, bệnh nhân, dịch vụ (S1) và lịch hẹn (lệnh trạng
     * thái S1-fix1). Chỉ lời gọi lockById được ghi sự kiện; các phương thức khác đi thẳng tới repository.
     */
    static BeanPostProcessor wrapper(ObjectProvider<BookingItProbe> probe) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof DoctorRepository repository) {
                    return wrap(DoctorRepository.class, repository, "doctor", probe);
                }
                if (bean instanceof PatientRepository repository) {
                    return wrap(PatientRepository.class, repository, "patient", probe);
                }
                if (bean instanceof ExaminationServiceRepository repository) {
                    return wrap(ExaminationServiceRepository.class, repository, "service", probe);
                }
                if (bean instanceof AppointmentRepository repository) {
                    return wrap(AppointmentRepository.class, repository, "appointment", probe);
                }
                return bean;
            }
        };
    }

    private static <T> T wrap(Class<T> type, T target, String label, ObjectProvider<BookingItProbe> probe) {
        Object proxy = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            boolean lock = method.getName().equals("lockById");
            if (lock) {
                probe.getObject().record(label, Phase.ENTER, null);
            }
            try {
                Object result = method.invoke(target, args);
                if (lock) {
                    BookingItProbe p = probe.getObject();
                    p.record(label, Phase.EXIT, p.currentIsolation());
                }
                return result;
            } catch (InvocationTargetException e) {
                if (lock) {
                    probe.getObject().record(label, Phase.FAIL, null, diagnose(e.getCause()));
                }
                throw e.getCause();
            }
        });
        return type.cast(proxy);
    }
}

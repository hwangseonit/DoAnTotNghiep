package com.dcm.demo.service.booking;

import com.dcm.demo.service.medical.RowLocks;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.aopalliance.intercept.MethodInterceptor;
import org.hibernate.Session;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * MEDICAL-WORKFLOW-IT-PREP: đầu dò cho bean {@link RowLocks} PRODUCTION. Bọc bằng proxy CGLIB của Spring AOP (đích là
 * bean thật do Spring tạo, EntityManager tiêm qua constructor); mỗi lời gọi public ghi ENTER trước khi vào, EXIT/FAIL
 * khi ra, kèm tên luồng, tham số id đầu tiên, thời điểm monotonic và isolation của transaction ngay sau khi ra.
 * Chỉ quan sát: không đổi tham số, kết quả, lỗi, khóa hay transaction. ENTER mà chưa có EXIT trong cửa sổ quan sát là
 * dấu hiệu PHÙ HỢP với việc luồng đang chờ khóa (cùng cách {@link BookingItProbe} dùng cho lockById) — không tự nó là
 * bằng chứng chắc chắn luồng đang chờ khóa tại DB.
 * <p>
 * fix1: mọi việc ghi/đọc chẩn đoán (ghi sự kiện, đọc isolation, phân loại lỗi) tách khỏi đường kết quả/lỗi của
 * {@code invocation.proceed()}: lời gọi production thành công luôn trả đúng kết quả, lỗi production luôn được ném lại
 * nguyên instance. Lỗi chẩn đoán được lưu ở {@link #diagnostics()} (không ghi thành FAIL của RowLocks) để IT kiểm bằng
 * assertion riêng. Isolation được đọc bằng JDBC thô trên CÙNG kết nối của transaction ({@code Session#doReturningWork}):
 * không flush, không đi qua bộ chuyển lỗi JPA nên lỗi đọc không đánh dấu rollback-only transaction đang kiểm [SUY từ
 * Hibernate 6 — cần IT xác nhận]; {@code SELECT @@transaction_isolation} không đọc bảng InnoDB nên không tạo read view.
 */
public class MedicalWorkflowItProbe {
    public enum Phase { ENTER, EXIT, FAIL }

    public record Event(String thread, String method, Integer arg, Phase phase, long nanos, String isolation,
                        BookingItProbe.Failure failure) {
    }

    /** Lỗi của chính đầu dò (không phải của production): chỉ tên lớp lỗi theo chuỗi cause, không message. */
    public record Diagnostic(String thread, String method, Integer arg, String step, List<String> chain) {
    }

    @PersistenceContext
    private EntityManager entityManager;

    private final List<Event> events = new CopyOnWriteArrayList<>();
    private final List<Diagnostic> diagnostics = new CopyOnWriteArrayList<>();
    private volatile Supplier<String> isolationReader;

    void clear() {
        events.clear();
        diagnostics.clear();
    }

    List<Event> events() {
        return List.copyOf(events);
    }

    List<Diagnostic> diagnostics() {
        return List.copyOf(diagnostics);
    }

    /** Chỉ cho test offline của chính đầu dò (không có EntityManager). */
    void useIsolationReaderForTest(Supplier<String> reader) {
        this.isolationReader = reader;
    }

    private String currentIsolation() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            return null;
        }
        Supplier<String> reader = isolationReader;
        if (reader != null) {
            return reader.get();
        }
        return entityManager.unwrap(Session.class).doReturningWork(connection -> {
            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery("SELECT @@transaction_isolation")) {
                return rs.next() ? rs.getString(1) : null;
            }
        });
    }

    void record(String method, Integer arg, Phase phase, String isolation, BookingItProbe.Failure failure) {
        events.add(new Event(Thread.currentThread().getName(), method, arg, phase, System.nanoTime(), isolation, failure));
    }

    /** Ghi sự kiện; mọi lỗi của việc quan sát chỉ thành {@link Diagnostic}, không bao giờ ném ra lời gọi production. */
    void observe(String method, Integer arg, Phase phase, Throwable productionFailure) {
        String isolation = null;
        if (phase != Phase.ENTER) {
            try {
                isolation = currentIsolation();
            } catch (Throwable t) {
                diagnose(method, arg, "doc isolation sau " + phase, t);
            }
        }
        try {
            record(method, arg, phase, isolation,
                    productionFailure == null ? null : BookingItProbe.diagnose(productionFailure));
        } catch (Throwable t) {
            diagnose(method, arg, "ghi su kien " + phase, t);
        }
    }

    private void diagnose(String method, Integer arg, String step, Throwable error) {
        List<String> chain = new ArrayList<>();
        for (Throwable t = error; t != null && chain.size() < 12; t = t.getCause() == t ? null : t.getCause()) {
            chain.add(t.getClass().getName());
        }
        diagnostics.add(new Diagnostic(Thread.currentThread().getName(), method, arg, step, List.copyOf(chain)));
    }

    Optional<Event> find(String thread, String method, Integer arg, Phase phase) {
        return events.stream().filter(e -> e.thread().equals(thread) && e.method().equals(method)
                && Objects.equals(e.arg(), arg) && e.phase() == phase).findFirst();
    }

    /** Thứ tự tham số của các lời gọi {@code method} đã RA thành công trong luồng {@code thread}. */
    List<Integer> exitedArgs(String thread, String method) {
        return events.stream().filter(e -> e.thread().equals(thread) && e.method().equals(method) && e.phase() == Phase.EXIT)
                .map(Event::arg).toList();
    }

    /** Các sự kiện EXIT của luồng (mọi phương thức) theo thứ tự xảy ra: "method:arg". */
    List<String> exitSequence(String thread) {
        return events.stream().filter(e -> e.thread().equals(thread) && e.phase() == Phase.EXIT)
                .map(e -> e.method() + ":" + e.arg()).toList();
    }

    /** Chờ có hạn tới khi luồng đã VÀO lời gọi. */
    boolean awaitEntered(String thread, String method, Integer arg, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (find(thread, method, arg, Phase.ENTER).isPresent()) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }

    /** true nếu trong cửa sổ, luồng đã RA (thành công hoặc lỗi) khỏi lời gọi — tức KHÔNG còn ở trong lời gọi. */
    boolean leftWithin(String thread, String method, Integer arg, Duration window) throws InterruptedException {
        long deadline = System.nanoTime() + window.toNanos();
        while (System.nanoTime() < deadline) {
            if (find(thread, method, arg, Phase.EXIT).isPresent() || find(thread, method, arg, Phase.FAIL).isPresent()) {
                return true;
            }
            Thread.sleep(20);
        }
        return false;
    }

    /** Có lỗi khóa (deadlock/hết thời gian chờ) nào được ghi ở bất kỳ lời gọi RowLocks nào không. */
    List<Event> lockFailures() {
        return events.stream().filter(e -> e.phase() == Phase.FAIL && e.failure() != null
                && e.failure().source() != BookingItProbe.Source.OTHER).toList();
    }

    static Integer firstIntegerArg(Object[] args) {
        if (args != null) {
            for (Object a : args) {
                if (a instanceof Integer i) {
                    return i;
                }
            }
        }
        return null;
    }

    /** Bọc đúng bean RowLocks; bean khác giữ nguyên. */
    static BeanPostProcessor wrapper(ObjectProvider<MedicalWorkflowItProbe> probe) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                return bean instanceof RowLocks rowLocks ? wrap(rowLocks, probe::getObject) : bean;
            }
        };
    }

    static RowLocks wrap(RowLocks target, Supplier<MedicalWorkflowItProbe> probe) {
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice((MethodInterceptor) invocation -> {
            String method = invocation.getMethod().getName();
            Integer arg = firstIntegerArg(invocation.getArguments());
            MedicalWorkflowItProbe p = probe.get();
            p.observe(method, arg, Phase.ENTER, null);
            Object result;
            try {
                result = invocation.proceed();
            } catch (Throwable productionFailure) {
                p.observe(method, arg, Phase.FAIL, productionFailure);
                throw productionFailure;
            }
            p.observe(method, arg, Phase.EXIT, null);
            return result;
        });
        return (RowLocks) factory.getProxy();
    }
}

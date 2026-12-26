package com.dcm.demo.service.booking;

import com.dcm.demo.config.aes.ApplicationContextProvider;
import com.dcm.demo.dto.request.ScheduleRequest;
import com.dcm.demo.dto.response.ScheduleResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.ScheduleMapperImpl;
import com.dcm.demo.model.Degree;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.repository.LeaveRepository;
import com.dcm.demo.repository.ScheduleRepository;
import com.dcm.demo.repository.UserRepository;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.impl.ScheduleQueryService;
import com.dcm.demo.service.impl.ScheduleServiceImpl;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.ScheduleService;
import com.dcm.demo.service.interfaces.UserService;
import com.google.crypto.tink.DeterministicAead;
import com.google.crypto.tink.KeyTemplates;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.daead.DeterministicAeadConfig;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.security.GeneralSecurityException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Ca IT cô lập trên schema/user {@code pk_booking_it} ({@link BookingItTarget}, không dùng {@code pk_local},
 * không chạy Boot đầy đủ): kiểm tra hai yêu cầu tạo cùng một ca đồng thời qua {@link ScheduleServiceImpl#create}
 * và transaction MySQL thật — đúng một thành công, một {@link ErrorCode#SCHEDULE_DUPLICATE} ({@code SCH_409_DUPLICATE}),
 * bảng {@code lich_lam_viec_bac_si} chỉ có một dòng, dọn đúng ID của lượt qua {@link ItThreadControl#runWithTeardown}.
 */
@SpringJUnitConfig(ScheduleCreateConcurrencyIT.Config.class)
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class ScheduleCreateConcurrencyIT {
    private static final Duration FIRST_WAIT = Duration.ofSeconds(15);
    private static final Duration SECOND_WAIT = Duration.ofSeconds(5);

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = ScheduleRepository.class,
            includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = {
                    ScheduleRepository.class, DoctorRepository.class, UserRepository.class, LeaveRepository.class}))
    @Import({ScheduleServiceImpl.class, ScheduleMapperImpl.class, AccountGuard.class,
            BookingActorResolver.class, ApplicationContextProvider.class})
    static class Config {
        @Bean
        DataSource dataSource() {
            return BookingItTarget.dataSource(System::getProperty, System::getenv, BookingItTarget::driverManager);
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
            LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(dataSource);
            factory.setPackagesToScan("com.dcm.demo.model");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(BookingItConfig.jpaProperties());
            return factory;
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory emf) {
            return new JpaTransactionManager(emf);
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }

        @Bean
        DeterministicAead testOnlyDeterministicAead() throws GeneralSecurityException {
            DeterministicAeadConfig.register();
            return KeysetHandle.generateNew(KeyTemplates.get("AES256_SIV")).getPrimitive(DeterministicAead.class);
        }

        @Bean
        DoctorService doctorService() {
            return mock(DoctorService.class);
        }

        @Bean
        UserService userService() {
            return mock(UserService.class);
        }

        @Bean
        ScheduleQueryService scheduleQueryService() {
            return mock(ScheduleQueryService.class);
        }
    }

    @Autowired private ScheduleService scheduleService;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbcTemplate;
    @PersistenceContext private EntityManager em;

    private record FixtureIds(String tag, Integer adminUserId, Integer doctorUserId,
                              Integer departmentId, Integer degreeId, Integer doctorId) {
    }

    private static final class Run {
        FixtureIds ids;
        Integer createdScheduleId;
        final List<Worker> workers = new ArrayList<>();
        boolean allStopped;
    }

    private final class Worker extends Thread {
        private final Integer adminUserId;
        private final Integer doctorId;
        private final DayOfWeek day;
        private final LocalTime startTime;
        private final LocalTime endTime;
        private final CyclicBarrier barrier;
        volatile ScheduleResponse response;
        volatile Throwable error;

        Worker(String name, Integer adminUserId, Integer doctorId, DayOfWeek day,
               LocalTime startTime, LocalTime endTime, CyclicBarrier barrier) {
            super(name);
            this.adminUserId = adminUserId;
            this.doctorId = doctorId;
            this.day = day;
            this.startTime = startTime;
            this.endTime = endTime;
            this.barrier = barrier;
        }

        @Override
        public void run() {
            SecurityContext ctx = SecurityContextHolder.createEmptyContext();
            ctx.setAuthentication(new TestingAuthenticationToken(String.valueOf(adminUserId), null, "ROLE_ADMIN"));
            SecurityContextHolder.setContext(ctx);
            try {
                barrier.await(5, TimeUnit.SECONDS);
                ScheduleRequest req = new ScheduleRequest();
                req.setDoctorId(doctorId);
                req.setDay(day);
                req.setStartTime(startTime);
                req.setEndTime(endTime);
                response = scheduleService.create(req);
            } catch (Throwable t) {
                error = t;
            } finally {
                SecurityContextHolder.clearContext();
            }
        }
    }

    @BeforeEach
    void prepare() {
        ItThreadControl.requireNoAbandoned();
        BookingItSqlLog.STATEMENTS.clear();
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private FixtureIds createFixture(String tag) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            User admin = new User();
            admin.setEmail("it-sch-admin-" + tag + "@pk-booking-it.test");
            admin.setName("IT Admin " + tag);
            admin.setRole(User.Role.ADMIN);
            admin.setStatus(true);
            em.persist(admin);

            Department department = new Department();
            department.setName("IT Khoa " + tag);
            department.setPhone("0900000000");
            department.setStatus(true);
            em.persist(department);

            Degree degree = new Degree();
            degree.setDegreeName("IT Bằng " + tag);
            degree.setCode("IT");
            degree.setExaminationFee(new BigDecimal("100000"));
            em.persist(degree);

            User docUser = new User();
            docUser.setEmail("it-sch-doc-" + tag + "@pk-booking-it.test");
            docUser.setName("IT Bác sĩ " + tag);
            docUser.setRole(User.Role.BAC_SI);
            docUser.setStatus(true);
            em.persist(docUser);

            Doctor doctor = new Doctor();
            doctor.setFullName("IT Bác sĩ " + tag);
            doctor.setPosition("IT. Bác sĩ " + tag);
            doctor.setDepartment(department);
            doctor.setDegree(degree);
            doctor.setUser(docUser);
            doctor.setStatus(true);
            em.persist(doctor);

            em.flush();
            return new FixtureIds(tag, admin.getId(), docUser.getId(),
                    department.getId(), degree.getDegreeId(), doctor.getId());
        });
    }

    private int countSlot(Integer doctorId, DayOfWeek day, LocalTime start, LocalTime end) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM lich_lam_viec_bac_si WHERE id_bac_si = ? AND thu_trong_tuan = ? "
                        + "AND khung_gio_bat_dau = ? AND khung_gio_ket_thuc = ?",
                Integer.class, doctorId, day.name(), start, end);
        return n == null ? 0 : n;
    }

    private void cleanupByIds(FixtureIds ids, Integer createdScheduleId) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM lich_lam_viec_bac_si WHERE id_bac_si = ?", ids.doctorId());
            if (createdScheduleId != null) {
                jdbcTemplate.update("DELETE FROM lich_lam_viec_bac_si WHERE id = ?", createdScheduleId);
            }
            jdbcTemplate.update("DELETE FROM bac_si WHERE id_bac_si = ?", ids.doctorId());
            jdbcTemplate.update("DELETE FROM nguoi_dung WHERE id_nguoi_dung IN (?, ?)",
                    ids.adminUserId(), ids.doctorUserId());
            jdbcTemplate.update("DELETE FROM loai_bang_cap WHERE id_bang_cap = ?", ids.degreeId());
            jdbcTemplate.update("DELETE FROM khoa_bac_si WHERE id_khoa = ?", ids.departmentId());
        });
    }

    private int remaining(FixtureIds ids, Integer createdScheduleId) {
        int s1 = countInt("SELECT COUNT(*) FROM lich_lam_viec_bac_si WHERE id_bac_si = ?", ids.doctorId());
        int s2 = createdScheduleId == null ? 0
                : countInt("SELECT COUNT(*) FROM lich_lam_viec_bac_si WHERE id = ?", createdScheduleId);
        int d = countInt("SELECT COUNT(*) FROM bac_si WHERE id_bac_si = ?", ids.doctorId());
        int u = countInt("SELECT COUNT(*) FROM nguoi_dung WHERE id_nguoi_dung IN (?, ?)",
                ids.adminUserId(), ids.doctorUserId());
        int deg = countInt("SELECT COUNT(*) FROM loai_bang_cap WHERE id_bang_cap = ?", ids.degreeId());
        int dep = countInt("SELECT COUNT(*) FROM khoa_bac_si WHERE id_khoa = ?", ids.departmentId());
        return s1 + s2 + d + u + deg + dep;
    }

    private int countInt(String sql, Object... args) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    @Test
    void concurrentDuplicateCreateCommitsExactlyOnceAndRejectsSecondWith409() throws Throwable {
        Run run = new Run();
        ItThreadControl.runWithTeardown(
                () -> {
                    String tag = UUID.randomUUID().toString().substring(0, 8);
                    run.ids = createFixture(tag);
                    FixtureIds ids = run.ids;
                    DayOfWeek day = DayOfWeek.TUESDAY;
                    LocalTime start = LocalTime.of(15, 0);
                    LocalTime end = LocalTime.of(16, 0);

                    assertThat(countSlot(ids.doctorId(), day, start, end))
                            .as("trước khi chạy phải chưa có ca").isZero();

                    BookingItSqlLog.STATEMENTS.clear();
                    CyclicBarrier barrier = new CyclicBarrier(2);
                    Worker w1 = new Worker("it-sch-w1", ids.adminUserId(), ids.doctorId(), day, start, end, barrier);
                    Worker w2 = new Worker("it-sch-w2", ids.adminUserId(), ids.doctorId(), day, start, end, barrier);
                    run.workers.add(w1);
                    run.workers.add(w2);

                    w1.start();
                    w2.start();

                    List<Thread> alive = ItThreadControl.stopAll(run.workers, FIRST_WAIT, SECOND_WAIT);
                    run.allStopped = alive.isEmpty();
                    assertThat(alive).as("mọi worker phải kết thúc trong thời hạn").isEmpty();

                    List<ScheduleResponse> successes = new ArrayList<>();
                    List<Throwable> errors = new ArrayList<>();
                    for (Worker w : run.workers) {
                        if (w.response != null) successes.add(w.response);
                        if (w.error != null) errors.add(w.error);
                    }

                    assertThat(successes)
                            .as("đúng một yêu cầu thành công; lỗi=" + errors)
                            .hasSize(1);
                    assertThat(errors).as("đúng một yêu cầu bị từ chối").hasSize(1);
                    ScheduleResponse created = successes.get(0);
                    run.createdScheduleId = created.getId();
                    assertThat(created.getId()).isNotNull();
                    assertThat(created.getDay()).isEqualTo(day);
                    assertThat(created.getStartTime()).isEqualTo(start);
                    assertThat(created.getEndTime()).isEqualTo(end);

                    Throwable err = errors.get(0);
                    assertThat(err).isInstanceOf(AppException.class);
                    assertThat(((AppException) err).getErrorCode()).isEqualTo(ErrorCode.SCHEDULE_DUPLICATE);

                    assertThat(countSlot(ids.doctorId(), day, start, end))
                            .as("DB chỉ được lưu đúng một ca").isEqualTo(1);
                    Map<String, Object> row = jdbcTemplate.queryForMap(
                            "SELECT id, ca_lam_viec, id_khoa FROM lich_lam_viec_bac_si WHERE id = ?",
                            created.getId());
                    assertThat(row.get("ca_lam_viec")).isEqualTo("CHIEU");
                    assertThat(row.get("id_khoa")).isEqualTo(ids.departmentId());

                    assertThat(BookingItSqlLog.STATEMENTS.stream()
                            .anyMatch(sql -> sql.toLowerCase(Locale.ROOT).contains("for update")))
                            .as("phải khóa dòng bác sĩ bằng SELECT ... FOR UPDATE").isTrue();

                    System.out.printf("[schedule-it] tag=%s doctorId=%d createdScheduleId=%d conflict=%s%n",
                            tag, ids.doctorId(), created.getId(), ErrorCode.SCHEDULE_DUPLICATE.getCode());
                },
                () -> {
                    List<Thread> alive = ItThreadControl.stopAll(run.workers, FIRST_WAIT, SECOND_WAIT);
                    run.allStopped = alive.isEmpty();
                    if (!run.allStopped) {
                        throw new AssertionError(ItThreadControl.markAbandoned("luồng còn sống="
                                + alive.stream().map(Thread::getName).toList() + ", dữ liệu giữ lại: " + run.ids));
                    }
                },
                () -> {
                    if (run.ids != null && run.allStopped) {
                        cleanupByIds(run.ids, run.createdScheduleId);
                        assertThat(remaining(run.ids, run.createdScheduleId))
                                .as("còn sót dữ liệu của lượt " + run.ids.tag()).isZero();
                    }
                });
    }
}

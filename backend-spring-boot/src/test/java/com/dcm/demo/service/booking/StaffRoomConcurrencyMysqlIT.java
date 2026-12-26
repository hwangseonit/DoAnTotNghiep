package com.dcm.demo.service.booking;

import com.dcm.demo.config.aes.ApplicationContextProvider;
import com.dcm.demo.model.Conversation;
import com.dcm.demo.model.User;
import com.dcm.demo.repository.ConversationRepository;
import com.dcm.demo.service.Chat.StaffRoomProvisioner;
import com.dcm.demo.service.interfaces.PatientService;
import com.google.crypto.tink.DeterministicAead;
import com.google.crypto.tink.KeyTemplates;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.daead.DeterministicAeadConfig;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * CHATBOT-HISTORY-FIX2 — MySQL thật trên pk_booking_it (cần V1 đã áp: bỏ UNIQUE id_benh_nhan, thêm UNIQUE khoa_phong_le_tan).
 * <ul>
 *   <li>A: bệnh nhân ĐÃ có phòng AI (chưa có phòng lễ tân) → getOrCreate tạo đúng một phòng LE_TAN, phòng AI giữ nguyên.</li>
 *   <li>B: {@value #ROUNDS} vòng × {@value #THREADS} luồng gọi đồng thời (qua barrier) cho cùng bệnh nhân mới → mọi luồng nhận
 *       cùng một id, DB có đúng 1 phòng LE_TAN, không luồng nào lỗi.</li>
 *   <li>C: lưới an toàn ở DB — chèn trực tiếp phòng LE_TAN thứ hai cho cùng bệnh nhân bị UNIQUE khoa_phong_le_tan chặn.</li>
 * </ul>
 * Dữ liệu (người dùng/phòng) mang tag lượt, xóa trong finally; kiểm còn lại = 0.
 */
@SpringBootTest(classes = StaffRoomConcurrencyMysqlIT.Config.class, properties = "spring.main.banner-mode=off")
@EnabledIfSystemProperty(named = BookingItTarget.ENABLE_PROPERTY, matches = "true")
class StaffRoomConcurrencyMysqlIT {
    static final int ROUNDS = 10;
    static final int THREADS = 6;

    @Configuration
    @EnableTransactionManagement
    @EnableJpaRepositories(basePackageClasses = ConversationRepository.class,
            includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = ConversationRepository.class))
    @Import({StaffRoomProvisioner.class, ApplicationContextProvider.class})
    static class Config {
        @Bean
        DataSource dataSource() {
            return BookingItTarget.dataSource(System::getProperty, System::getenv, BookingItTarget::driverManager);
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
            LocalContainerEntityManagerFactoryBean f = new LocalContainerEntityManagerFactoryBean();
            f.setDataSource(dataSource);
            f.setPackagesToScan("com.dcm.demo.model");
            f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            f.setJpaPropertyMap(BookingItConfig.jpaProperties());
            return f;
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
        DeterministicAead testOnlyDeterministicAead() throws Exception {
            DeterministicAeadConfig.register();
            return KeysetHandle.generateNew(KeyTemplates.get("AES256_SIV")).getPrimitive(DeterministicAead.class);
        }

        @Bean
        PatientService patientService() {
            return mock(PatientService.class);   // không có hồ sơ khớp SĐT → tên phòng theo tên tài khoản
        }
    }

    @Autowired StaffRoomProvisioner provisioner;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tm;
    @PersistenceContext EntityManager em;

    private Integer newPatientUserWithAiRoom(String tag, int i) {
        TransactionTemplate tx = new TransactionTemplate(tm);
        return tx.execute(st -> {
            User u = new User();
            u.setEmail("it-staffroom-" + tag + "-" + i + "@pk-booking-it.test");
            u.setName("IT staff room " + tag + " " + i);
            u.setRole(User.Role.BENH_NHAN);
            u.setStatus(true);
            em.persist(u);
            Conversation ai = new Conversation();
            ai.setPatient(u);
            ai.setResponder("AI");
            ai.setName("IT AI " + tag + " " + i);
            ai.setLastMessage(0);
            ai.setLastReadAdmin(0);
            ai.setLastReadPatient(0);
            em.persist(ai);
            em.flush();
            return u.getId();
        });
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    @Test
    void staffRoomIsCreatedOnceForPatientsWithAiRoomsUnderConcurrency() throws Exception {
        assertEquals(1, count("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'phong_chat'"
                + " AND index_name = 'uq_phong_chat_le_tan' AND non_unique = 0"), "pk_booking_it chưa áp V1 (thiếu UNIQUE khoa_phong_le_tan)");
        String tag = UUID.randomUUID().toString().substring(0, 8);
        List<Integer> users = new ArrayList<>();
        List<String> report = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            // A: một người dùng, gọi tuần tự hai lần
            Integer a = newPatientUserWithAiRoom(tag, 0);
            users.add(a);
            Conversation r1 = provisioner.getOrCreate(a);
            Conversation r2 = provisioner.getOrCreate(a);
            assertEquals(r1.getId(), r2.getId());
            assertEquals(1, count("SELECT COUNT(*) FROM phong_chat WHERE id_benh_nhan = ? AND nguoi_phan_hoi = 'LE_TAN'", a));
            assertEquals(1, count("SELECT COUNT(*) FROM phong_chat WHERE id_benh_nhan = ? AND nguoi_phan_hoi = 'AI'", a));
            report.add("A: user " + a + " có phòng AI → tạo 1 phòng LE_TAN #" + r1.getId() + ", gọi lại trả cùng id, phòng AI giữ nguyên");

            // B: đồng thời
            for (int round = 1; round <= ROUNDS; round++) {
                Integer u = newPatientUserWithAiRoom(tag, round);
                users.add(u);
                CyclicBarrier barrier = new CyclicBarrier(THREADS);
                List<Future<Integer>> fs = new ArrayList<>();
                Map<String, String> errors = new ConcurrentHashMap<>();
                for (int t = 0; t < THREADS; t++) {
                    final int tt = t;
                    fs.add(pool.submit(() -> {
                        barrier.await(10, TimeUnit.SECONDS);
                        try {
                            return provisioner.getOrCreate(u).getId();
                        } catch (Exception e) {
                            errors.put("t" + tt, e.getClass().getSimpleName() + ": " + e.getMessage());
                            throw e;
                        }
                    }));
                }
                Set<Integer> ids = new TreeSet<>();
                for (Future<Integer> f : fs) {
                    try {
                        ids.add(f.get(30, TimeUnit.SECONDS));
                    } catch (Exception ignored) {
                        // ghi ở errors
                    }
                }
                int rooms = count("SELECT COUNT(*) FROM phong_chat WHERE id_benh_nhan = ? AND nguoi_phan_hoi = 'LE_TAN'", u);
                report.add("B vòng " + round + ": " + THREADS + " luồng → id " + ids + ", phòng LE_TAN trong DB = " + rooms + ", lỗi = " + errors);
                assertEquals(Map.of(), errors, "vòng " + round);
                assertEquals(1, ids.size(), "vòng " + round);
                assertEquals(1, rooms, "vòng " + round);
            }

            // C: lưới an toàn DB
            Integer c = users.get(1);
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                    "INSERT INTO phong_chat (id_benh_nhan, nguoi_phan_hoi, ten_phong, last_message, last_read_ad, last_read_patient) VALUES (?, 'LE_TAN', 'trung', 0, 0, 0)", c));
            report.add("C: chèn trực tiếp phòng LE_TAN thứ hai cho user " + c + " bị UNIQUE uq_phong_chat_le_tan chặn");
        } finally {
            pool.shutdownNow();
            for (Integer u : users) {
                jdbc.update("DELETE FROM tin_nhan WHERE id_phong_chat IN (SELECT id FROM (SELECT id FROM phong_chat WHERE id_benh_nhan = ?) x)", u);
                jdbc.update("DELETE FROM phong_chat WHERE id_benh_nhan = ?", u);
                jdbc.update("DELETE FROM nguoi_dung WHERE id_nguoi_dung = ?", u);
            }
            int left = count("SELECT COUNT(*) FROM nguoi_dung WHERE email LIKE ?", "it-staffroom-" + tag + "-%");
            report.add("Z: dọn " + users.size() + " người dùng thử, còn lại " + left);
            String out = System.getProperty("pk.staffroom.report");
            if (out != null) {
                java.nio.file.Files.write(java.nio.file.Path.of(out), report, java.nio.charset.StandardCharsets.UTF_8);
            }
            assertEquals(0, left);
        }
        assertTrue(users.size() == ROUNDS + 1);
    }
}

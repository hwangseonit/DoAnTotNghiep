package com.dcm.demo.service.booking;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Nạp DỮ LIỆU THỬ cho backend thử D8-PKG vào DB cô lập {@code pk_d8pkg_trial} (không phải test nghiệm thu; không dọn khi xong).
 * Chạy bởi {@code local-dev/d8pkg-trial/reset-d8pkg-trial.ps1} với -Dpk.d8pkg.trial.seed=true -Dpk.it.realCrypto=true
 * -Dpk.d8pkg.trial.accounts=<tệp ghi tài khoản>. Từ chối chạy nếu DB không rỗng (không có dịch vụ/người dùng nào).
 * Mật khẩu tài khoản thử sinh ngẫu nhiên, băm BCrypt vào DB và ghi bản rõ CHỈ vào tệp tài khoản (không in ra log).
 */
@SpringBootTest(classes = D8PkgTrialSeedIT.SeedConfig.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.config.name=pk-http-gate-none", "spring.main.banner-mode=off"})
@EnabledIfSystemProperty(named = TrialTarget.ENABLE_PROPERTY, matches = "true")
class D8PkgTrialSeedIT {
    @Configuration
    @Import(PackageWorkflowItConfig.class)
    static class SeedConfig {
        @Bean
        com.dcm.demo.service.account.OwnerPhoneService ownerPhones() {
            return org.mockito.Mockito.mock(com.dcm.demo.service.account.OwnerPhoneService.class);
        }

        @Bean
        SixPackageItFixture sixPackageItFixture(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate) {
            return new SixPackageItFixture(transactionManager, jdbcTemplate);
        }
    }

    @Autowired SixPackageItFixture fixture;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;

    @Test
    void seedTrialData() throws Exception {
        assertEquals("pk_d8pkg_trial", jdbc.queryForObject("SELECT DATABASE()", String.class), "sai DB đích");
        long existing = jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM dich_vu_kham) + (SELECT COUNT(*) FROM nguoi_dung)"
                + " + (SELECT COUNT(*) FROM benh_nhan) + (SELECT COUNT(*) FROM bac_si)", Long.class);
        assertEquals(0, existing, "DB thử không rỗng; chạy lại reset-d8pkg-trial.ps1 để tạo mới");
        String accountsPath = System.getProperty("pk.d8pkg.trial.accounts");
        assertTrue(accountsPath != null && !accountsPath.isBlank(), "thiếu -Dpk.d8pkg.trial.accounts");

        String alphabet = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom random = new SecureRandom();
        StringBuilder password = new StringBuilder("Tk");
        for (int i = 0; i < 14; i++) {
            password.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        String hash = new BCryptPasswordEncoder().encode(password.toString());

        SixPackageItFixture.World w = fixture.create("trial", true, 1, hash);
        // hai xét nghiệm ngoài gói CÙNG GIÁ 80.000 để thử khoản phát sinh (thêm theo thứ tự tùy ý, ghép bằng lineId)
        fixture.addExtraLab(w, "PHATSINH_A", 80000);
        fixture.addExtraLab(w, "PHATSINH_B", 80000);
        LocalDate today = LocalDate.now(clock);
        int days = 0;
        for (LocalDate d = today; !d.isAfter(today.plusDays(9)); d = d.plusDays(1)) {
            fixture.allocateAllDay(w, d);
            fixture.openTrialSlots(w, d);
            days++;
        }

        List<String> lines = new ArrayList<>();
        lines.add("# Tài khoản thử D8-PKG (DB cô lập pk_d8pkg_trial). Dữ liệu giả. KHÔNG commit, KHÔNG gửi đi.");
        lines.add("# Cùng một mật khẩu cho mọi tài khoản. Sinh lúc: " + java.time.LocalDateTime.now(clock));
        lines.add("password=" + password);
        lines.add("");
        lines.add("# Vai trò | đăng nhập (email hoặc SĐT với web bệnh nhân; email với dashboard) | ghi chú");
        lines.add("ADMIN       | admin@d8pkg-trial.test | dashboard");
        lines.add("LE_TAN      | letan@d8pkg-trial.test | dashboard");
        lines.add("BENH_NHAN   | benhnhan@d8pkg-trial.test hoặc " + SixPackageItFixture.TRIAL_PATIENT_PHONE + " | web bệnh nhân; có 6 hồ sơ liên kết đã xác thực (Bệnh nhân thử 1–6)");
        lines.add("BENH_NHAN   | nguoila@d8pkg-trial.test | không liên kết hồ sơ nào (kiểm 403)");
        for (String group : SixPackageItFixture.GROUPS) {
            String dept = SixPackageItFixture.GROUP_DEPT.get(group);
            for (int i = 0; i < 2; i++) {
                lines.add("BAC_SI      | bs" + group.toLowerCase() + i + "@d8pkg-trial.test | khoa " + dept + ", nhóm " + group + ": "
                        + SixPackageItFixture.TRIAL_DOCTORS.get(group).get(i));
            }
        }
        for (int i = 0; i < 2; i++) {
            lines.add("BAC_SI      | bsxn" + i + "@d8pkg-trial.test | khoa XN (Xét nghiệm): " + SixPackageItFixture.TRIAL_DOCTORS.get("XN").get(i));
        }
        Files.write(Path.of(accountsPath), lines, StandardCharsets.UTF_8);

        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM dich_vu_kham WHERE ma_dich_vu LIKE 'IT6G-PHATSINH_%'", Long.class));
        assertEquals(6, jdbc.queryForObject("SELECT COUNT(*) FROM dich_vu_kham WHERE loai = 'DICH_VU' AND id_phien_ban_hien_hanh IS NOT NULL", Long.class));
        assertEquals(days * 6 * 32, jdbc.queryForObject("SELECT COUNT(*) FROM suat_goi_kham", Long.class));
    }
}

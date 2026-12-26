package com.dcm.demo.service.account;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Patient;
import com.dcm.demo.model.Relationship;
import com.dcm.demo.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.IncorrectResultSizeDataAccessException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CODEX-REVIEW-FIX: quy tắc chung xác định hồ sơ chính chủ ({@link OwnerPhoneService#ownerPatient}) dùng cho đăng nhập mật
 * khẩu, OTP, /api/patients/me và /api/appointments/me. Không DB: tra theo số là một hàm giả, đếm số lần gọi.
 */
class OwnerPatientRuleTest {
    private static final String PHONE = "0900000100";
    private User account;
    private Patient own;
    private Patient someoneElse;
    private final Map<String, Patient> byPhone = new HashMap<>();
    private final AtomicInteger lookups = new AtomicInteger();
    private final Function<String, Patient> lookup = phone -> {
        lookups.incrementAndGet();
        return byPhone.get(phone);
    };

    @BeforeEach
    void setUp() {
        account = user(10, PHONE);
        own = patient(100);
        someoneElse = patient(200);
    }

    private static User user(int id, String phone) {
        User user = new User();
        user.setId(id);
        user.setPhone(phone);
        user.setRelationships(new ArrayList<>());
        return user;
    }

    private static Patient patient(int id) {
        Patient patient = new Patient();
        patient.setId(id);
        patient.setPhone(PHONE);
        return patient;
    }

    private static Relationship link(User user, Patient patient, String relational, Boolean verified) {
        Relationship link = new Relationship();
        link.setUser(user);
        link.setPatient(patient);
        link.setRelational(relational);
        link.setVerified(verified);
        return link;
    }

    private void links(Relationship... links) {
        account.setRelationships(new ArrayList<>(List.of(links)));
    }

    private void expectConflict() {
        assertThatThrownBy(() -> OwnerPhoneService.ownerPatient(account, lookup))
                .isInstanceOf(AppException.class)
                .satisfies(e -> assertThat(((AppException) e).getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT));
    }

    // ---------------------------------------------------------------- BAN_THAN hợp lệ được ưu tiên, không tra theo số

    @Test
    void validSelfLinkWinsAndThePhoneIsNeverLookedUp() {
        byPhone.put(PHONE, someoneElse);              // số đang trùng hồ sơ của người khác
        links(link(account, own, "BAN_THAN", true), link(account, someoneElse, null, true));
        assertThat(OwnerPhoneService.ownerPatient(account, lookup)).isSameAs(own);
        assertThat(lookups).hasValue(0);
    }

    @Test
    void conflictingSelfLinksAre409WithoutFallingBackToThePhone() {
        byPhone.put(PHONE, own);
        links(link(account, own, "BAN_THAN", false));                                         // chưa xác thực
        expectConflict();
        links(link(account, own, "BAN_THAN", null));                                          // trạng thái NULL
        expectConflict();
        links(link(account, own, "BAN_THAN", true), link(account, someoneElse, "BAN_THAN", true)); // hai liên kết
        expectConflict();
        links(link(user(11, "0900000999"), own, "BAN_THAN", true));                            // liên kết của tài khoản khác
        expectConflict();
        assertThat(lookups).hasValue(0);
    }

    // ---------------------------------------------------------------- tài khoản cũ chưa có BAN_THAN

    @Test
    void legacyAccountWithAValidLegacyLinkToTheSameProfileUsesThePhoneMatch() {
        byPhone.put(PHONE, own);
        links(link(account, own, null, true));
        assertThat(OwnerPhoneService.ownerPatient(account, lookup)).isSameAs(own);
        links(link(account, own, "  ", true));                                                // vai_tro rỗng
        assertThat(OwnerPhoneService.ownerPatient(account, lookup)).isSameAs(own);
    }

    @Test
    void phoneMatchingOnlySomeoneElsesProfileIs409() {
        byPhone.put(PHONE, someoneElse);
        links();                                                                              // không có liên kết nào
        expectConflict();
        links(link(account, own, null, true));                                                // liên kết cũ tới hồ sơ KHÁC
        expectConflict();
        links(link(account, someoneElse, "NGUOI_THAN", true));                                // liên kết người thân
        expectConflict();
        links(link(account, someoneElse, null, false));                                       // liên kết cũ chưa xác thực
        expectConflict();
        links(link(account, someoneElse, null, null));
        expectConflict();
        links(link(user(11, "0900000999"), someoneElse, null, true));                          // liên kết cũ của tài khoản khác
        expectConflict();
    }

    @Test
    void matchingPhoneCannotBreakATieBetweenDifferentLegacyProfiles() {
        byPhone.put(PHONE, own);
        links(link(account, own, null, true), link(account, someoneElse, "", true));
        expectConflict();
    }

    @Test
    void ambiguousPhoneIs409AndMissingProfileOrPhoneIsNull() {
        links(link(account, own, null, true));
        Function<String, Patient> duplicate = phone -> {
            throw new IncorrectResultSizeDataAccessException(1, 2);
        };
        assertThatThrownBy(() -> OwnerPhoneService.ownerPatient(account, duplicate))
                .isInstanceOf(AppException.class)
                .satisfies(e -> assertThat(((AppException) e).getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_PATIENT_LINK_CONFLICT));

        assertThat(OwnerPhoneService.ownerPatient(account, lookup)).isNull();                 // không có hồ sơ theo số
        account.setPhone(null);
        assertThat(OwnerPhoneService.ownerPatient(account, lookup)).isNull();
        account.setPhone(" ");
        assertThat(OwnerPhoneService.ownerPatient(account, lookup)).isNull();
        account.setRelationships(null);
        account.setPhone(PHONE);
        byPhone.put(PHONE, own);
        expectConflict();                                                                     // relationships NULL, không liên kết cũ
    }
}

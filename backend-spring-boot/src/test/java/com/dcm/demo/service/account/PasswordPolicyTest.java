package com.dcm.demo.service.account;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ACCOUNT-GUARD-1: chính sách mật khẩu mới (≥ 15 ký tự, ≤ 72 byte UTF-8, không trim) và giới hạn BCrypt đang dùng. */
class PasswordPolicyTest {

    private static void assertRejected(String password, ErrorCode code) {
        assertThatThrownBy(() -> PasswordPolicy.requireValidNewPassword(password))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    @Test
    void minimumIsFifteenCharactersAndNullOrEmptyIsRejected() {
        assertRejected(null, ErrorCode.PASSWORD_TOO_SHORT);
        assertRejected("", ErrorCode.PASSWORD_TOO_SHORT);
        assertRejected("a".repeat(14), ErrorCode.PASSWORD_TOO_SHORT);
        assertThatCode(() -> PasswordPolicy.requireValidNewPassword("a".repeat(15))).doesNotThrowAnyException();
    }

    @Test
    void whitespaceIsCountedNotTrimmed() {
        assertThatCode(() -> PasswordPolicy.requireValidNewPassword("   abcdefghijk  ")).doesNotThrowAnyException(); // 16 ký tự
        assertRejected("  abcdefghijk ", ErrorCode.PASSWORD_TOO_SHORT);                                          // 14 ký tự
    }

    @Test
    void lengthIsCountedInCodePointsNotUtf16Units() {
        String sevenEmoji = "😀".repeat(7) + "a";       // 15 đơn vị UTF-16 nhưng 8 ký tự
        assertThat(sevenEmoji.length()).isEqualTo(15);
        assertRejected(sevenEmoji, ErrorCode.PASSWORD_TOO_SHORT);
        assertThatCode(() -> PasswordPolicy.requireValidNewPassword("Mậtkhẩumớiđủdài")).doesNotThrowAnyException(); // 15 ký tự có dấu
    }

    @Test
    void maximumIsSeventyTwoUtf8BytesIncludingMultibyteCharacters() {
        assertThatCode(() -> PasswordPolicy.requireValidNewPassword("a".repeat(72))).doesNotThrowAnyException();
        assertRejected("a".repeat(73), ErrorCode.PASSWORD_TOO_LONG);
        String vietnamese = "ệ".repeat(25);             // 25 ký tự, 75 byte
        assertThat(vietnamese.getBytes(StandardCharsets.UTF_8)).hasSize(75);
        assertRejected(vietnamese, ErrorCode.PASSWORD_TOO_LONG);
    }

    @Test
    void policyLimitMatchesTheBcryptEncoderInUse() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();   // cùng lớp/mặc định SecurityConfig.passwordEncoder()
        String max = "b".repeat(PasswordPolicy.MAX_BYTES);
        assertThat(encoder.matches(max, encoder.encode(max))).isTrue();
        // Spring Security 6.5.x từ chối đầu vào > 72 byte; policy chặn trước để trả lỗi nghiệp vụ, không để encoder ném 500
        assertThatThrownBy(() -> encoder.encode("b".repeat(PasswordPolicy.MAX_BYTES + 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

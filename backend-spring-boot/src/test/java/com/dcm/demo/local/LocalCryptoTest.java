package com.dcm.demo.local;

import com.dcm.demo.config.aes.ApplicationContextProvider;
import com.dcm.demo.config.aes.CryptoConverter;
import com.dcm.demo.local.LocalConfigGuard.LocalIsolationException;
import com.google.crypto.tink.DeterministicAead;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Mã hóa local: chỉ dùng khóa ngẫu nhiên sinh trong bộ nhớ; không đọc, so sánh hay sử dụng khóa hiện có.
 */
class LocalCryptoTest {

    private static final byte[] AAD = new byte[0];

    @Test
    void roundTripWithInMemoryLocalKey() throws Exception {
        DeterministicAead daead = LocalDaeadFactory.fromBase64(LocalBeanReplacementTest.randomB64(64));
        byte[] plaintext = "pk-local-test-plaintext".getBytes(StandardCharsets.UTF_8);
        byte[] ciphertext = daead.encryptDeterministically(plaintext, AAD);
        assertThat(ciphertext).isNotEqualTo(plaintext);
        assertThat(daead.decryptDeterministically(ciphertext, AAD)).isEqualTo(plaintext);
        assertThat(daead.encryptDeterministically(plaintext, AAD)).isEqualTo(ciphertext);
    }

    @Test
    void differentKeyCannotDecrypt() throws Exception {
        DeterministicAead first = LocalDaeadFactory.fromBase64(LocalBeanReplacementTest.randomB64(64));
        DeterministicAead second = LocalDaeadFactory.fromBase64(LocalBeanReplacementTest.randomB64(64));
        byte[] ciphertext = first.encryptDeterministically("pk-local".getBytes(StandardCharsets.UTF_8), AAD);
        assertThatThrownBy(() -> second.decryptDeterministically(ciphertext, AAD))
                .isInstanceOf(GeneralSecurityException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {16, 32, 48, 63, 65, 128})
    void wrongKeyLengthIsRejected(int length) {
        String key = LocalBeanReplacementTest.randomB64(length);
        assertThatThrownBy(() -> LocalDaeadFactory.fromBase64(key))
                .isInstanceOf(LocalIsolationException.class)
                .hasMessageContaining("64 byte")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(key));
    }

    @Test
    void invalidBase64IsRejected() {
        assertThatThrownBy(() -> LocalDaeadFactory.fromBase64("not*valid*base64!"))
                .isInstanceOf(LocalIsolationException.class)
                .hasMessageContaining("Base64");
    }

    @Test
    void missingOrBlankKeyIsRejected() {
        assertThatThrownBy(() -> LocalDaeadFactory.fromBase64(null)).isInstanceOf(LocalIsolationException.class);
        assertThatThrownBy(() -> LocalDaeadFactory.fromBase64("   ")).isInstanceOf(LocalIsolationException.class);
        assertThatThrownBy(() -> LocalDaeadFactory.create(new MockEnvironment())).isInstanceOf(LocalIsolationException.class);
    }

    @Test
    void unresolvablePlaceholderIsRejected() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty(LocalDaeadFactory.KEY_PROPERTY, "${PK_LOCAL_TEST_UNDEFINED_VARIABLE}");
        assertThatThrownBy(() -> LocalDaeadFactory.create(env))
                .isInstanceOf(LocalIsolationException.class)
                .hasMessageContaining(LocalDaeadFactory.KEY_PROPERTY);
    }

    @Test
    void cryptoConverterUsesLocalBeanInMinimalContext() {
        Map<String, Object> properties = LocalBeanReplacementTest.goodProperties();
        String keyBase64 = (String) properties.get(LocalDaeadFactory.KEY_PROPERTY);

        LocalBeanReplacementTest.runner(properties, LocalBeanReplacementTest::registerRealLikeDefinitions)
                .withBean(ApplicationContextProvider.class)
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getBeansOfType(DeterministicAead.class)).hasSize(1);

                    CryptoConverter converter = new CryptoConverter();
                    String plaintext = "pk-local-test-value";
                    String column = converter.convertToDatabaseColumn(plaintext);
                    assertThat(column).isNotEqualTo(plaintext);
                    assertThat(converter.convertToEntityAttribute(column)).isEqualTo(plaintext);

                    // Bản mã giải được bằng đúng khóa local đã cấu hình, không giải được bằng khóa khác.
                    byte[] ciphertext = Base64.getDecoder().decode(column);
                    assertThat(LocalDaeadFactory.fromBase64(keyBase64).decryptDeterministically(ciphertext, AAD))
                            .isEqualTo(plaintext.getBytes(StandardCharsets.UTF_8));
                    DeterministicAead other = LocalDaeadFactory.fromBase64(LocalBeanReplacementTest.randomB64(64));
                    assertThatThrownBy(() -> other.decryptDeterministically(ciphertext, AAD))
                            .isInstanceOf(GeneralSecurityException.class);
                });
    }
}
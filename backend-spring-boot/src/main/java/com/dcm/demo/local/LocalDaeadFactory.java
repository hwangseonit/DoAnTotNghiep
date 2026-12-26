package com.dcm.demo.local;

import com.dcm.demo.local.LocalConfigGuard.LocalIsolationException;
import com.google.crypto.tink.DeterministicAead;
import com.google.crypto.tink.subtle.AesSiv;
import org.springframework.core.env.Environment;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Base64;

/**
 * Tạo {@link DeterministicAead} (AES-SIV) cho profile local từ khóa riêng của local.
 *
 * <p>Khóa đọc từ thuộc tính {@value #KEY_PROPERTY} (Base64, đúng {@value #KEY_LENGTH_BYTES} byte).
 * Thiếu/sai khóa → dừng; không có fallback, không sinh khóa mới. CryptoConverter lấy bean này theo kiểu
 * qua ApplicationContextProvider.getBean(DeterministicAead.class) sau khi definition thật bị gỡ.
 *
 * <p>CHƯA XÁC MINH: constructor {@code AesSiv(byte[])} của tink 1.13.0 và tính tương thích với CryptoConverter
 * cho tới khi compile/test.
 */
public final class LocalDaeadFactory {

    public static final String KEY_PROPERTY = "pk.local.daead-key-b64";
    public static final int KEY_LENGTH_BYTES = 64;

    private LocalDaeadFactory() {
    }

    public static DeterministicAead create(Environment environment) {
        return fromKey(decodeKey(environment));
    }

    public static DeterministicAead fromBase64(String keyBase64) {
        return fromKey(decodeBase64Key(keyBase64));
    }

    static byte[] decodeKey(Environment environment) {
        String keyBase64;
        try {
            keyBase64 = environment.getProperty(KEY_PROPERTY);
        } catch (RuntimeException e) {
            throw new LocalIsolationException(KEY_PROPERTY + " không phân giải được giá trị");
        }
        return decodeBase64Key(keyBase64);
    }

    static byte[] decodeBase64Key(String keyBase64) {
        if (keyBase64 == null || keyBase64.isBlank()) {
            throw new LocalIsolationException(KEY_PROPERTY + " thiếu hoặc rỗng");
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(keyBase64.trim());
        } catch (IllegalArgumentException e) {
            throw new LocalIsolationException(KEY_PROPERTY + " không phải Base64 hợp lệ");
        }
        if (key.length != KEY_LENGTH_BYTES) {
            Arrays.fill(key, (byte) 0);
            throw new LocalIsolationException(KEY_PROPERTY + " phải giải mã ra đúng " + KEY_LENGTH_BYTES + " byte");
        }
        return key;
    }

    private static DeterministicAead fromKey(byte[] key) {
        try {
            return new AesSiv(key);
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new LocalIsolationException("không khởi tạo được AES-SIV local");
        }
    }
}
package com.dcm.demo.service.otp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * OTP-Redis-IT-PREP: hồ sơ ownership — KHÔNG kết nối Redis. Chứng minh hồ sơ mới (CreateNew) được ghi trước khi trả
 * về, key được đăng ký bền TRƯỚC lệnh ghi, key ngoài phạm vi bị từ chối, lỗi ghi hồ sơ chặn lệnh ghi, và hồ sơ chỉ
 * chứa tên key/trạng thái. "Lệnh ghi" ở đây là thao tác giả; không chứng minh lệnh Redis thật.
 */
class OtpRedisItOwnershipTest {
    static final String RUN_ID = "3f9c0a1b2d4e";
    static final String PREFIX = "pk:otp:it:" + RUN_ID + ":v1:";
    static final String KEY = PREFIX + "LOGIN:{0910000001}:ch";
    static final String PASSWORD = "mat-khau-gia-cho-test";

    @TempDir
    Path root;

    static OtpRedisItTarget.Settings settings() {
        return new OtpRedisItTarget.Settings("127.0.0.1", 16379, 7, null, PASSWORD);
    }

    /** Hồ sơ trong bộ nhớ; {@code fail} làm mọi lần ghi ném IOException. */
    static final class MemoryLog implements OtpRedisItOwnership.Log {
        final List<String> lines = new ArrayList<>();
        final AtomicBoolean fail = new AtomicBoolean();

        @Override
        public void append(String line) throws IOException {
            if (fail.get()) {
                throw new IOException("đĩa đầy (giả)");
            }
            lines.add(line);
        }
    }

    static List<String> read(OtpRedisItOwnership ownership) throws IOException {
        return Files.readAllLines(ownership.dir().resolve(OtpRedisItOwnership.FILE), StandardCharsets.UTF_8);
    }

    @Test
    void createWritesANewRecordWithRunTargetDbPrefixAndExpectedKeysButNoSecrets() throws IOException {
        OtpRedisItOwnership ownership = OtpRedisItOwnership.create(root, RUN_ID, "RedisOtpStoreIT", settings(), PREFIX);
        assertThat(ownership.dir()).isEqualTo(root.resolve("otp-redis-it-" + RUN_ID));
        List<String> lines = read(ownership);
        assertThat(lines).contains("run=" + RUN_ID, "label=RedisOtpStoreIT", "target=127.0.0.1:16379", "db=7",
                "prefix=" + PREFIX, "keys=" + PREFIX + "LOGIN:{09xxxxxxxx}:(ch|cnt|cd)", "state=OPENED");
        assertThat(String.join("\n", lines)).doesNotContain(PASSWORD);
    }

    @Test
    void anExistingRecordIsNeverOverwritten() throws IOException {
        OtpRedisItOwnership first = OtpRedisItOwnership.create(root, RUN_ID, "a", settings(), PREFIX);
        first.claim(KEY);
        List<String> before = read(first);
        assertThatThrownBy(() -> OtpRedisItOwnership.create(root, RUN_ID, "b", settings(), PREFIX))
                .isInstanceOf(UncheckedIOException.class);
        assertThat(read(first)).isEqualTo(before);
    }

    @Test
    void aMissingOrNonDirectoryRootIsRejected() throws IOException {
        assertThatThrownBy(() -> OtpRedisItOwnership.create(null, RUN_ID, "a", settings(), PREFIX))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> OtpRedisItOwnership.create(root.resolve("khong-ton-tai"), RUN_ID, "a", settings(), PREFIX))
                .isInstanceOf(IllegalStateException.class);
        Path file = Files.createFile(root.resolve("la-file"));
        assertThatThrownBy(() -> OtpRedisItOwnership.create(file, RUN_ID, "a", settings(), PREFIX))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void thePrefixMustBelongToTheRunId() {
        MemoryLog log = new MemoryLog();
        assertThatThrownBy(() -> new OtpRedisItOwnership(RUN_ID, "pk:otp:it:aaaaaaaaaaaa:v1:", log, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OtpRedisItOwnership(RUN_ID, RedisOtpStore.PREFIX, log, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aClaimIsDurableBeforeItReturns() throws IOException {
        OtpRedisItOwnership ownership = OtpRedisItOwnership.create(root, RUN_ID, "a", settings(), PREFIX);
        ownership.claim(KEY);
        assertThat(read(ownership)).contains("claim " + KEY);
        assertThat(ownership.isClaimed(KEY)).isTrue();
        ownership.claim(KEY);   // đăng ký lại: không ghi trùng
        assertThat(read(ownership).stream().filter(l -> l.equals("claim " + KEY))).hasSize(1);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "pk:otp:v1:LOGIN:{0910000001}:ch",                       // production
            "otp:0910000001",                                        // legacy
            "pk:otp:it:aaaaaaaaaaaa:v1:LOGIN:{0910000001}:ch",       // lượt IT khác
            PREFIX + "LOGIN:{0910000001}:x",                         // hậu tố lạ
            PREFIX + "REGISTER:{0910000001}:ch",                     // mục đích khác
            PREFIX + "LOGIN:{0810000001}:ch",                        // không phải SĐT giả 09
            PREFIX + "LOGIN:{091000000}:ch",                         // thiếu chữ số
            PREFIX + "LOGIN:{*}:ch",                                 // glob
            PREFIX + "*",
            PREFIX,
            PREFIX + "LOGIN:{0910000001}:ch\n",                      // ký tự điều khiển
            " " + PREFIX + "LOGIN:{0910000001}:ch"})
    void keysOutsideTheRunScopeAreRejectedAndNotRecorded(String key) {
        MemoryLog log = new MemoryLog();
        OtpRedisItOwnership ownership = new OtpRedisItOwnership(RUN_ID, PREFIX, log, null);
        AtomicInteger writes = new AtomicInteger();
        assertThatThrownBy(() -> ownership.claim(key)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ownership.write(List.of(String.valueOf(key)), writes::incrementAndGet))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ownership.requireOwned(key)).isInstanceOf(IllegalArgumentException.class);
        assertThat(writes).hasValue(0);
        assertThat(log.lines).isEmpty();
    }

    @Test
    void theClaimIsRecordedBeforeTheWriteRuns() {
        MemoryLog log = new MemoryLog();
        OtpRedisItOwnership ownership = new OtpRedisItOwnership(RUN_ID, PREFIX, log, null);
        String cnt = PREFIX + "LOGIN:{0910000001}:cnt";
        String result = ownership.write(List.of(KEY, cnt), () -> {
            log.lines.add("<ghi-redis-gia>");
            return "ok";
        });
        assertThat(result).isEqualTo("ok");
        assertThat(log.lines).containsExactly("claim " + KEY, "claim " + cnt, "<ghi-redis-gia>");
    }

    @Test
    void aFailedOwnershipWriteBlocksTheRedisWrite() {
        MemoryLog log = new MemoryLog();
        OtpRedisItOwnership ownership = new OtpRedisItOwnership(RUN_ID, PREFIX, log, null);
        AtomicInteger writes = new AtomicInteger();
        log.fail.set(true);
        assertThatThrownBy(() -> ownership.write(List.of(KEY), writes::incrementAndGet))
                .isInstanceOf(UncheckedIOException.class).hasMessageContaining("ghi hồ sơ ownership thất bại");
        assertThat(writes).hasValue(0);
        assertThat(ownership.isClaimed(KEY)).isFalse();
        assertThatThrownBy(() -> ownership.requireOwned(KEY)).isInstanceOf(IllegalStateException.class);

        log.fail.set(false);
        ownership.write(List.of(KEY), writes::incrementAndGet);
        assertThat(writes).hasValue(1);
        assertThat(ownership.isClaimed(KEY)).isTrue();
    }

    @Test
    void aFailureOnTheSecondKeyStillBlocksTheWrite() {
        AtomicInteger writes = new AtomicInteger();
        OtpRedisItOwnership.Log failSecond = new OtpRedisItOwnership.Log() {
            int calls;

            @Override
            public void append(String line) throws IOException {
                if (++calls == 2) throw new IOException("lỗi giả");
            }
        };
        OtpRedisItOwnership partial = new OtpRedisItOwnership(RUN_ID, PREFIX, failSecond, null);
        String cnt = PREFIX + "LOGIN:{0910000001}:cnt";
        assertThatThrownBy(() -> partial.write(List.of(KEY, cnt), writes::incrementAndGet))
                .isInstanceOf(UncheckedIOException.class);
        assertThat(writes).as("lệnh ghi không chạy khi một key chưa đăng ký được").hasValue(0);
        assertThat(partial.isClaimed(KEY)).as("key đầu đã ghi hồ sơ (chưa tạo, vô hại)").isTrue();
        assertThat(partial.isClaimed(cnt)).isFalse();
    }

    @Test
    void cleanupNotesRequireOwnershipAndTheRecordHoldsOnlyKeyNamesAndStates() throws IOException {
        OtpRedisItOwnership ownership = OtpRedisItOwnership.create(root, RUN_ID, "a", settings(), PREFIX);
        assertThatThrownBy(() -> ownership.noteDeleted(KEY)).isInstanceOf(IllegalStateException.class);
        for (String key : ownership.phoneKeys("0910000001")) {
            ownership.claim(key);
            ownership.noteDeleted(key);
        }
        ownership.noteLeftover(PREFIX + "LOGIN:{0910000002}:ch", "unclaimed");
        assertThatThrownBy(() -> ownership.noteLeftover("pk:otp:v1:LOGIN:{0910000002}:ch", "unclaimed"))
                .isInstanceOf(IllegalArgumentException.class);
        ownership.noteState("ABANDONED", "lý do\nxuống dòng; " + PASSWORD.length() + " ký tự <script>");
        ownership.noteState("CLEANED", null);

        Pattern allowed = Pattern.compile("^(# .*|run=[0-9a-f]{12}|label=.*|target=127\\.0\\.0\\.1:16379|db=\\d+|prefix=\\S+"
                + "|keys=\\S+|created=\\S+|state=[A-Z_]+( reason=[^\\n]*)?|(claim|deleted) " + Pattern.quote(PREFIX)
                + "LOGIN:\\{09\\d{8}\\}:(ch|cnt|cd)|leftover unclaimed " + Pattern.quote(PREFIX) + "\\S+)$");
        List<String> lines = read(ownership);
        assertThat(lines).allMatch(l -> allowed.matcher(l).matches(), "chỉ dòng tên key/trạng thái");
        assertThat(String.join("\n", lines)).doesNotContain(PASSWORD).doesNotContain("<script>");
        assertThat(lines).contains("state=CLEANED");
    }

    @Test
    void phoneKeysAreTheThreeOwnedKeysOfAFakePhone() {
        OtpRedisItOwnership ownership = new OtpRedisItOwnership(RUN_ID, PREFIX, new MemoryLog(), null);
        assertThat(ownership.phoneKeys("0910000001")).containsExactly(PREFIX + "LOGIN:{0910000001}:ch",
                PREFIX + "LOGIN:{0910000001}:cnt", PREFIX + "LOGIN:{0910000001}:cd");
        assertThatThrownBy(() -> ownership.phoneKeys("0810000001")).isInstanceOf(IllegalArgumentException.class);
        assertThatCode(() -> ownership.claim(PREFIX + "LOGIN:{0910000001}:cd")).doesNotThrowAnyException();
    }
}

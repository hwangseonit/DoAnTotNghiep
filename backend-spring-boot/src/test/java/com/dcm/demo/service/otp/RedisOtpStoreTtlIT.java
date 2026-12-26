package com.dcm.demo.service.otp;

import com.dcm.demo.service.otp.OtpStore.IssueStatus;
import com.dcm.demo.service.otp.OtpStore.VerifyStatus;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.DataType;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static com.dcm.demo.service.otp.OtpPurpose.LOGIN;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * OTP-Redis-IT-PREP: quan sát THẬT TTL production trên Redis (T1 cooldown 60 s, T2 challenge 300 s) — VIẾT, CHƯA CHẠY.
 * Cần thêm opt-in {@code -Dpk.otp.redis.it.wait=true}; hai ca độc lập, tổng khoảng 6 phút. Cửa sổ cấp mã 3 600 s (T3)
 * KHÔNG có ở đây: mặc định NOT RUN; chỉ có bằng chứng PTTL ban đầu và hành vi hết hạn với TTL ngắn ở
 * {@link RedisOtpStoreIT}.
 */
@EnabledIfSystemProperty(named = OtpRedisItTarget.ENABLE_PROPERTY, matches = "true")
@EnabledIfSystemProperty(named = OtpRedisItTarget.WAIT_PROPERTY, matches = "true")
class RedisOtpStoreTtlIT {
    static final String CODE = "123456";
    static final String OTHER_CODE = "654321";

    private static OtpRedisItRun run;

    @BeforeAll
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    static void openRun() {
        run = OtpRedisItRun.open(RedisOtpStoreTtlIT.class.getSimpleName());
    }

    @AfterAll
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    static void closeRun() {
        if (run != null) {
            run.close();
        }
    }

    static String hash(String id, String code) {
        return OtpChallengeService.hash(id, code);
    }

    /** T1: cooldown production hết hạn sau khoảng 60 s; challenge vẫn còn; cấp lại được, counter giữ TTL cửa sổ. */
    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    void productionCooldownExpiresAfterSixtySeconds() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = UUID.randomUUID().toString();
            long start = System.nanoTime();
            assertThat(c.store().issue(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(IssueStatus.OK);
            long cntTtl = c.pttl(p, "cnt");
            assertThat(c.pttl(p, "cd")).isGreaterThan(55_000L);
            String other = UUID.randomUUID().toString();
            assertThat(c.store().issue(LOGIN, p, other, hash(other, CODE)).status()).isEqualTo(IssueStatus.COOLDOWN);

            assertThat(c.awaitGone(p, "cd", Duration.ofSeconds(75), Duration.ofMillis(500)))
                    .as("cooldown production hết hạn").isTrue();
            long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
            assertThat(elapsedMs).as("cooldown không hết hạn sớm").isGreaterThanOrEqualTo(55_000L);
            assertThat(c.type(p, "ch")).as("challenge 300 s vẫn còn").isEqualTo(DataType.HASH);

            assertThat(c.store().issue(LOGIN, p, other, hash(other, CODE)).status()).isEqualTo(IssueStatus.OK);
            assertThat(c.get(p, "cnt")).isEqualTo("2");
            assertThat(c.pttl(p, "cnt")).isPositive().isLessThan(cntTtl);
        });
    }

    /** T2: challenge production còn hiệu lực tới gần 300 s (sai mã không kéo dài TTL), sau đó hết hạn → NONE. */
    @Test
    @Timeout(value = 400, unit = TimeUnit.SECONDS)
    void productionChallengeExpiresAfterThreeHundredSeconds() throws Throwable {
        run.inCase(c -> {
            String p = c.phone();
            String id = UUID.randomUUID().toString();
            long start = System.nanoTime();
            assertThat(c.store().issue(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(IssueStatus.OK);

            long deadline = start + Duration.ofSeconds(320).toNanos();
            while (c.pttl(p, "ch") > 5_000L) {
                assertThat(System.nanoTime()).as("chờ PTTL challenge xuống dưới 5 s").isLessThan(deadline);
                Thread.sleep(1_000L);
            }
            long before = c.pttl(p, "ch");
            assertThat(before).as("challenge còn hiệu lực gần cuối TTL").isPositive();
            assertThat(c.store().verify(LOGIN, p, id, hash(id, OTHER_CODE)).status()).isEqualTo(VerifyStatus.WRONG);
            assertThat(c.pttl(p, "ch")).as("sai mã không kéo dài TTL").isLessThanOrEqualTo(before);

            assertThat(c.awaitGone(p, "ch", Duration.ofSeconds(20), Duration.ofMillis(200)))
                    .as("challenge production hết hạn").isTrue();
            long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
            assertThat(elapsedMs).as("challenge không hết hạn sớm").isGreaterThanOrEqualTo(295_000L);
            assertThat(c.store().verify(LOGIN, p, id, hash(id, CODE)).status()).isEqualTo(VerifyStatus.NONE);
        });
    }
}

package com.dcm.demo.local;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Đích DB thử D8-PKG: chấp nhận đúng một cặp (pk_d8pkg_trial / pk_d8pkg_trial_app) CHỈ khi có cờ; không bao giờ lẫn với pk_local. */
class LocalConfigGuardTrialTargetTest {
    private static final String TRIAL_URL = "jdbc:mysql://127.0.0.1:13306/pk_d8pkg_trial?useUnicode=true&serverTimezone=Asia/Ho_Chi_Minh";
    private static final String TRIAL_USER = "pk_d8pkg_trial_app";

    @Test
    void trialPairWithFlagPasses() {
        MockEnvironment env = LocalConfigGuardTest.testEnv("spring.datasource.url", TRIAL_URL, "spring.datasource.username", TRIAL_USER,
                LocalConfigGuard.TRIAL_TARGET_KEY, LocalConfigGuard.TRIAL_TARGET_VALUE, "spring.data.redis.database", "9");
        assertThatCode(() -> LocalConfigGuard.validateEnvironment(env)).doesNotThrowAnyException();
    }

    @Test
    void trialRedisDatabaseMustBeExplicitAndExactlyNine() {
        MockEnvironment env = LocalConfigGuardTest.testEnv("spring.datasource.url", TRIAL_URL, "spring.datasource.username", TRIAL_USER,
                LocalConfigGuard.TRIAL_TARGET_KEY, LocalConfigGuard.TRIAL_TARGET_VALUE);
        assertThatThrownBy(() -> LocalConfigGuard.validateEnvironment(env))
                .hasMessageContaining("spring.data.redis.database");
        for (String database : new String[]{"0", "8", "10", "invalid", ""}) {
            env.setProperty("spring.data.redis.database", database);
            assertThatThrownBy(() -> LocalConfigGuard.validateEnvironment(env))
                    .hasMessageContaining("spring.data.redis.database");
        }
    }

    @Test
    void trialPairWithoutFlagIsRejected() {
        MockEnvironment env = LocalConfigGuardTest.testEnv("spring.datasource.url", TRIAL_URL, "spring.datasource.username", TRIAL_USER);
        assertThatThrownBy(() -> LocalConfigGuard.validateEnvironment(env)).isInstanceOf(LocalConfigGuard.LocalIsolationException.class)
                .hasMessageContaining("pk_local");
    }

    @Test
    void pkLocalPairIsRejectedWhenTrialFlagIsSet() {
        MockEnvironment env = LocalConfigGuardTest.testEnv(LocalConfigGuard.TRIAL_TARGET_KEY, LocalConfigGuard.TRIAL_TARGET_VALUE);
        assertThatThrownBy(() -> LocalConfigGuard.validateEnvironment(env)).isInstanceOf(LocalConfigGuard.LocalIsolationException.class)
                .hasMessageContaining("pk_d8pkg_trial");
    }

    @Test
    void mixedUserIsRejected() {
        MockEnvironment env = LocalConfigGuardTest.testEnv("spring.datasource.url", TRIAL_URL, LocalConfigGuard.TRIAL_TARGET_KEY,
                LocalConfigGuard.TRIAL_TARGET_VALUE);
        assertThatThrownBy(() -> LocalConfigGuard.validateEnvironment(env)).isInstanceOf(LocalConfigGuard.LocalIsolationException.class)
                .hasMessageContaining("pk_d8pkg_trial_app");
    }

    @Test
    void otherTrialTargetValueIsRejected() {
        MockEnvironment env = LocalConfigGuardTest.testEnv(LocalConfigGuard.TRIAL_TARGET_KEY, "pk_local");
        assertThatThrownBy(() -> LocalConfigGuard.validateEnvironment(env)).isInstanceOf(LocalConfigGuard.LocalIsolationException.class)
                .hasMessageContaining(LocalConfigGuard.TRIAL_TARGET_KEY);
    }

    @Test
    void trialUrlOnOtherPortOrSchemaIsRejected() {
        for (String url : new String[]{"jdbc:mysql://127.0.0.1:13306/pk_local", "jdbc:mysql://127.0.0.1:3306/pk_d8pkg_trial",
                "jdbc:mysql://127.0.0.1:13306/pk_d8pkg_trial_x", "jdbc:mysql://localhost:13306/pk_d8pkg_trial"}) {
            MockEnvironment env = LocalConfigGuardTest.testEnv("spring.datasource.url", url, "spring.datasource.username", TRIAL_USER,
                    LocalConfigGuard.TRIAL_TARGET_KEY, LocalConfigGuard.TRIAL_TARGET_VALUE);
            assertThatThrownBy(() -> LocalConfigGuard.validateEnvironment(env)).isInstanceOf(LocalConfigGuard.LocalIsolationException.class);
        }
    }
}

package com.dcm.demo.local;

import com.dcm.demo.local.LocalConfigGuard.LocalIsolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit test cho LocalConfigGuard bằng MockEnvironment; không tạo context, không kết nối. */
class LocalConfigGuardTest {

    private static final String RUNTIME_LOCAL_SOURCE =
            "Config resource 'file [C:/pk/local-dev/application-local.yml]' via location 'file:C:/pk/local-dev/application-local.yml'";
    private static final String CLASSPATH_APP_SOURCE =
            "Config resource 'class path resource [application.yml]' via location 'optional:classpath:/'";
    private static final String CLASSPATH_PROFILE_SOURCE =
            "Config resource 'class path resource [application-local.yml]' via location 'optional:classpath:/'";

    private static final String[] LOCAL = {LocalConfigGuard.PROFILE};

    static MockEnvironment env(String[] profiles, String mode, Map<String, String> overrides, String... sourceNames) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        Map<String, Object> properties = new LinkedHashMap<>(LocalBeanReplacementTest.goodProperties());
        if (mode == null) {
            properties.remove(LocalConfigGuard.CONFIG_SOURCE_KEY);
        } else {
            properties.put(LocalConfigGuard.CONFIG_SOURCE_KEY, mode);
        }
        overrides.forEach((key, value) -> {
            if (value == null) {
                properties.remove(key);
            } else {
                properties.put(key, value);
            }
        });
        properties.forEach((key, value) -> env.setProperty(key, String.valueOf(value)));
        for (String sourceName : sourceNames) {
            env.getPropertySources().addLast(new MapPropertySource(sourceName, Map.of()));
        }
        return env;
    }

    static MockEnvironment testEnv(String... keyValues) {
        return env(LOCAL, LocalConfigGuard.CONFIG_SOURCE_TEST, kv(keyValues));
    }

    static Map<String, String> kv(String... keyValues) {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put(keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    @Test
    void validTestConfigurationPasses() {
        assertThatCode(() -> LocalConfigGuard.validateEnvironment(testEnv())).doesNotThrowAnyException();
    }

    @Test
    void validTestConfigurationWithTestClasspathYmlPasses() {
        MockEnvironment env = env(LOCAL, LocalConfigGuard.CONFIG_SOURCE_TEST, Map.of(), CLASSPATH_APP_SOURCE);
        assertThatCode(() -> LocalConfigGuard.validateEnvironment(env)).doesNotThrowAnyException();
    }

    @Test
    void validRuntimeConfigurationPasses() {
        MockEnvironment env = env(LOCAL, LocalConfigGuard.CONFIG_SOURCE_RUNTIME, Map.of(), RUNTIME_LOCAL_SOURCE);
        assertThatCode(() -> LocalConfigGuard.validateEnvironment(env)).doesNotThrowAnyException();
    }

    @Test
    void validateDdlPasses() {
        assertThatCode(() -> LocalConfigGuard.validateEnvironment(testEnv("spring.jpa.hibernate.ddl-auto", "validate")))
                .doesNotThrowAnyException();
    }

    @Test
    void createIsAllowedOnlyWithExplicitFlag() {
        MockEnvironment env = testEnv("spring.jpa.hibernate.ddl-auto", "create", LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY, "true");
        assertThatCode(() -> LocalConfigGuard.validateEnvironment(env)).doesNotThrowAnyException();
    }

    static Stream<Arguments> rejectedConfigurations() {
        return Stream.of(
                // Profile
                Arguments.of("không có profile", env(new String[0], "test", Map.of()), "active profiles"),
                Arguments.of("profile thừa", env(new String[] {"local", "dev"}, "test", Map.of()), "active profiles"),
                Arguments.of("profile khác", env(new String[] {"prod"}, "test", Map.of()), "active profiles"),
                // Nguồn cấu hình
                Arguments.of("thiếu config-source", env(LOCAL, null, Map.of()), LocalConfigGuard.CONFIG_SOURCE_KEY),
                Arguments.of("config-source lạ", env(LOCAL, "prod", Map.of()), LocalConfigGuard.CONFIG_SOURCE_KEY),
                Arguments.of("runtime thiếu application-local.yml", env(LOCAL, "runtime-local", Map.of()), "không thấy nguồn"),
                Arguments.of("runtime có application.yml classpath",
                        env(LOCAL, "runtime-local", Map.of(), RUNTIME_LOCAL_SOURCE, CLASSPATH_APP_SOURCE), "nguồn cấu hình ngoài"),
                Arguments.of("test có file profile classpath",
                        env(LOCAL, "test", Map.of(), CLASSPATH_APP_SOURCE, CLASSPATH_PROFILE_SOURCE), "nguồn cấu hình ngoài"),
                Arguments.of("devtools", env(LOCAL, "test", Map.of(), "devtools"), "devtools"),
                Arguments.of("springdoc", testEnv("springdoc.swagger-ui.path", "/swagger-ui"), "springdoc.swagger-ui.path"),
                // MySQL
                Arguments.of("datasource host", testEnv("spring.datasource.url", "jdbc:mysql://10.0.0.5:13306/pk_local"), "spring.datasource.url"),
                Arguments.of("datasource localhost", testEnv("spring.datasource.url", "jdbc:mysql://localhost:13306/pk_local"), "spring.datasource.url"),
                Arguments.of("datasource port", testEnv("spring.datasource.url", "jdbc:mysql://127.0.0.1:3306/pk_local"), "spring.datasource.url"),
                Arguments.of("datasource database", testEnv("spring.datasource.url", "jdbc:mysql://127.0.0.1:13306/pk_other"), "spring.datasource.url"),
                Arguments.of("datasource multi-host", testEnv("spring.datasource.url", "jdbc:mysql://127.0.0.1:13306,10.0.0.5:3306/pk_local"), "spring.datasource.url"),
                Arguments.of("datasource driver khác", testEnv("spring.datasource.url", "jdbc:postgresql://127.0.0.1:13306/pk_local"), "spring.datasource.url"),
                Arguments.of("datasource user", testEnv("spring.datasource.username", "root"), "spring.datasource.username"),
                Arguments.of("datasource password thiếu", testEnv("spring.datasource.password", null), "spring.datasource.password"),
                Arguments.of("datasource password rỗng", testEnv("spring.datasource.password", "   "), "spring.datasource.password"),
                Arguments.of("datasource password chưa phân giải",
                        testEnv("spring.datasource.password", "${PK_LOCAL_TEST_UNDEFINED_VARIABLE}"), "spring.datasource.password"),
                Arguments.of("hikari jdbc-url", testEnv("spring.datasource.hikari.jdbc-url", "jdbc:mysql://10.0.0.5:3306/x"), "spring.datasource.hikari.jdbc-url"),
                // Redis
                Arguments.of("redis host", testEnv("spring.data.redis.host", "10.0.0.5"), "spring.data.redis.host"),
                Arguments.of("redis localhost", testEnv("spring.data.redis.host", "localhost"), "spring.data.redis.host"),
                Arguments.of("redis port", testEnv("spring.data.redis.port", "6379"), "spring.data.redis.port"),
                Arguments.of("redis password thiếu", testEnv("spring.data.redis.password", null), "spring.data.redis.password"),
                Arguments.of("redis url", testEnv("spring.data.redis.url", "redis://10.0.0.5:6379"), "spring.data.redis.url"),
                Arguments.of("redis sentinel", testEnv("spring.data.redis.sentinel.master", "m"), "spring.data.redis.sentinel.master"),
                Arguments.of("redis cluster", testEnv("spring.data.redis.cluster.nodes", "10.0.0.5:7000"), "spring.data.redis.cluster.nodes"),
                // Schema
                Arguments.of("ddl update", testEnv("spring.jpa.hibernate.ddl-auto", "update"), "ddl-auto"),
                Arguments.of("ddl update có cờ",
                        testEnv("spring.jpa.hibernate.ddl-auto", "update", LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY, "true"), "ddl-auto"),
                Arguments.of("ddl create-drop có cờ",
                        testEnv("spring.jpa.hibernate.ddl-auto", "create-drop", LocalConfigGuard.ALLOW_SCHEMA_CREATE_KEY, "true"), "ddl-auto"),
                Arguments.of("ddl create không cờ", testEnv("spring.jpa.hibernate.ddl-auto", "create"), "ddl-auto=create"),
                Arguments.of("hbm2ddl", testEnv("spring.jpa.properties.hibernate.hbm2ddl.auto", "update"), "hbm2ddl"),
                Arguments.of("generate-ddl", testEnv("spring.jpa.generate-ddl", "true"), "spring.jpa.generate-ddl"),
                Arguments.of("sql init always", testEnv("spring.sql.init.mode", "always"), "spring.sql.init.mode"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedConfigurations")
    void rejectedConfigurationFailsWithNamedCondition(String label, MockEnvironment env, String expectedFragment) {
        assertThatThrownBy(() -> LocalConfigGuard.validateEnvironment(env))
                .as(label)
                .isInstanceOf(LocalIsolationException.class)
                .hasMessageContaining(expectedFragment);
    }

    @Test
    void errorMessageDoesNotContainConfigurationValues() {
        String password = "pk-local-test-secret-" + LocalBeanReplacementTest.randomB64(18);
        MockEnvironment env = testEnv(
                "spring.datasource.url", "jdbc:mysql://10.9.8.7:3306/other",
                "spring.datasource.password", password,
                "spring.data.redis.host", "10.9.8.6");
        assertThatThrownBy(() -> LocalConfigGuard.validateEnvironment(env))
                .isInstanceOf(LocalIsolationException.class)
                .satisfies(e -> assertThat(e.getMessage())
                        .doesNotContain(password)
                        .doesNotContain("10.9.8.7")
                        .doesNotContain("10.9.8.6"));
    }
}
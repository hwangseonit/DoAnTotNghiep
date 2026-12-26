package com.dcm.demo.local;

import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationProperty;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.ConfigurationPropertyState;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Kiểm tra cấu hình hiệu lực của profile local. Mọi vi phạm được gom lại và ném một
 * {@link LocalIsolationException}; thông báo chỉ chứa tên điều kiện/thuộc tính, không chứa giá trị.
 */
public final class LocalConfigGuard {

    public static final String PROFILE = "local";
    public static final String CONFIG_SOURCE_KEY = "pk.local.config-source";
    public static final String CONFIG_SOURCE_RUNTIME = "runtime-local";
    public static final String CONFIG_SOURCE_TEST = "test";
    public static final String ALLOW_SCHEMA_CREATE_KEY = "pk.local.allow-schema-create";

    static final Pattern APPROVED_DATASOURCE_URL =
            Pattern.compile("^jdbc:mysql://127\\.0\\.0\\.1:13306/pk_local(\\?[^#\\s]*)?$");
    static final String APPROVED_DB_USER = "pk_local_app";
    /**
     * Đích DB thử D8-PKG (cô lập, dữ liệu giả): chỉ được chấp nhận khi {@value #TRIAL_TARGET_KEY}={@value #TRIAL_TARGET_VALUE};
     * khi đó pk_local / pk_local_app bị TỪ CHỐI (một cặp đích duy nhất mỗi lần chạy, không bao giờ cả hai).
     */
    public static final String TRIAL_TARGET_KEY = "pk.local.trial-target";
    public static final String TRIAL_TARGET_VALUE = "d8pkg-trial";
    static final Pattern TRIAL_DATASOURCE_URL =
            Pattern.compile("^jdbc:mysql://127\\.0\\.0\\.1:13306/pk_d8pkg_trial(\\?[^#\\s]*)?$");
    static final String TRIAL_DB_USER = "pk_d8pkg_trial_app";
    static final String APPROVED_REDIS_HOST = "127.0.0.1";
    static final String APPROVED_REDIS_PORT = "16379";

    static final String CONFIG_RESOURCE_PREFIX = "Config resource ";
    static final String CLASSPATH_APPLICATION_YML = "class path resource [application.yml]";
    static final String CLASSPATH_RESOURCE_MARKER = "class path resource [";
    static final String LOCAL_YML_FILE_NAME = "application-local.yml";

    /** Thuộc tính có thể đổi đích kết nối/schema, hoặc chỉ có trong cấu hình thật: phải vắng mặt. */
    static final List<String> MUST_BE_ABSENT = List.of(
            "springdoc.swagger-ui.path",
            "spring.datasource.jndi-name",
            "spring.datasource.hikari.jdbc-url",
            "spring.datasource.hikari.data-source-class-name",
            "spring.data.redis.url",
            "spring.data.redis.cluster.nodes",
            "spring.data.redis.sentinel.master",
            "spring.data.redis.sentinel.nodes",
            "spring.jpa.generate-ddl",
            "spring.jpa.properties.hibernate.hbm2ddl.auto",
            "spring.jpa.properties.jakarta.persistence.schema-generation.database.action",
            "spring.jpa.properties.javax.persistence.schema-generation.database.action");

    private LocalConfigGuard() {
    }

    public static void validateEnvironment(ConfigurableEnvironment env) {
        if (env == null) {
            throw new LocalIsolationException("Environment không tồn tại");
        }
        List<String> violations = new ArrayList<>();
        Binder binder = Binder.get(env);

        // Profile
        String[] active = env.getActiveProfiles();
        if (active.length != 1 || !PROFILE.equals(active[0])) {
            violations.add("active profiles phải đúng [local]");
        }

        // Property source: devtools và nguồn file cấu hình
        List<String> sourceNames = env.getPropertySources().stream().map(PropertySource::getName).toList();
        if (sourceNames.stream().anyMatch(n -> n.toLowerCase(Locale.ROOT).contains("devtools"))) {
            violations.add("có property source từ devtools");
        }
        List<String> configResources = sourceNames.stream().filter(n -> n.startsWith(CONFIG_RESOURCE_PREFIX)).toList();
        String mode = trimToNull(read(binder, CONFIG_SOURCE_KEY, violations));
        if (CONFIG_SOURCE_RUNTIME.equals(mode)) {
            if (configResources.isEmpty()) {
                violations.add("runtime-local: không thấy nguồn " + LOCAL_YML_FILE_NAME);
            }
            if (configResources.stream().anyMatch(n -> !n.contains(LOCAL_YML_FILE_NAME) || n.contains(CLASSPATH_RESOURCE_MARKER))) {
                violations.add("runtime-local: có nguồn cấu hình ngoài " + LOCAL_YML_FILE_NAME);
            }
        } else if (CONFIG_SOURCE_TEST.equals(mode)) {
            if (configResources.size() > 1 || configResources.stream().anyMatch(n -> !n.contains(CLASSPATH_APPLICATION_YML))) {
                violations.add("test: có nguồn cấu hình ngoài application.yml của test");
            }
        } else {
            violations.add(CONFIG_SOURCE_KEY + " phải là runtime-local hoặc test");
        }

        // Thuộc tính phải vắng mặt
        for (String key : MUST_BE_ABSENT) {
            if (isPresent(env, key)) {
                violations.add(key + " không được có mặt");
            }
        }

        // MySQL
        String trialTarget = trimToNull(read(binder, TRIAL_TARGET_KEY, violations));
        boolean trial = TRIAL_TARGET_VALUE.equals(trialTarget);
        if (trialTarget != null && !trial) {
            violations.add(TRIAL_TARGET_KEY + " chỉ được là " + TRIAL_TARGET_VALUE);
        }
        String url = trimToNull(read(binder, "spring.datasource.url", violations));
        if (url == null || !(trial ? TRIAL_DATASOURCE_URL : APPROVED_DATASOURCE_URL).matcher(url).matches()) {
            violations.add(trial ? "spring.datasource.url không trỏ tới 127.0.0.1:13306/pk_d8pkg_trial"
                    : "spring.datasource.url không trỏ tới 127.0.0.1:13306/pk_local");
        }
        if (!(trial ? TRIAL_DB_USER : APPROVED_DB_USER).equals(trimToNull(read(binder, "spring.datasource.username", violations)))) {
            violations.add(trial ? "spring.datasource.username phải là pk_d8pkg_trial_app" : "spring.datasource.username phải là pk_local_app");
        }
        if (!StringUtils.hasText(read(binder, "spring.datasource.password", violations))) {
            violations.add("spring.datasource.password thiếu hoặc rỗng");
        }

        // Redis
        if (!APPROVED_REDIS_HOST.equals(trimToNull(read(binder, "spring.data.redis.host", violations)))) {
            violations.add("spring.data.redis.host phải là 127.0.0.1");
        }
        if (!APPROVED_REDIS_PORT.equals(trimToNull(read(binder, "spring.data.redis.port", violations)))) {
            violations.add("spring.data.redis.port phải là 16379");
        }
        if (trial && !"9".equals(trimToNull(read(binder, "spring.data.redis.database", violations)))) {
            violations.add("spring.data.redis.database phải là 9 khi dùng đích thử D8-PKG");
        }
        if (!StringUtils.hasText(read(binder, "spring.data.redis.password", violations))) {
            violations.add("spring.data.redis.password thiếu hoặc rỗng");
        }

        // Schema
        String ddl = trimToNull(read(binder, "spring.jpa.hibernate.ddl-auto", violations));
        String ddlMode = ddl == null ? "none" : ddl.toLowerCase(Locale.ROOT);
        boolean allowCreate = "true".equalsIgnoreCase(trimToNull(read(binder, ALLOW_SCHEMA_CREATE_KEY, violations)));
        switch (ddlMode) {
            case "none", "validate" -> {
            }
            case "create" -> {
                if (!allowCreate) {
                    violations.add("spring.jpa.hibernate.ddl-auto=create cần " + ALLOW_SCHEMA_CREATE_KEY + "=true");
                }
            }
            default -> violations.add("spring.jpa.hibernate.ddl-auto không được phép (chỉ none/validate; create cần cờ)");
        }
        String sqlInit = trimToNull(read(binder, "spring.sql.init.mode", violations));
        if (sqlInit != null && !"never".equalsIgnoreCase(sqlInit)) {
            violations.add("spring.sql.init.mode chỉ được là never");
        }

        if (!violations.isEmpty()) {
            throw new LocalIsolationException("cấu hình không đạt: " + String.join("; ", violations));
        }
    }

    private static String read(Binder binder, String key, List<String> violations) {
        try {
            String value = binder.bind(key, String.class).orElse(null);
            // Binder mặc định bỏ qua placeholder chưa phân giải: coi "${" còn sót là chưa có giá trị.
            if (value != null && value.contains("${")) {
                violations.add(key + " không phân giải được giá trị");
                return null;
            }
            return value;
        } catch (RuntimeException e) {
            // Không đính kèm cause để tránh lộ chuỗi cấu hình.
            violations.add(key + " không phân giải được giá trị");
            return null;
        }
    }

    private static boolean isPresent(ConfigurableEnvironment env, String key) {
        ConfigurationPropertyName name = ConfigurationPropertyName.of(key);
        for (ConfigurationPropertySource source : ConfigurationPropertySources.get(env)) {
            ConfigurationProperty property = source.getConfigurationProperty(name);
            if (property != null || source.containsDescendantOf(name) == ConfigurationPropertyState.PRESENT) {
                return true;
            }
        }
        return false;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Lỗi hủy khởi động của lớp cô lập local. Thông báo không chứa giá trị cấu hình. */
    public static class LocalIsolationException extends IllegalStateException {
        public LocalIsolationException(String message) {
            super("[pk-local guard] " + message);
        }
    }
}

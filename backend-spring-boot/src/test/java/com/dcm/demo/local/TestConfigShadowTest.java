package com.dcm.demo.local;

import org.junit.jupiter.api.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.origin.Origin;
import org.springframework.boot.origin.OriginLookup;
import org.springframework.boot.origin.TextResourceOrigin;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;

import java.net.URL;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm chứng test dùng src/test/resources/application.yml thay vì cấu hình thật của main.
 * Không đọc/in giá trị nào của cấu hình thật: chỉ kiểm tra marker của file test, sự vắng mặt của
 * khóa chỉ có ở cấu hình thật, tên property source và vị trí tài nguyên.
 * Giả định: chạy bằng Maven (thư mục target/test-classes).
 */
class TestConfigShadowTest {

    @Configuration(proxyBeanMethods = false)
    static class MinimalConfiguration {
    }

    @Test
    void classpathResolvesTestApplicationYmlFirst() throws Exception {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        URL first = classLoader.getResource("application.yml");
        assertThat(first).isNotNull();
        assertThat(first.toString()).contains("/test-classes/");

        List<URL> all = Collections.list(classLoader.getResources("application.yml"));
        assertThat(all).isNotEmpty();
        assertThat(all.get(0)).isEqualTo(first);

        assertThat(classLoader.getResource("application-local.yml")).isNull();
        assertThat(classLoader.getResource("application-local.yaml")).isNull();
        assertThat(classLoader.getResource("application-local.properties")).isNull();
        assertThat(classLoader.getResource("application.properties")).isNull();
    }

    @Test
    void springBootLoadsOnlyTheTestApplicationYml() throws Exception {
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(MinimalConfiguration.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false)
                .run()) {
            ConfigurableEnvironment env = ctx.getEnvironment();

            assertThat(env.getActiveProfiles()).containsExactly(LocalConfigGuard.PROFILE);
            // Marker chỉ có trong file test; khóa springdoc chỉ có trong cấu hình thật.
            assertThat(env.getProperty(LocalConfigGuard.CONFIG_SOURCE_KEY)).isEqualTo(LocalConfigGuard.CONFIG_SOURCE_TEST);
            assertThat(env.containsProperty("springdoc.swagger-ui.path")).isFalse();

            List<PropertySource<?>> configSources = env.getPropertySources().stream()
                    .filter(source -> source.getName().startsWith(LocalConfigGuard.CONFIG_RESOURCE_PREFIX))
                    .toList();
            assertThat(configSources).hasSize(1);
            PropertySource<?> source = configSources.get(0);
            assertThat(source.getName()).contains(LocalConfigGuard.CLASSPATH_APPLICATION_YML);

            assertThat(source).isInstanceOf(OriginLookup.class);
            @SuppressWarnings("unchecked")
            Origin origin = ((OriginLookup<String>) source).getOrigin(LocalConfigGuard.CONFIG_SOURCE_KEY);
            assertThat(origin).isInstanceOf(TextResourceOrigin.class);
            URL url = ((TextResourceOrigin) origin).getResource().getURL();
            assertThat(url.toString()).contains("/test-classes/");

            assertThat(env.getPropertySources().stream().map(PropertySource::getName))
                    .noneMatch(name -> name.toLowerCase(Locale.ROOT).contains("devtools"));
        }
    }
}
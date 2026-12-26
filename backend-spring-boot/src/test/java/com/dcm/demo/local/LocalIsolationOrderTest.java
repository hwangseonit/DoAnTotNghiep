package com.dcm.demo.local;

import com.dcm.demo.local.LocalConfigGuard.LocalIsolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm chứng guard chạy trước khi tạo bean có khả năng mở kết nối.
 * "dataSource" và "redisConnectionFactory" là bean GIẢ có bộ đếm, không mở kết nối thật.
 */
class LocalIsolationOrderTest {

    static final AtomicInteger DATA_SOURCE_CREATED = new AtomicInteger();
    static final AtomicInteger REDIS_FACTORY_CREATED = new AtomicInteger();
    static final AtomicBoolean PAYOS_DEFINITION_PRESENT_AT_CREATION = new AtomicBoolean();

    public static class FakeConnectingDataSource {
        public FakeConnectingDataSource(BeanFactory beanFactory) {
            DATA_SOURCE_CREATED.incrementAndGet();
            if (((BeanDefinitionRegistry) beanFactory).containsBeanDefinition("payosService")) {
                PAYOS_DEFINITION_PRESENT_AT_CREATION.set(true);
            }
        }
    }

    public static class FakeRedisConnectionFactory {
        public FakeRedisConnectionFactory() {
            REDIS_FACTORY_CREATED.incrementAndGet();
        }
    }

    @BeforeEach
    void resetCounters() {
        DATA_SOURCE_CREATED.set(0);
        REDIS_FACTORY_CREATED.set(0);
        PAYOS_DEFINITION_PRESENT_AT_CREATION.set(false);
    }

    private static ApplicationContextRunner runner(Map<String, Object> properties) {
        return LocalBeanReplacementTest.runner(properties, registry -> {
            LocalBeanReplacementTest.registerRealLikeDefinitions(registry);
            RootBeanDefinition dataSource = new RootBeanDefinition(FakeConnectingDataSource.class);
            dataSource.setAutowireMode(AbstractBeanDefinition.AUTOWIRE_CONSTRUCTOR);
            registry.registerBeanDefinition("dataSource", dataSource);
            registry.registerBeanDefinition("redisConnectionFactory", new RootBeanDefinition(FakeRedisConnectionFactory.class));
        });
    }

    private static Map<String, Object> with(String key, Object value) {
        Map<String, Object> properties = LocalBeanReplacementTest.goodProperties();
        if (value == null) {
            properties.remove(key);
        } else {
            properties.put(key, value);
        }
        return properties;
    }

    static Stream<Arguments> badConfigurations() {
        return Stream.of(
                Arguments.of("datasource host", with("spring.datasource.url", "jdbc:mysql://10.0.0.5:13306/pk_local")),
                Arguments.of("datasource port", with("spring.datasource.url", "jdbc:mysql://127.0.0.1:3306/pk_local")),
                Arguments.of("datasource database", with("spring.datasource.url", "jdbc:mysql://127.0.0.1:13306/other_db")),
                Arguments.of("datasource user", with("spring.datasource.username", "root")),
                Arguments.of("datasource password missing", with("spring.datasource.password", null)),
                Arguments.of("redis host", with("spring.data.redis.host", "10.0.0.5")),
                Arguments.of("redis port", with("spring.data.redis.port", "6379")),
                Arguments.of("redis password missing", with("spring.data.redis.password", null)),
                Arguments.of("redis url", with("spring.data.redis.url", "redis://10.0.0.5:6379")),
                Arguments.of("config source", with(LocalConfigGuard.CONFIG_SOURCE_KEY, "prod")),
                Arguments.of("ddl update", with("spring.jpa.hibernate.ddl-auto", "update")),
                Arguments.of("ddl create without flag", with("spring.jpa.hibernate.ddl-auto", "create")),
                Arguments.of("springdoc present", with("springdoc.swagger-ui.path", "/swagger")),
                Arguments.of("hikari jdbc-url", with("spring.datasource.hikari.jdbc-url", "jdbc:mysql://10.0.0.5:3306/x")),
                Arguments.of("daead key missing", with(LocalDaeadFactory.KEY_PROPERTY, null)),
                Arguments.of("daead key length", with(LocalDaeadFactory.KEY_PROPERTY, LocalBeanReplacementTest.randomB64(32))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("badConfigurations")
    void badConfigurationAbortsBeforeConnectingBeansAreCreated(String label, Map<String, Object> properties) {
        runner(properties).run(ctx -> {
            assertThat(ctx).as(label).hasFailed();
            assertThat(LocalBeanReplacementTest.rootCause(ctx.getStartupFailure())).as(label)
                    .isInstanceOf(LocalIsolationException.class);
            assertThat(DATA_SOURCE_CREATED).as(label).hasValue(0);
            assertThat(REDIS_FACTORY_CREATED).as(label).hasValue(0);
        });
    }

    @Test
    void validConfigurationRemovesRealDefinitionsBeforeConnectingBeansAreCreated() {
        runner(LocalBeanReplacementTest.goodProperties()).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(DATA_SOURCE_CREATED).hasValue(1);
            assertThat(REDIS_FACTORY_CREATED).hasValue(1);
            assertThat(PAYOS_DEFINITION_PRESENT_AT_CREATION).isFalse();
        });
    }
}
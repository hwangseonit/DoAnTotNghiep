package com.dcm.demo.service.booking;

import org.hibernate.tool.schema.Action;
import org.hibernate.tool.schema.spi.SchemaManagementToolCoordinator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.PropertySource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import javax.sql.DataSource;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.mockito.Mockito.mock;

/**
 * Hàng rào IT đặt lịch — KHÔNG kết nối mạng/DB. Chứng minh cấu hình sai bị từ chối trước khi factory DataSource
 * được gọi, và context IT không quét ứng dụng / không tạo hay sửa schema.
 */
class BookingItTargetTest {
    private static final String PASSWORD = "mat-khau-gia-cho-test";

    private final AtomicInteger factoryCalls = new AtomicInteger();
    private final Function<BookingItTarget.Settings, DataSource> countingFactory = settings -> {
        factoryCalls.incrementAndGet();
        return mock(DataSource.class);
    };

    private static Function<String, String> props(Map<String, String> values) {
        return values::get;
    }

    private DataSource attempt(Map<String, String> properties, Map<String, String> environment) {
        return BookingItTarget.dataSource(properties::get, environment::get, countingFactory);
    }

    private static Map<String, String> enabled(String... extra) {
        Map<String, String> map = new HashMap<>();
        map.put(BookingItTarget.ENABLE_PROPERTY, "true");
        for (int i = 0; i < extra.length; i += 2) {
            map.put(extra[i], extra[i + 1]);
        }
        return map;
    }

    private static Map<String, String> password() {
        return Map.of(BookingItTarget.PASSWORD_ENV, PASSWORD);
    }

    @Test
    void notEnabledStopsBeforeTheFactory() {
        assertThatThrownBy(() -> attempt(Map.of(), password())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("chưa được bật");
        assertThatThrownBy(() -> attempt(Map.of(BookingItTarget.ENABLE_PROPERTY, "TRUE "), password()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(factoryCalls).hasValue(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:mysql://127.0.0.1:13306/pk_local?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false&allowPublicKeyRetrieval=true",
            "jdbc:mysql://localhost:13306/pk_booking_it?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false&allowPublicKeyRetrieval=true",
            "jdbc:mysql://127.0.0.1:3306/pk_booking_it?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false&allowPublicKeyRetrieval=true",
            "jdbc:mysql://127.0.0.1:13306,10.0.0.5:3306/pk_booking_it?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false&allowPublicKeyRetrieval=true",
            "jdbc:mysql://127.0.0.1:13306/pk_booking_it?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false&allowPublicKeyRetrieval=true&createDatabaseIfNotExist=true",
            "jdbc:mysql://127.0.0.1:13306/pk_booking_it_2?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false&allowPublicKeyRetrieval=true",
            "jdbc:mysql://127.0.0.1:13306/pk_booking_it",
            "jdbc:mysql:replication://127.0.0.1:13306/pk_booking_it?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false&allowPublicKeyRetrieval=true",
            "jdbc:mysql://address=(host=10.0.0.5)(port=3306)/pk_booking_it",
            "jdbc:mysql://127.0.0.1:13306/pk_booking_it?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false&allowPublicKeyRetrieval=true#x",
            " jdbc:mysql://127.0.0.1:13306/pk_booking_it?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false&allowPublicKeyRetrieval=true",
            "jdbc:h2:mem:pk_booking_it"})
    void anyOtherTargetUrlIsRejectedBeforeTheFactory(String url) {
        assertThatThrownBy(() -> attempt(enabled(BookingItTarget.URL_PROPERTY, url), password()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("jdbcUrl")
                .hasMessageNotContaining(url.trim());
        assertThat(factoryCalls).hasValue(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pk_local_app", "root", "PK_BOOKING_IT", "pk_booking_it ", ""})
    void anyOtherUserIsRejected(String user) {
        assertThatThrownBy(() -> attempt(enabled(BookingItTarget.USER_PROPERTY, user), password()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("user");
        assertThat(factoryCalls).hasValue(0);
    }

    @Test
    void missingPasswordIsRejected() {
        assertThatThrownBy(() -> attempt(enabled(), Map.of())).hasMessageContaining(BookingItTarget.PASSWORD_ENV);
        assertThatThrownBy(() -> attempt(enabled(), Map.of(BookingItTarget.PASSWORD_ENV, "  "))).isInstanceOf(IllegalStateException.class);
        assertThat(factoryCalls).hasValue(0);
    }

    @Test
    void approvedTargetReachesTheFactoryOnceWithExactlyThatTarget() {
        attempt(enabled(), password());
        attempt(enabled(BookingItTarget.URL_PROPERTY, BookingItTarget.APPROVED_URL,
                BookingItTarget.USER_PROPERTY, BookingItTarget.USER), password());

        assertThat(factoryCalls).hasValue(2);
        BookingItTarget.Settings settings = BookingItTarget.resolve(enabled()::get, password()::get);
        assertThat(settings.url()).isEqualTo("jdbc:mysql://127.0.0.1:13306/pk_booking_it?useUnicode=true"
                + "&characterEncoding=utf8&serverTimezone=Asia/Ho_Chi_Minh&useSSL=false&allowPublicKeyRetrieval=true");
        assertThat(settings.user()).isEqualTo("pk_booking_it");
        assertThat(settings.toString()).doesNotContain(PASSWORD);
    }

    @Test
    void theContextDataSourceBeanGoesThroughTheGuard() {
        assumeThat(System.getProperty(BookingItTarget.ENABLE_PROPERTY)).as("chỉ kiểm khi IT chưa bật").isNull();
        assertThatThrownBy(() -> new BookingItConfig().dataSource())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("chưa được bật");
    }

    // ---------------------------------------------------------------- cấu trúc context IT

    @Test
    void itContextDoesNotScanTheApplicationOrLoadItsConfiguration() {
        Class<BookingItConfig> config = BookingItConfig.class;
        assertThat(config.getAnnotation(ComponentScan.class)).isNull();
        assertThat(config.getAnnotation(SpringBootApplication.class)).isNull();
        assertThat(config.getAnnotation(EnableAutoConfiguration.class)).isNull();
        assertThat(config.getAnnotation(PropertySource.class)).isNull();
        assertThat(Arrays.asList(config.getAnnotation(Import.class).value()))
                .containsExactlyInAnyOrderElementsOf(BookingItConfig.IMPORTS);

        EnableJpaRepositories repositories = config.getAnnotation(EnableJpaRepositories.class);
        assertThat(repositories.includeFilters()).singleElement()
                .satisfies(f -> assertThat(Arrays.asList(f.classes())).containsExactlyInAnyOrderElementsOf(BookingItConfig.REPOSITORIES));

        // Mọi lớp IT đặt lịch: context chuyên biệt có hàng rào DataSource, chỉ chạy khi bật thuộc tính, surefire không chọn
        for (Class<?> it : List.of(DoctorBookingConcurrencyIT.class, ServiceBookingConcurrencyIT.class)) {
            assertThat(it.getAnnotation(SpringBootTest.class)).as(it.getSimpleName()).isNull();
            assertThat(it.getAnnotation(SpringJUnitConfig.class).value()).as(it.getSimpleName()).containsExactly(BookingItConfig.class);
            assertThat(it.getAnnotation(EnabledIfSystemProperty.class).named()).as(it.getSimpleName())
                    .isEqualTo(BookingItTarget.ENABLE_PROPERTY);
            assertThat(it.getAnnotation(EnabledIfSystemProperty.class).matches()).as(it.getSimpleName()).isEqualTo("true");
            assertThat(it.getSimpleName()).endsWith("IT");
        }
    }

    @Test
    void hibernateActuallyResolvesTheSchemaActionToValidate() {
        // Dùng chính bộ phân giải của Hibernate 6.6 đang có trong classpath, không chỉ đọc map
        SchemaManagementToolCoordinator.ActionGrouping resolved =
                SchemaManagementToolCoordinator.ActionGrouping.interpret(BookingItConfig.jpaProperties());
        assertThat(resolved.getDatabaseAction()).isEqualTo(Action.VALIDATE);
        assertThat(resolved.getScriptAction()).isEqualTo(Action.NONE);
        assertThat(SchemaManagementToolCoordinator.ActionGrouping.interpret(Set.of(), BookingItConfig.jpaProperties()))
                .allSatisfy(g -> assertThat(g.getDatabaseAction()).isEqualTo(Action.VALIDATE));
    }

    @Test
    void theResolverDetectsTheOverrideThatPreviouslyDisabledValidation() {
        // Chứng minh phép kiểm trên có tác dụng: cấu hình cũ (validate + database.action=none) phân giải thành NONE
        Map<String, Object> previous = new HashMap<>(BookingItConfig.jpaProperties());
        previous.put("jakarta.persistence.schema-generation.database.action", "none");
        assertThat(SchemaManagementToolCoordinator.ActionGrouping.interpret(previous).getDatabaseAction())
                .isEqualTo(Action.NONE);
    }

    @Test
    void schemaIsOnlyValidatedNeverCreatedOrAltered() {
        Map<String, Object> jpa = BookingItConfig.jpaProperties();
        assertThat(jpa).containsEntry("hibernate.hbm2ddl.auto", "validate");
        assertThat(jpa.keySet()).noneMatch(k -> k.startsWith("jakarta.persistence.schema-generation")
                || k.startsWith("javax.persistence.schema-generation"));
        assertThat(jpa.keySet()).noneMatch(k -> k.contains("init") || k.contains("create-source") || k.contains("load-script"));
        assertThat(jpa.values()).noneMatch(v -> String.valueOf(v).matches("(?i)create.*|update|drop.*"));
        assertThat(List.of(BookingItTarget.APPROVED_URL.split("[?&]")))
                .noneMatch(p -> p.toLowerCase().contains("createdatabase"));
    }
}

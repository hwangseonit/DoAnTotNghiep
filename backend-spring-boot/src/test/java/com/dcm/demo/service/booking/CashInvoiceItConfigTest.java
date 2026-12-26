package com.dcm.demo.service.booking;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.PropertySource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

/**
 * Hàng rào context IT hóa đơn tiền mặt (E4) — KHÔNG kết nối DB. Chứng minh context mới không quét ứng dụng, chỉ có
 * đúng các repository/lớp đã khai, DataSource đi qua {@link BookingItTarget} và lớp IT chỉ chạy khi bật thuộc tính.
 */
class CashInvoiceItConfigTest {

    @Test
    void theContextDataSourceBeanGoesThroughTheSameGuard() {
        assumeThat(System.getProperty(BookingItTarget.ENABLE_PROPERTY)).as("chỉ kiểm khi IT chưa bật").isNull();
        assertThatThrownBy(() -> new CashInvoiceItConfig().dataSource())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("chưa được bật");
    }

    @Test
    void itContextDoesNotScanTheApplicationOrLoadItsConfiguration() {
        Class<CashInvoiceItConfig> config = CashInvoiceItConfig.class;
        assertThat(config.getAnnotation(ComponentScan.class)).isNull();
        assertThat(config.getAnnotation(SpringBootApplication.class)).isNull();
        assertThat(config.getAnnotation(EnableAutoConfiguration.class)).isNull();
        assertThat(config.getAnnotation(PropertySource.class)).isNull();
        assertThat(Arrays.asList(config.getAnnotation(Import.class).value()))
                .containsExactlyInAnyOrderElementsOf(CashInvoiceItConfig.IMPORTS);

        EnableJpaRepositories repositories = config.getAnnotation(EnableJpaRepositories.class);
        assertThat(repositories.includeFilters()).singleElement()
                .satisfies(f -> assertThat(Arrays.asList(f.classes())).containsExactlyInAnyOrderElementsOf(CashInvoiceItConfig.REPOSITORIES));

        Class<CashInvoiceMysqlIT> it = CashInvoiceMysqlIT.class;
        assertThat(it.getAnnotation(SpringBootTest.class)).isNull();
        assertThat(it.getAnnotation(SpringJUnitConfig.class).value()).containsExactly(CashInvoiceItConfig.class);
        assertThat(it.getAnnotation(EnabledIfSystemProperty.class).named()).isEqualTo(BookingItTarget.ENABLE_PROPERTY);
        assertThat(it.getAnnotation(EnabledIfSystemProperty.class).matches()).isEqualTo("true");
        assertThat(it.getSimpleName()).endsWith("IT");
    }
}

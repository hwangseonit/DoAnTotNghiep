package com.dcm.demo.service.booking;

import com.dcm.demo.service.interfaces.DepartmentService;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.UserService;
import com.dcm.demo.service.medical.LabWorkflow;
import com.dcm.demo.service.medical.MedicalRecordWorkflow;
import com.dcm.demo.service.medical.PatientOwnershipGuard;
import com.dcm.demo.service.medical.PrescriptionWorkflow;
import com.dcm.demo.service.medical.RowLocks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.PropertySource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

/**
 * Hàng rào context IT MEDICAL-WORKFLOW — KHÔNG kết nối DB. Chứng minh: DataSource đi qua {@link BookingItTarget}; context
 * không quét ứng dụng, chỉ có đúng repository/lớp đã khai; lớp lõi (workflow, RowLocks, guard) là bean thật, không phải
 * bean giả; lớp IT chỉ chạy khi bật thuộc tính và có đúng số ca của ma trận.
 */
class MedicalWorkflowItConfigTest {

    @Test
    void theContextDataSourceBeanGoesThroughTheSameGuard() {
        assumeThat(System.getProperty(BookingItTarget.ENABLE_PROPERTY)).as("chỉ kiểm khi IT chưa bật").isNull();
        assertThatThrownBy(() -> new MedicalWorkflowItConfig().dataSource())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("chưa được bật");
    }

    @Test
    void itContextDoesNotScanTheApplicationOrLoadItsConfiguration() {
        Class<MedicalWorkflowItConfig> config = MedicalWorkflowItConfig.class;
        assertThat(config.getAnnotation(ComponentScan.class)).isNull();
        assertThat(config.getAnnotation(SpringBootApplication.class)).isNull();
        assertThat(config.getAnnotation(EnableAutoConfiguration.class)).isNull();
        assertThat(config.getAnnotation(PropertySource.class)).isNull();
        assertThat(Arrays.asList(config.getAnnotation(Import.class).value()))
                .containsExactlyInAnyOrderElementsOf(MedicalWorkflowItConfig.IMPORTS);

        EnableJpaRepositories repositories = config.getAnnotation(EnableJpaRepositories.class);
        assertThat(repositories.includeFilters()).singleElement()
                .satisfies(f -> assertThat(Arrays.asList(f.classes())).containsExactlyInAnyOrderElementsOf(MedicalWorkflowItConfig.REPOSITORIES));
    }

    @Test
    void coreClassesAreRealImportsAndOnlyOutOfScopeAdaptersAreBeanMethods() {
        assertThat(MedicalWorkflowItConfig.IMPORTS).contains(MedicalRecordWorkflow.class, LabWorkflow.class,
                PrescriptionWorkflow.class, PatientOwnershipGuard.class, RowLocks.class, AppointmentReceptionService.class,
                AppointmentReceptionCommand.class, ServiceAppointmentBooking.class);
        List<Class<?>> beanTypes = Arrays.stream(MedicalWorkflowItConfig.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(Bean.class)).map(Method::getReturnType).toList();
        assertThat(beanTypes).as("lõi không được thay bằng @Bean (giả)").doesNotContainAnyElementsOf(MedicalWorkflowItConfig.IMPORTS)
                .contains(DoctorService.class, DepartmentService.class, UserService.class);
        assertThat(MedicalWorkflowItConfig.IMPORTS).as("adapter giả không đồng thời là bean thật")
                .noneMatch(c -> DoctorService.class.isAssignableFrom(c) || DepartmentService.class.isAssignableFrom(c)
                        || UserService.class.isAssignableFrom(c));
    }

    @Test
    void itClassIsOptInAndHasTheThirtyNinePlannedCases() {
        Class<MedicalWorkflowMysqlIT> it = MedicalWorkflowMysqlIT.class;
        assertThat(it.getAnnotation(SpringBootTest.class)).isNull();
        assertThat(it.getAnnotation(SpringJUnitConfig.class).value()).containsExactly(MedicalWorkflowItConfig.class);
        assertThat(it.getAnnotation(EnabledIfSystemProperty.class).named()).isEqualTo(BookingItTarget.ENABLE_PROPERTY);
        assertThat(it.getAnnotation(EnabledIfSystemProperty.class).matches()).isEqualTo("true");
        assertThat(it.getSimpleName()).endsWith("IT");
        assertThat(Arrays.stream(it.getDeclaredMethods()).filter(m -> m.isAnnotationPresent(Test.class)).map(Method::getName))
                // LOCK-FIX-1: 21 ca của PREP + a2 (nhận phiếu–tạo trực tiếp), k5 (nạp trước/hiện hành), k6 (probe lockById);
                // LOCK-FIX-2: + a3, a4 (nhận phiếu), b2 (nhận chỉ định), e2 (đổi bác sĩ), e3 (đổi người thực hiện), k7 (phạm vi căn cứ)
                // MW-LAB-DUPLICATE-1 (04/11/2026): + l1, l2, l3 (chỉ định trùng dịch vụ); fix1: + l4, l5 (xóa hợp lệ, snapshot cũ)
                // — viết và biên dịch, CHƯA CHẠY; 30 ca cũ giữ nguyên
                // MW-CASH-PAYMENT-F2 (07/11/2026): + m1–m4 (thu tiền mặt đồng thời/gửi lặp, thu ↔ xóa chỉ định hai chiều, dòng trùng cũ)
                // — viết và biên dịch, CHƯA CHẠY; 35 ca cũ giữ nguyên
                .hasSize(39)
                .allMatch(n -> n.matches("^[a-m][0-9]?_.*"));
    }
}

package com.dcm.demo.service.impl;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.HealthPlanMapper;
import com.dcm.demo.model.Degree;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Room;
import com.dcm.demo.model.healthPlanDetail;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.ParamRepository;
import com.dcm.demo.repository.RoomRepository;
import org.assertj.core.api.ThrowableAssert;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Dữ liệu dùng chung cho test T1b. Danh mục dịch vụ nằm trong bộ nhớ; {@link #catalog} dựng HealthPlanServiceImpl
 * THẬT (resolver, predicate, guard) trên repository mock. findAllByCode giả lập collation không phân biệt hoa thường
 * của MySQL — đây là giả lập, không phải kiểm chứng truy vấn thật.
 */
final class ExamFeeFixtures {
    static final BigDecimal DOCTOR_FEE = new BigDecimal("100000");

    private ExamFeeFixtures() {
    }

    static HealthPlan plan(Integer id, String code, HealthPlan.ServiceType type, String price, Boolean status, Room room) {
        HealthPlan plan = new HealthPlan();
        plan.setId(id);
        plan.setCode(code);
        plan.setName(code == null ? "Dich vu khong ma " + id : "Dich vu " + code);
        plan.setType(type);
        plan.setPrice(price == null ? null : new BigDecimal(price));
        plan.setStatus(status);
        plan.setRoom(room);
        return plan;
    }

    /** KB001 đúng hợp đồng: KHAC, giá 0, status=false, không phòng. */
    static HealthPlan examFee(Integer id) {
        HealthPlan plan = plan(id, HealthPlan.EXAM_FEE_CODE, HealthPlan.ServiceType.KHAC, "0", false, null);
        plan.setName("Phí khám bệnh");
        return plan;
    }

    /** Gói khám thường mang ID tùy chọn (ví dụ ID 1 như PKLT-DV-01 trong pk_local). */
    static HealthPlan ordinaryPackage(Integer id, HealthPlan... components) {
        HealthPlan plan = plan(id, "PKLT-DV-01", HealthPlan.ServiceType.DICH_VU, "150000", true, null);
        for (HealthPlan component : components) {
            plan.getHealthPlanDetails().add(new healthPlanDetail(null, plan, component));
        }
        return plan;
    }

    static HealthPlan labTest(Integer id, Room room) {
        return plan(id, "XN-" + id, HealthPlan.ServiceType.XET_NGHIEM, "50000", true, room);
    }

    static Room room(String name, String number) {
        Room room = new Room();
        room.setRoomName(name);
        room.setRoomNumber(number);
        return room;
    }

    static Doctor doctor(Integer id) {
        Degree degree = new Degree();
        degree.setExaminationFee(DOCTOR_FEE);
        Department department = new Department();
        department.setId(3);
        Doctor doctor = new Doctor();
        doctor.setId(id);
        doctor.setDegree(degree);
        doctor.setDepartment(department);
        return doctor;
    }

    /** HealthPlanServiceImpl thật trên repository mock chứa đúng các bản ghi truyền vào. */
    static HealthPlanServiceImpl catalog(ExaminationServiceRepository repository, HealthPlan... plans) {
        List<HealthPlan> rows = new ArrayList<>(List.of(plans));
        when(repository.findById(any())).thenAnswer(inv -> {
            Object id = inv.getArgument(0);
            return rows.stream().filter(p -> Objects.equals(p.getId(), id)).findFirst()
                    .map(Optional::of).orElse(Optional.empty());
        });
        when(repository.findAllByCode(anyString())).thenAnswer(inv -> {
            String code = inv.getArgument(0);
            return rows.stream().filter(p -> p.getCode() != null && p.getCode().equalsIgnoreCase(code)).toList();
        });
        return new HealthPlanServiceImpl(repository, mock(HealthPlanMapper.class), mock(RoomRepository.class),
                mock(ParamRepository.class));
    }

    static void assertAppError(ThrowableAssert.ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOf(AppException.class)
                .satisfies(e -> org.assertj.core.api.Assertions.assertThat(((AppException) e).getErrorCode()).isEqualTo(expected));
    }
}

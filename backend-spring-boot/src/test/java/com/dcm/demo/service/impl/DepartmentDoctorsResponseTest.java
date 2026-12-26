package com.dcm.demo.service.impl;

import com.dcm.demo.dto.response.DoctorResponse;
import com.dcm.demo.mapper.DepartmentMapper;
import com.dcm.demo.mapper.DoctorMapper;
import com.dcm.demo.model.Degree;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Room;
import com.dcm.demo.repository.DepartmentRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** GET /api/departments/{id}/doctors: response có tên bác sĩ; giữ nguyên các trường và quy tắc chọn hiện hành. */
class DepartmentDoctorsResponseTest {

    private final DepartmentRepository repository = mock(DepartmentRepository.class);
    private final DepartmentMapper departmentMapper = mock(DepartmentMapper.class);
    private final DoctorMapper doctorMapper = mock(DoctorMapper.class);
    private final DepartmentServiceImpl service = new DepartmentServiceImpl(repository, departmentMapper, doctorMapper);

    private static Doctor doctor(int id, String name, String position, String fee, Boolean status) {
        Degree degree = new Degree();
        degree.setExaminationFee(new BigDecimal(fee));
        Doctor doctor = new Doctor();
        doctor.setId(id);
        doctor.setFullName(name);
        doctor.setPosition(position);
        doctor.setDegree(degree);
        doctor.setStatus(status);
        doctor.setPhone("0911111111");
        return doctor;
    }

    private static Room room(String name, String number) {
        Room room = new Room();
        room.setRoomName(name);
        room.setRoomNumber(number);
        return room;
    }

    private static Department department(List<Doctor> doctors, List<Room> rooms) {
        Department department = new Department();
        department.setId(1);
        department.setDoctors(doctors);
        department.setRooms(rooms);
        return department;
    }

    @Test
    void returnsIdFullNamePositionFeeAndRoomForEveryDoctorOfTheDepartment() {
        Doctor first = doctor(5, "BS Năm", "ThS", "100000", true);
        Doctor second = doctor(6, "BS Sáu", "BS", "0", false);
        when(repository.findById(1)).thenReturn(Optional.of(department(
                List.of(first, second), List.of(room("Phòng B", "B01"), room("Phòng khám A", "A01")))));

        List<DoctorResponse> result = service.findDoctorByDepartments(1);

        // Quy tắc hiện hành: trả mọi bác sĩ của khoa theo thứ tự, không lọc trạng thái; phòng là phòng đầu tiên có "A"
        assertThat(result).extracting(DoctorResponse::getId).containsExactly(5, 6);
        assertThat(result).extracting(DoctorResponse::getFullName).containsExactly("BS Năm", "BS Sáu");
        assertThat(result).extracting(DoctorResponse::getPosition).containsExactly("ThS", "BS");
        assertThat(result).extracting(DoctorResponse::getExaminationFee)
                .containsExactly(new BigDecimal("100000"), new BigDecimal("0"));
        assertThat(result).extracting(DoctorResponse::getRoomNumber).containsExactly("A01", "A01");
        assertThat(result).extracting(DoctorResponse::getRoomName).containsExactly("Phòng khám A", "Phòng khám A");
        // Không thêm trường ngoài lỗi này
        assertThat(result).allSatisfy(r -> {
            assertThat(r.getPhone()).isNull();
            assertThat(r.getDepartmentResponse()).isNull();
            assertThat(r.getDegreeResponse()).isNull();
            assertThat(r.getUserResponse()).isNull();
        });
        verifyNoInteractions(doctorMapper, departmentMapper);
    }

    @Test
    void withoutRoomAKeepsRoomFieldsEmpty() {
        when(repository.findById(1)).thenReturn(Optional.of(department(
                List.of(doctor(5, "BS Năm", "ThS", "100000", true)), List.of(room("Phòng B", "B01")))));

        DoctorResponse only = service.findDoctorByDepartments(1).get(0);

        assertThat(only.getFullName()).isEqualTo("BS Năm");
        assertThat(only.getRoomNumber()).isNull();
        assertThat(only.getRoomName()).isNull();
    }

    @Test
    void unknownDepartmentStillFails() {
        when(repository.findById(9)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findDoctorByDepartments(9))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Department Not Found");
    }
}

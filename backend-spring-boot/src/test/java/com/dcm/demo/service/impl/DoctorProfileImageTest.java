package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.DoctorRequest;
import com.dcm.demo.dto.response.DoctorResponse;
import com.dcm.demo.mapper.DoctorMapper;
import com.dcm.demo.mapper.DoctorMapperImpl;
import com.dcm.demo.model.Degree;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.repository.DegreeRepository;
import com.dcm.demo.repository.DepartmentRepository;
import com.dcm.demo.repository.DoctorRepository;
import com.dcm.demo.service.account.AccountGuard;
import com.dcm.demo.service.account.OwnerPhoneService;
import com.dcm.demo.service.interfaces.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * DOCTOR-IMAGE-UPLOAD: profileImage đi từ DoctorRequest qua tạo/sửa vào Doctor.profileImage (cột anh_nguoi_dung) và được
 * đọc lại trong DoctorResponse (GET /api/doctors/{id}); mapper MapStruct sinh ra thật, repository mock ở ranh giới.
 */
class DoctorProfileImageTest {

    private static final String URL = "http://127.0.0.1:5173/doctors/moi.jpg";

    private final DoctorRepository repository = mock(DoctorRepository.class);
    private final DegreeRepository degreeRepository = mock(DegreeRepository.class);
    private final DepartmentRepository departmentRepository = mock(DepartmentRepository.class);
    private final OwnerPhoneService ownerPhones = mock(OwnerPhoneService.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final DoctorMapper mapper = new DoctorMapperImpl();
    private DoctorServiceImpl service;

    private static DoctorServiceImpl build(UserService userService, PasswordEncoder encoder, DoctorRepository repo,
                                           OwnerPhoneService phones, DegreeRepository degrees, DoctorMapper doctorMapper,
                                           DepartmentRepository departments) {
        return new DoctorServiceImpl(userService, encoder, repo, phones, degrees, doctorMapper, departments,
                mock(AccountGuard.class));
    }

    @BeforeEach
    void setUp() {
        Degree degree = new Degree();
        degree.setDegreeId(1);
        degree.setCode("BS");
        degree.setDegreeName("Bác sĩ");
        degree.setExaminationFee(new BigDecimal("100000"));
        Department department = new Department();
        department.setId(1);
        department.setName("Khoa 1");
        department.setRooms(new ArrayList<>());
        when(degreeRepository.findById(1)).thenReturn(Optional.of(degree));
        when(departmentRepository.findById(1)).thenReturn(Optional.of(department));
        when(ownerPhones.availablePhone(anyString(), any())).thenAnswer(i -> i.getArgument(0));
        when(passwordEncoder.encode(anyString())).thenReturn("hash");
        when(repository.save(any(Doctor.class))).thenAnswer(i -> i.getArgument(0));
        service = build(mock(UserService.class), passwordEncoder, repository, ownerPhones, degreeRepository, mapper,
                departmentRepository);
    }

    private static DoctorRequest request(String profileImage) {
        DoctorRequest request = new DoctorRequest();
        request.setFullName("Bác Sĩ Mới");
        request.setPhone("0911111111");
        request.setEmail("moi@example.com");
        request.setDepartmentId(1);
        request.setDegreeId(1);
        request.setExp(3);
        request.setProfileImage(profileImage);
        return request;
    }

    @Test
    void createSavesProfileImageAndReturnsItInResponse() {
        DoctorResponse response = service.create(request(URL));

        ArgumentCaptor<Doctor> saved = ArgumentCaptor.forClass(Doctor.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getProfileImage()).isEqualTo(URL);
        assertThat(response.getProfileImage()).isEqualTo(URL);
    }

    @Test
    void createWithoutImageLeavesProfileImageNull() {
        DoctorResponse response = service.create(request(null));
        assertThat(response.getProfileImage()).isNull();
    }

    @Test
    void updateReplacesImageAndTrimsAndBlankKeepsOldImage() {
        Doctor existing = new Doctor();
        existing.setId(7);
        existing.setProfileImage("/doctors/cu.jpg");
        existing.setDepartment(departmentRepository.findById(1).orElseThrow());
        when(repository.findById(7)).thenReturn(Optional.of(existing));

        DoctorRequest change = request("  " + URL + "  ");
        change.setId(7);
        assertThat(service.update(change).getProfileImage()).isEqualTo(URL);
        assertThat(existing.getProfileImage()).isEqualTo(URL);

        DoctorRequest keep = request("   ");
        keep.setId(7);
        assertThat(service.update(keep).getProfileImage()).isEqualTo(URL);
        DoctorRequest keepNull = request(null);
        keepNull.setId(7);
        assertThat(service.update(keepNull).getProfileImage()).isEqualTo(URL);
    }

    @Test
    void readBackByIdReturnsStoredProfileImage() {
        Doctor stored = new Doctor();
        stored.setId(9);
        stored.setFullName("Bác Sĩ Mới");
        stored.setProfileImage(URL);
        stored.setDegree(degreeRepository.findById(1).orElseThrow());
        stored.setDepartment(departmentRepository.findById(1).orElseThrow());
        when(repository.findById(9)).thenReturn(Optional.of(stored));

        assertThat(service.findResponseById(9).getProfileImage()).isEqualTo(URL);
    }
}

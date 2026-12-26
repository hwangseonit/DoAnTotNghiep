package com.dcm.demo.service.impl;

import com.dcm.demo.dto.response.AppointmentResponse;
import com.dcm.demo.mapper.AppointmentMapper;
import com.dcm.demo.mapper.PatientMapper;
import com.dcm.demo.model.*;
import com.dcm.demo.repository.*;
import com.dcm.demo.service.booking.AppointmentStatusCommand;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.booking.BookingPatientAccess;
import com.dcm.demo.service.booking.DoctorAppointmentBooking;
import com.dcm.demo.service.booking.DoctorSlotPolicy;
import com.dcm.demo.service.booking.ServiceAppointmentBooking;
import com.dcm.demo.service.booking.ServiceAvailabilityQuery;
import com.dcm.demo.service.booking.ServiceSlotPolicy;
import com.dcm.demo.service.interfaces.DepartmentService;
import com.dcm.demo.service.interfaces.DoctorService;
import com.dcm.demo.service.interfaces.EmailService;
import com.dcm.demo.service.interfaces.PatientService;
import com.dcm.demo.service.interfaces.UserService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.TestingAuthenticationToken;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * AppointmentServiceImpl + nhánh bác sĩ (DoctorAppointmentBooking, DoctorSlotPolicy) + nhánh dịch vụ
 * (ServiceAppointmentBooking, ServiceSlotPolicy, ServiceAvailabilityQuery) + BookingActorResolver/BookingPatientAccess
 * THẬT trên repository mock có kho lịch hẹn và danh mục dịch vụ trong bộ nhớ. Các truy vấn chiếm chỗ được giả lập
 * theo đúng điều kiện JPQL "status IN :statuses OR status IS NULL" — đây là giả lập, không kiểm chứng SQL thật.
 * Không có DB, không có transaction thật: khóa chỉ được kiểm tra theo thứ tự gọi, không chứng minh cạnh tranh MySQL.
 */
final class DoctorBookingHarness {
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 20, 9, 10); // thứ Ba
    static final LocalDate TODAY = NOW.toLocalDate();
    static final LocalDate TOMORROW = TODAY.plusDays(1); // thứ Tư
    static final BigDecimal FEE = new BigDecimal("100000");

    final AppointmentRepository appointmentRepository = mock(AppointmentRepository.class);
    final DoctorRepository doctorRepository = mock(DoctorRepository.class);
    final PatientRepository patientRepository = mock(PatientRepository.class);
    final ScheduleRepository scheduleRepository = mock(ScheduleRepository.class);
    final LeaveRepository leaveRepository = mock(LeaveRepository.class);
    final RelationshipRepository relationshipRepository = mock(RelationshipRepository.class);
    final UserRepository userRepository = mock(UserRepository.class);
    final ExaminationServiceRepository planRepository = mock(ExaminationServiceRepository.class);
    final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    final UserService userService = mock(UserService.class);
    final PatientService patientService = mock(PatientService.class);
    final DepartmentService departmentService = mock(DepartmentService.class);
    final RecordingTxManager txManager = new RecordingTxManager();

    final List<Appointment> stored = new ArrayList<>();
    final Map<Integer, Doctor> doctors = new HashMap<>();
    final Map<Integer, Patient> patients = new HashMap<>();
    final Map<Integer, User> users = new HashMap<>();
    final List<Schedule> schedules = new ArrayList<>();
    final List<Leave> leaves = new ArrayList<>();
    final List<Relationship> relationships = new ArrayList<>();
    final Map<Integer, HealthPlan> plans = new HashMap<>();

    final Clock clock;
    final DoctorSlotPolicy policy;
    final BookingActorResolver actorResolver;
    final BookingPatientAccess patientAccess;
    final DoctorAppointmentBooking booking;
    final ServiceSlotPolicy servicePolicy;
    final ServiceAppointmentBooking serviceBooking;
    final ServiceAvailabilityQuery serviceAvailability;
    final AppointmentStatusCommand statusCommand;
    final AppointmentServiceImpl service;
    final ScheduleQueryService scheduleQuery;

    DoctorBookingHarness(LocalDateTime now, HealthPlan... plans) {
        this(now, ServiceSlotPolicy.DEFAULT_CAPACITY, plans);
    }

    DoctorBookingHarness(LocalDateTime now, int serviceCapacity, HealthPlan... plans) {
        clock = Clock.fixed(now.atZone(ZONE).toInstant(), ZONE);
        policy = new DoctorSlotPolicy(scheduleRepository, leaveRepository, appointmentRepository, clock);
        actorResolver = new BookingActorResolver(userRepository);
        patientAccess = new BookingPatientAccess(relationshipRepository);
        booking = new DoctorAppointmentBooking(actorResolver, policy, patientAccess, doctorRepository,
                patientRepository, appointmentRepository);
        servicePolicy = new ServiceSlotPolicy(appointmentRepository, clock, serviceCapacity);
        serviceBooking = new ServiceAppointmentBooking(actorResolver, patientAccess, servicePolicy, planRepository,
                patientRepository, appointmentRepository);
        serviceAvailability = new ServiceAvailabilityQuery(actorResolver, servicePolicy, planRepository);
        statusCommand = new AppointmentStatusCommand(actorResolver, patientAccess, appointmentRepository,
                doctorRepository, planRepository, patientRepository);
        for (HealthPlan plan : plans) {
            this.plans.put(plan.getId(), plan);
        }
        AppointmentMapper mapper = mock(AppointmentMapper.class);
        when(mapper.toEntity(any())).thenAnswer(inv -> new Appointment());
        when(mapper.toResponse(any())).thenAnswer(inv -> {
            Appointment a = inv.getArgument(0);
            AppointmentResponse r = new AppointmentResponse();
            r.setId(a.getId());
            r.setStatus(a.getStatus());
            r.setTotalAmount(a.getTotalAmount());
            r.setDate(a.getDate());
            r.setTime(a.getTime());
            return r;
        });
        service = new AppointmentServiceImpl(appointmentRepository, mapper, mock(DoctorService.class),
                patientService, mock(EmailService.class), mock(PatientMapper.class), booking,
                serviceBooking, serviceAvailability, servicePolicy, statusCommand, publisher, txManager,
                actorResolver, patientAccess, mock(com.dcm.demo.service.pkg.PackageAppointmentBooking.class));
        scheduleQuery = new ScheduleQueryService(scheduleRepository, departmentService, policy, actorResolver);
        wireRepositories();
    }

    DoctorBookingHarness() {
        this(NOW);
    }

    private void wireRepositories() {
        when(appointmentRepository.save(any())).thenAnswer(inv -> {
            Appointment a = inv.getArgument(0);
            if (a.getId() == null) {
                a.setId(1000 + stored.size());
            }
            if (stored.stream().noneMatch(s -> s == a)) { // cập nhật lại cùng entity không tạo dòng mới
                stored.add(a);
            }
            return a;
        });
        when(appointmentRepository.findOccupyingByDoctorAndDate(any(), any(), any())).thenAnswer(inv ->
                matching(inv.getArgument(1), inv.getArgument(2), a -> a.getDoctor() != null
                        && Objects.equals(a.getDoctor().getId(), inv.getArgument(0))));
        when(appointmentRepository.findOccupyingByPatientAndDate(any(), any(), any())).thenAnswer(inv ->
                matching(inv.getArgument(1), inv.getArgument(2), a -> a.getPatient() != null
                        && Objects.equals(a.getPatient().getId(), inv.getArgument(0))));
        when(appointmentRepository.countOccupyingByServiceAndDate(any(), any(), any())).thenAnswer(inv -> {
            Map<LocalTime, Long> counts = new java.util.TreeMap<>();
            for (Appointment a : matching(inv.getArgument(1), inv.getArgument(2), a -> a.getHealthPlan() != null
                    && Objects.equals(a.getHealthPlan().getId(), inv.getArgument(0)))) {
                counts.merge(a.getTime(), 1L, Long::sum);
            }
            return counts.entrySet().stream().map(e -> new Object[]{e.getKey(), e.getValue()}).toList();
        });
        when(appointmentRepository.findInvalidHealthPlan(any(), any(), any(), any(), anyLong())).thenAnswer(inv -> {
            LocalDate date = inv.getArgument(0);
            LocalTime time = inv.getArgument(1);
            Integer serviceId = inv.getArgument(2);
            Collection<Appointment.AppointmentStatus> statuses = inv.getArgument(3);
            long capacity = inv.getArgument(4);
            Map<List<Object>, Long> groups = new java.util.LinkedHashMap<>();
            stored.stream()
                    .filter(a -> a.getHealthPlan() != null && Objects.equals(a.getHealthPlan().getId(), serviceId))
                    .filter(a -> date == null || Objects.equals(a.getDate(), date))
                    .filter(a -> time == null || Objects.equals(a.getTime(), time))
                    .filter(a -> a.getStatus() == null || statuses.contains(a.getStatus()))
                    .forEach(a -> groups.merge(List.of(a.getDate(), a.getTime()), 1L, Long::sum));
            return groups.entrySet().stream().filter(e -> e.getValue() >= capacity)
                    .map(e -> (LocalTime) e.getKey().get(1)).toList();
        });
        // Định tuyến và khóa lịch theo kho trong bộ nhớ (giả lập LEFT JOIN và SELECT … FOR UPDATE)
        when(appointmentRepository.findRoutingById(any())).thenAnswer(inv -> stored.stream()
                .filter(a -> Objects.equals(a.getId(), inv.getArgument(0))).findFirst()
                .map(a -> List.<Object[]>of(new Object[]{a.getDoctor() == null ? null : a.getDoctor().getId(),
                        a.getHealthPlan() == null ? null : a.getHealthPlan().getId(),
                        a.getPatient() == null ? null : a.getPatient().getId()}))
                .orElse(List.of()));
        when(appointmentRepository.lockById(any())).thenAnswer(inv -> stored.stream()
                .filter(a -> Objects.equals(a.getId(), inv.getArgument(0))).findFirst());
        when(planRepository.lockById(any())).thenAnswer(inv -> Optional.ofNullable(plans.get(inv.<Integer>getArgument(0))));
        when(planRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(plans.get(inv.<Integer>getArgument(0))));
        when(doctorRepository.lockById(any())).thenAnswer(inv -> Optional.ofNullable(doctors.get(inv.<Integer>getArgument(0))));
        when(patientRepository.lockById(any())).thenAnswer(inv -> Optional.ofNullable(patients.get(inv.<Integer>getArgument(0))));
        when(userRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(users.get(inv.<Integer>getArgument(0))));
        when(scheduleRepository.findByDayAndDoctorId(any(), any())).thenAnswer(inv -> schedules.stream()
                .filter(s -> s.getDay() == inv.getArgument(0) && Objects.equals(s.getDoctor().getId(), inv.getArgument(1)))
                .toList());
        when(scheduleRepository.findByOption(any(), any(), any(), any())).thenAnswer(inv -> schedules.stream()
                .filter(s -> inv.getArgument(0) == null || Objects.equals(s.getDoctor().getId(), inv.getArgument(0)))
                .filter(s -> inv.getArgument(2) == null || s.getDay() == inv.getArgument(2))
                .filter(s -> inv.getArgument(3) == null || s.getShift() == inv.getArgument(3))
                .toList());
        when(leaveRepository.findByDateAndDoctorIdAndLeaveStatus(any(), any(), any())).thenAnswer(inv -> leaves.stream()
                .filter(l -> Objects.equals(l.getDate(), inv.getArgument(0))
                        && Objects.equals(l.getDoctor().getId(), inv.getArgument(1))
                        && l.getLeaveStatus() == inv.getArgument(2))
                .toList());
        // Giả lập Spring Data: Optional<…> findBy… ném IncorrectResultSizeDataAccessException khi có hơn một dòng khớp
        when(relationshipRepository.findByPatientIdAndUserId(any(), any())).thenAnswer(inv -> {
            List<Relationship> rows = relationships.stream()
                    .filter(r -> Objects.equals(r.getPatient().getId(), inv.getArgument(0))
                            && Objects.equals(r.getUser().getId(), inv.getArgument(1)))
                    .toList();
            if (rows.size() > 1) {
                throw new org.springframework.dao.IncorrectResultSizeDataAccessException(1, rows.size());
            }
            return rows.stream().findFirst();
        });
        when(relationshipRepository.existsByPatientIdAndUserIdAndVerifiedTrue(any(), any())).thenAnswer(inv -> relationships.stream()
                .anyMatch(r -> Objects.equals(r.getPatient().getId(), inv.getArgument(0))
                        && Objects.equals(r.getUser().getId(), inv.getArgument(1))
                        && Boolean.TRUE.equals(r.getVerified())));
        when(departmentService.getRoomFromDepartment(any())).thenReturn("Phong kham - PKLT-A01");
        when(patientService.findEntityById(anyInt())).thenAnswer(inv -> patients.get(inv.<Integer>getArgument(0)));
    }

    private List<Appointment> matching(LocalDate date, Collection<Appointment.AppointmentStatus> statuses,
                                       java.util.function.Predicate<Appointment> owner) {
        // Giả lập "a.status IN :statuses OR a.status IS NULL"
        return stored.stream()
                .filter(a -> Objects.equals(a.getDate(), date)
                        && (a.getStatus() == null || statuses.contains(a.getStatus())) && owner.test(a))
                .toList();
    }

    // ---------------------------------------------------------------- dữ liệu

    Doctor doctor(int id, BigDecimal fee) {
        Degree degree = new Degree();
        degree.setExaminationFee(fee);
        Department department = new Department();
        department.setId(1);
        Doctor doctor = new Doctor();
        doctor.setId(id);
        doctor.setFullName("Bac si " + id);
        doctor.setDegree(degree);
        doctor.setDepartment(department);
        doctor.setStatus(true);
        doctors.put(id, doctor);
        return doctor;
    }

    Patient patient(int id) {
        Patient patient = new Patient();
        patient.setId(id);
        patient.setFullName("Benh nhan " + id);
        patients.put(id, patient);
        return patient;
    }

    User user(int id, User.Role role) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        user.setEmail("u" + id + "@pk-local.test");
        user.setStatus(true);
        users.put(id, user);
        return user;
    }

    void link(User user, Patient patient, boolean verified) {
        Relationship relationship = new Relationship();
        relationship.setUser(user);
        relationship.setPatient(patient);
        relationship.setVerified(verified);
        relationships.add(relationship);
    }

    Schedule schedule(Doctor doctor, DayOfWeek day, Schedule.Shift shift, String start, String end) {
        Schedule schedule = new Schedule();
        schedule.setDoctor(doctor);
        schedule.setDay(day);
        schedule.setShift(shift);
        schedule.setStartTime(LocalTime.parse(start));
        schedule.setEndTime(LocalTime.parse(end));
        schedules.add(schedule);
        return schedule;
    }

    void approvedLeave(Doctor doctor, LocalDate date, String start, String end) {
        Leave leave = new Leave();
        leave.setDoctor(doctor);
        leave.setDate(date);
        leave.setStartTime(LocalTime.parse(start));
        leave.setEndTime(LocalTime.parse(end));
        leave.setLeaveStatus(Leave.leaveStatus.DA_DUYET);
        leaves.add(leave);
    }

    Appointment existing(Doctor doctor, Patient patient, LocalDate date, String time, Appointment.AppointmentStatus status) {
        Appointment appointment = new Appointment();
        appointment.setId(500 + stored.size());
        appointment.setDoctor(doctor);
        appointment.setPatient(patient);
        appointment.setDate(date);
        appointment.setTime(LocalTime.parse(time));
        appointment.setStatus(status);
        stored.add(appointment);
        return appointment;
    }

    HealthPlan plan(HealthPlan plan) {
        plans.put(plan.getId(), plan);
        return plan;
    }

    Appointment existingService(HealthPlan plan, Patient patient, LocalDate date, String time,
                                Appointment.AppointmentStatus status) {
        Appointment appointment = new Appointment();
        appointment.setId(500 + stored.size());
        appointment.setHealthPlan(plan);
        appointment.setPatient(patient);
        appointment.setDate(date);
        appointment.setTime(LocalTime.parse(time));
        appointment.setStatus(status);
        stored.add(appointment);
        return appointment;
    }

    static void actAs(User user) {
        TestingAuthenticationToken token = new TestingAuthenticationToken(String.valueOf(user.getId()), null,
                "ROLE_" + user.getRole().name());
        SecurityContextHolder.getContext().setAuthentication(token);
    }

    static void anonymous() {
        SecurityContextHolder.clearContext();
    }
}

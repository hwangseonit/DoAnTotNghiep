package com.dcm.demo.service.impl;

import com.dcm.demo.dto.response.DoctorResponse;
import com.dcm.demo.dto.response.SlotResponse;
import com.dcm.demo.model.Department;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.Leave;
import com.dcm.demo.model.Schedule;
import com.dcm.demo.repository.ScheduleRepository;
import com.dcm.demo.service.booking.BookingActorResolver;
import com.dcm.demo.service.booking.DoctorSlotPolicy;
import com.dcm.demo.service.interfaces.DepartmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ScheduleQueryService {
    private final ScheduleRepository repository;
    private final DepartmentService departmentService;
    private final DoctorSlotPolicy slotPolicy;
    private final BookingActorResolver actorResolver;

    // Khong cache: availableTimes phu thuoc gio hien tai va kenh dat (benh nhan / le tan)
    public SlotResponse getSlotsOfDay(
            Integer departmentId,
            Integer doctorId,
            LocalDate date,
            Schedule.Shift shift
    ) {
        // nhan ca chi dung de loc; gio hop le do khoang lam viec thuc te quyet dinh
        var schedules = repository.findByOption(
                doctorId,
                departmentId,
                date.getDayOfWeek(),
                shift
        );
        return buildSlotResponse(schedules, date);
    }

    private SlotResponse buildSlotResponse(List<Schedule> schedules, LocalDate currentDate) {
        DoctorSlotPolicy.Channel channel = BookingActorResolver.channelOf(actorResolver.currentActor().orElse(null));
        LocalDateTime now = slotPolicy.now();
        Map<Integer, DoctorSlotPolicy.DoctorDay> days = new HashMap<>();
        List<DoctorResponse> doctorResponses = schedules.stream().map(schedule -> {
            Doctor doctor = schedule.getDoctor();
            DoctorSlotPolicy.DoctorDay day = days.computeIfAbsent(doctor.getId(),
                    id -> slotPolicy.loadDoctorDay(id, currentDate));
            DoctorResponse doctorResponse = new DoctorResponse();
            doctorResponse.setId(doctor.getId());
            doctorResponse.setFullName(doctor.getFullName());
            doctorResponse.setPosition(doctor.getPosition());
            doctorResponse.setShift(schedule.getShift());
            doctorResponse.setAvailable(!DoctorSlotPolicy.scheduleOverlapsLeave(schedule, day.approvedLeaves()));
            doctorResponse.setExaminationFee(doctor.getDegree().getExaminationFee());
            Department department = doctor.getDepartment();
            doctorResponse.setRoomName(departmentService.getRoomFromDepartment(department));
//          gio da co lich chiem cho trong khoang lam viec (giu y nghia invalidTimes)
            doctorResponse.setInvalidTimes(DoctorSlotPolicy.bookedWithin(schedule, day.doctorBusy()));
//          gio dat duoc theo cung quy tac voi POST /api/appointments (nhanh bac si)
            doctorResponse.setAvailableTimes(slotPolicy.availableStarts(schedule, channel, now, currentDate, day));
            return doctorResponse;
        }).toList();
        SlotResponse slotResponse = new SlotResponse();
        slotResponse.setDate(currentDate);
        slotResponse.setDateName(currentDate.getDayOfWeek().name());
        slotResponse.setDoctors(doctorResponses);
        slotResponse.setTotalSlot(doctorResponses.size());

        return slotResponse;
    }

}

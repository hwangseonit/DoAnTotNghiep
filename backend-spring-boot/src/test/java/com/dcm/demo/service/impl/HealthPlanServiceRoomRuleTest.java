package com.dcm.demo.service.impl;

import com.dcm.demo.dto.request.HealthPlanRequest;
import com.dcm.demo.dto.response.HealthPlanResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.mapper.HealthPlanMapper;
import com.dcm.demo.model.HealthPlan;
import com.dcm.demo.model.Room;
import com.dcm.demo.repository.ExaminationServiceRepository;
import com.dcm.demo.repository.ParamRepository;
import com.dcm.demo.repository.RoomRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Quy tắc đã chốt 14/11/2026 (SERVICE-ROOM-RULE): mỗi phòng chỉ gắn một dịch vụ. Thêm/sửa dịch vụ chọn phòng đã gắn dịch vụ khác
 * phải trả lỗi nghiệp vụ SVC_409_ROOM_TAKEN (không chạm ràng buộc UNIQUE của DB → HTTP 500); phòng không tồn tại → SVC_400_ROOM;
 * dịch vụ không phải DICH_VU tạo không chọn phòng không được NullPointerException ở buildResponse.
 */
class HealthPlanServiceRoomRuleTest {

    private final ExaminationServiceRepository repository = mock(ExaminationServiceRepository.class);
    private final HealthPlanMapper mapper = mock(HealthPlanMapper.class);
    private final RoomRepository roomRepository = mock(RoomRepository.class);
    private final HealthPlanServiceImpl service = new HealthPlanServiceImpl(repository, mapper, roomRepository, mock(ParamRepository.class));

    HealthPlanServiceRoomRuleTest() {
        when(mapper.toEntity(any(HealthPlanRequest.class))).thenAnswer(inv -> {
            HealthPlanRequest r = inv.getArgument(0);
            HealthPlan p = new HealthPlan();
            p.setName(r.getName());
            p.setType(r.getType());
            p.setPrice(r.getPrice());
            return p;
        });
        when(mapper.toResponse(any())).thenAnswer(inv -> {
            HealthPlan p = inv.getArgument(0);
            HealthPlanResponse response = new HealthPlanResponse();
            response.setId(p.getId());
            return response;
        });
        when(repository.save(any(HealthPlan.class))).thenAnswer(inv -> {
            HealthPlan p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId(500); // giả lập id do DB cấp khi lưu bản ghi mới
            }
            return p;
        });
    }

    private static Room room(int id) {
        Room room = new Room();
        room.setRoomId(id);
        room.setRoomName("Phong " + id);
        room.setRoomNumber("P" + id);
        return room;
    }

    private static HealthPlan service(int id, Room room) {
        HealthPlan plan = new HealthPlan();
        plan.setId(id);
        plan.setCode("DV" + id);
        plan.setName("Dich vu " + id);
        plan.setType(HealthPlan.ServiceType.DICH_VU);
        plan.setPrice(new BigDecimal("100000"));
        plan.setRoom(room);
        return plan;
    }

    private static HealthPlanRequest request(Integer id, HealthPlan.ServiceType type, Integer roomId) {
        HealthPlanRequest r = new HealthPlanRequest();
        r.setId(id);
        r.setName("Kham moi");
        r.setType(type);
        r.setPrice(new BigDecimal("150000"));
        r.setRoomId(roomId);
        return r;
    }

    @Test
    void createWithRoomTakenByOtherServiceIsBusinessConflict() {
        Room a01 = room(1);
        when(roomRepository.findById(1)).thenReturn(Optional.of(a01));
        when(repository.findAllByRoom_RoomId(1)).thenReturn(List.of(service(8, a01)));

        AppException e = assertThrows(AppException.class, () -> service.create(request(null, HealthPlan.ServiceType.DICH_VU, 1)));
        assertEquals(ErrorCode.SERVICE_ROOM_TAKEN, e.getErrorCode());
        verify(repository, never()).save(any());
    }

    @Test
    void createWithMissingRoomIsBadRequestNotServerError() {
        when(roomRepository.findById(99)).thenReturn(Optional.empty());

        AppException e = assertThrows(AppException.class, () -> service.create(request(null, HealthPlan.ServiceType.DICH_VU, 99)));
        assertEquals(ErrorCode.SERVICE_ROOM_NOT_FOUND, e.getErrorCode());
        verify(repository, never()).save(any());
    }

    @Test
    void createWithFreeRoomSucceeds() {
        Room free = room(7);
        when(roomRepository.findById(7)).thenReturn(Optional.of(free));
        when(repository.findAllByRoom_RoomId(7)).thenReturn(List.of());

        service.create(request(null, HealthPlan.ServiceType.DICH_VU, 7));
        verify(repository).save(org.mockito.ArgumentMatchers.argThat(p -> p.getRoom() == free));
    }

    @Test
    void createNonDichVuWithoutRoomDoesNotCrash() {
        HealthPlanResponse response = service.create(request(null, HealthPlan.ServiceType.XET_NGHIEM, null));
        assertNull(response.getRoomName());
    }

    @Test
    void updateKeepingOwnRoomIsAllowed() {
        Room a01 = room(1);
        HealthPlan own = service(8, a01);
        when(repository.findById(8)).thenReturn(Optional.of(own));
        when(roomRepository.findById(1)).thenReturn(Optional.of(a01));
        when(repository.findAllByRoom_RoomId(1)).thenReturn(List.of(own));

        service.update(request(8, HealthPlan.ServiceType.DICH_VU, 1));
        assertSame(a01, own.getRoom());
    }

    @Test
    void updateMovingToRoomOfOtherServiceIsBusinessConflict() {
        Room a01 = room(1);
        Room tn02 = room(2);
        HealthPlan own = service(8, a01);
        when(repository.findById(8)).thenReturn(Optional.of(own));
        when(roomRepository.findById(2)).thenReturn(Optional.of(tn02));
        when(repository.findAllByRoom_RoomId(2)).thenReturn(List.of(service(3, tn02)));

        AppException e = assertThrows(AppException.class, () -> service.update(request(8, HealthPlan.ServiceType.DICH_VU, 2)));
        assertEquals(ErrorCode.SERVICE_ROOM_TAKEN, e.getErrorCode());
        assertSame(a01, own.getRoom());
        verify(repository, never()).save(any());
    }
}

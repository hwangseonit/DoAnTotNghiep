package com.dcm.demo.service.booking;

import com.dcm.demo.dto.request.ReceptionRequest;
import com.dcm.demo.dto.response.ReceptionResponse;
import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ranh giới transaction của tiếp nhận (D8-R1): ghi trong {@link BookingTransactions} (REQUIRES_NEW, READ_COMMITTED,
 * 10 giây, lỗi khóa → APPT_409_LOCK); vi phạm ràng buộc DB (UNIQUE liên kết/mã) — kể cả khi flush/commit — dịch ở
 * ngoài ranh giới thành RCP_409_CONFLICT để client tải lại kết quả qua GET. Đọc trong transaction chỉ đọc riêng.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AppointmentReceptionService {
    private final AppointmentReceptionCommand command;
    private final PlatformTransactionManager transactionManager;

    public ReceptionResponse receive(Integer appointmentId, ReceptionRequest request) {
        try {
            return BookingTransactions.run(transactionManager, "appointment-reception",
                    () -> command.receive(appointmentId, request));
        } catch (DataIntegrityViolationException e) {
            log.warn("Tiếp nhận lịch {} vi phạm ràng buộc dữ liệu ({})", appointmentId, e.getClass().getSimpleName());
            throw new AppException(ErrorCode.RECEPTION_CONFLICT);
        }
    }

    public ReceptionResponse find(Integer appointmentId) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        template.setName("appointment-reception-read");
        return template.execute(status -> command.find(appointmentId));
    }
}

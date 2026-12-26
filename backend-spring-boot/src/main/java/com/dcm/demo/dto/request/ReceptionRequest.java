package com.dcm.demo.dto.request;

import lombok.Data;

/**
 * Body của POST /api/appointments/{id}/reception (D8-R1). Chỉ có nội dung tiếp nhận và xác nhận thu tiền; bệnh nhân,
 * bác sĩ, giá và người thu do server lấy từ lịch hẹn và xác thực. Trường lạ trong JSON bị bỏ qua, không được dùng.
 */
@Data
public class ReceptionRequest {
    /** Triệu chứng ghi lên phiếu; để trống thì dùng triệu chứng đã khai khi đặt lịch. */
    private String symptoms;
    /** Nhân viên xác nhận đã thu đủ khoản phí ban đầu. Bắt buộc TRUE khi giá snapshot > 0; bỏ qua khi giá = 0. */
    private Boolean paymentCollected;
}

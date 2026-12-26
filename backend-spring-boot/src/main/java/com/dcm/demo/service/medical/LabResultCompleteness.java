package com.dcm.demo.service.medical;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.LabResult;
import com.dcm.demo.model.LabResultDetail;

/**
 * D8-PKG-LABCLOSE: quy tắc DUY NHẤT "kết quả xét nghiệm đã đủ" trước khi chỉ định sang HOAN_THANH. Mọi đường hoàn tất
 * (PUT /api/lab-orders/status và PUT /api/lab-orders/complete) gọi {@link #requireFilled}. Phiếu kết quả tạo ngay khi chuyển
 * CHO_KET_QUA với các chỉ số trống; trước đây chỉ cần phiếu tồn tại là hoàn tất được, nên bước xét nghiệm của gói có thể xong
 * khi chưa có giá trị nào. Phiếu không có chỉ số nào (dịch vụ không cấu hình chỉ số) giữ hành vi cũ.
 */
public final class LabResultCompleteness {
    private LabResultCompleteness() {
    }

    public static boolean isFilled(LabResult result) {
        if (result == null || result.getLabResultDetails() == null) {
            return false;
        }
        for (LabResultDetail detail : result.getLabResultDetails()) {
            if (detail == null || detail.getValue() == null || detail.getValue().isBlank()) {
                return false;
            }
        }
        return true;
    }

    public static void requireFilled(LabResult result) {
        if (!isFilled(result)) {
            throw new AppException(ErrorCode.LAB_RESULT_INCOMPLETE);
        }
    }
}

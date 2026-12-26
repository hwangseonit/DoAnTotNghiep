package com.dcm.demo.exception;

import java.util.List;

/**
 * D8-PKG: lỗi nghiệp vụ kèm danh sách bước/nguồn lực bị ảnh hưởng (RCP_409_RESOURCE_UNAVAILABLE). Thân phản hồi giữ khuôn
 * {@code {data: mã, message}} và thêm {@code affected}.
 */
public class AffectedResourceException extends AppException {
    public record Affected(Integer stepId, String stepName, Integer resourceId, String resourceName, String reason) {
    }

    private final List<Affected> affected;

    public AffectedResourceException(ErrorCode errorCode, List<Affected> affected) {
        super(errorCode);
        this.affected = List.copyOf(affected);
    }

    public List<Affected> getAffected() {
        return affected;
    }
}

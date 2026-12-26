package com.dcm.demo.service.medical;

import com.dcm.demo.model.MedicalRecord;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * MEDICAL-WORKFLOW-1: dấu vân tay trạng thái nội dung phiếu (không cần cột version, không migration).
 * <ul>
 *   <li>Là dấu vân tay của trạng thái <b>hiện tại</b>, KHÔNG phải revision tăng đơn điệu: nội dung đổi A → B → A trở lại
 *       cùng giá trị. Chỉ dùng để phát hiện "phiếu đã khác bản client đang sửa".</li>
 *   <li>Phủ đúng 7 phần: trạng thái, id bác sĩ phân công, 5 trường nội dung. Đơn thuốc, chỉ định, kết quả xét nghiệm
 *       KHÔNG nằm trong dấu vân tay (được bảo vệ riêng bằng khóa dòng phiếu và kiểm trạng thái).</li>
 *   <li>Mã hóa tuple ổn định: mỗi phần là {@code N;} khi NULL hoặc {@code S<số byte UTF-8>:<giá trị>;} khi là chuỗi,
 *       nên NULL khác chuỗi rỗng và không có hai tuple khác nhau cho cùng chuỗi mã hóa. Không chuẩn hóa xuống dòng
 *       (so khớp từng byte; CRLF khác LF).</li>
 * </ul>
 */
public final class ContentVersion {
    static final String PREFIX = "v1:";

    private ContentVersion() {
    }

    public static String of(MedicalRecord record) {
        return of(record.getStatus() == null ? null : record.getStatus().name(),
                record.getDoctor() == null || record.getDoctor().getId() == null ? null : String.valueOf(record.getDoctor().getId()),
                ClinicalContent.of(record));
    }

    static String of(String status, String doctorId, ClinicalContent content) {
        StringBuilder sb = new StringBuilder();
        append(sb, status);
        append(sb, doctorId);
        append(sb, content.symptoms());
        append(sb, content.clinicalExamination());
        append(sb, content.diagnosis());
        append(sb, content.treatmentPlan());
        append(sb, content.note());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return PREFIX + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 không khả dụng", e);
        }
    }

    private static void append(StringBuilder sb, String value) {
        if (value == null) {
            sb.append("N;");
            return;
        }
        sb.append('S').append(value.getBytes(StandardCharsets.UTF_8).length).append(':').append(value).append(';');
    }
}

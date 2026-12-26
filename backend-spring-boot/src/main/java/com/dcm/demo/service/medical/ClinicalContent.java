package com.dcm.demo.service.medical;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.MedicalRecord;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * MEDICAL-WORKFLOW-1: 5 trường nội dung phiếu do bác sĩ phân công ghi. Đọc từ body bằng {@link #fromBody}: mỗi trường
 * phải <b>có mặt</b> (giá trị chuỗi hoặc null); trường vắng hoặc sai kiểu → 400 {@code MR_400_REQ}. Không trim, không
 * chuẩn hóa: lưu đúng giá trị client gửi.
 */
public record ClinicalContent(String symptoms, String clinicalExamination, String diagnosis, String treatmentPlan,
                              String note) {

    static final List<String> FIELDS = List.of("symptoms", "clinicalExamination", "diagnosis", "treatmentPlan", "note");

    public static ClinicalContent of(MedicalRecord record) {
        return new ClinicalContent(record.getSymptoms(), record.getClinicalExamination(), record.getDiagnosis(),
                record.getTreatmentPlan(), record.getNote());
    }

    static ClinicalContent fromBody(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        return new ClinicalContent(text(body, "symptoms"), text(body, "clinicalExamination"), text(body, "diagnosis"),
                text(body, "treatmentPlan"), text(body, "note"));
    }

    /** Trường bắt buộc phải có mặt; null JSON được nhận (= NULL), chuỗi được nhận; kiểu khác → 400. */
    static String text(JsonNode body, String field) {
        if (!body.has(field)) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        JsonNode node = body.get(field);
        if (node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw new AppException(ErrorCode.MR_REQUEST_INVALID);
        }
        return node.textValue();
    }

    void applyTo(MedicalRecord record) {
        record.setSymptoms(symptoms);
        record.setClinicalExamination(clinicalExamination);
        record.setDiagnosis(diagnosis);
        record.setTreatmentPlan(treatmentPlan);
        record.setNote(note);
    }

    boolean sameAs(MedicalRecord record) {
        return Objects.equals(symptoms, record.getSymptoms())
                && Objects.equals(clinicalExamination, record.getClinicalExamination())
                && Objects.equals(diagnosis, record.getDiagnosis())
                && Objects.equals(treatmentPlan, record.getTreatmentPlan())
                && Objects.equals(note, record.getNote());
    }

    /** Tên các trường bắt buộc còn rỗng sau trim (khám lâm sàng, chẩn đoán, kế hoạch điều trị). */
    List<String> missingRequired() {
        List<String> missing = new ArrayList<>();
        if (blank(clinicalExamination)) missing.add("clinicalExamination");
        if (blank(diagnosis)) missing.add("diagnosis");
        if (blank(treatmentPlan)) missing.add("treatmentPlan");
        return missing;
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }
}

package com.dcm.demo.service.medical;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.Doctor;
import com.dcm.demo.model.MedicalRecord;
import com.dcm.demo.model.MedicalRecord.RecordStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MEDICAL-WORKFLOW-1: dấu vân tay nội dung phiếu ({@link ContentVersion}) và đọc body đủ trường ({@link ClinicalContent}).
 * Unit thuần, không Spring/DB.
 */
class ContentVersionTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private static MedicalRecord record(RecordStatus status, Integer doctorId, String symptoms, String exam, String diagnosis,
                                        String plan, String note) {
        MedicalRecord record = new MedicalRecord();
        record.setStatus(status);
        if (doctorId != null) {
            Doctor doctor = new Doctor();
            doctor.setId(doctorId);
            record.setDoctor(doctor);
        }
        record.setSymptoms(symptoms);
        record.setClinicalExamination(exam);
        record.setDiagnosis(diagnosis);
        record.setTreatmentPlan(plan);
        record.setNote(note);
        return record;
    }

    private static String v(String status, String doctorId, String... fields) {
        return ContentVersion.of(status, doctorId, new ClinicalContent(fields[0], fields[1], fields[2], fields[3], fields[4]));
    }

    @Test
    void sameStateGivesSameVersionAndHasPrefix() {
        MedicalRecord a = record(RecordStatus.DANG_KHAM, 5, "ho", "kham", "cd", "kh", null);
        MedicalRecord b = record(RecordStatus.DANG_KHAM, 5, "ho", "kham", "cd", "kh", null);
        assertThat(ContentVersion.of(a)).isEqualTo(ContentVersion.of(b)).startsWith("v1:").hasSize(3 + 64);
    }

    @Test
    void statusDoctorAndEveryContentFieldAreCovered() {
        String base = v("DANG_KHAM", "5", "a", "b", "c", "d", "e");
        assertThat(v("CHO_XET_NGHIEM", "5", "a", "b", "c", "d", "e")).isNotEqualTo(base);
        assertThat(v("DANG_KHAM", "6", "a", "b", "c", "d", "e")).isNotEqualTo(base);
        assertThat(v("DANG_KHAM", null, "a", "b", "c", "d", "e")).isNotEqualTo(base);
        assertThat(v("DANG_KHAM", "5", "x", "b", "c", "d", "e")).isNotEqualTo(base);
        assertThat(v("DANG_KHAM", "5", "a", "x", "c", "d", "e")).isNotEqualTo(base);
        assertThat(v("DANG_KHAM", "5", "a", "b", "x", "d", "e")).isNotEqualTo(base);
        assertThat(v("DANG_KHAM", "5", "a", "b", "c", "x", "e")).isNotEqualTo(base);
        assertThat(v("DANG_KHAM", "5", "a", "b", "c", "d", "x")).isNotEqualTo(base);
    }

    @Test
    void nullEmptyAndAbsentAreDistinguishedByTheTupleEncoding() {
        assertThat(v("DANG_KHAM", "5", null, "b", "c", "d", "e"))
                .isNotEqualTo(v("DANG_KHAM", "5", "", "b", "c", "d", "e"));
        // dịch ranh giới giữa hai trường không tạo cùng chuỗi mã hóa
        assertThat(v("DANG_KHAM", "5", "ab", "", "c", "d", "e"))
                .isNotEqualTo(v("DANG_KHAM", "5", "a", "b", "c", "d", "e"));
        assertThat(v("DANG_KHAM", "5", "a;S1:b", null, "c", "d", "e"))
                .isNotEqualTo(v("DANG_KHAM", "5", "a", "b", "c", "d", "e"));
        // ký tự nhiều byte: độ dài tính theo byte UTF-8
        assertThat(v("DANG_KHAM", "5", "ổ", "b", "c", "d", "e"))
                .isNotEqualTo(v("DANG_KHAM", "5", "o", "b", "c", "d", "e"));
    }

    @Test
    void lineEndingsAreNotNormalized() {
        assertThat(v("DANG_KHAM", "5", "a\r\nb", "b", "c", "d", "e"))
                .isNotEqualTo(v("DANG_KHAM", "5", "a\nb", "b", "c", "d", "e"));
    }

    /** Giới hạn đã ghi trong hợp đồng: là dấu vân tay, không phải revision — A → B → A cho lại cùng giá trị. */
    @Test
    void fingerprintIsNotARevisionAtoBtoAReturnsTheSameValue() {
        MedicalRecord record = record(RecordStatus.DANG_KHAM, 5, "a", "b", "c", "d", "e");
        String first = ContentVersion.of(record);
        record.setDiagnosis("khac");
        assertThat(ContentVersion.of(record)).isNotEqualTo(first);
        record.setDiagnosis("c");
        assertThat(ContentVersion.of(record)).isEqualTo(first);
    }

    // ---------------- ClinicalContent.fromBody ----------------

    private static JsonNode body(String json) throws Exception {
        return JSON.readTree(json);
    }

    @Test
    void fullBodyWithNullAndEmptyIsAccepted() throws Exception {
        ClinicalContent content = ClinicalContent.fromBody(body(
                "{\"symptoms\":null,\"clinicalExamination\":\"\",\"diagnosis\":\"cd\",\"treatmentPlan\":\" kh \",\"note\":null}"));
        assertThat(content.symptoms()).isNull();
        assertThat(content.clinicalExamination()).isEmpty();
        assertThat(content.treatmentPlan()).isEqualTo(" kh ");                // không trim khi lưu
        assertThat(content.missingRequired()).containsExactly("clinicalExamination");
    }

    @ParameterizedTest
    @ValueSource(strings = {"symptoms", "clinicalExamination", "diagnosis", "treatmentPlan", "note"})
    void everyFieldMustBePresent(String missing) throws Exception {
        StringBuilder sb = new StringBuilder("{");
        for (String f : ClinicalContent.FIELDS) {
            if (!f.equals(missing)) sb.append('"').append(f).append("\":\"x\",");
        }
        sb.setLength(sb.length() - 1);
        sb.append('}');
        JsonNode node = body(sb.toString());
        assertThatThrownBy(() -> ClinicalContent.fromBody(node)).isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode()).isEqualTo(ErrorCode.MR_REQUEST_INVALID);
    }

    @Test
    void nonTextValuesAndNonObjectBodiesAreRejected() throws Exception {
        for (String json : new String[]{
                "{\"symptoms\":1,\"clinicalExamination\":\"\",\"diagnosis\":\"\",\"treatmentPlan\":\"\",\"note\":\"\"}",
                "{\"symptoms\":{},\"clinicalExamination\":\"\",\"diagnosis\":\"\",\"treatmentPlan\":\"\",\"note\":\"\"}",
                "[]", "\"x\""}) {
            JsonNode node = body(json);
            assertThatThrownBy(() -> ClinicalContent.fromBody(node)).isInstanceOf(AppException.class)
                    .extracting(e -> ((AppException) e).getErrorCode()).isEqualTo(ErrorCode.MR_REQUEST_INVALID);
        }
        assertThatThrownBy(() -> ClinicalContent.fromBody(null)).isInstanceOf(AppException.class);
    }

    @Test
    void whitespaceOnlyRequiredFieldsCountAsMissing() {
        ClinicalContent content = new ClinicalContent(null, "  ", "\t", "\n", null);
        assertThat(content.missingRequired()).containsExactly("clinicalExamination", "diagnosis", "treatmentPlan");
        assertThat(new ClinicalContent(null, "a", "b", "c", null).missingRequired()).isEmpty();
    }
}

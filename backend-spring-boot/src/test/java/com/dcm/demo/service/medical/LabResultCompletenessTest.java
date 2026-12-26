package com.dcm.demo.service.medical;

import com.dcm.demo.exception.AppException;
import com.dcm.demo.exception.ErrorCode;
import com.dcm.demo.model.LabResult;
import com.dcm.demo.model.LabResultDetail;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** D8-PKG-LABCLOSE: quy tắc "kết quả đã đủ" trước khi xét nghiệm HOAN_THANH (thuần bộ nhớ). */
class LabResultCompletenessTest {
    private static LabResultDetail detail(String value) {
        LabResultDetail d = new LabResultDetail();
        d.setValue(value);
        return d;
    }

    private static LabResult result(LabResultDetail... details) {
        LabResult r = new LabResult();
        r.setLabResultDetails(new java.util.ArrayList<>(List.of(details)));
        return r;
    }

    @Test
    void allValuesFilledIsComplete() {
        assertThat(LabResultCompleteness.isFilled(result(detail("5.2"), detail("0")))).isTrue();
    }

    @Test
    void nullOrBlankValueIsIncomplete() {
        assertThat(LabResultCompleteness.isFilled(result(detail("5.2"), detail(null)))).isFalse();
        assertThat(LabResultCompleteness.isFilled(result(detail("   ")))).isFalse();
        assertThat(LabResultCompleteness.isFilled(result(detail("")))).isFalse();
    }

    @Test
    void resultWithoutConfiguredParamsKeepsOldBehaviour() {
        assertThat(LabResultCompleteness.isFilled(result())).isTrue();
    }

    @Test
    void missingResultOrDetailListIsIncomplete() {
        assertThat(LabResultCompleteness.isFilled(null)).isFalse();
        LabResult r = new LabResult();
        r.setLabResultDetails(null);
        assertThat(LabResultCompleteness.isFilled(r)).isFalse();
    }

    @Test
    void requireFilledThrowsTheDedicatedCode() {
        assertThatThrownBy(() -> LabResultCompleteness.requireFilled(result(detail(null))))
                .isInstanceOf(AppException.class)
                .satisfies(e -> assertThat(((AppException) e).getErrorCode()).isEqualTo(ErrorCode.LAB_RESULT_INCOMPLETE));
        LabResultCompleteness.requireFilled(result(detail("1")));
    }
}

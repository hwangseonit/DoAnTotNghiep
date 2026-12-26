package com.dcm.demo.service.impl;

import com.dcm.demo.model.LabResultDetail.RangeStatus;
import com.dcm.demo.repository.ImageLabRepository;
import com.dcm.demo.repository.LabResultDetailRepository;
import com.dcm.demo.repository.LabResultRepository;
import com.dcm.demo.repository.ParamRepository;
import com.dcm.demo.service.interfaces.LabOrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * SERVICE-KSK: mô tả (characterization) cách hệ thống hiện hành đánh giá giá trị kết quả xét nghiệm khi hoàn thành chỉ định
 * ({@code LabProcessingServiceImpl.completeLabOrder} → {@code getRangeStatus}). Không đổi code; dùng làm căn cứ:
 * Creatinin (số, khoảng "53-115" theo danh mục gốc) đi được; tinh dịch đồ cần giá trị chữ / ngưỡng một phía → chưa hỗ trợ.
 */
class LabResultValueFormatTest {

    private final LabResultServiceImpl service = new LabResultServiceImpl(mock(LabOrderService.class),
            mock(ParamRepository.class), mock(LabResultDetailRepository.class), mock(LabResultRepository.class),
            mock(ImageLabRepository.class));

    @ParameterizedTest
    @CsvSource({"52,THAP", "53,TRUNG_BINH", "88,TRUNG_BINH", "88.5,TRUNG_BINH", "115,TRUNG_BINH", "116,CAO", "250,CAO"})
    void creatininNumericValueIsClassifiedAgainstTheCatalogRange(String value, RangeStatus expected) {
        assertThat(service.getRangeStatus("53-115", value)).isEqualTo(expected);
    }

    @Test
    void decimalCommaIsNotAcceptedSoTheResultFormMustUseADot() {
        assertThatThrownBy(() -> service.getRangeStatus("53-115", "88,5")).isInstanceOf(NumberFormatException.class);
    }

    /** Dạng kết quả tinh dịch đồ (mô tả, ngưỡng một phía) — hiện làm hoàn thành chỉ định lỗi (500), không lưu được. */
    @Test
    void qualitativeOrOneSidedResultsAreNotSupported() {
        assertThatThrownBy(() -> service.getRangeStatus("53-115", "Trắng đục")).isInstanceOf(NumberFormatException.class);
        assertThatThrownBy(() -> service.getRangeStatus(">=1.5", "2.0")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.getRangeStatus("Bình thường", "Bình thường")).isInstanceOf(NumberFormatException.class);
        assertThatThrownBy(() -> service.getRangeStatus("53-115", null)).isInstanceOf(NullPointerException.class);
    }
}

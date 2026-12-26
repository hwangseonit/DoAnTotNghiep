package com.dcm.demo.exception;

import com.dcm.demo.dto.response.ApiResponse;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {

    // OTP-1: cooldown/hạn mức xin mã → 429 kèm Retry-After (giây); thân giữ dạng ApiResponse{data: mã lỗi, message}
    @ExceptionHandler(OtpRateLimitException.class)
    public ResponseEntity<?> handleOtpRateLimit(OtpRateLimitException exception) {
        ErrorCode error = exception.getErrorCode();
        return ResponseEntity.status(error.getHttpStatus())
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(new ApiResponse<>(error.getCode(), error.getMessage()));
    }

    // D8-PKG: RCP_409_RESOURCE_UNAVAILABLE kèm danh sách bước/nguồn lực bị ảnh hưởng (khuôn {data, message} + affected)
    @ExceptionHandler(AffectedResourceException.class)
    public ResponseEntity<?> handleAffectedResource(AffectedResourceException exception) {
        ErrorCode error = exception.getErrorCode();
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("data", error.getCode());
        body.put("message", error.getMessage());
        body.put("affected", exception.getAffected());
        return new ResponseEntity<>(body, error.getHttpStatus());
    }

    /** DOCTOR-SCHEDULE-LEAVE: {@code {data: mã, message, impact}} — danh sách lịch hẹn/phân bổ cần xử lý. */
    @ExceptionHandler(ScheduleImpactException.class)
    public ResponseEntity<?> handleScheduleImpact(ScheduleImpactException exception) {
        ErrorCode error = exception.getErrorCode();
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("data", error.getCode());
        body.put("message", error.getMessage());
        body.put("impact", exception.getImpact());
        return new ResponseEntity<>(body, error.getHttpStatus());
    }

    @ExceptionHandler(AppException.class)
    public ResponseEntity<?> handleAppException(AppException appException) {
        ErrorCode error = appException.getErrorCode();
        return new ResponseEntity<>(
                new ApiResponse<>(error.getCode(), error.getMessage()), error.getHttpStatus());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handelValidationException(MethodArgumentNotValidException exception) {
        List<FieldError> fieldErrors = exception.getBindingResult().getFieldErrors();

        List<String> errors = fieldErrors
                .stream()
                .map(DefaultMessageSourceResolvable::getDefaultMessage).toList();

        return new ResponseEntity<>(errors, HttpStatus.BAD_REQUEST);
    }

    // Body JSON hỏng / sai kiểu (ngày, giờ, ID) và tham số đường dẫn/query sai kiểu: 400, không lặp lại dữ liệu gửi lên
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<?> handleMalformedRequest(Exception exception) {
        ErrorCode error = ErrorCode.REQUEST_MALFORMED;
        return new ResponseEntity<>(new ApiResponse<>(error.getCode(), error.getMessage()), error.getHttpStatus());
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<?> handleRuntimeException(RuntimeException ex) {
        return new ResponseEntity<>(
                new ApiResponse<>("", ex.getMessage()), HttpStatus.INTERNAL_SERVER_ERROR);
    }

}

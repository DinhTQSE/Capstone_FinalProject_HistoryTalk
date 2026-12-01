package com.historytalk.exception;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private ResponseEntity<ErrorResponse> buildErrorResponse(BaseException ex) {
        ErrorResponse errorResponse = ErrorResponse.builder()
                .success(false)
                .errorCode(ex.getErrorCode())
                .message(ex.getMessage())
                .status(ex.getHttpStatus())
                .timestamp(LocalDateTime.now(ZoneOffset.UTC))
                .build();
        return ResponseEntity.status(ex.getHttpStatus()).body(errorResponse);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> handlerResourceNotFound(ResourceNotFoundException ex) {
        return buildErrorResponse(ex);
    }

    @ExceptionHandler(DataConflictException.class)
    public ResponseEntity<ErrorResponse> handlerDataConflict(DataConflictException ex) {
        return buildErrorResponse(ex);
    }

    @ExceptionHandler(SystemException.class)
    public ResponseEntity<ErrorResponse> handleSystem(SystemException ex) {
        return buildErrorResponse(ex);
    }

    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<ErrorResponse> handleInvalidRequest(InvalidRequestException ex) {
        return buildErrorResponse(ex);
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ErrorResponse> handleUnauthorized(UnauthorizedException ex) {
        return buildErrorResponse(ex);
    }

    @ExceptionHandler(FeatureLockedException.class)
    public ResponseEntity<ErrorResponse> handleFeatureLocked(FeatureLockedException ex) {
        ErrorResponse errorResponse = ErrorResponse.builder()
                .success(false)
                .errorCode(ex.getErrorCode())
                .message(ex.getMessage())
                .errors(java.util.Map.of("feature", ex.getFeature().name()))
                .status(ex.getHttpStatus())
                .timestamp(LocalDateTime.now(ZoneOffset.UTC))
                .build();
        return ResponseEntity.status(ex.getHttpStatus()).body(errorResponse);
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ErrorResponse> handleForbidden(ForbiddenException ex) {
        return buildErrorResponse(ex);
    }

    /** Upload larger than spring.servlet.multipart.max-file-size (MSG26) – previously a 413 with an empty body. */
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleMaxUploadSize(org.springframework.web.multipart.MaxUploadSizeExceededException ex) {
        ErrorResponse errorResponse = ErrorResponse.builder()
                .success(false)
                .errorCode(HttpStatus.PAYLOAD_TOO_LARGE.value())
                .message("Dung lượng file vượt quá giới hạn tối đa 50MB")
                .status(HttpStatus.PAYLOAD_TOO_LARGE)
                .timestamp(LocalDateTime.now())
                .build();
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(errorResponse);
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(org.springframework.security.access.AccessDeniedException ex) {
        ErrorResponse errorResponse = ErrorResponse.builder()
                .success(false)
                .errorCode(HttpStatus.FORBIDDEN.value())
                .message(accessDeniedMessage(ex.getMessage()))
                .status(HttpStatus.FORBIDDEN)
                .timestamp(LocalDateTime.now(ZoneOffset.UTC))
                .build();
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(errorResponse);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgument(IllegalArgumentException ex) {
        ErrorResponse errorResponse = ErrorResponse.builder()
                .success(false)
                .errorCode(HttpStatus.BAD_REQUEST.value())
                .message("Tham số không hợp lệ: " + ex.getMessage())
                .status(HttpStatus.BAD_REQUEST)
                .timestamp(LocalDateTime.now(ZoneOffset.UTC))
                .build();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);
    }

    // Lỗi validate @NotNull, @Pattern, @Size
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidationExceptions(MethodArgumentNotValidException ex) {
        Map<String, String> errors = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .collect(Collectors.toMap(
                        fieldError -> fieldError.getField(),
                        DefaultMessageSourceResolvable::getDefaultMessage,
                        (existing, replacement) -> existing // nếu có trùng field thì giữ lỗi đầu tiên
                ));

        ErrorResponse errorResponse = ErrorResponse.builder()
                .success(false)
                .errorCode(HttpStatus.BAD_REQUEST.value())
                .message("Dữ liệu đầu vào không hợp lệ")
                .errors(errors)
                .status(HttpStatus.BAD_REQUEST)
                .timestamp(LocalDateTime.now(ZoneOffset.UTC))
                .build();

        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorResponse);
    }

    // Lỗi sai kiểu dữ liệu JSON khi mapping request sang DTO
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleInvalidFormat(HttpMessageNotReadableException ex) {
        Map<String, String> errors = new LinkedHashMap<>();

        // Nếu lỗi là InvalidFormatException
        if (ex.getCause() instanceof InvalidFormatException ife) {
            String fieldName = ife.getPath().stream()
                    .map(JsonMappingException.Reference::getFieldName)
                    .collect(Collectors.joining("."));
            String invalidValue = String.valueOf(ife.getValue());
            String expectedType = ife.getTargetType().getSimpleName();

            errors.put(fieldName, String.format("Giá trị đầu vào '%s' không hợp lệ, phải là kiểu %s", invalidValue, expectedType));
        } else {
            errors.put("requestBody", "Dữ liệu JSON không hợp lệ");
        }
        
        ErrorResponse errorResponse = ErrorResponse.builder()
                .success(false)
                .errorCode(HttpStatus.BAD_REQUEST.value())
                .message("Dữ liệu đầu vào không hợp lệ")
                .errors(errors)
                .status(HttpStatus.BAD_REQUEST)
                .timestamp(LocalDateTime.now(ZoneOffset.UTC))
                .build();

        return ResponseEntity.badRequest().body(errorResponse);
    }


    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ErrorResponse> handleRateLimitExceeded(RateLimitExceededException ex) {
        return buildErrorResponse(ex);
    }

    /**
     * Keeps custom (already Vietnamese, possibly code-prefixed) messages and replaces Spring's
     * default English "Access Denied" with a Vietnamese one.
     */
    public static String accessDeniedMessage(String raw) {
        if (raw == null || raw.isBlank() || "Access Denied".equalsIgnoreCase(raw.trim())) {
            return "Bạn không có quyền thực hiện thao tác này";
        }
        return raw;
    }
}

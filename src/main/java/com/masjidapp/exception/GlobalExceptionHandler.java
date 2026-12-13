package com.masjidapp.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.masjidapp.config.RequestIdFilter;
import jakarta.validation.ConstraintViolationException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

        /**
         * Handle validation errors
         */
        @ExceptionHandler(MethodArgumentNotValidException.class)
        public ResponseEntity<ErrorResponse> handleValidationException(MethodArgumentNotValidException ex) {
                Map<String, String> errors = new HashMap<>();
                ex.getBindingResult().getAllErrors().forEach(error -> {
                        String fieldName = ((FieldError) error).getField();
                        String errorMessage = error.getDefaultMessage();
                        errors.put(fieldName, errorMessage);
                });

                log.warn("Validation error: {}", errors);

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("VALIDATION_ERROR")
                                                .message("Validation failed")
                                                .details(errors)
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.badRequest().body(response);
        }

        /**
         * Handle validation of DTOs checked programmatically (e.g. multipart event
         * forms). The message lists every problem so the UI can show it as-is.
         */
        @ExceptionHandler(ConstraintViolationException.class)
        public ResponseEntity<ErrorResponse> handleConstraintViolation(ConstraintViolationException ex) {
                Map<String, String> errors = new TreeMap<>();
                ex.getConstraintViolations().forEach(violation ->
                                errors.merge(violation.getPropertyPath().toString(), violation.getMessage(),
                                                (first, second) -> first + "; " + second));

                log.warn("Validation error: {}", errors);

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("VALIDATION_ERROR")
                                                .message(String.join(". ", errors.values()))
                                                .details(errors)
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.badRequest().body(response);
        }

        /**
         * Handle database constraint failures (value too long, null in a required
         * column, duplicate key, ...). The raw database message is logged but never
         * returned, since it exposes schema details and means nothing to users.
         */
        @ExceptionHandler(DataIntegrityViolationException.class)
        public ResponseEntity<ErrorResponse> handleDataIntegrityViolation(DataIntegrityViolationException ex) {
                log.error("Data integrity violation: {}", ex.getMostSpecificCause().getMessage(), ex);

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("INVALID_DATA")
                                                .message("Some of the information could not be saved. Please check that each field is filled in correctly and is not too long, then try again.")
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.badRequest().body(response);
        }

        /**
         * Handle invalid credentials
         */
        @ExceptionHandler(InvalidCredentialsException.class)
        public ResponseEntity<ErrorResponse> handleInvalidCredentials(InvalidCredentialsException ex) {
                log.warn("Invalid credentials: {}", ex.getMessage());

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("INVALID_CREDENTIALS")
                                                .message(ex.getMessage())
                                                .details(ex.getDetails())
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);
        }

        /**
         * Sign-in paused after too many wrong passwords
         */
        @ExceptionHandler(AccountLockedException.class)
        public ResponseEntity<ErrorResponse> handleAccountLocked(AccountLockedException ex) {
                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("ACCOUNT_LOCKED")
                                                .message(ex.getMessage())
                                                .details(Map.of("lockedUntil", ex.getLockedUntil().toString()))
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.LOCKED).body(response);
        }

        /**
         * Handle bad credentials from Spring Security
         */
        @ExceptionHandler(BadCredentialsException.class)
        public ResponseEntity<ErrorResponse> handleBadCredentials(BadCredentialsException ex) {
                log.warn("Bad credentials: {}", ex.getMessage());

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("INVALID_CREDENTIALS")
                                                .message("Invalid email or password")
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);
        }

        /**
         * Handle token expired
         */
        @ExceptionHandler(TokenExpiredException.class)
        public ResponseEntity<ErrorResponse> handleTokenExpired(TokenExpiredException ex) {
                log.warn("Token expired: {}", ex.getMessage());

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("TOKEN_EXPIRED")
                                                .message(ex.getMessage())
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(response);
        }

        /**
         * Handle resource not found
         */
        @ExceptionHandler(ResourceNotFoundException.class)
        public ResponseEntity<ErrorResponse> handleResourceNotFound(ResourceNotFoundException ex) {
                log.warn("Resource not found: {}", ex.getMessage());

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("NOT_FOUND")
                                                .message(ex.getMessage())
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
        }

        /**
         * Handle access denied
         */
        @ExceptionHandler(AccessDeniedException.class)
        public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex) {
                log.warn("Access denied: {}", ex.getMessage());

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("FORBIDDEN")
                                                .message("You don't have permission to access this resource")
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(response);
        }

        /** An admin tried something only an owner of the masjid may do (MG-223). */
        @ExceptionHandler(OwnerOnlyException.class)
        public ResponseEntity<ErrorResponse> handleOwnerOnly(OwnerOnlyException ex) {
                log.warn("Owner-only action refused");

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("OWNER_ONLY")
                                                .message(ex.getMessage())
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(response);
        }

        /**
         * Handle invalid event state
         */
        @ExceptionHandler(InvalidEventStateException.class)
        public ResponseEntity<ErrorResponse> handleInvalidEventState(InvalidEventStateException ex) {
                log.warn("Invalid event state: {}", ex.getMessage());

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("INVALID_STATE")
                                                .message(ex.getMessage())
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
        }

        @ExceptionHandler(MasjidChoiceRequiredException.class)
        public ResponseEntity<ErrorResponse> handleMasjidChoice(MasjidChoiceRequiredException ex) {
                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("MASJID_CHOICE_REQUIRED")
                                                .message(ex.getMessage())
                                                .details(Map.of("masjids", ex.getMasjids()))
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
        }

        @ExceptionHandler(LinkException.class)
        public ResponseEntity<ErrorResponse> handleLink(LinkException ex) {
                log.warn("Link refused ({}): {}", ex.getCode(), ex.getMessage());

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code(ex.getCode())
                                                .message(ex.getMessage())
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

        @ExceptionHandler(ConflictException.class)
        public ResponseEntity<ErrorResponse> handleConflict(ConflictException ex) {
                log.warn("Conflict: {}", ex.getMessage());

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("CONFLICT")
                                                .message(ex.getMessage())
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.CONFLICT).body(response);
        }

        /**
         * Handle illegal argument / bad request errors
         */
        @ExceptionHandler(IllegalArgumentException.class)
        public ResponseEntity<ErrorResponse> handleIllegalArgument(IllegalArgumentException ex) {
                log.warn("Bad request: {}", ex.getMessage());

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("BAD_REQUEST")
                                                .message(ex.getMessage())
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.badRequest().body(response);
        }

        /**
         * Handle missing request parameters
         */
        @ExceptionHandler(MissingServletRequestParameterException.class)
        public ResponseEntity<ErrorResponse> handleMissingParams(MissingServletRequestParameterException ex) {
                log.warn("Missing parameter: {}", ex.getParameterName());

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("BAD_REQUEST")
                                                .message("Required request parameter '" + ex.getParameterName() + "' is missing")
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.badRequest().body(response);
        }

        /**
         * A path that matches no endpoint is a 404, not a server error.
         */
        @ExceptionHandler(NoResourceFoundException.class)
        public ResponseEntity<ErrorResponse> handleNoResource(NoResourceFoundException ex) {
                log.debug("No endpoint: {}", ex.getResourcePath());
                return clientError(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found");
        }

        /**
         * A path or query value of the wrong type (a bad id, a word for a number) is a 400.
         */
        @ExceptionHandler(MethodArgumentTypeMismatchException.class)
        public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
                log.warn("Bad value for '{}': {}", ex.getName(), ex.getValue());
                return clientError(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "Invalid value for '" + ex.getName() + "'");
        }

        @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
        public ResponseEntity<ErrorResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
                log.warn("Method not allowed: {}", ex.getMethod());
                return clientError(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED",
                                ex.getMethod() + " is not supported here");
        }

        @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
        public ResponseEntity<ErrorResponse> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex) {
                log.warn("Unsupported content type: {}", ex.getContentType());
                return clientError(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
                                "Unsupported content type");
        }

        private static ResponseEntity<ErrorResponse> clientError(HttpStatusCode status, String code, String message) {
                return ResponseEntity.status(status).body(ErrorResponse.builder()
                                .error(ErrorDetails.builder().code(code).message(message).build())
                                .meta(Meta.now())
                                .build());
        }

        /**
         * Handle all other exceptions
         */
        @ExceptionHandler(Exception.class)
        public ResponseEntity<ErrorResponse> handleGenericException(Exception ex) {
                log.error("Unexpected error: {}", ex.getMessage(), ex);

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code("INTERNAL_ERROR")
                                                .message("An unexpected error occurred")
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(response);
        }

        // ============================================
        // Response DTOs
        // ============================================

        @Data
        @Builder
        @NoArgsConstructor
        @AllArgsConstructor
        @JsonInclude(JsonInclude.Include.NON_NULL)
        public static class ErrorResponse {
                private ErrorDetails error;
                private Meta meta;
        }

        @Data
        @Builder
        @NoArgsConstructor
        @AllArgsConstructor
        @JsonInclude(JsonInclude.Include.NON_NULL)
        public static class ErrorDetails {
                private String code;
                private String message;
                private Map<String, ?> details;
        }

        @Data
        @Builder
        @NoArgsConstructor
        @AllArgsConstructor
        public static class Meta {
                private String timestamp;
                private String requestId;

                public static Meta now() {
                        return Meta.builder()
                                        .timestamp(Instant.now().toString())
                                        .requestId(RequestIdFilter.currentRequestId())
                                        .build();
                }
        }

        /**
         * Handle request not process exception
         */
        @ExceptionHandler(MARequestException.class)
        public ResponseEntity<ErrorResponse> handleMARequest(MARequestException ex) {
                log.warn("Request unable to processed : {}", ex.getMessage());

                ErrorResponse response = ErrorResponse.builder()
                                .error(ErrorDetails.builder()
                                                .code(ex.getField() == null ? "BAD_REQUEST" : "VALIDATION_ERROR")
                                                .message(ex.getMessage())
                                                .details(ex.getField() == null ? null : Map.of(ex.getField(), ex.getMessage()))
                                                .build())
                                .meta(Meta.now())
                                .build();

                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleInvalidEnum(HttpMessageNotReadableException ex) {

        Throwable cause = ex.getCause();
        ErrorResponse.ErrorResponseBuilder responseBuilder = ErrorResponse.builder().meta(Meta.now());
        ErrorDetails.ErrorDetailsBuilder detailsBuilder = ErrorDetails.builder().code("BAD_REQUEST").message("Invalid request payload");
        if (cause instanceof InvalidFormatException invalidFormatException &&
                invalidFormatException.getTargetType().isEnum()) {

            Class<?> enumClass = invalidFormatException.getTargetType();
            String allowedValues = Arrays.toString(enumClass.getEnumConstants());

            Map<String, String> error = new HashMap<>();
            error.put("error", "Invalid value for enum");
            error.put("allowedValues", allowedValues);
            detailsBuilder.details(error);
        }

        return ResponseEntity.badRequest().body(responseBuilder.error(detailsBuilder.build()).build());
    }

}

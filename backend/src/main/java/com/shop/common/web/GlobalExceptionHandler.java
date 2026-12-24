package com.shop.common.web;

import com.shop.common.persistence.DbErrors;
import com.shop.common.persistence.RowVersionConflictException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 오류 응답 형식: RFC 9457 Problem Details(application/problem+json)에 code를 더한다.
 * DB 제약 위반은 제약 이름만 돌려주고 SQL·값은 응답에도 로그에도 남기지 않는다.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail business(BusinessException e) {
        ProblemDetail p = problem(e.code(), e.getMessage());
        e.properties().forEach(p::setProperty);
        return p;
    }

    @ExceptionHandler(RowVersionConflictException.class)
    public ProblemDetail conflict(RowVersionConflictException e) {
        return problem(HttpStatus.CONFLICT, ErrorCode.ROW_VERSION_CONFLICT, "다른 사용자가 먼저 수정했습니다. 새로 불러온 뒤 다시 시도하세요.");
    }

    /** 교착(1213)·잠금 대기 초과(1205): 다시 시도할 수 있는 충돌 (구현 IM-974 A) */
    @ExceptionHandler(org.springframework.dao.PessimisticLockingFailureException.class)
    public ProblemDetail lockConflict(org.springframework.dao.PessimisticLockingFailureException e) {
        log.warn("잠금 충돌: {}", e.getMostSpecificCause().getMessage());
        return problem(HttpStatus.CONFLICT, ErrorCode.LOCK_CONFLICT_RETRY, "요청이 몰려 처리하지 못했습니다. 잠시 후 다시 시도하세요.");
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ProblemDetail duplicate(DuplicateKeyException e) {
        log.warn("UK 중복: {}", DbErrors.brief(e));
        ProblemDetail p = problem(HttpStatus.CONFLICT, ErrorCode.DUPLICATE, "이미 있는 값입니다.");
        p.setProperty("constraint", DbErrors.constraintName(e));
        return p;
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail integrity(DataIntegrityViolationException e) {
        log.warn("DB 제약 위반: {}", DbErrors.brief(e));
        ProblemDetail p = problem(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCode.CONSTRAINT_VIOLATION, "저장할 수 없는 값입니다.");
        p.setProperty("constraint", DbErrors.constraintName(e));
        return p;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail invalid(MethodArgumentNotValidException e) {
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, "요청 값이 올바르지 않습니다.");
        p.setProperty("fields", e.getBindingResult().getFieldErrors().stream()
                .map(f -> java.util.Map.of("field", f.getField(), "message", String.valueOf(f.getDefaultMessage()))).toList());
        return p;
    }

    /** 본문 JSON을 읽지 못하거나 칸 타입이 틀림: 400 (구현 IM-489 A, 전에는 처리하지 못한 오류 500) */
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ProblemDetail unreadable(org.springframework.http.converter.HttpMessageNotReadableException e) {
        return problem(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, "요청 본문을 읽을 수 없습니다.");
    }

    /** 판매 채널 헤더가 없거나 값이 PC·MOBILE_WEB·APP이 아님 (IM-36 A) */
    @ExceptionHandler({org.springframework.web.bind.MissingRequestHeaderException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    public ProblemDetail badParam(Exception e) {
        boolean channel = (e instanceof org.springframework.web.bind.MissingRequestHeaderException m && SalesChannel.HEADER.equals(m.getHeaderName()))
                || (e instanceof org.springframework.web.method.annotation.MethodArgumentTypeMismatchException t && t.getRequiredType() == SalesChannel.class);
        if (channel) return problem(ErrorCode.SALES_CHANNEL_REQUIRED, "판매 채널 헤더 " + SalesChannel.HEADER + "(PC, MOBILE_WEB, APP)가 필요합니다.");
        return problem(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, "요청 값이 올바르지 않습니다.");
    }

    /** 필수 조회 조건·파일이 없음: 400과 빠진 칸 이름 (전에는 처리하지 못한 오류 500, 2026-12-17) */
    @ExceptionHandler({org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.multipart.support.MissingServletRequestPartException.class})
    public ProblemDetail missingParam(Exception e) {
        String name = e instanceof org.springframework.web.bind.MissingServletRequestParameterException m ? m.getParameterName()
                : ((org.springframework.web.multipart.support.MissingServletRequestPartException) e).getRequestPartName();
        return problem(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, "필수 값이 없습니다: " + name);
    }

    /** 올린 파일이 한도를 넘음: 413 (전에는 처리하지 못한 오류 500, STB-88) */
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ProblemDetail tooLarge(org.springframework.web.multipart.MaxUploadSizeExceededException e) {
        return problem(ErrorCode.CONTENT_TOO_LARGE, "올린 파일이 받을 수 있는 크기를 넘습니다.");
    }

    /** 올린 본문을 풀 수 없음(중간에 끊김, 잘못된 모양): 400 (STB-88) */
    @ExceptionHandler(org.springframework.web.multipart.MultipartException.class)
    public ProblemDetail badMultipart(org.springframework.web.multipart.MultipartException e) {
        return problem(ErrorCode.INVALID_REQUEST, "올린 파일을 읽을 수 없습니다.");
    }

    /** 이 주소가 받지 않는 본문 형식: 415와 Accept 머리글 (전에는 처리하지 못한 오류 500, STB-88) */
    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    public org.springframework.http.ResponseEntity<ProblemDetail> unsupportedType(org.springframework.web.HttpMediaTypeNotSupportedException e) {
        return org.springframework.http.ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).headers(e.getHeaders())
                .body(problem(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "이 주소가 받지 않는 본문 형식입니다."));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ProblemDetail notFound(NoResourceFoundException e) {
        return problem(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "없는 주소입니다.");
    }

    /** 있는 주소에 받지 않는 메서드: 405와 Allow 머리글 (RFC 9110, 전에는 처리하지 못한 오류 500, STB-41) */
    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public org.springframework.http.ResponseEntity<ProblemDetail> methodNotAllowed(org.springframework.web.HttpRequestMethodNotSupportedException e) {
        return org.springframework.http.ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).headers(e.getHeaders())
                .body(problem(ErrorCode.METHOD_NOT_ALLOWED, "이 주소는 " + e.getMethod() + " 요청을 받지 않습니다."));
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail unexpected(Exception e) {
        log.error("처리하지 못한 오류", DbErrors.forLog(e));
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "처리 중 오류가 났습니다.");
    }

    public static ProblemDetail problem(ErrorCode code, String detail) {
        return problem(code.status(), code, detail);
    }

    private static ProblemDetail problem(HttpStatus status, ErrorCode code, String detail) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detail);
        p.setProperty("code", code.name());
        return p;
    }
}

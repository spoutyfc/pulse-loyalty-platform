package com.pulseloyalty.core.api;

import com.pulseloyalty.core.account.EmailAlreadyEnrolledException;
import com.pulseloyalty.core.account.InsufficientPointsException;
import com.pulseloyalty.core.account.MemberNotFoundException;
import com.pulseloyalty.core.idempotency.IdempotencyKeyReusedException;
import com.pulseloyalty.core.transaction.DuplicateOrderException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.Errors;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps every failure to RFC 9457 problem details. The {@code code} property is the stable contract
 * for clients; {@code detail} is for people.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  record FieldProblem(String field, String message) {}

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  @ExceptionHandler
  ProblemDetail memberNotFound(MemberNotFoundException e) {
    return problem(HttpStatus.NOT_FOUND, "MEMBER_NOT_FOUND", e.getMessage());
  }

  @ExceptionHandler
  ProblemDetail emailTaken(EmailAlreadyEnrolledException e) {
    return problem(HttpStatus.CONFLICT, "EMAIL_ALREADY_ENROLLED", e.getMessage());
  }

  @ExceptionHandler
  ProblemDetail duplicateOrder(DuplicateOrderException e) {
    return problem(HttpStatus.CONFLICT, "DUPLICATE_ORDER", e.getMessage());
  }

  @ExceptionHandler
  ProblemDetail insufficientPoints(InsufficientPointsException e) {
    var problem = problem(HttpStatus.CONFLICT, "INSUFFICIENT_POINTS", e.getMessage());
    problem.setProperty("requested", e.requested());
    problem.setProperty("available", e.available());
    return problem;
  }

  @ExceptionHandler
  ProblemDetail idempotencyKeyReused(IdempotencyKeyReusedException e) {
    return problem(HttpStatus.UNPROCESSABLE_ENTITY, "IDEMPOTENCY_KEY_REUSED", e.getMessage());
  }

  /** Two members submitted the same order at the same moment; a unique constraint stopped one. */
  @ExceptionHandler
  ProblemDetail constraintViolation(DataIntegrityViolationException e) {
    log.warn("Write rejected by a database constraint", e);
    return problem(
        HttpStatus.CONFLICT, "CONFLICT", "The request conflicts with an existing record");
  }

  @ExceptionHandler
  ResponseEntity<ProblemDetail> lockTimeout(PessimisticLockingFailureException e) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .header(HttpHeaders.RETRY_AFTER, "1")
        .body(
            problem(
                HttpStatus.SERVICE_UNAVAILABLE,
                "ACCOUNT_BUSY",
                "Another transaction for this member is in progress; retry with the same key"));
  }

  @ExceptionHandler
  ProblemDetail unexpected(Exception e) {
    log.error("Unhandled exception", e);
    return problem(
        HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An unexpected error occurred");
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return validationFailed(e, fieldErrors(e), headers, status, request);
  }

  /** Raised instead of the above when the handler also constrains headers or query parameters. */
  @Override
  protected ResponseEntity<Object> handleHandlerMethodValidationException(
      HandlerMethodValidationException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    var errors =
        e.getParameterValidationResults().stream()
            .flatMap(
                result ->
                    result instanceof ParameterErrors body
                        ? fieldErrors(body).stream()
                        : result.getResolvableErrors().stream()
                            .map(
                                error ->
                                    new FieldProblem(
                                        result.getMethodParameter().getParameterName(),
                                        error.getDefaultMessage())))
            .toList();
    return validationFailed(e, errors, headers, status, request);
  }

  /** Gives framework-generated problems, such as malformed JSON, a {@code code} as well. */
  @Override
  protected ResponseEntity<Object> createResponseEntity(
      Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    if (body instanceof ProblemDetail problem
        && (problem.getProperties() == null || !problem.getProperties().containsKey("code"))) {
      problem.setProperty("code", HttpStatus.valueOf(status.value()).name());
    }
    return super.createResponseEntity(body, headers, status, request);
  }

  private ResponseEntity<Object> validationFailed(
      Exception e,
      List<FieldProblem> errors,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    var problem =
        problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "One or more fields are invalid");
    problem.setProperty("errors", errors);
    return handleExceptionInternal(e, problem, headers, status, request);
  }

  private static List<FieldProblem> fieldErrors(Errors errors) {
    return errors.getFieldErrors().stream()
        .map(error -> new FieldProblem(error.getField(), error.getDefaultMessage()))
        .toList();
  }

  private static ProblemDetail problem(HttpStatus status, String code, String detail) {
    var problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setProperty("code", code);
    return problem;
  }
}

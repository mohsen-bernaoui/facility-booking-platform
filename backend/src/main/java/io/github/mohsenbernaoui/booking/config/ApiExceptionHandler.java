package io.github.mohsenbernaoui.booking.config;

import java.util.LinkedHashMap;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Errors leave the API as RFC 9457 problem details. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    /** Only the constraints a user can run into become a conflict; anything else is a real fault. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail constraint(DataIntegrityViolationException e) {
        String cause = String.valueOf(NestedExceptionUtils.getMostSpecificCause(e).getMessage());
        if (cause.contains("booking_no_overlap")) {
            return conflict("That time has just been booked. Choose another slot.");
        }
        if (cause.contains("resource_name_unique")) {
            return conflict("Another resource already has that name.");
        }
        throw e;
    }

    /** Postgres may break a race between two overlapping bookings with a deadlock instead. */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    ProblemDetail race() {
        return conflict("Someone else is booking this at the same moment. Try again.");
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail stale() {
        return conflict("Someone else changed this. Reload to see the latest version.");
    }

    private static ProblemDetail conflict(String detail) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, detail);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var errors = new LinkedHashMap<String, String>();
        ex.getBindingResult().getFieldErrors()
                .forEach(e -> errors.putIfAbsent(e.getField(), e.getDefaultMessage()));
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "Check the highlighted fields.");
        problem.setProperty("errors", errors);
        return ResponseEntity.status(status).body(problem);
    }
}

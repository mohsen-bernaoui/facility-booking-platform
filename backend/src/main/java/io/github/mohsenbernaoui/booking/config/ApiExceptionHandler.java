package io.github.mohsenbernaoui.booking.config;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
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

    /** Values PostgreSQL cannot hold: a NUL character in text, or a date outside its range. */
    private static final Set<String> UNSTORABLE = Set.of("22021", "22008", "22009");

    /** Only the database errors a user can cause are answered; anything else is a real fault. */
    @ExceptionHandler(DataAccessException.class)
    ProblemDetail database(DataAccessException e) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(e);
        String message = String.valueOf(cause.getMessage());
        if (message.contains("booking_no_overlap")) {
            return conflict("That time has just been booked. Choose another slot.");
        }
        if (message.contains("resource_name_unique")) {
            String taken = "Another resource already has that name.";
            var problem = conflict(taken);
            problem.setProperty("errors", Map.of("name", taken));
            return problem;
        }
        if (cause instanceof SQLException sql && sql.getSQLState() != null && UNSTORABLE.contains(sql.getSQLState())) {
            return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                    "Something in that request is out of range or cannot be stored.");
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

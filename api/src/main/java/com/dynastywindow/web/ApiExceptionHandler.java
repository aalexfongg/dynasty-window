package com.dynastywindow.web;

import com.dynastywindow.provider.NotFoundException;
import com.dynastywindow.provider.UpstreamUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps provider errors to RFC 9457 problem responses the frontend can show directly. */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail notFound(NotFoundException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        problem.setTitle("Not found");
        return problem;
    }

    @ExceptionHandler(UpstreamUnavailableException.class)
    ProblemDetail upstreamUnavailable(UpstreamUnavailableException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                e.source() + " is unavailable right now and there's no cached copy yet. Try again in a few minutes.");
        problem.setTitle("Data source unavailable");
        problem.setProperty("source", e.source());
        return problem;
    }
}

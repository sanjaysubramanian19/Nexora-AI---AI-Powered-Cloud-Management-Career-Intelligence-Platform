package com.clouddeploy.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
public class AIQuotaExceededException extends RuntimeException {
    public AIQuotaExceededException(String message) {
        super(message);
    }

    public AIQuotaExceededException(String message, Throwable cause) {
        super(message, cause);
    }
}

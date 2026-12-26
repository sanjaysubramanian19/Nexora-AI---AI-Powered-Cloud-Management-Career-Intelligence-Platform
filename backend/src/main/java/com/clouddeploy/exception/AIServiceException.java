package com.clouddeploy.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.BAD_GATEWAY)
public class AIServiceException extends RuntimeException {
    private final HttpStatus status;

    public AIServiceException(String message) {
        this(message, HttpStatus.BAD_GATEWAY, null);
    }

    public AIServiceException(String message, Throwable cause) {
        this(message, HttpStatus.BAD_GATEWAY, cause);
    }

    public AIServiceException(String message, HttpStatus status) {
        this(message, status, null);
    }

    public AIServiceException(String message, HttpStatus status, Throwable cause) {
        super(message, cause);
        this.status = status != null ? status : HttpStatus.BAD_GATEWAY;
    }

    public HttpStatus getStatus() {
        return status;
    }
}

package az.fitnest.catalog.exception;

import org.springframework.http.HttpStatus;

public class ServiceUnavailableException
        extends BaseException {
    private static final long serialVersionUID = 1L;

    public ServiceUnavailableException(String message) {
        super(message, "SERVICE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE);
    }
}

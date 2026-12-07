package metier.exceptions;

public class RateLimitedException extends PenduException {
    public RateLimitedException(String message) {
        super("RATE_LIMITED", message);
    }
}
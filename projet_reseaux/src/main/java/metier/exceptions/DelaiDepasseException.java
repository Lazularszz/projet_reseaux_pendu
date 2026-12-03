package metier.exceptions;

public class DelaiDepasseException extends PenduException {
    public DelaiDepasseException(String message) {
        super("TIMEOUT", message);
    }
}
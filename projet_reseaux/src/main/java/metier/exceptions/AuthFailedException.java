package metier.exceptions;

public class AuthFailedException extends PenduException {
  public AuthFailedException(String message) {
    super("AUTH_FAILED", message);
  }
}

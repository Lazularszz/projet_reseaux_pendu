package metier.exceptions;

public class UserExistsException extends PenduException {
    public UserExistsException(String message){super("USER_EXISTS", message);
    }
}


package protocole;

import java.util.Set;

// Types de messages définis dans PROTOCOLE.md
public final class TypeMessage {
    // Client -> serveur
    public static final String REGISTER = "REGISTER";
    public static final String LOGIN = "LOGIN";
    public static final String NEW_GAME = "NEW_GAME";
    public static final String JOIN_GAME = "JOIN_GAME";
    public static final String LETTER = "LETTER";
    public static final String WORD = "WORD";
    public static final String SAVE = "SAVE";
    public static final String QUIT = "QUIT";
    public static final String RESUME = "RESUME";

    // Serveur -> client
    public static final String WELCOME = "WELCOME";
    public static final String STATE = "STATE";
    public static final String ERROR = "ERROR";

    public static final Set<String> REQUETES =
            Set.of(REGISTER, LOGIN, NEW_GAME, JOIN_GAME, LETTER, WORD, SAVE, QUIT, RESUME);
    public static final Set<String> REPONSES = Set.of(WELCOME, STATE, ERROR);

    private TypeMessage() { }
}
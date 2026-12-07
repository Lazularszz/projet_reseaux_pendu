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

    public static final String LIST_ROOMS = "LIST_ROOMS";
    public static final String ROOMS = "ROOMS";

    public static final String CHAT = "CHAT";
    public static final String CHAT_OK = "CHAT_OK";
    public static final String CHAT_MESSAGE = "CHAT_MESSAGE";

    // Serveur -> client
    public static final String WELCOME = "WELCOME";
    public static final String STATE = "STATE";
    public static final String ERROR = "ERROR";

    public static final Set<String> REQUETES =
            Set.of(REGISTER, LOGIN, NEW_GAME, JOIN_GAME, LETTER, WORD, SAVE, QUIT, RESUME, LIST_ROOMS, CHAT);
    public static final Set<String> REPONSES = Set.of(WELCOME, STATE, ERROR, ROOMS, CHAT_OK, CHAT_MESSAGE);

    private TypeMessage() { }
}
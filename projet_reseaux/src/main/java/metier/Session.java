package metier;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

public class Session {
    private static final int NB_REPONSES_MEMORISEES = 20;

    private final String identifiant;
    private final Joueur joueur;
    private final Partie partie;
    private volatile boolean connecte;
    private volatile Instant deconnecteDepuis;      // null tant que le joueur est connecté
    private volatile boolean expiree;
    private volatile Consumer<Partie> ecouteur = p -> { };
    private long dernierRequestId = 0;              // protégé par synchronized
    private final Map<Long, Object> reponses = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Object> eldest) {
            return size() > NB_REPONSES_MEMORISEES;
        }
    };
    private volatile Consumer<MessageChat> ecouteurChat = c -> { };
    public void setEcouteurChat(Consumer<MessageChat> e) {
        this.ecouteurChat = (e == null) ? c -> { } : e;
    }

    /* package-private */ void notifierChat(MessageChat c) { ecouteurChat.accept(c); }

    /* package-private */ Session(Joueur joueur, Partie partie) {
        this.identifiant = UUID.randomUUID().toString();   // aléatoire, 122 bits
        this.joueur = joueur;
        this.partie = partie;
        this.connecte = true;
    }

    public String getIdentifiant() { return identifiant; }
    public Joueur getJoueur() { return joueur; }
    public Partie getPartie() { return partie; }
    public boolean estConnectee() { return connecte; }
    public Instant getDeconnecteDepuis() { return deconnecteDepuis; }
    public boolean estExpiree() { return expiree; }

    /* package-private */ void marquerExpiree() { expiree = true; }

    /* package-private */ void marquerConnectee() {
        connecte = true;
        deconnecteDepuis = null;
    }

    /* package-private */ void marquerDeconnectee() {
        connecte = false;
        deconnecteDepuis = Instant.now();
    }

    // L'écouteur doit seulement placer un message dans une file (jamais d'écriture
    // socket directe), sinon un client lent bloquerait toute la partie.
    public void setEcouteur(Consumer<Partie> e) {
        this.ecouteur = (e == null) ? p -> { } : e;
    }

    /* package-private */ void notifier(Partie p) { ecouteur.accept(p); }

    // Exécute l'action une seule fois par request_id. Si ce request_id a déjà été
    // traité, renvoie la réponse mémorisée sans rien réappliquer.
    // Si l'action lève une exception, rien n'est mémorisé.
    @SuppressWarnings("unchecked")
    public synchronized <T> T executerUneFois(long requestId, Supplier<T> action) {
        if (reponses.containsKey(requestId)) {
            return (T) reponses.get(requestId);
        }
        T resultat = action.get();
        reponses.put(requestId, resultat);
        dernierRequestId = Math.max(dernierRequestId, requestId);
        return resultat;
    }

    public synchronized long getDernierRequestId() { return dernierRequestId; }
}
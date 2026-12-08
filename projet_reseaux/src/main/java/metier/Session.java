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
import metier.enums.ResultatCoup;

public class Session {
    private static final int NB_REPONSES_MEMORISEES = 20;

    private final String identifiant;
    private final Joueur joueur;
    private final Partie partie;
    private volatile boolean connecte;
    private volatile Instant deconnecteDepuis;      // null tant que le joueur est connecté
    private volatile boolean expiree;
    private volatile Consumer<Partie> ecouteur = p -> { };

    // Mémoire des réponses (idempotence). Protégée par verrouReponses, un verrou à part :
    // le sauvegardeur le prend pendant que la partie est verrouillée, alors que
    // executerUneFois prend le verrou de la session puis celui de la partie.
    // Avec un seul verrou, les deux threads s'attendraient mutuellement.
    private final Object verrouReponses = new Object();
    private long dernierRequestId = 0;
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

    // Restauration depuis parties.json : la session revient déconnectée, personne n'est connecté
    // après un redémarrage. Si elle était connectée à l'arrêt, le délai de reprise repart de maintenant.
    /* package-private */ Session(DepotParties.SessionSauvee d, Partie partie) {
        this.identifiant = d.id();
        this.joueur = new Joueur(d.pseudo());
        this.partie = partie;
        this.connecte = false;
        this.deconnecteDepuis = (d.deconnecteDepuis() == null)
                ? Instant.now() : Instant.ofEpochMilli(d.deconnecteDepuis());
        this.expiree = d.expiree();
        this.dernierRequestId = d.dernierRequestId();
        d.reponses().forEach((id, v) ->
                reponses.put(id, "OK".equals(v) ? Boolean.TRUE : ResultatCoup.valueOf(v)));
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
        synchronized (verrouReponses) {
            if (reponses.containsKey(requestId)) {
                return (T) reponses.get(requestId);
            }
        }
        T resultat = action.get();
        synchronized (verrouReponses) {
            reponses.put(requestId, resultat);
            dernierRequestId = Math.max(dernierRequestId, requestId);
        }
        partie.changer();   // la mémoire des réponses fait partie de l'état sauvegardé
        return resultat;
    }

    public long getDernierRequestId() {
        synchronized (verrouReponses) { return dernierRequestId; }
    }

    // Instantané pour parties.json. Ne prend que verrouReponses (voir plus haut).
    /* package-private */ DepotParties.SessionSauvee sauvegarder() {
        Map<Long, String> copie = new LinkedHashMap<>();
        long dernier;
        synchronized (verrouReponses) {
            reponses.forEach((id, v) -> copie.put(id, v instanceof ResultatCoup r ? r.name() : "OK"));
            dernier = dernierRequestId;
        }
        Instant depuis = deconnecteDepuis;
        return new DepotParties.SessionSauvee(identifiant, joueur.getPseudonyme(),
                depuis == null ? null : depuis.toEpochMilli(), expiree, dernier, copie);
    }
}
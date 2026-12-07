package metier;

import metier.exceptions.PlayerNotAllowedException;
import metier.exceptions.UnknownSessionException;
import metier.exceptions.UnknownGameException;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.security.SecureRandom;
import java.util.Locale;

public class GestionnaireParties {

    // ============================================================
    // CONSTANTES
    // ============================================================
    private static final int MAX_ERREURS_PAR_DEFAUT = 7;
    private static final Duration DELAI_REPRISE_PAR_DEFAUT = delaiReprise();
    private static final Duration DELAI_PARTIE_TERMINEE_PAR_DEFAUT = Duration.ofMinutes(10);
    private static final String ALPHABET_CODE = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int LONGUEUR_CODE = 6;
    private static final SecureRandom RNG = new SecureRandom();
    private static final Duration DUREE_TOUR_PAR_DEFAUT = dureeTour();

    // ============================================================
    // ÉTAT
    // ============================================================
    private final Dictionnaire dictionnaire;
    private final AtomicInteger compteurParties = new AtomicInteger();

    // Commun (solo + multi)
    private final Map<Integer, Partie> parties = new ConcurrentHashMap<>();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    // Multi uniquement
    private final Map<String, PartieMulti> partiesParCode = new ConcurrentHashMap<>();

    public GestionnaireParties(Dictionnaire dictionnaire) {
        this.dictionnaire = dictionnaire;
    }

    // ============================================================
    // CRÉATION DE PARTIE
    // ============================================================
    public Session creerPartie(Joueur joueur, int nbJoueursRequis) {
        return creerPartie(joueur, nbJoueursRequis, false);
    }

    public Session creerPartie(Joueur joueur, int nbJoueursRequis, boolean publique) {
        return creerPartie(joueur, nbJoueursRequis, dictionnaire.genererMot(), publique);
    }

    // Mot imposé par l'appelant (mode compétitif par exemple)
    public Session creerPartie(Joueur joueur, int nbJoueursRequis, Mot mot) {
        return creerPartie(joueur, nbJoueursRequis, mot, false);
    }

    public Session creerPartie(Joueur joueur, int nbJoueursRequis, Mot mot, boolean publique) {
        if (nbJoueursRequis < 1) {
            throw new IllegalArgumentException("Nombre de joueurs invalide : " + nbJoueursRequis);
        }
        int numero = compteurParties.incrementAndGet();
        Partie partie = (nbJoueursRequis == 1)
                ? creerSolo(numero, mot)
                : creerMulti(numero, mot, nbJoueursRequis, publique);

        parties.put(numero, partie);
        partie.setDureeTour(DUREE_TOUR_PAR_DEFAUT);
        return inscrire(partie, joueur);
    }

    // ---- Solo ----
    private Partie creerSolo(int numero, Mot mot) {
        return new Partie(numero, mot, 1, MAX_ERREURS_PAR_DEFAUT);
    }

    // ---- Multi ----

    /**
     * Crée une partie multijoueur avec un code d'accès unique.
     * L'opération putIfAbsent garantit de manière atomique que deux threads
     * créant une partie au même instant ne puissent jamais obtenir le même code.
     */
    private PartieMulti creerMulti(int numero, Mot mot, int nbJoueurs, boolean publique) {
        PartieMulti multi;
        do {   // le code est réservé atomiquement
            multi = new PartieMulti(numero, mot, nbJoueurs,
                    MAX_ERREURS_PAR_DEFAUT, tirerCode(), publique);
        } while (partiesParCode.putIfAbsent(multi.getCode(), multi) != null);
        return multi;
    }

    // Lobby : salles publiques en attente d'un joueur, hors celles où se trouve déjà ce joueur
    public List<PartieMulti> sallesOuvertes(Joueur joueur) {
        return partiesParCode.values().stream()
                .filter(PartieMulti::estOuverte)
                .filter(m -> m.getSessions().stream().noneMatch(s -> s.getJoueur().equals(joueur)))
                .sorted(Comparator.comparingInt(Partie::getNumero))
                .toList();
    }
    // ============================================================

    public Session rejoindrePartieParCode(String code, Joueur joueur) {
        PartieMulti partie = (code == null) ? null
                : partiesParCode.get(code.trim().toUpperCase(Locale.ROOT));
        if (partie == null) {
            throw new UnknownGameException("Code de partie inconnu");
        }
        return inscrire(partie, joueur);
    }

    /** Génère un code aléatoire cryptographiquement sûr */
    private static String tirerCode() {
        StringBuilder sb = new StringBuilder(LONGUEUR_CODE);
        for (int i = 0; i < LONGUEUR_CODE; i++) {
            sb.append(ALPHABET_CODE.charAt(RNG.nextInt(ALPHABET_CODE.length())));
        }
        return sb.toString();
    }

    // ============================================================
    // SESSIONS (communes solo / multi)
    // ============================================================
    private Session inscrire(Partie partie, Joueur joueur) {
        Session s = partie.rejoindre(joueur);   // doit être synchronized dans Partie
        sessions.put(s.getIdentifiant(), s);
        return s;
    }

    public Session retrouver(String sessionId) {
        Session s = (sessionId == null) ? null : sessions.get(sessionId);
        if (s == null) {
            throw new UnknownSessionException("Session inconnue ou expirée");
        }
        return s;
    }

    public List<Session> sessionsReprenables(Joueur joueur) {
        return sessions.values().stream()
                .filter(s -> s.getJoueur().getPseudonyme().equals(joueur.getPseudonyme()))
                .filter(s -> s.getPartie().estReprenable(s))
                .toList();
    }

    /**
     * RESUME : réactive une session interrompue. Seul le joueur propriétaire de la session
     * (même compte) peut la reprendre.
     * Concurrence : reprendre() et la purge (expirer) sont synchronized sur la même partie,
     * donc elles ne s'exécutent jamais en même temps. Si la purge passe la première, la
     * session est marquée expirée et la reprise échoue avec UNKNOWN_SESSION.
     */
    public Session reprendre(String sessionId, Joueur joueur) {
        Session s = retrouver(sessionId);
        if (!s.getJoueur().equals(joueur)) {
            throw new PlayerNotAllowedException("Cette session n'est pas la vôtre");
        }
        s.getPartie().reprendre(s);
        return s;
    }

    public void deconnecter(Session s) {
        s.getPartie().deconnecter(s);   // doit être idempotent
    }

    private static Duration dureeTour() {
        long secondes = Long.getLong("pendu.tour", 30);
        return secondes > 0 ? Duration.ofSeconds(secondes) : null;
    }

    // 7 jours par défaut ; -Dpendu.reprise=<secondes> pour un autre délai (utile pour les tests)
    private static Duration delaiReprise() {
        long secondes = Long.getLong("pendu.reprise", Duration.ofDays(7).toSeconds());
        return Duration.ofSeconds(Math.max(1, secondes));
    }

    // Appelée chaque seconde par le serveur
    public void verifierDelais() {
        for (Partie p : parties.values()) p.verifierDelai();
    }

    // ============================================================
    // PURGE (appelée par la tâche périodique)
    // ============================================================
    public int purgerExpirees() {
        return purgerExpirees(DELAI_REPRISE_PAR_DEFAUT, DELAI_PARTIE_TERMINEE_PAR_DEFAUT);
    }

    public int purgerExpirees(Duration delai) {
        return purgerExpirees(delai, delai);
    }

    /**
     * Nettoie la mémoire en supprimant les sessions déconnectées depuis trop longtemps
     * ainsi que les parties terminées.
     * Concurrence : remove(clé, valeur) garantit qu'on ne supprime l'entrée que si elle
     * n'a pas été remplacée entre-temps par un autre thread.
     */
    public int purgerExpirees(Duration delaiReprise, Duration delaiPartieTerminee) {
        Instant now = Instant.now();
        Instant limiteReprise = now.minus(delaiReprise);
        Instant limiteTerminee = now.minus(delaiPartieTerminee);

        int retirees = 0;
        for (Session s : sessions.values()) {
            if (s.getPartie().expirer(s, limiteReprise)) {
                sessions.remove(s.getIdentifiant(), s);
                retirees++;
            }
        }
        for (Partie p : parties.values()) {
            if (p.peutEtreSupprimee(limiteTerminee)) {
                p.getSessions().forEach(s -> sessions.remove(s.getIdentifiant(), s));
                parties.remove(p.getNumero(), p);
                if (p instanceof PartieMulti m) {
                    partiesParCode.remove(m.getCode(), m);
                }
            }
        }
        return retirees;
    }
}
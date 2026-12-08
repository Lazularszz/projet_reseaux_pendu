package metier;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import metier.enums.EtatPartie;
import metier.enums.ResultatCoup;
import metier.exceptions.InvalidLetterException;
import metier.exceptions.InvalidStateException;
import metier.exceptions.PlayerNotAllowedException;
import metier.exceptions.UnknownSessionException;
import metier.exceptions.DelaiDepasseException;
import java.util.stream.Collectors;
import java.time.Instant;

public class Partie {
    private final int numero;
    private final List<Session> sessions = new ArrayList<>();
    private final int nbJoueursRequis;
    private final Mot mot;
    private EtatPartie etat;
    private final Set<Character> lettresProposees = new HashSet<>() ;
    private int nbErreurs;
    private final int maxErreursAcceptees;
    private boolean demarree; // Au moins un coup joué
    private Instant termineeLe;   // null tant que la partie n'est pas terminée
    private Duration dureeTour;      // null = pas de chronomètre
    private Instant echeance;        // fin du tour courant, null si le chronomètre ne tourne pas
    private volatile Runnable surChangement = () -> { };   // prévient le gestionnaire (sauvegarde)

    public Partie(int numero, Mot mot, int nbJoueursRequis, int maxErreursAcceptees) {
        this.numero = numero;
        this.mot = mot;
        this.nbJoueursRequis = nbJoueursRequis;
        this.maxErreursAcceptees = maxErreursAcceptees;
        this.etat = EtatPartie.EN_ATTENTE;
    }

    // ===== Getters =====

    public int getNumero() {
        return numero;
    }

    public synchronized EtatPartie getEtat() {
        return etat;
    }

    public synchronized String getMotAffiche() {
        return mot.getMotAffiche();
    }

    public synchronized String getMotRevele() {
        if (etat != EtatPartie.GAGNEE && etat != EtatPartie.PERDUE) {
            throw new InvalidStateException("Le mot n'est révélé qu'en fin de partie");
        }
        return mot.getMotCache();
    }

    public synchronized int getNbErreurs() {
        return nbErreurs;
    }

    public synchronized int getErreursRestantes() {
        return maxErreursAcceptees - nbErreurs;
    }

    public int getNbJoueursRequis() {
        return nbJoueursRequis;
    }

    public synchronized List<Session> getSessions() {
        return List.copyOf(sessions);       // copie : l'extérieur ne modifie pas la liste interne
    }

    // ===== Joueurs =====

    public synchronized Session rejoindre(Joueur j) {
        if (etat == EtatPartie.GAGNEE || etat == EtatPartie.PERDUE) {
            throw new InvalidStateException("La partie est terminée");
        }
        if (sessions.size() >= nbJoueursRequis) {
            throw new PlayerNotAllowedException("Partie complète");
        }
        if (sessions.stream().anyMatch(s -> s.getJoueur().equals(j))) {
            throw new PlayerNotAllowedException("Ce joueur est déjà dans la partie");
        }
        Session s = new Session(j, this);
        sessions.add(s);
        recalculerEtat();
        changer();
        notifierTous();
        return s;
    }

    public synchronized void deconnecter(Session s) {
        verifierAppartenance(s);
        // ne rien notifier si la partie était deja terminee avant la déconnexion
        boolean etaitTerminee = (etat == EtatPartie.GAGNEE || etat == EtatPartie.PERDUE);
        if (!s.estConnectee()) return;
        s.marquerDeconnectee();
        recalculerEtat();
        changer();
        if (!etaitTerminee) {
            notifierTous();
        }
    }

    // Session déconnectée, non expirée, dans une partie non terminée
    public synchronized boolean estReprenable(Session s) {
        verifierAppartenance(s);
        boolean terminee = (etat == EtatPartie.GAGNEE || etat == EtatPartie.PERDUE);
        return !terminee && !s.estConnectee() && !s.estExpiree();
    }

    public synchronized void reprendre(Session s) {
        verifierAppartenance(s);
        if (s.estExpiree()) {
            throw new UnknownSessionException("Session expirée");
        }
        boolean etaitTerminee = (etat == EtatPartie.GAGNEE || etat == EtatPartie.PERDUE);
        s.marquerConnectee();
        recalculerEtat();
        changer();
        if (!etaitTerminee) {
            notifierTous();
        }
    }

    public synchronized void setDureeTour(Duration duree) {
        this.dureeTour = duree;
    }

    // Secondes restantes pour le tour courant, -1 s'il n'y a pas de chronomètre
    public synchronized long getSecondesRestantes() {
        if (echeance == null || etat != EtatPartie.EN_COURS) return -1;
        long ms = Duration.between(Instant.now(), echeance).toMillis();
        return Math.max(0, (ms + 999) / 1000);
    }

    private void relancerChrono() {
        echeance = (dureeTour == null) ? null : Instant.now().plus(dureeTour);
    }

    // Appelée par la tâche périodique du serveur et avant chaque coup.
    // Renvoie true si le délai était dépassé (et a été appliqué).
    public synchronized boolean verifierDelai() {
        if (etat != EtatPartie.EN_COURS || echeance == null || Instant.now().isBefore(echeance)) {
            return false;
        }
        delaiDepasse();
        if (etat == EtatPartie.EN_COURS) relancerChrono();
        changer();
        notifierTous();
        return true;
    }

    // Point d'extension. Solo : une erreur de plus. PartieMulti : le tour passe.
    protected void delaiDepasse() {
        nbErreurs++;
        if (nbErreurs >= maxErreursAcceptees) {
            terminer(EtatPartie.PERDUE);
        }
    }

    private void verifierAppartenance(Session s) {
        if (s == null || s.getPartie() != this) {
            throw new PlayerNotAllowedException("Session étrangère à cette partie");
        }
    }

    private void verifierConnectee(Session s) {
        if (!s.estConnectee()) {
            throw new PlayerNotAllowedException("Session déconnectée");
        }
    }

    // ===== Jeu =====

    public synchronized ResultatCoup proposerLettre(Session s, char lettre) {
        verifierAppartenance(s);
        verifierConnectee(s);
        if (etat != EtatPartie.EN_COURS) {
            throw new InvalidStateException("La partie n'est pas en cours : " + etat);
        }
        verifierCoupAutorise(s);                       // point d'extension
        if (verifierDelai()) {
            throw new DelaiDepasseException("Temps écoulé : votre tour est perdu.");
        }
        if (!Character.isLetter(lettre)) {
            throw new InvalidLetterException("Une seule lettre est attendue.");
        }
        lettre = Character.toLowerCase(lettre);

        if (!lettresProposees.add(lettre)) {
            return ResultatCoup.DEJA_PROPOSEE;
        }
        demarree = true;
        ResultatCoup r = appliquer(lettre);
        apresCoup(s, r);                               // point d'extension
        if (etat == EtatPartie.EN_COURS) relancerChrono();
        changer();
        notifierTous();
        return r;
    }

    // Proposition du mot entier : exact, le joueur gagne tout de suite ; faux, c'est une erreur.
    public synchronized ResultatCoup proposerMot(Session s, String proposition) {
        verifierAppartenance(s);
        verifierConnectee(s);
        if (etat != EtatPartie.EN_COURS) {
            throw new InvalidStateException("La partie n'est pas en cours : " + etat);
        }
        verifierCoupAutorise(s);                       // point d'extension
        if (verifierDelai()) {
            throw new DelaiDepasseException("Temps écoulé : votre tour est perdu.");
        }
        if (proposition == null || proposition.isEmpty()
                || !proposition.chars().allMatch(Character::isLetter)) {
            throw new InvalidLetterException("Un mot ne contient que des lettres.");
        }
        demarree = true;

        ResultatCoup r;
        if (proposition.equalsIgnoreCase(mot.getMotCache())) {
            for (char c : proposition.toLowerCase().toCharArray()) {
                lettresProposees.add(c);
                mot.contient(c);                       // dévoile toutes les occurrences
            }
            terminer(EtatPartie.GAGNEE);
            r = ResultatCoup.GAGNANT;
        } else {
            nbErreurs++;
            if (nbErreurs >= maxErreursAcceptees) {
                terminer(EtatPartie.PERDUE);
                r = ResultatCoup.PERDANT;
            } else {
                r = ResultatCoup.INCORRECTE;
            }
        }
        apresCoup(s, r);                               // point d'extension
        if (etat == EtatPartie.EN_COURS) relancerChrono();
        changer();
        notifierTous();
        return r;
    }

    // Abandon définitif (QUIT) : la partie se termine tout de suite, perdue pour celui qui quitte.
    // Sur une partie déjà terminée, sans effet.
    public synchronized void abandonner(Session s) {
        verifierAppartenance(s);
        if (etat == EtatPartie.GAGNEE || etat == EtatPartie.PERDUE) return;
        verifierConnectee(s);
        apresAbandon(s);                 // point d'extension
        terminer(EtatPartie.PERDUE);
        changer();
        notifierTous();                  // l'adversaire connecté apprend la fin de la partie
    }

    protected void apresAbandon(Session s) { }

    private ResultatCoup appliquer(char lettre) {
        if (mot.contient(lettre)) {
            if (mot.estDecouvert()) {
                terminer(EtatPartie.GAGNEE);
                return ResultatCoup.GAGNANT;
            }
            return ResultatCoup.CORRECTE;
        }
        nbErreurs++;
        if (nbErreurs >= maxErreursAcceptees) {
            terminer(EtatPartie.PERDUE);
            return ResultatCoup.PERDANT;
        }
        return ResultatCoup.INCORRECTE;
    }

    // ===== Etat =====

    private void recalculerEtat() {
        if (etat == EtatPartie.GAGNEE || etat == EtatPartie.PERDUE) return;
        EtatPartie avant = etat;

        long presents = sessions.stream().filter(Session::estConnectee).count();
        if (presents == 0 && demarree) {
            etat = EtatPartie.SAUVEGARDEE;
        } else if (presents == nbJoueursRequis) {
            etat = EtatPartie.EN_COURS;
        } else {
            etat = EtatPartie.EN_ATTENTE;
        }

        if (etat == EtatPartie.EN_COURS && avant != EtatPartie.EN_COURS) relancerChrono();
        else if (etat != EtatPartie.EN_COURS) echeance = null;
    }

    // ===== Points d'extension (vides = comportement solo) =====
    // Redéfinis plus tard par une sous-classe : tour de jeu, chrono, forfait...
    protected void verifierCoupAutorise(Session s) { }
    protected void apresCoup(Session s, ResultatCoup r) { }
    protected void apresExpiration(Session s) { }
    protected synchronized boolean estDemarree() { return demarree; }

    // Fin de partie, utilisable aussi par une sous-classe (forfait, temps écoulé)
    protected void terminer(EtatPartie fin) {
        etat = fin;
        termineeLe = Instant.now();
        echeance = null;
    }

    // ===== Expiration, appelée par le gestionnaire =====
    /* package-private */ synchronized boolean expirer(Session s, Instant limite) {
        verifierAppartenance(s);
        Instant depuis = s.getDeconnecteDepuis();
        if (s.estConnectee() || s.estExpiree() || depuis == null || !depuis.isBefore(limite)) {
            return false;
        }
        s.marquerExpiree();
        EtatPartie avant = etat;
        apresExpiration(s);
        changer();
        if (etat != avant) {
            notifierTous();   // forfait : l'adversaire connecté apprend la fin de la partie
        }
        return true;
    }

    /* package-private */ synchronized boolean peutEtreSupprimee(Instant limite) {
        boolean terminee = termineeLe != null && termineeLe.isBefore(limite);
        boolean abandonnee = !sessions.isEmpty() && sessions.stream().allMatch(Session::estExpiree);
        return terminee || abandonnee;
    }

    // ===== Persistance (parties.json) =====

    /* package-private */ void setSurChangement(Runnable r) {
        this.surChangement = (r == null) ? () -> { } : r;
    }

    // À appeler après toute modification de l'état. Ne fait que signaler : aucune écriture ici,
    // on est souvent sous le verrou de la partie.
    protected void changer() {
        surChangement.run();
    }

    // Instantané complet de la partie et de ses sessions ; null tant que personne n'a rejoint.
    // Les sessions sont lues hors du verrou de la partie (voir Session.verrouReponses).
    /* package-private */ DepotParties.PartieSauvee sauvegarder() {
        DepotParties.PartieSauvee base;
        List<Session> copie;
        synchronized (this) {
            if (sessions.isEmpty()) return null;
            copie = List.copyOf(sessions);
            base = decrire();
        }
        return base.avecSessions(copie.stream().map(Session::sauvegarder).toList());
    }

    // Les champs propres à une sous-classe sont ajoutés par redéfinition (PartieMulti)
    protected DepotParties.PartieSauvee decrire() {
        return new DepotParties.PartieSauvee(numero, mot.getMotCache(), nbJoueursRequis,
                maxErreursAcceptees, etat.name(), getLettresProposees(), nbErreurs, demarree,
                termineeLe == null ? null : termineeLe.toEpochMilli(),
                null, false, 0, null, List.of(), List.of());
    }

    // Rétablit l'état d'une partie qui vient d'être construite avec son mot. Toutes les sessions
    // reviennent déconnectées : l'état est recalculé en conséquence, et le chronomètre est arrêté.
    /* package-private */ synchronized void restaurer(DepotParties.PartieSauvee d, List<Session> restaurees) {
        for (char c : d.lettres().toCharArray()) {
            lettresProposees.add(c);
            mot.contient(c);                      // dévoile les lettres déjà trouvées
        }
        nbErreurs = d.nbErreurs();
        demarree = d.demarree();
        termineeLe = (d.termineeLe() == null) ? null : Instant.ofEpochMilli(d.termineeLe());
        sessions.addAll(restaurees);
        EtatPartie sauve = EtatPartie.valueOf(d.etat());
        if (sauve == EtatPartie.GAGNEE || sauve == EtatPartie.PERDUE) {
            etat = sauve;
        } else {
            etat = EtatPartie.EN_ATTENTE;
            recalculerEtat();                     // personne n'est connecté : SAUVEGARDEE ou EN_ATTENTE
        }
        echeance = null;
        restaurerSpecifique(d);
    }

    protected void restaurerSpecifique(DepotParties.PartieSauvee d) { }

    private void notifierTous() {
        for (Session s : sessions) {
            if (s.estConnectee()) s.notifier(this);
        }
    }

    // Lettres déjà proposées, triées (ex. "aeo"), pour le champ 'letters' du STATE
    public synchronized String getLettresProposees() {
        return lettresProposees.stream()
                .sorted()
                .map(String::valueOf)
                .collect(Collectors.joining());
    }
}

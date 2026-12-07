package metier;

import metier.enums.EtatPartie;
import metier.enums.ResultatCoup;
import metier.exceptions.PlayerNotAllowedException;

import java.util.List;

// Partie à deux joueurs : mot partagé, tour à tour.
// Celui qui complète le mot gagne ; si le pendu est complet, celui qui a fait la dernière erreur perd.
// Tout passe par les points d'extension de Partie.
public class PartieMulti extends Partie {
    private final String code;
    private int indexTour;        // position, dans la liste des sessions, du joueur qui doit jouer
    private Session vainqueur;    // null tant que la partie n'est pas terminée
    private final boolean publique;

    public PartieMulti(int numero, Mot mot, int nbJoueursRequis, int maxErreursAcceptees, String code) {
        this(numero, mot, nbJoueursRequis, maxErreursAcceptees, code, false);
    }

    public PartieMulti(int numero, Mot mot, int nbJoueursRequis, int maxErreursAcceptees,
                       String code, boolean publique) {
        super(numero, mot, nbJoueursRequis, maxErreursAcceptees);
        this.code = code;
        this.publique = publique;
    }

    public String getCode() {
        return code;
    }

    // Session dont c'est le tour (null tant que personne n'a rejoint)
    public synchronized Session getJoueurCourant() {
        List<Session> sessions = getSessions();
        return sessions.isEmpty() ? null : sessions.get(indexTour % sessions.size());
    }

    // Session gagnante (null tant que la partie n'est pas terminée)
    public synchronized Session getVainqueur() {
        return vainqueur;
    }

    // Salle ouverte (lobby) : publique, en attente d'un joueur, et son créateur est connecté
    public synchronized boolean estOuverte() {
        if (!publique || getEtat() != EtatPartie.EN_ATTENTE) return false;
        List<Session> s = getSessions();
        return !s.isEmpty() && s.size() < getNbJoueursRequis() && s.get(0).estConnectee();
    }

    @Override
    protected void verifierCoupAutorise(Session s) {
        if (getJoueurCourant() != s) {
            throw new PlayerNotAllowedException("Ce n'est pas votre tour");
        }
    }

    @Override
    protected void apresCoup(Session s, ResultatCoup r) {
        switch (r) {
            case GAGNANT -> vainqueur = s;
            case PERDANT -> vainqueur = autreQue(s);
            default -> indexTour = (indexTour + 1) % getNbJoueursRequis();
        }
    }

    // Forfait : le joueur resté dans la partie gagne. Partie notifie ensuite l'adversaire connecté
    // (voir Partie.expirer).
    @Override
    protected void apresExpiration(Session s) {
        EtatPartie e = getEtat();
        if (e == EtatPartie.GAGNEE || e == EtatPartie.PERDUE) return;
        Session autre = autreQue(s);
        if (autre != null && !autre.estExpiree()) {
            vainqueur = autre;
            terminer(EtatPartie.PERDUE);
        }
    }

    private Session autreQue(Session s) {
        return getSessions().stream().filter(x -> x != s).findFirst().orElse(null);
    }

    @Override
    protected void delaiDepasse() {
        indexTour = (indexTour + 1) % getNbJoueursRequis();   // le joueur perd son tour, sans erreur
    }

    // Abandon : l'adversaire gagne, sauf si aucun coup n'a été joué (annulation, sans vainqueur)
    @Override
    protected void apresAbandon(Session s) {
        if (!estDemarree()) return;
        Session autre = autreQue(s);
        if (autre != null && !autre.estExpiree()) {
            vainqueur = autre;
        }
    }
}
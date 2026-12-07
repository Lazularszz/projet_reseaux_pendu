package serveur;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import metier.*;
import metier.enums.EtatPartie;
import metier.enums.ResultatCoup;
import metier.exceptions.*;
import protocole.exceptions.InvalidMessageException;
import protocole.Codec;
import protocole.Framing;
import protocole.Message;
import protocole.TypeMessage;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.TimeUnit;

// Une instance par connexion cliente : lit les requêtes, appelle le métier, répond.
public class ClientHandler implements Runnable {
    private static final int CHAT_LONGUEUR_MAX = 200;
    private static final int CHAT_MAX_PAR_FENETRE = 5;
    private static final long CHAT_FENETRE_NS = TimeUnit.SECONDS.toNanos(10);

    private final Socket socket;
    private final Serveur serveur;
    private DataInputStream in;
    private DataOutputStream out;
    private int echecsAuth = 0;
    private final Deque<Long> envoisChat = new ArrayDeque<>();   // lu et écrit par le seul thread de lecture

    private Joueur joueur;   // créé à REGISTER ou LOGIN
    // sessions attachées à cette connexion (une connexion peut en porter plusieurs)
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();

    // Tout ce qui part vers le client passe par cette file, vidée par un thread d'écriture.
    // Les écouteurs de parties sont appelés pendant que la partie est verrouillée : ils ne
    // doivent jamais écrire sur une socket (un client lent bloquerait toute la partie).
    private final BlockingQueue<Message> sortie = new LinkedBlockingQueue<>();
    private volatile Thread threadLecture;
    private volatile Thread threadEcriture;

    ClientHandler(Socket socket, Serveur serveur) {
        this.socket = socket;
        this.serveur = serveur;
    }

    @Override
    public void run() {
        String origine = String.valueOf(socket.getRemoteSocketAddress());
        System.out.println("[+] " + origine);
        threadLecture = Thread.currentThread();
        try {
            socket.setKeepAlive(true);   // détecte à terme les connexions mortes
            in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            threadEcriture = Thread.ofVirtual().start(this::ecrireSortie);

            while (true) {
                String texte = Framing.lire(in);
                if (texte == null) break;   // fermeture propre par le client

                Message requete;
                try {
                    requete = Codec.decoder(texte);
                } catch (InvalidMessageException e) {
                    // le cadrage est intact, on peut continuer la conversation
                    envoyer(Message.erreur(null, e.getCode(), e.getMessage()));
                    continue;
                }
                traiter(requete);
            }
        } catch (IOException e) {
            // coupure réseau ou cadrage invalide : on ferme la connexion
        } finally {
            fermer();
            System.out.println("[-] " + origine);
        }
    }

    // ===== Aiguillage =====

    private void traiter(Message m) {
        try {
            if (!TypeMessage.REQUETES.contains(m.getType())) {
                throw new InvalidMessageException("Type non autorisé côté client : " + m.getType());
            }
            if (m.getType().equals(TypeMessage.REGISTER) || m.getType().equals(TypeMessage.LOGIN)) {
                authentifier(m);
                return;
            }
            if (joueur == null) {
                throw new InvalidStateException("REGISTER ou LOGIN est obligatoire avant toute autre requête");
            }
            switch (m.getType()) {
                case TypeMessage.NEW_GAME -> nouvellePartie(m);
                case TypeMessage.JOIN_GAME -> rejoindre(m);
                case TypeMessage.LETTER -> lettre(m);
                case TypeMessage.WORD -> mot(m);
                case TypeMessage.SAVE -> sauvegarder(m);
                case TypeMessage.QUIT -> abandonner(m);
                case TypeMessage.RESUME -> reprendre(m);
                case TypeMessage.LIST_ROOMS -> listerSalles(m);
                case TypeMessage.CHAT -> discuter(m);
                default -> throw new InvalidMessageException("Type inconnu : " + m.getType());
            }
        } catch (PenduException e) {
            envoyer(Message.erreur(m.getRequestId(), e.getCode(), e.getMessage()));
        } catch (RuntimeException e) {
            e.printStackTrace();
            envoyer(Message.erreur(m.getRequestId(), "INTERNAL_ERROR", "Erreur interne du serveur"));
        }
    }

    // ===== Requêtes =====

    private void authentifier(Message m) {
        if (joueur != null) {
            throw new InvalidStateException("Déjà authentifié sur cette connexion");
        }
        String pseudo = m.texte("pseudonym");
        String mdp = m.texte("password");
        GestionnaireComptes comptes = serveur.getComptes();
        try {
            joueur = m.getType().equals(TypeMessage.REGISTER)
                    ? comptes.inscrire(pseudo, mdp)
                    : comptes.authentifier(pseudo, mdp);
        } catch (AuthFailedException e) {
            echecsAuth++;
            try { Thread.sleep(300L * echecsAuth); } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
            throw e;   // devient ERROR AUTH_FAILED
        }
        List<String> reprenables = serveur.getGestionnaire().sessionsReprenables(joueur).stream()
                .map(Session::getIdentifiant).toList();
        envoyer(Message.welcome(m.getRequestId(), joueur.getPseudonyme(), reprenables));
    }

    private void nouvellePartie(Message m) {
        Integer n = m.entier("players");
        int nbJoueurs = (n == null) ? 1 : n;
        if (nbJoueurs < 1 || nbJoueurs > 2) {
            throw new InvalidMessageException("'players' doit valoir 1 ou 2");
        }
        Boolean pub = m.booleen("public");
        boolean publique = pub != null && pub;
        if (publique && nbJoueurs < 2) {
            throw new InvalidMessageException("'public' n'a de sens que pour une partie à deux");
        }
        Session s = serveur.getGestionnaire().creerPartie(joueur, nbJoueurs, publique);
        attacher(s);
        envoyer(etat(s, m.getRequestId(), null));
    }

    private void listerSalles(Message m) {
        ObjectNode p = JsonNodeFactory.instance.objectNode();
        ArrayNode salles = p.putArray("rooms");
        for (PartieMulti pm : serveur.getGestionnaire().sallesOuvertes(joueur)) {
            List<Session> sessions = pm.getSessions();
            if (sessions.isEmpty()) continue;
            ObjectNode o = salles.addObject();
            o.put("code", pm.getCode());
            o.put("host", sessions.get(0).getJoueur().getPseudonyme());
            o.put("players", sessions.size());
            o.put("capacity", pm.getNbJoueursRequis());
        }
        envoyer(new Message(TypeMessage.ROOMS, m.getRequestId(), null, p));
    }

    private void rejoindre(Message m) {
        Session s = serveur.getGestionnaire().rejoindrePartieParCode(m.texte("code"), joueur);
        attacher(s);
        envoyer(etat(s, m.getRequestId(), null));
        rejouerHistorique(s);
    }


    private void lettre(Message m) {
        Session s = sessionAttachee(m.getSessionId());
        String texte = m.texte("letter");
        if (texte.length() != 1) {
            throw new InvalidLetterException("Une seule lettre est attendue");
        }
        char c = texte.charAt(0);
        // Rejouée avec le même request_id, la requête n'est exécutée qu'une fois
        try {
            ResultatCoup resultat = s.executerUneFois(m.getRequestId(),
                    () -> s.getPartie().proposerLettre(s, c));
            envoyer(etat(s, m.getRequestId(), resultat));
        } catch (DelaiDepasseException e) {
            envoyer(etat(s, null, null));   // le client apprend que son tour est passé
            throw e;                         // puis reçoit ERROR TIMEOUT
        }
    }

    private void mot(Message m) {
        Session s = sessionAttachee(m.getSessionId());
        String proposition = m.texte("word");
        // Rejouée avec le même request_id, la requête n'est exécutée qu'une fois
        try {
            ResultatCoup resultat = s.executerUneFois(m.getRequestId(),
                    () -> s.getPartie().proposerMot(s, proposition));
            envoyer(etat(s, m.getRequestId(), resultat));
        } catch (DelaiDepasseException e) {
            envoyer(etat(s, null, null));   // le client apprend que son tour est passé
            throw e;                        // puis reçoit ERROR TIMEOUT
        }
    }

    private void sauvegarder(Message m) {
        Session s = sessionAttachee(m.getSessionId());
        s.executerUneFois(m.getRequestId(), () -> {
            serveur.liberer(s, this);   // déconnecte la session -> SAUVEGARDEE
            return Boolean.TRUE;
        });
        sessions.remove(s.getIdentifiant());
        envoyer(etat(s, m.getRequestId(), null));
    }

    private void abandonner(Message m) {
        Session s = sessionAttachee(m.getSessionId());
        // Rejouée avec le même request_id, la requête n'est exécutée qu'une fois
        s.executerUneFois(m.getRequestId(), () -> {
            s.getPartie().abandonner(s);
            return Boolean.TRUE;
        });
        envoyer(etat(s, m.getRequestId(), null));
    }

    private void reprendre(Message m) {
        // Vérifie id, reprend la session, et la retire à l'ancienne connexion éventuelle
        Session s = serveur.reprendre(m.getSessionId(), joueur, this);

        sessions.put(s.getIdentifiant(), s);
        s.setEcouteur(p -> pousser(s));   // remplace l'écouteur de l'ancienne connexion
        s.setEcouteurChat(c -> pousserChat(s, c));
        envoyer(etat(s, m.getRequestId(), null));
        rejouerHistorique(s);
    }

    private void discuter(Message m) {
        Session s = sessionAttachee(m.getSessionId());
        String texte = m.texte("text");
        if (texte == null) {
            throw new InvalidMessageException("'text' est obligatoire");
        }
        texte = texte.strip();
        if (texte.isEmpty() || texte.length() > CHAT_LONGUEUR_MAX) {
            throw new InvalidMessageException("'text' doit faire de 1 à " + CHAT_LONGUEUR_MAX + " caractères");
        }
        if (!(s.getPartie() instanceof PartieMulti pm)) {
            throw new InvalidStateException("Le chat n'existe que dans les parties à deux");
        }
        limiterDebitChat();
        int livres = pm.discuter(s, texte);
        ObjectNode p = JsonNodeFactory.instance.objectNode();
        p.put("delivered", livres);
        envoyer(new Message(TypeMessage.CHAT_OK, m.getRequestId(), s.getIdentifiant(), p));
    }

    // Au plus 5 messages par fenêtre glissante de 10 secondes, pour cette connexion
    private void limiterDebitChat() {
        long maintenant = System.nanoTime();
        while (!envoisChat.isEmpty() && maintenant - envoisChat.peekFirst() > CHAT_FENETRE_NS) {
            envoisChat.removeFirst();
        }
        if (envoisChat.size() >= CHAT_MAX_PAR_FENETRE) {
            throw new RateLimitedException("Trop de messages : 5 au plus toutes les 10 secondes");
        }
        envoisChat.addLast(maintenant);
    }

    // Appelé par la partie (verrouillée) : ne fait que placer le message dans la file d'envoi
    private void pousserChat(Session s, MessageChat c) {
        if (serveur.proprietaire(s.getIdentifiant()) != this) return;
        sortie.add(messageChat(s, c, false));
    }

    // À l'arrivée dans une partie à deux : les derniers messages, dans l'ordre
    private void rejouerHistorique(Session s) {
        if (s.getPartie() instanceof PartieMulti pm) {
            for (MessageChat c : pm.getHistorique()) {
                sortie.add(messageChat(s, c, true));
            }
        }
    }

    private Message messageChat(Session destinataire, MessageChat c, boolean historique) {
        ObjectNode p = JsonNodeFactory.instance.objectNode();
        p.put("from", c.auteur());
        p.put("text", c.texte());
        if (historique) p.put("history", true);
        return new Message(TypeMessage.CHAT_MESSAGE, null, destinataire.getIdentifiant(), p);
    }

    // ===== Sessions attachées =====

    private void attacher(Session s) {
        sessions.put(s.getIdentifiant(), s);
        s.setEcouteur(p -> pousser(s));
        s.setEcouteurChat(c -> pousserChat(s, c));
        serveur.enregistrer(s, this);
    }

    // Appelé par Serveur quand une autre connexion a repris la session
    void oublier(String sessionId) {
        sessions.remove(sessionId);
    }

    private Session sessionAttachee(String sessionId) {
        Session s = sessions.get(sessionId);
        if (s != null) return s;
        // Session inexistante -> UNKNOWN_SESSION (lancée par retrouver) ;
        // sinon elle existe mais n'appartient pas à cette connexion
        serveur.getGestionnaire().retrouver(sessionId);
        throw new PlayerNotAllowedException("Session non attachée à cette connexion");
    }

    // ===== Notifications d'un adversaire =====

    // Appelée par la partie (donc partie verrouillée) quand son état change.
    private void pousser(Session s) {
        // Si c'est ma propre requête qui a changé l'état, la réponse directe le contient déjà
        if (Thread.currentThread() == threadLecture) return;
        // Session reprise ailleurs ou sauvegardée : cette connexion n'en est plus propriétaire
        if (serveur.proprietaire(s.getIdentifiant()) != this) return;
        sortie.add(etat(s, null, null));
    }

    // ===== Construction de la réponse STATE =====

    private Message etat(Session s, Long requestId, ResultatCoup resultat) {
        Partie p = s.getPartie();
        ObjectNode n = JsonNodeFactory.instance.objectNode();
        synchronized (p) {   // instantané cohérent (les méthodes de Partie sont synchronized)
            EtatPartie e = p.getEtat();
            n.put("state", e.name());
            long restant = p.getSecondesRestantes();
            if (restant >= 0) n.put("time_left", restant);
            n.put("word", p.getMotAffiche());
            n.put("remaining", p.getErreursRestantes());
            n.put("errors", p.getNbErreurs());
            n.put("letters", p.getLettresProposees());
            if (e == EtatPartie.GAGNEE || e == EtatPartie.PERDUE) {
                n.put("revealed", p.getMotRevele());   // jamais avant la fin
            }
            if (p instanceof PartieMulti pm) {
                if (e == EtatPartie.EN_ATTENTE) n.put("code", pm.getCode());
                ArrayNode noms = n.putArray("players");
                for (Session x : pm.getSessions()) {
                    noms.add(x.getJoueur().getPseudonyme());
                }
                if (e == EtatPartie.EN_COURS) n.put("your_turn", pm.getJoueurCourant() == s);
                Session vainqueur = pm.getVainqueur();
                if (vainqueur != null) {
                    n.put("winner", vainqueur.getJoueur().getPseudonyme());
                    n.put("you_won", vainqueur == s);
                }
            }
        }
        if (resultat != null) n.put("result", resultat.name());

        return new Message(TypeMessage.STATE, requestId, s.getIdentifiant(), n);
    }

    // ===== Réseau =====

    private void envoyer(Message m) {
        sortie.add(m);
    }

    private void ecrireSortie() {
        try {
            while (true) {
                Message m = sortie.take();
                Framing.ecrire(out, Codec.encoder(m));
            }
        } catch (InterruptedException e) {
            // fermeture de la connexion
        } catch (IOException e) {
            fermer();
        }
    }

    private void fermer() {
        // Déconnecte toutes les sessions dont cette connexion est encore propriétaire
        for (Session s : sessions.values()) {
            serveur.liberer(s, this);
        }
        sessions.clear();
        Thread ecriture = threadEcriture;
        if (ecriture != null) ecriture.interrupt();
        try {
            socket.close();
        } catch (IOException ignore) { }
    }
}
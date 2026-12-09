package client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import protocole.Codec;
import protocole.Framing;
import protocole.exceptions.InvalidMessageException;
import protocole.Message;
import protocole.TypeMessage;

import protocole.Tls;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

public class ClientReseau implements AutoCloseable {

    // Reconnexion automatique : 30 essais espacés de 2 s (le serveur a le temps de redémarrer)
    private static final int ESSAIS_RECONNEXION = 30;
    private static final long DELAI_ENTRE_ESSAIS_MS = 2000;

    private volatile EcouteurClient ecouteur;

    // Les request_id doivent croître même après une reconnexion : on part de l'heure.
    private final AtomicLong requetes = new AtomicLong(System.currentTimeMillis());

    private final ExecutorService envois = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "envois-client");
        t.setDaemon(true);
        return t;
    });

    // Protège socket, out et l'état de la reconnexion
    private final Object verrou = new Object();
    private Socket socket;
    private DataOutputStream out;
    private String hote;
    private int port;
    private volatile boolean ferme;
    private volatile String sessionId;                       // partie courante
    private volatile List<String> reprenables = List.of();   // fournies par le WELCOME

    // Reconnexion : identifiants mémorisés (en mémoire seulement) pour refaire le LOGIN
    private volatile String pseudo;
    private volatile String motDePasse;
    private volatile boolean authentifie;      // un WELCOME a été reçu
    private volatile boolean partieActive;     // la partie courante est EN_COURS ou EN_ATTENTE : on la reprend
    private boolean reconnexion;               // une reconnexion est en cours
    private Socket socketReconnexion;          // la socket ouverte par cette reconnexion
    private boolean perdueEnRoute;             // cette nouvelle socket est retombée avant la fin

    // Requêtes modifiantes (LETTER, WORD, SAVE, QUIT) envoyées et pas encore répondues, triées par
    // request_id. Après une reprise, on les renvoie avec le même request_id : le serveur ne les
    // applique qu'une fois (Session.executerUneFois).
    private final Map<Long, Message> envoyees = new ConcurrentSkipListMap<>();

    // Démonstration : le serveur traite le prochain coup, mais le client jette la réponse et coupe
    private volatile boolean reponsesPerdues;

    // Chat : messages reçus depuis la dernière entrée dans une partie. Ils servent à l'écran de jeu,
    // qui n'est pas encore l'écouteur quand le serveur envoie l'historique juste après le STATE.
    public record MessageChat(String de, String texte, boolean historique) { }
    private final Object verrouChat = new Object();
    private final List<MessageChat> chatRecu = new ArrayList<>();
    private volatile long requeteEntree;   // request_id du dernier NEW_GAME, JOIN_GAME ou RESUME demandé

    public ClientReseau() { }

    public void setEcouteur(EcouteurClient e) {
        this.ecouteur = e;
    }

    // Change d'écouteur et rend les messages de chat déjà reçus pour cette partie. Le verrou évite
    // qu'un message soit perdu ou affiché deux fois pendant le changement.
    public List<MessageChat> setEcouteurAvecChat(EcouteurClient e) {
        synchronized (verrouChat) {
            this.ecouteur = e;
            return List.copyOf(chatRecu);
        }
    }

    // ===== Connexion =====

    public void connecter(String hote, int port) throws IOException {
        this.hote = hote;
        this.port = port;
        ouvrir();
    }

    private void ouvrir() throws IOException {
        Socket s = Tls.ouvrirClient(hote, port);
        DataOutputStream o = new DataOutputStream(s.getOutputStream());
        synchronized (verrou) {
            socket = s;
            out = o;
            if (reconnexion) socketReconnexion = s;
        }
        demarrerLecture(s, new DataInputStream(s.getInputStream()));
    }

    public void inscrire(String pseudo, String mdp) {
        authentifier(TypeMessage.REGISTER, pseudo, mdp);
    }

    public void connexion(String pseudo, String mdp) {
        authentifier(TypeMessage.LOGIN, pseudo, mdp);
    }

    private void authentifier(String type, String pseudo, String mdp) {
        this.pseudo = pseudo;
        this.motDePasse = mdp;
        envoyer(new Message(type, prochainId(), null, identifiants()));
    }

    private ObjectNode identifiants() {
        ObjectNode p = JsonNodeFactory.instance.objectNode();
        p.put("pseudonym", pseudo);
        p.put("password", motDePasse);
        return p;
    }

    @Override
    public void close() {
        ferme = true;
        envois.shutdownNow();
        fermerSocket();
    }

    private void fermerSocket() {
        Socket s;
        synchronized (verrou) {
            s = socket;
        }
        try {
            if (s != null) s.close();
        } catch (IOException ignore) { }
    }

    // ===== Actions demandées par l'interface =====

    public void nouvellePartie(int nbJoueurs) {
        nouvellePartie(nbJoueurs, false);
    }

    public void nouvellePartie(int nbJoueurs, boolean publique) {
        ObjectNode p = JsonNodeFactory.instance.objectNode();
        p.put("players", nbJoueurs);
        if (publique) p.put("public", true);
        long id = prochainId();
        requeteEntree = id;
        envoyer(new Message(TypeMessage.NEW_GAME, id, null, p));
    }

    public void listerSalles() {
        envoyer(new Message(TypeMessage.LIST_ROOMS, prochainId(), null, null));
    }

    public void rejoindre(String code) {
        long id = prochainId();
        requeteEntree = id;
        envoyer(new Message(TypeMessage.JOIN_GAME, id, null, payload("code", code)));
    }

    public void proposerLettre(char lettre) {
        if (sessionId == null) return;
        envoyerSuivi(new Message(TypeMessage.LETTER, prochainId(), sessionId,
                payload("letter", String.valueOf(lettre).toLowerCase())));
    }

    public void proposerMot(String mot) {
        if (sessionId == null) return;
        envoyerSuivi(new Message(TypeMessage.WORD, prochainId(), sessionId, payload("word", mot)));
    }

    public void sauvegarder() {
        if (sessionId == null) return;
        envoyerSuivi(new Message(TypeMessage.SAVE, prochainId(), sessionId, null));
    }

    public void abandonner() {
        if (sessionId == null) return;
        envoyerSuivi(new Message(TypeMessage.QUIT, prochainId(), sessionId, null));
    }

    public boolean peutReprendre() {
        return sessionId != null || !reprenables.isEmpty();
    }

    public void reprendre() {
        String id = (sessionId != null) ? sessionId
                : (reprenables.isEmpty() ? null : reprenables.get(0));
        if (id == null) return;
        sessionId = id;
        long requete = prochainId();
        requeteEntree = requete;
        envoyer(new Message(TypeMessage.RESUME, requete, id, null));
    }

    public void envoyerChat(String texte) {
        if (sessionId == null) return;
        envoyer(new Message(TypeMessage.CHAT, prochainId(), sessionId, payload("text", texte)));
    }

    // ===== Démonstration (menu « Partie » de l'écran de jeu) =====

    // Coupe la connexion : la reconnexion automatique prend le relais
    public void simulerCoupure() {
        fermerSocket();
    }

    // Le prochain coup est traité par le serveur, mais sa réponse est perdue : après la
    // reconnexion, le client le renvoie avec le même request_id et le serveur ne le rejoue pas.
    public void armerPerteDeReponse() {
        reponsesPerdues = true;
    }

    // ===== Réception =====

    private void demarrerLecture(Socket s, DataInputStream in) {
        Thread t = new Thread(() -> {
            String raison = "Connexion fermée par le serveur";
            try {
                String json;
                while ((json = Framing.lire(in)) != null) {
                    if (reponsesPerdues) continue;   // démonstration : réponse jetée
                    try {
                        traiter(Codec.decoder(json));
                    } catch (InvalidMessageException e) {
                        // message illisible : ignoré
                    }
                }
            } catch (IOException e) {
                raison = "Connexion perdue : " + e.getMessage();
            }
            perdreConnexion(s, raison);
        }, "lecture-client");
        t.setDaemon(true);
        t.start();
    }

    private void traiter(Message m) {

        // La requête a reçu sa réponse : inutile de la rejouer après une reconnexion
        if (m.getRequestId() != null
                && (m.getType().equals(TypeMessage.STATE) || m.getType().equals(TypeMessage.ERROR))) {
            envoyees.remove(m.getRequestId());
        }

        // Réponse à l'entrée dans une partie : l'historique du chat va être renvoyé, on repart de zéro
        if (m.getType().equals(TypeMessage.STATE) && m.getRequestId() != null
                && m.getRequestId().longValue() == requeteEntree) {
            synchronized (verrouChat) {
                chatRecu.clear();
            }
        }

        EcouteurClient l = ecouteur;   // lu une fois : il peut changer entre deux scènes
        if (l == null) return;
        switch (m.getType()) {
            case TypeMessage.WELCOME -> {
                authentifie = true;
                List<String> ids = new ArrayList<>();
                m.getPayload().path("resumable").forEach(n -> ids.add(n.asText()));
                reprenables = List.copyOf(ids);
                l.surWelcome(m.texte("pseudonym"), reprenables);
            }
            case TypeMessage.STATE -> {
                JsonNode p = m.getPayload();
                String id = m.getSessionId();
                if (id != null) sessionId = id;

                List<String> joueurs = new ArrayList<>();
                p.path("players").forEach(n -> joueurs.add(n.asText()));

                EtatJeu e = new EtatJeu(
                        p.path("state").asText(),
                        p.path("word").asText(),
                        p.path("errors").asInt(),
                        p.path("remaining").asInt(),
                        p.path("letters").asText(""),
                        p.hasNonNull("result") ? p.get("result").asText() : null,
                        p.hasNonNull("revealed") ? p.get("revealed").asText() : null,
                        p.hasNonNull("code") ? p.get("code").asText() : null,
                        List.copyOf(joueurs),
                        p.hasNonNull("your_turn") ? p.get("your_turn").asBoolean() : null,
                        p.hasNonNull("winner") ? p.get("winner").asText() : null,
                        p.path("you_won").asBoolean(false),
                        p.hasNonNull("time_left") ? p.get("time_left").asInt() : -1);

                // Après une coupure, on ne reprend que la partie qui était jouée (pas une partie sauvegardée)
                partieActive = e.etat().equals("EN_COURS") || e.etat().equals("EN_ATTENTE");
                if (e.etat().equals("GAGNEE") || e.etat().equals("PERDUE")) {
                    sessionId = null;   // partie finie : rien à reprendre
                    if (id != null) {
                        List<String> restantes = new ArrayList<>(reprenables);
                        restantes.remove(id);
                        reprenables = List.copyOf(restantes);
                    }
                }
                l.surEtat(e);
            }
            case TypeMessage.ERROR -> {
                String code = m.texte("code");
                // TIMEOUT : le coup est refusé mais la partie continue (un STATE à jour le précède).
                // UNKNOWN_SESSION : la session visée n'existe plus, on l'oublie (elle seule).
                if ("UNKNOWN_SESSION".equals(code)) {
                    String perdue = sessionId;
                    sessionId = null;
                    partieActive = false;
                    if (perdue != null) {
                        List<String> restantes = new ArrayList<>(reprenables);
                        restantes.remove(perdue);
                        reprenables = List.copyOf(restantes);
                    }
                }
                l.surErreur(code, m.texte("message"));
            }
            case TypeMessage.CHAT_MESSAGE -> {
                JsonNode p = m.getPayload();
                MessageChat c = new MessageChat(p.path("from").asText(), p.path("text").asText(),
                        p.path("history").asBoolean(false));
                synchronized (verrouChat) {
                    chatRecu.add(c);
                    if (chatRecu.size() > 50) chatRecu.remove(0);
                    EcouteurClient cible = ecouteur;
                    if (cible != null) cible.surChat(c.de(), c.texte(), c.historique());
                }
            }
            case TypeMessage.ROOMS -> {
                List<SalleOuverte> salles = new ArrayList<>();
                for (JsonNode s : m.getPayload().path("rooms")) {
                    salles.add(new SalleOuverte(s.path("code").asText(), s.path("host").asText(),
                            s.path("players").asInt(), s.path("capacity").asInt()));
                }
                l.surSalles(List.copyOf(salles));
            }

            default -> { }
        }
    }

    // ===== Perte de connexion et reconnexion automatique =====

    // Appelée quand la lecture ou l'écriture sur la socket s échoue. Avant l'authentification, ou
    // pour une socket déjà remplacée, rien à rétablir ; sinon on lance la reconnexion.
    private void perdreConnexion(Socket s, String raison) {
        if (ferme) return;
        boolean lancer = false;
        synchronized (verrou) {
            if (s != socket) return;                  // ancienne connexion : déjà remplacée
            if (reconnexion) {
                // Seule la socket ouverte par la reconnexion compte : l'échec d'une ancienne socket
                // (un envoi sur la connexion coupée, par exemple) est ignoré.
                if (s == socketReconnexion) perdueEnRoute = true;
                return;
            }
            if (authentifie) {
                reconnexion = true;
                lancer = true;
            }
        }
        if (!lancer) {
            prevenir(l -> l.surDeconnexion(raison));
            return;
        }
        Thread t = new Thread(this::reconnecter, "reconnexion-client");
        t.setDaemon(true);
        t.start();
    }

    private void reconnecter() {
        String derniere = "serveur injoignable";
        for (int essai = 1; essai <= ESSAIS_RECONNEXION && !ferme; essai++) {
            int n = essai;
            prevenir(l -> l.surReconnexion("Connexion perdue. Reconnexion… (essai " + n + "/"
                    + ESSAIS_RECONNEXION + ")"));
            try {
                Thread.sleep(essai == 1 ? 500 : DELAI_ENTRE_ESSAIS_MS);
                rouvrir();
                synchronized (verrou) {
                    if (perdueEnRoute) {              // la nouvelle connexion est déjà retombée
                        perdueEnRoute = false;
                        continue;
                    }
                    reconnexion = false;
                    socketReconnexion = null;
                }
                prevenir(EcouteurClient::surReconnecte);
                return;
            } catch (IOException e) {
                derniere = e.getMessage();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        synchronized (verrou) {
            reconnexion = false;
            perdueEnRoute = false;
            socketReconnexion = null;
        }
        String raison = "Impossible de se reconnecter : " + derniere;
        if (!ferme) prevenir(l -> l.surDeconnexion(raison));
    }

    // Rouvre la socket, se réauthentifie, reprend la partie jouée, puis renvoie les requêtes restées
    // sans réponse avec leur request_id d'origine. Tout passe par la file d'envoi : l'ordre est gardé.
    private void rouvrir() throws IOException {
        fermerSocket();
        reponsesPerdues = false;
        ouvrir();
        envoyer(new Message(TypeMessage.LOGIN, prochainId(), null, identifiants()));
        String id = sessionId;
        if (partieActive && id != null) {
            envoyer(new Message(TypeMessage.RESUME, prochainId(), id, null));
            for (Message m : envoyees.values()) {
                if (id.equals(m.getSessionId())) envoyer(m);
            }
        } else {
            envoyees.clear();
        }
    }

    private void prevenir(Consumer<EcouteurClient> action) {
        EcouteurClient l = ecouteur;
        if (l != null) action.accept(l);
    }

    // ===== Utilitaires =====

    // Mémorise la requête avant l'envoi : si l'écriture échoue, elle sera rejouée à la reprise
    private void envoyerSuivi(Message m) {
        envoyees.put(m.getRequestId(), m);
        envoyer(m);
    }

    private void envoyer(Message m) {
        if (ferme) return;
        Socket s;
        DataOutputStream o;
        synchronized (verrou) {
            s = socket;
            o = out;
        }
        if (o == null) {
            prevenir(l -> l.surDeconnexion("Pas de connexion au serveur"));
            return;
        }
        envois.execute(() -> {
            try {
                Framing.ecrire(o, Codec.encoder(m));
                if (reponsesPerdues && (m.getType().equals(TypeMessage.LETTER)
                        || m.getType().equals(TypeMessage.WORD))) {
                    Thread.sleep(300);   // laisse au serveur le temps de traiter et de répondre
                    fermerSocket();
                }
            } catch (IOException e) {
                perdreConnexion(s, "Envoi impossible : " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private ObjectNode payload(String cle, String valeur) {
        ObjectNode p = JsonNodeFactory.instance.objectNode();
        p.put(cle, valeur);
        return p;
    }

    private long prochainId() {
        return requetes.incrementAndGet();
    }
}
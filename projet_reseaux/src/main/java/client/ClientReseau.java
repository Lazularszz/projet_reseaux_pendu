package client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import protocole.Codec;
import protocole.Framing;
import protocole.exceptions.InvalidMessageException;
import protocole.Message;
import protocole.TypeMessage;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public class ClientReseau implements AutoCloseable {
    private volatile EcouteurClient ecouteur;

    // Les request_id doivent croître même après une reconnexion : on part de l'heure.
    private final AtomicLong requetes = new AtomicLong(System.currentTimeMillis());

    private final ExecutorService envois = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "envois-client");
        t.setDaemon(true);
        return t;
    });

    private Socket socket;
    private DataOutputStream out;
    private volatile boolean ferme;
    private volatile String sessionId;                       // partie courante
    private volatile List<String> reprenables = List.of();   // fournies par le WELCOME

    public ClientReseau() { }

    public void setEcouteur(EcouteurClient e) {
        this.ecouteur = e;
    }

    // ===== Connexion =====

    // Ouvre seulement la socket : l'authentification est une étape séparée
    //Adapté à la connection TLS
    public void connecter(String hote, int port) throws IOException {
        SSLSocket s = (SSLSocket) SSLSocketFactory.getDefault().createSocket(hote, port);
        SSLParameters params = s.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");   // vérifie que le certificat correspond à l'hôte
        s.setSSLParameters(params);
        s.startHandshake();                                   // échoue ici si le certificat est refusé
        socket = s;
        out = new DataOutputStream(socket.getOutputStream());
        demarrerLecture(new DataInputStream(socket.getInputStream()));
    }

    public void inscrire(String pseudo, String mdp) {
        authentifier(TypeMessage.REGISTER, pseudo, mdp);
    }

    public void connexion(String pseudo, String mdp) {
        authentifier(TypeMessage.LOGIN, pseudo, mdp);
    }

    private void authentifier(String type, String pseudo, String mdp) {
        ObjectNode p = JsonNodeFactory.instance.objectNode();
        p.put("pseudonym", pseudo);
        p.put("password", mdp);
        envoyer(new Message(type, prochainId(), null, p));
    }

    @Override
    public void close() {
        ferme = true;
        envois.shutdownNow();
        try {
            if (socket != null) socket.close();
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
        envoyer(new Message(TypeMessage.NEW_GAME, prochainId(), null, p));
    }

    public void listerSalles() {
        envoyer(new Message(TypeMessage.LIST_ROOMS, prochainId(), null, null));
    }

    public void rejoindre(String code) {
        envoyer(new Message(TypeMessage.JOIN_GAME, prochainId(), null, payload("code", code)));
    }

    public void proposerLettre(char lettre) {
        if (sessionId == null) return;
        envoyer(new Message(TypeMessage.LETTER, prochainId(), sessionId,
                payload("letter", String.valueOf(lettre).toLowerCase())));
    }

    public void proposerMot(String mot) {
        if (sessionId == null) return;
        envoyer(new Message(TypeMessage.WORD, prochainId(), sessionId, payload("word", mot)));
    }

    public void sauvegarder() {
        if (sessionId == null) return;
        envoyer(new Message(TypeMessage.SAVE, prochainId(), sessionId, null));
    }

    public void abandonner() {
        if (sessionId == null) return;
        envoyer(new Message(TypeMessage.QUIT, prochainId(), sessionId, null));
    }

    public boolean peutReprendre() {
        return sessionId != null || !reprenables.isEmpty();
    }

    public void reprendre() {
        String id = (sessionId != null) ? sessionId
                : (reprenables.isEmpty() ? null : reprenables.get(0));
        if (id == null) return;
        sessionId = id;
        envoyer(new Message(TypeMessage.RESUME, prochainId(), id, null));
    }

    public void envoyerChat(String texte) {
        if (sessionId == null) return;
        envoyer(new Message(TypeMessage.CHAT, prochainId(), sessionId, payload("text", texte)));
    }

    // ===== Réception =====

    private void demarrerLecture(DataInputStream in) {
        Thread t = new Thread(() -> {
            String raison = "Connexion fermée par le serveur";
            try {
                String json;
                while ((json = Framing.lire(in)) != null) {
                    try {
                        traiter(Codec.decoder(json));
                    } catch (InvalidMessageException e) {
                        // message illisible : ignoré
                    }
                }
            } catch (IOException e) {
                raison = "Connexion perdue : " + e.getMessage();
            }
            EcouteurClient l = ecouteur;
            if (!ferme && l != null) l.surDeconnexion(raison);
        }, "lecture-client");
        t.setDaemon(true);
        t.start();
    }

    private void traiter(Message m) {
        EcouteurClient l = ecouteur;   // lu une fois : il peut changer entre deux scènes
        if (l == null) return;
        switch (m.getType()) {
            case TypeMessage.WELCOME -> {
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
                if ("UNKNOWN_SESSION".equals(code) || "TIMEOUT".equals(code)) {
                    sessionId = null;          // session expirée
                    reprenables = List.of();
                }
                l.surErreur(code, m.texte("message"));
            }
            case TypeMessage.CHAT_MESSAGE -> {
                JsonNode p = m.getPayload();
                l.surChat(p.path("from").asText(), p.path("text").asText(),
                        p.path("history").asBoolean(false));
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

    // ===== Utilitaires =====

    private void envoyer(Message m) {
        if (out == null) {
            EcouteurClient l = ecouteur;
            if (l != null) l.surDeconnexion("Pas de connexion au serveur");
            return;
        }
        envois.execute(() -> {
            try {
                Framing.ecrire(out, Codec.encoder(m));
            } catch (IOException e) {
                EcouteurClient l = ecouteur;
                if (!ferme && l != null) l.surDeconnexion("Envoi impossible : " + e.getMessage());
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
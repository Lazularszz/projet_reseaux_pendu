package client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import protocole.Codec;
import protocole.Framing;
import protocole.exceptions.InvalidMessageException;
import protocole.Message;
import protocole.TypeMessage;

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
    public void connecter(String hote, int port) throws IOException {
        socket = new Socket(hote, port);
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
        ObjectNode p = JsonNodeFactory.instance.objectNode();
        p.put("players", nbJoueurs);
        envoyer(new Message(TypeMessage.NEW_GAME, prochainId(), null, p));
    }

    public void proposerLettre(char lettre) {
        if (sessionId == null) return;
        envoyer(new Message(TypeMessage.LETTER, prochainId(), sessionId,
                payload("letter", String.valueOf(lettre).toLowerCase())));
    }

    public void sauvegarder() {
        if (sessionId == null) return;
        envoyer(new Message(TypeMessage.SAVE, prochainId(), sessionId, null));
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
                if (m.getSessionId() != null) sessionId = m.getSessionId();
                EtatJeu e = new EtatJeu(
                        p.path("state").asText(),
                        p.path("word").asText(),
                        p.path("errors").asInt(),
                        p.path("remaining").asInt(),
                        p.path("letters").asText(""),
                        p.hasNonNull("result") ? p.get("result").asText() : null,
                        p.hasNonNull("revealed") ? p.get("revealed").asText() : null);
                if (e.etat().equals("GAGNEE") || e.etat().equals("PERDUE")) {
                    sessionId = null;   // partie finie : rien à reprendre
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
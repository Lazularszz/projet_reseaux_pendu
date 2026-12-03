package client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import protocole.Codec;
import protocole.Framing;
import protocole.Message;
import protocole.TypeMessage;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.Scanner;
import java.util.concurrent.atomic.AtomicLong;

public class ClientConsole {

    private static final String HOTE_PAR_DEFAUT = "localhost";
    private static final int PORT_PAR_DEFAUT = 5000;

    // Partir de l'heure garantit qu'on ne retombe jamais sur un id déjà mémorisé par le serveur.
    private static final AtomicLong COMPTEUR_REQUETES = new AtomicLong(System.currentTimeMillis());

    private static volatile String sessionId;
    private static volatile boolean ferme;

    public static void main(String[] args) throws IOException {
        String hote = args.length > 0 ? args[0] : HOTE_PAR_DEFAUT;
        int port = args.length > 1 ? Integer.parseInt(args[1]) : PORT_PAR_DEFAUT;

        try (Socket socket = new Socket(hote, port)) {
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());

            demarrerLecture(in);

            System.out.println("Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] | join <code> "
                    + "| <lettre> | mot <mot> | save | resume [session_id] | raw <json> | quit");
            Scanner sc = new Scanner(System.in);
            while (sc.hasNextLine()) {
                String ligne = sc.nextLine().trim();
                if (ligne.isEmpty()) continue;
                if (ligne.equals("quit")) {
                    ferme = true;
                    break;
                }
                try {
                    traiterCommande(out, ligne);
                } catch (IllegalArgumentException e) {
                    System.out.println("Commande invalide : " + e.getMessage());
                }
            }
        }
    }

    private static void traiterCommande(DataOutputStream out, String ligne) throws IOException {
        String[] mots = ligne.split("\\s+");
        switch (mots[0]) {
            case "register", "login" -> {
                if (mots.length < 3) throw new IllegalArgumentException("usage : " + mots[0] + " <pseudo> <mdp>");
                ObjectNode p = JsonNodeFactory.instance.objectNode();
                p.put("pseudonym", mots[1]);
                p.put("password", mots[2]);
                String type = mots[0].equals("register") ? TypeMessage.REGISTER : TypeMessage.LOGIN;
                envoyer(out, new Message(type, prochainId(), null, p));
            }
            case "new" -> {
                ObjectNode p = JsonNodeFactory.instance.objectNode();
                if (mots.length > 1) p.put("players", Integer.parseInt(mots[1]));
                envoyer(out, new Message(TypeMessage.NEW_GAME, prochainId(), null, p));
            }
            case "join" -> {
                if (mots.length < 2) throw new IllegalArgumentException("usage : join <code>");
                envoyer(out, new Message(TypeMessage.JOIN_GAME, prochainId(), null,
                        payload("code", mots[1])));
            }
            case "save" -> envoyer(out,
                    new Message(TypeMessage.SAVE, prochainId(), exigerSession(), null));
            case "resume" -> {
                String id = mots.length > 1 ? mots[1] : exigerSession();
                sessionId = id;
                envoyer(out, new Message(TypeMessage.RESUME, prochainId(), id, null));
            }
            case "raw" -> {
                String json = ligne.substring(3).trim();
                if (json.isEmpty()) throw new IllegalArgumentException("usage : raw <json>");
                Framing.ecrire(out, json);   // envoyé tel quel, sans aucune validation côté client
            }
            case "mot" -> {
                if (mots.length < 2) throw new IllegalArgumentException("usage : mot <mot>");
                envoyer(out, new Message(TypeMessage.WORD, prochainId(), exigerSession(),
                        payload("word", mots[1])));
            }
            default -> {
                if (ligne.length() != 1) {
                    throw new IllegalArgumentException("une seule lettre ou une commande connue");
                }
                envoyer(out, new Message(TypeMessage.LETTER, prochainId(), exigerSession(),
                        payload("letter", ligne)));
            }
        }
    }

    // ===== Réception =====

    private static void demarrerLecture(DataInputStream in) {
        Thread t = new Thread(() -> {
            try {
                String json;
                while ((json = Framing.lire(in)) != null) {
                    afficher(Codec.decoder(json));
                }
                System.out.println("[Connexion fermée par le serveur]");
            } catch (IOException e) {
                if (!ferme) System.out.println("[Connexion perdue : " + e.getMessage() + "]");
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static void afficher(Message m) {
        JsonNode p = m.getPayload();
        switch (m.getType()) {
            case TypeMessage.WELCOME -> {
                System.out.println("Bienvenue " + p.path("pseudonym").asText());
                JsonNode reprenables = p.path("resumable");
                if (reprenables.size() > 0) {
                    System.out.println("Parties reprenables : " + reprenables
                            + "  (tapez 'resume <session_id>')");
                    sessionId = reprenables.get(0).asText();   // 'resume' seul reprend la première
                }
            }
            case TypeMessage.STATE -> {
                if (m.getSessionId() != null) sessionId = m.getSessionId();
                System.out.println("Mot : " + p.path("word").asText()
                        + " | état : " + p.path("state").asText()
                        + " | erreurs : " + p.path("errors").asInt()
                        + " (reste " + p.path("remaining").asInt() + ")"
                        + (p.has("result") ? " | coup : " + p.get("result").asText() : "")
                        + (p.has("revealed") ? " | mot complet : " + p.get("revealed").asText() : "")
                        + (p.has("code") ? " | code : " + p.get("code").asText() : "")
                        + (p.has("players") ? " | joueurs : " + p.get("players") : "")
                        + (p.has("your_turn") ? " | votre tour : " + p.get("your_turn").asBoolean() : "")
                        + (p.has("winner") ? " | vainqueur : " + p.get("winner").asText()
                        + (p.path("you_won").asBoolean() ? " (vous)" : "") : "")
                        + (p.has("time_left") ? " | temps : " + p.get("time_left").asInt() + " s" : ""));
            }
            case TypeMessage.ERROR -> System.out.println("ERREUR " + p.path("code").asText()
                    + " : " + p.path("message").asText());
            default -> System.out.println("Message inattendu : " + m);
        }
    }

    // ===== Utilitaires =====

    private static void envoyer(DataOutputStream out, Message m) throws IOException {
        Framing.ecrire(out, Codec.encoder(m));
    }

    private static ObjectNode payload(String cle, String valeur) {
        ObjectNode p = JsonNodeFactory.instance.objectNode();
        p.put(cle, valeur);
        return p;
    }

    private static long prochainId() {
        return COMPTEUR_REQUETES.incrementAndGet();
    }

    private static String exigerSession() {
        if (sessionId == null) throw new IllegalArgumentException("aucune partie en cours : faites 'new'");
        return sessionId;
    }
}
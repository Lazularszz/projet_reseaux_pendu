package client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import protocole.Codec;
import protocole.Framing;
import protocole.Message;
import protocole.TypeMessage;
import protocole.Tls;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.Map;
import java.util.Scanner;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicLong;

public class ClientConsole {

    private static final String HOTE_PAR_DEFAUT = "localhost";
    private static final int PORT_PAR_DEFAUT = 5000;

    // Partir de l'heure garantit qu'on ne retombe jamais sur un id déjà mémorisé par le serveur.
    private static final AtomicLong COMPTEUR_REQUETES = new AtomicLong(System.currentTimeMillis());

    // Requêtes modifiantes (LETTER, WORD, SAVE) envoyées et pas encore répondues, triées par
    // request_id. Après une reprise, on les renvoie avec le même request_id : le serveur
    // ne les applique qu'une fois (Session.executerUneFois).
    private static final Map<Long, Message> ENVOYEES = new ConcurrentSkipListMap<>();

    private static String hote;
    private static int port;
    private static volatile Socket socket;
    private static volatile DataOutputStream out;

    private static volatile String sessionId;
    private static volatile String pseudo;       // identifiants mémorisés pour 'reconnexion'
    private static volatile String motDePasse;
    private static volatile boolean ferme;
    private static volatile boolean ignorerReponses;   // simule des réponses perdues (commande 'perdre')

    public static void main(String[] args) throws IOException {
        hote = args.length > 0 ? args[0] : HOTE_PAR_DEFAUT;
        port = args.length > 1 ? Integer.parseInt(args[1]) : PORT_PAR_DEFAUT;

        connecter();
        System.out.println("Commandes : register <pseudo> <mdp> | login <pseudo> <mdp> | new [1|2] [public] "
                + "| join <code> | <lettre> | mot <mot> | save | abandonner | resume [session_id] | salles "
                + "| chat <message> | reconnexion | perdre <lettre> | raw <json> | quit");
        Scanner sc = new Scanner(System.in);
        while (sc.hasNextLine()) {
            String ligne = sc.nextLine().trim();
            if (ligne.isEmpty()) continue;
            if (ligne.equals("quit")) {
                ferme = true;
                break;
            }
            try {
                traiterCommande(ligne);
            } catch (IllegalArgumentException e) {
                System.out.println("Commande invalide : " + e.getMessage());
            } catch (IOException e) {
                System.out.println("[Envoi impossible : " + e.getMessage() + " ; tapez 'reconnexion']");
            }
        }
        fermerSocket();
    }

    private static void connecter() throws IOException {
        Socket s = Tls.ouvrirClient(hote, port);
        socket = s;
        if (Tls.actif()) System.out.println("[Connexion chiffrée par TLS]");
        out = new DataOutputStream(s.getOutputStream());
        demarrerLecture(s, new DataInputStream(s.getInputStream()));
    }

    private static void fermerSocket() {
        try {
            Socket s = socket;
            if (s != null) s.close();
        } catch (IOException ignore) { }
    }

    private static void traiterCommande(String ligne) throws IOException {
        String[] mots = ligne.split("\\s+");
        switch (mots[0]) {
            case "register", "login" -> {
                if (mots.length < 3) throw new IllegalArgumentException("usage : " + mots[0] + " <pseudo> <mdp>");
                pseudo = mots[1];
                motDePasse = mots[2];
                String type = mots[0].equals("register") ? TypeMessage.REGISTER : TypeMessage.LOGIN;
                envoyer(new Message(type, prochainId(), null, identifiants()));
            }
            case "new" -> {
                ObjectNode p = JsonNodeFactory.instance.objectNode();
                if (mots.length > 1) p.put("players", Integer.parseInt(mots[1]));
                if (mots.length > 2 && mots[2].equals("public")) p.put("public", true);
                envoyer(new Message(TypeMessage.NEW_GAME, prochainId(), null, p));
            }
            case "join" -> {
                if (mots.length < 2) throw new IllegalArgumentException("usage : join <code>");
                envoyer(new Message(TypeMessage.JOIN_GAME, prochainId(), null,
                        payload("code", mots[1])));
            }
            case "save" -> envoyerSuivi(
                    new Message(TypeMessage.SAVE, prochainId(), exigerSession(), null));
            case "abandonner" -> envoyerSuivi(
                    new Message(TypeMessage.QUIT, prochainId(), exigerSession(), null));
            case "resume" -> {
                String id = mots.length > 1 ? mots[1] : exigerSession();
                sessionId = id;
                envoyer(new Message(TypeMessage.RESUME, prochainId(), id, null));
            }
            case "reconnexion" -> reconnecter();
            case "perdre" -> {
                if (mots.length < 2 || mots[1].length() != 1) {
                    throw new IllegalArgumentException("usage : perdre <lettre>");
                }
                perdreLaReponse(mots[1]);
            }
            case "raw" -> {
                String json = ligne.substring(3).trim();
                if (json.isEmpty()) throw new IllegalArgumentException("usage : raw <json>");
                Framing.ecrire(out, json);   // envoyé tel quel, sans aucune validation côté client
            }
            case "mot" -> {
                if (mots.length < 2) throw new IllegalArgumentException("usage : mot <mot>");
                envoyerSuivi(new Message(TypeMessage.WORD, prochainId(), exigerSession(),
                        payload("word", mots[1])));
            }
            case "salles" -> envoyer(new Message(TypeMessage.LIST_ROOMS, prochainId(), null, null));
            case "chat" -> {
                String texte = ligne.substring(4).trim();
                if (texte.isEmpty()) throw new IllegalArgumentException("usage : chat <message>");
                envoyer(new Message(TypeMessage.CHAT, prochainId(), exigerSession(),
                        payload("text", texte)));
            }
            default -> {
                if (ligne.length() != 1) {
                    throw new IllegalArgumentException("une seule lettre ou une commande connue");
                }
                envoyerSuivi(new Message(TypeMessage.LETTER, prochainId(), exigerSession(),
                        payload("letter", ligne)));
            }
        }
    }

    // ===== Reprise et rejeu =====

    // Rouvre une connexion, se réauthentifie, reprend la session, puis renvoie les requêtes
    // restées sans réponse avec leur request_id d'origine.
    private static void reconnecter() throws IOException {
        if (pseudo == null) throw new IllegalArgumentException("rien à rétablir : faites d'abord 'login'");
        String id = exigerSession();
        fermerSocket();
        ignorerReponses = false;
        connecter();
        envoyer(new Message(TypeMessage.LOGIN, prochainId(), null, identifiants()));
        envoyer(new Message(TypeMessage.RESUME, prochainId(), id, null));
        for (Message m : ENVOYEES.values()) {
            if (id.equals(m.getSessionId())) {
                System.out.println("[Rejeu de la requête " + m.getRequestId() + " (" + m.getType() + ")]");
                envoyer(m);
            }
        }
    }

    // Pour la démonstration : le serveur reçoit et traite la lettre, mais le client ne voit
    // jamais la réponse, puis la connexion est coupée.
    private static void perdreLaReponse(String lettre) throws IOException {
        ignorerReponses = true;
        envoyerSuivi(new Message(TypeMessage.LETTER, prochainId(), exigerSession(),
                payload("letter", lettre)));
        try {
            Thread.sleep(300);   // laisse au serveur le temps de traiter et de répondre
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        fermerSocket();
        System.out.println("[Réponse perdue, connexion coupée : tapez 'reconnexion']");
    }

    // ===== Réception =====

    private static void demarrerLecture(Socket s, DataInputStream in) {
        Thread t = new Thread(() -> {
            try {
                String json;
                while ((json = Framing.lire(in)) != null) {
                    if (ignorerReponses) continue;
                    Message m = Codec.decoder(json);
                    if (m.getRequestId() != null
                            && (m.getType().equals(TypeMessage.STATE) || m.getType().equals(TypeMessage.ERROR))) {
                        ENVOYEES.remove(m.getRequestId());   // la requête a reçu sa réponse
                    }
                    afficher(m);
                }
                if (actif(s)) System.out.println("[Connexion fermée par le serveur ; tapez 'reconnexion']");
            } catch (IOException e) {
                if (actif(s)) System.out.println("[Connexion perdue : " + e.getMessage()
                        + " ; tapez 'reconnexion']");
            }
        });
        t.setDaemon(true);
        t.start();
    }

    // Vrai si cette socket est toujours la connexion courante et que la fin n'est pas voulue
    private static boolean actif(Socket s) {
        return !ferme && s == socket && !s.isClosed();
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
                    if (sessionId == null) sessionId = reprenables.get(0).asText();   // 'resume' seul reprend la première
                }
            }
            case TypeMessage.STATE -> {
                if (m.getSessionId() != null) {
                    if (!m.getSessionId().equals(sessionId)) {
                        System.out.println("Session : " + m.getSessionId());   // nouvelle partie ou autre session
                    }
                    sessionId = m.getSessionId();
                }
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
            case TypeMessage.ROOMS -> {
                JsonNode salles = p.path("rooms");
                if (salles.isEmpty()) {
                    System.out.println("Aucune salle ouverte.");
                } else {
                    for (JsonNode s : salles) {
                        String code = s.path("code").asText();
                        System.out.println("Salle " + code + " | hôte : " + s.path("host").asText()
                                + " | joueurs : " + s.path("players").asInt() + "/" + s.path("capacity").asInt()
                                + "  (tapez 'join " + code + "')");
                    }
                }
            }
            case TypeMessage.CHAT_OK -> System.out.println(
                    "[Message envoyé à " + p.path("delivered").asInt() + " joueur(s)]");
            case TypeMessage.CHAT_MESSAGE -> System.out.println(
                    (p.path("history").asBoolean() ? "[historique] " : "")
                            + "<" + p.path("from").asText() + "> " + p.path("text").asText());
            default -> System.out.println("Message inattendu : " + m);
        }
    }

    // ===== Utilitaires =====

    private static void envoyer(Message m) throws IOException {
        Framing.ecrire(out, Codec.encoder(m));
    }

    // Mémorise la requête avant l'envoi : si l'écriture échoue, elle sera rejouée à la reprise
    private static void envoyerSuivi(Message m) throws IOException {
        ENVOYEES.put(m.getRequestId(), m);
        envoyer(m);
    }

    private static ObjectNode identifiants() {
        ObjectNode p = JsonNodeFactory.instance.objectNode();
        p.put("pseudonym", pseudo);
        p.put("password", motDePasse);
        return p;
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
package serveur;

import metier.*;
import metier.exceptions.PenduException;

import protocole.Tls;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

// Point d'entrée du serveur : accepte les connexions (un thread virtuel par client)
// et purge périodiquement les sessions expirées.
public class Serveur {
    public static final int PORT_DEFAUT = 5000;

    // Les parties sont rechargées depuis parties.json au démarrage et recopiées à chaque changement.
    // -Dpendu.parties=<chemin> pour un autre fichier (utile pour les tests)
    private final GestionnaireParties gestionnaire = new GestionnaireParties(new Dictionnaire(),
            Path.of(System.getProperty("pendu.parties", "parties.json")));

    private final GestionnaireComptes comptes = new GestionnaireComptes(Path.of("comptes.json"));

    GestionnaireComptes getComptes() {
        return comptes;
    }

    // session_id -> connexion qui la possède actuellement
    private final Map<String, ClientHandler> proprietaires = new ConcurrentHashMap<>();

    GestionnaireParties getGestionnaire() {
        return gestionnaire;
    }

    // ===== Gestion des propriétaires de session =====
    // Ces méthodes sont synchronisées entre elles : elles évitent qu'une ancienne connexion
    // qui se ferme "déconnecte" une session qu'une nouvelle connexion vient de reprendre.

    synchronized void enregistrer(Session s, ClientHandler h) {
        proprietaires.put(s.getIdentifiant(), h);
    }

    // RESUME : vérifie que la session appartient au joueur, reprend la session et la retire à l'ancienne connexion
    synchronized Session reprendre(String sessionId, Joueur joueur, ClientHandler h) {
        Session s = gestionnaire.reprendre(sessionId, joueur);
        ClientHandler ancien = proprietaires.put(sessionId, h);
        if (ancien != null && ancien != h) {
            ancien.oublier(sessionId);
        }
        return s;
    }

    // SAVE ou fermeture de connexion : déconnecte la session si h en est bien le propriétaire
    synchronized void liberer(Session s, ClientHandler h) {
        if (proprietaires.remove(s.getIdentifiant(), h)) {
            try {
                gestionnaire.deconnecter(s);
            } catch (PenduException ignore) {
                // session déjà expirée ou supprimée : rien à faire
            }
        }
    }

    // Lecture seule, volontairement non synchronisée (table concurrente)
    ClientHandler proprietaire(String sessionId) {
        return proprietaires.get(sessionId);
    }

    // ===== Démarrage =====

    public void demarrer(int port) throws IOException {
        // Arrêt propre (Ctrl+C) : dernière écriture du fichier, sans attendre le thread de sauvegarde
        Runtime.getRuntime().addShutdownHook(
                new Thread(gestionnaire::sauvegarderMaintenant, "sauvegarde-finale"));
        ScheduledExecutorService purge = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "purge");
            t.setDaemon(true);
            return t;
        });
        long periodePurge = Math.max(1, Long.getLong("pendu.purge", 60));   // secondes
        purge.scheduleAtFixedRate(() -> {
            try {
                int n = gestionnaire.purgerExpirees();
                if (n > 0) System.out.println("[purge] " + n + " session(s) expirée(s)");
            } catch (RuntimeException e) {
                e.printStackTrace();   // la purge ne doit jamais s'arrêter
            }
        }, periodePurge, periodePurge, TimeUnit.SECONDS);
        // Chronomètre : détecte les tours dépassés (même exécuteur que la purge)
        purge.scheduleAtFixedRate(() -> {
            try {
                gestionnaire.verifierDelais();
            } catch (Throwable t) {
                System.err.println("Erreur dans la vérification des délais : " + t);
            }
        }, 1, 1, TimeUnit.SECONDS);

        try (ServerSocket ecoute = Tls.ouvrirServeur(port)) {
            System.out.println("Serveur du pendu en écoute sur le port " + port
                    + (Tls.actif() ? " (TLS)" : ""));
            if (!Tls.actif()) {
                System.out.println("[securite] TLS desactive : les mots de passe circulent en clair "
                        + "(activer avec -Dpendu.tls=true, voir README)");
            }
            while (true) {
                Socket socket = ecoute.accept();
                Thread.ofVirtual().start(() -> {
                    try {
                        Tls.handshakeServeur(socket);   // dans le thread du client : n'arrête pas l'acceptation
                    } catch (IOException e) {
                        System.out.println("[tls] connexion refusée : " + e.getMessage());
                        try { socket.close(); } catch (IOException ignore) { }
                        return;
                    }
                    new ClientHandler(socket, this).run();
                });
            }
        }
    }

    public static void main(String[] args) throws IOException {
        int port = (args.length > 0) ? Integer.parseInt(args[0]) : PORT_DEFAUT;
        new Serveur().demarrer(port);
    }
}
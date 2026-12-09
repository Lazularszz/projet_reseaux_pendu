package protocole;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.List;

// Transport : sockets TCP simples, ou chiffrées par TLS quand -Dpendu.tls=true.
// Le protocole (framing, JSON) est identique dans les deux cas : le TLS est une couche en dessous.
//
// Serveur : -Dpendu.keystore=<fichier .p12> (défaut tls/serveur.p12)
//           -Dpendu.keystorepass=<mdp> ou variable d'environnement PENDU_KEYSTOREPASS
// Client  : -Dpendu.truststore=<fichier .p12> (défaut tls/client.p12), qui ne contient que le
//           certificat public du serveur ; -Dpendu.truststorepass=<mdp> (défaut "changeit").
// Le client ne fait confiance qu'à ce certificat (épinglage) : le nom d'hôte n'est donc pas
// vérifié, l'adresse IP du serveur peut changer d'un réseau à l'autre.
public final class Tls {
    public static final String MDP_TRUSTSTORE_DEFAUT = "changeit";
    private static final String[] PROTOCOLES = {"TLSv1.3", "TLSv1.2"};
    private static final int DELAI_HANDSHAKE_MS = 10_000;

    private Tls() { }

    public static boolean actif() {
        return Boolean.getBoolean("pendu.tls");
    }

    // ===== Serveur =====

    public static ServerSocket ouvrirServeur(int port) throws IOException {
        if (!actif()) return new ServerSocket(port);
        String chemin = System.getProperty("pendu.keystore", "tls/serveur.p12");
        String mdp = System.getProperty("pendu.keystorepass", System.getenv("PENDU_KEYSTOREPASS"));
        if (mdp == null) {
            throw new IOException("TLS actif : mot de passe du keystore manquant "
                    + "(-Dpendu.keystorepass=... ou variable PENDU_KEYSTOREPASS)");
        }
        try {
            KeyStore ks = charger(chemin, mdp);
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(ks, mdp.toCharArray());
            SSLContext contexte = SSLContext.getInstance("TLS");
            contexte.init(kmf.getKeyManagers(), null, null);
            SSLServerSocket s = (SSLServerSocket) contexte.getServerSocketFactory().createServerSocket(port);
            s.setEnabledProtocols(protocolesPris(s.getSupportedProtocols()));
            return s;
        } catch (GeneralSecurityException e) {
            throw new IOException("TLS : keystore inutilisable (" + e.getMessage() + ")", e);
        }
    }

    // Côté serveur, à appeler dans le thread du client : fait le handshake avec un délai maximal.
    // Un client en clair, ou qui n'a pas confiance dans le certificat, échoue ici.
    public static void handshakeServeur(Socket socket) throws IOException {
        if (socket instanceof SSLSocket s) handshake(s);
    }

    // ===== Client =====

    public static Socket ouvrirClient(String hote, int port) throws IOException {
        if (!actif()) return new Socket(hote, port);
        String chemin = System.getProperty("pendu.truststore", "tls/client.p12");
        String mdp = System.getProperty("pendu.truststorepass", MDP_TRUSTSTORE_DEFAUT);
        try {
            KeyStore ts = charger(chemin, mdp);
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ts);
            SSLContext contexte = SSLContext.getInstance("TLS");
            contexte.init(null, tmf.getTrustManagers(), null);
            SSLSocket s = (SSLSocket) contexte.getSocketFactory().createSocket(hote, port);
            s.setEnabledProtocols(protocolesPris(s.getSupportedProtocols()));
            try {
                handshake(s);
            } catch (IOException e) {
                s.close();
                throw e;
            }
            return s;
        } catch (GeneralSecurityException e) {
            throw new IOException("TLS : truststore inutilisable (" + e.getMessage() + ")", e);
        }
    }

    // ===== Utilitaires =====

    private static void handshake(SSLSocket s) throws IOException {
        int ancien = s.getSoTimeout();
        s.setSoTimeout(DELAI_HANDSHAKE_MS);   // évite d'attendre indéfiniment un pair qui ne parle pas TLS
        s.startHandshake();
        s.setSoTimeout(ancien);
    }

    private static KeyStore charger(String chemin, String mdp) throws IOException, GeneralSecurityException {
        Path p = Path.of(chemin);
        if (!Files.isRegularFile(p)) throw new IOException("TLS : fichier introuvable : " + p.toAbsolutePath());
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(p)) {
            ks.load(in, mdp.toCharArray());
        }
        return ks;
    }

    private static String[] protocolesPris(String[] supportes) {
        List<String> dispo = Arrays.asList(supportes);
        return Arrays.stream(PROTOCOLES).filter(dispo::contains).toArray(String[]::new);
    }
}
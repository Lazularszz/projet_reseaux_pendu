package metier;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.function.Supplier;

/**
 * Fichier unique parties.json : copie fidèle des parties qui sont en mémoire.
 * Tout ce qui est retiré de la mémoire (purge) disparaît du fichier à l'écriture suivante.
 *
 * Écriture : les parties signalent leurs changements (demander) sans jamais toucher au disque.
 * Un thread dédié regroupe les signaux rapprochés, prend un instantané et l'écrit de façon
 * atomique (fichier temporaire puis renommage). Un arrêt brutal perd donc au plus
 * quelques dizaines de millisecondes d'activité.
 */
public class DepotParties {

    // ---- Format du fichier ----
    public record SessionSauvee(String id, String pseudo, Long deconnecteDepuis, boolean expiree,
                                long dernierRequestId, Map<Long, String> reponses) {}

    public record PartieSauvee(int numero, String mot, int nbJoueursRequis, int maxErreurs,
                               String etat, String lettres, int nbErreurs, boolean demarree,
                               Long termineeLe,
                               // parties à deux seulement (code == null pour une partie solo)
                               String code, boolean publique, int indexTour, String vainqueur,
                               List<MessageChat> historique,
                               List<SessionSauvee> sessions) {

        PartieSauvee avecMulti(String code, boolean publique, int indexTour,
                               String vainqueur, List<MessageChat> historique) {
            return new PartieSauvee(numero, mot, nbJoueursRequis, maxErreurs, etat, lettres,
                    nbErreurs, demarree, termineeLe, code, publique, indexTour, vainqueur,
                    historique, sessions);
        }

        PartieSauvee avecSessions(List<SessionSauvee> nouvelles) {
            return new PartieSauvee(numero, mot, nbJoueursRequis, maxErreurs, etat, lettres,
                    nbErreurs, demarree, termineeLe, code, publique, indexTour, vainqueur,
                    historique, nouvelles);
        }
    }

    public record Contenu(int compteur, List<PartieSauvee> parties) {}

    // ---- Fonctionnement ----
    private final Path fichier;
    private final ObjectMapper mapper = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final BlockingQueue<Boolean> signal = new ArrayBlockingQueue<>(1);
    private volatile Supplier<Contenu> source;

    public DepotParties(Path fichier) {
        this.fichier = fichier;
    }

    /** Lit le fichier. Renvoie null s'il n'existe pas, est vide ou illisible (il est alors mis de côté). */
    public Contenu lire() {
        try {
            if (!Files.exists(fichier) || Files.size(fichier) == 0) return null;
            return mapper.readValue(fichier.toFile(), Contenu.class);
        } catch (IOException e) {
            Path ko = fichier.resolveSibling(fichier.getFileName() + ".corrompu");
            try {
                Files.move(fichier, ko, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignore) { }
            System.err.println("[persistance] " + fichier + " illisible (" + e.getMessage()
                    + ") : conservé sous " + ko + ", démarrage sans parties");
            return null;
        }
    }

    /** Démarre le thread d'écriture. source fournit l'instantané à écrire. */
    public void demarrer(Supplier<Contenu> source) {
        this.source = source;
        Thread t = new Thread(this::boucle, "persistance");
        t.setDaemon(true);
        t.start();
    }

    /** Signale qu'il faut réécrire le fichier. Ne bloque jamais (appelable sous verrou de partie). */
    public void demander() {
        signal.offer(Boolean.TRUE);
    }

    private void boucle() {
        try {
            while (true) {
                signal.take();
                Thread.sleep(50);     // regroupe les changements qui arrivent en rafale
                signal.clear();       // ce qui arrive après redéclenchera une écriture
                try {
                    ecrireMaintenant();
                } catch (RuntimeException e) {
                    System.err.println("[persistance] erreur : " + e);
                }
            }
        } catch (InterruptedException e) {
            // arrêt
        }
    }

    /** Écrit un instantané tout de suite (aussi appelée à l'arrêt du serveur). */
    public synchronized void ecrireMaintenant() {
        Supplier<Contenu> s = source;
        if (s == null) return;
        Path tmp = fichier.resolveSibling(fichier.getFileName() + ".tmp");
        try {
            mapper.writeValue(tmp.toFile(), s.get());
            Files.move(tmp, fichier,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("[persistance] écriture impossible : " + e.getMessage());
        }
    }
}
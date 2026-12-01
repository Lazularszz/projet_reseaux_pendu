package metier;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import metier.exceptions.*;
import protocole.exceptions.InvalidMessageException;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.file.*;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public class GestionnaireComptes {

    // ---------- Constantes ----------
    private static final int ITERATIONS = 120_000;
    private static final int TAILLE_HASH_BITS = 256;
    private static final int TAILLE_SEL = 16;
    private static final Pattern PSEUDO_VALIDE = Pattern.compile("[A-Za-z0-9_]{3,20}");
    private static final int MDP_MIN = 6;
    private static final SecureRandom RNG = new SecureRandom();

    // public pour que Jackson puisse y accéder (records : Jackson >= 2.12)
    public record Compte(String pseudo, String sel, String hash, long creeLe) {}

    // ---------- État ----------
    private final Path fichier;
    private final ObjectMapper mapper = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);
    private final Map<String, Compte> comptes = new ConcurrentHashMap<>();
    private final Compte compteFactice;

    public GestionnaireComptes(Path fichier) {
        this.fichier = fichier;
        this.compteFactice = new Compte("", encoder(sel()), encoder(new byte[32]), 0);
        charger();
    }

    // ---------- API ----------
    public synchronized Joueur inscrire(String pseudo, String motDePasse) {
        if (pseudo == null || !PSEUDO_VALIDE.matcher(pseudo).matches()
                || motDePasse == null || motDePasse.length() < MDP_MIN) {
            throw new InvalidMessageException("Pseudo (3-20 caractères alphanumériques) "
                    + "ou mot de passe (min " + MDP_MIN + ") invalide");
        }
        String cle = pseudo.toLowerCase(Locale.ROOT);
        if (comptes.containsKey(cle)) {
            throw new UserExistsException("Pseudo déjà pris");
        }
        byte[] sel = sel();
        Compte c = new Compte(pseudo, encoder(sel),
                encoder(hacher(motDePasse, sel)), System.currentTimeMillis());
        comptes.put(cle, c);
        sauvegarder();
        return new Joueur(c.pseudo());
    }

    public Joueur authentifier(String pseudo, String motDePasse) {
        Compte c = (pseudo == null) ? null : comptes.get(pseudo.toLowerCase(Locale.ROOT));
        Compte aVerifier = (c != null) ? c : compteFactice;
        byte[] attendu = decoder(aVerifier.hash());
        byte[] obtenu = hacher(motDePasse == null ? "" : motDePasse, decoder(aVerifier.sel()));
        if (!(MessageDigest.isEqual(attendu, obtenu) && c != null)) {
            throw new AuthFailedException("Pseudo ou mot de passe incorrect");
        }
        return new Joueur(c.pseudo());
    }

    // ---------- Hachage ----------
    private static byte[] hacher(String mdp, byte[] sel) {
        try {
            var spec = new PBEKeySpec(mdp.toCharArray(), sel, ITERATIONS, TAILLE_HASH_BITS);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
    private static byte[] sel() { byte[] s = new byte[TAILLE_SEL]; RNG.nextBytes(s); return s; }
    private static String encoder(byte[] b) { return Base64.getEncoder().encodeToString(b); }
    private static byte[] decoder(String s) { return Base64.getDecoder().decode(s); }

    // ---------- Persistance (Jackson) ----------
    private void charger() {
        try {
            if (!Files.exists(fichier) || Files.size(fichier) == 0) return;
            Map<String, Compte> lus = mapper.readValue(fichier.toFile(),
                    new TypeReference<Map<String, Compte>>() {});
            comptes.putAll(lus);
        } catch (IOException e) {
            throw new IllegalStateException("Lecture des comptes impossible", e);
        }
    }

    // Appelée sous verrou (inscrire est synchronized) : écriture atomique
    private void sauvegarder() {
        Path tmp = fichier.resolveSibling(fichier.getFileName() + ".tmp");
        try {
            mapper.writeValue(tmp.toFile(), comptes);
            Files.move(tmp, fichier,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("Écriture des comptes impossible", e);
        }
    }
}
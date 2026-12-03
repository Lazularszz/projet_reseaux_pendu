package client;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;

import java.io.IOException;
import java.util.List;

public class AccueilController implements EcouteurClient {

    private enum Action { JOUER, REPRENDRE }

    @FXML private TextField champPseudo;
    @FXML private PasswordField champMotDePasse;
    @FXML private Label labelMessage;
    @FXML private Button boutonJouer, boutonReprendre, boutonInscrire;

    private ClientReseau reseau;
    private Action action = Action.JOUER;
    private boolean authentifie;

    // Appelée par l'application une fois la scène affichée
    public void demarrer(ClientReseau reseau, String hote, int port) {
        this.reseau = reseau;
        reseau.setEcouteur(this);
        activerBoutons(false);
        message("Connexion au serveur…");
        Thread t = new Thread(() -> {
            try {
                reseau.connecter(hote, port);
                Platform.runLater(() -> { message(""); activerBoutons(true); });
            } catch (IOException e) {
                Platform.runLater(() -> message("Serveur injoignable : " + e.getMessage()));
            }
        }, "connexion");
        t.setDaemon(true);
        t.start();
    }

    // ===== Actions =====
    @FXML private void jouer()     { demander(Action.JOUER, false); }
    @FXML private void reprendre() { demander(Action.REPRENDRE, false); }
    @FXML private void inscrire()  { demander(Action.JOUER, true); }

    private void demander(Action a, boolean creation) {
        action = a;
        if (authentifie) {            // déjà connecté sur cette connexion
            continuer();
            return;
        }
        String pseudo = champPseudo.getText().trim();
        String mdp = champMotDePasse.getText();
        if (pseudo.isEmpty() || mdp.isEmpty()) {
            message("Pseudo et mot de passe obligatoires.");
            return;
        }
        activerBoutons(false);
        message("Vérification…");
        if (creation) reseau.inscrire(pseudo, mdp);
        else reseau.connexion(pseudo, mdp);
    }

    private void continuer() {
        if (action == Action.REPRENDRE && !reseau.peutReprendre()) {
            message("Aucune partie à reprendre.");
            activerBoutons(true);
            return;
        }
        ouvrirJeu(action == Action.REPRENDRE);
    }

    // ===== Réponses du serveur (thread réseau -> thread JavaFX) =====
    @Override
    public void surWelcome(String pseudonyme, List<String> reprenables) {
        Platform.runLater(() -> {
            authentifie = true;
            champMotDePasse.clear();
            continuer();
        });
    }

    @Override
    public void surErreur(String code, String msg) {
        Platform.runLater(() -> {
            message(switch (code) {
                case "AUTH_FAILED" -> "Pseudo ou mot de passe incorrect.";
                case "USER_EXISTS" -> "Ce pseudo est déjà pris.";
                default -> "Erreur " + code + " : " + msg;
            });
            activerBoutons(true);
        });
    }

    @Override public void surEtat(EtatJeu e) { }   // rien à afficher ici

    @Override
    public void surDeconnexion(String raison) {
        Platform.runLater(() -> { message(raison); activerBoutons(false); });
    }

    // ===== Changement de scène =====
    private void ouvrirJeu(boolean reprendre) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/jeu_pendu.fxml"));

            JeuController jeu = new JeuController();
            loader.setController(jeu);
            Parent racine = loader.load();
            
            Scene scene = boutonJouer.getScene();
            scene.setRoot(racine);
            jeu.demarrer(reseau, reprendre);   // devient l'écouteur, puis envoie RESUME si besoin
        } catch (IOException e) {
            message("Impossible d'ouvrir le jeu : " + e.getMessage());
        }
    }

    private void message(String t) { labelMessage.setText(t); }

    private void activerBoutons(boolean actif) {
        boutonJouer.setDisable(!actif);
        boutonReprendre.setDisable(!actif);
        boutonInscrire.setDisable(!actif);
    }
}
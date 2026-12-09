package client;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.net.URL;
import java.util.List;

public class AccueilController implements EcouteurClient {

    // Les deux vues du StackPane
    @FXML private VBox vueConnexion, vueMenu;

    // Vue connexion
    @FXML private TextField champPseudo;
    @FXML private PasswordField champMotDePasse;
    @FXML private Label labelMessage;
    @FXML private TextField champHote, champPort;
    @FXML private CheckBox caseTls;
    private volatile boolean connecte;   // la socket est ouverte (champs serveur verrouillés)
    @FXML private Button boutonCommencer, boutonInscrire;

    // Vue menu
    @FXML private Label labelMessage1;
    @FXML private Button boutonJouer, boutonReprendre, boutonJouerMulti, boutonRejoindre;
    @FXML private TextField codeSalle;

    private ClientReseau reseau;
    private boolean menuAffiche;
    private boolean demandeEnCours;   // une requête de partie attend sa réponse

    @FXML private CheckBox casePublique;
    @FXML private ListView<SalleOuverte> listeSalles;

    @FXML
    private void initialize() {
        basculer(false);
        listeSalles.getSelectionModel().selectedItemProperty().addListener((obs, a, salle) -> {
            if (salle != null) codeSalle.setText(salle.code());
        });
        listeSalles.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && listeSalles.getSelectionModel().getSelectedItem() != null) {
                rejoindre();
            }
        });
        listeSalles.setPlaceholder(new Label("Aucune salle publique ouverte"));
    }


    // ===== Démarrage =====

    // Appelée par AppPendu : préremplit le serveur visé ; la connexion se fait au clic
    public void demarrer(ClientReseau reseau, String hote, int port) {
        this.reseau = reseau;
        reseau.setEcouteur(this);
        champHote.setText(hote);
        champPort.setText(String.valueOf(port));
        caseTls.setSelected(Boolean.getBoolean("pendu.tls"));   // coché si l'argument « tls » a été donné
        message("");
        activerConnexion(true);
    }

    // Appelée par JeuController au retour au menu : on est déjà authentifié
    public void afficherMenu(ClientReseau reseau) {
        this.reseau = reseau;
        reseau.setEcouteur(this);
        basculer(true);
        activerMenu(true);
        message("");
    }

    // ===== Bascule entre les deux vues =====

    private void basculer(boolean menu) {
        menuAffiche = menu;
        vueConnexion.setVisible(!menu);
        vueConnexion.setManaged(!menu);
        vueMenu.setVisible(menu);
        vueMenu.setManaged(menu);
    }

    // ===== Vue connexion =====

    @FXML private void commencer() { authentifier(false); }
    @FXML private void inscrire()  { authentifier(true); }

    private void authentifier(boolean creation) {
        String pseudo = champPseudo.getText().trim();
        String mdp = champMotDePasse.getText();
        if (pseudo.isEmpty() || mdp.isEmpty()) {
            message("Pseudo et mot de passe obligatoires.");
            return;
        }
        if (connecte) {
            activerConnexion(false);
            message("Vérification…");
            envoyerIdentifiants(creation, pseudo, mdp);
            return;
        }
        // Première connexion : on lit le serveur dans les champs
        String saisie = champHote.getText().trim();
        // [::1] est accepté : les crochets ne font pas partie de l'adresse
        final String hote = (saisie.startsWith("[") && saisie.endsWith("]"))
                ? saisie.substring(1, saisie.length() - 1) : saisie;
        if (hote.isEmpty()) {
            message("Adresse du serveur obligatoire.");
            return;
        }
        final int port;
        try {
            port = Integer.parseInt(champPort.getText().trim());
            if (port < 1 || port > 65535) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            message("Port invalide (1 à 65535).");
            return;
        }
        activerConnexion(false);
        message("Connexion au serveur…");
        final boolean tls = caseTls.isSelected();
        Thread t = new Thread(() -> {
            // Le mode TLS se choisit à la connexion : Tls.ouvrirClient lit cette propriété
            System.setProperty("pendu.tls", String.valueOf(tls));
            try {
                reseau.connecter(hote, port);
                connecte = true;
                Platform.runLater(() -> {
                    champHote.setDisable(true);
                    champPort.setDisable(true);
                    caseTls.setDisable(true);
                    message("Vérification…");
                });
                envoyerIdentifiants(creation, pseudo, mdp);
            } catch (IOException e) {
                Platform.runLater(() -> {
                    message("Serveur injoignable : " + e.getMessage());
                    activerConnexion(true);
                });
            }
        }, "connexion");
        t.setDaemon(true);
        t.start();
    }

    private void envoyerIdentifiants(boolean creation, String pseudo, String mdp) {
        if (creation) reseau.inscrire(pseudo, mdp);
        else reseau.connexion(pseudo, mdp);
    }

    // ===== Vue menu =====

    @FXML private void nouvellePartieSolo() { demanderPartie(() -> reseau.nouvellePartie(1)); }
    @FXML private void reprendre()          { demanderPartie(reseau::reprendre); }

    @FXML private void creerPartieMulti() {
        demanderPartie(() -> reseau.nouvellePartie(2, casePublique.isSelected()));
    }

    @FXML private void actualiserSalles() { reseau.listerSalles(); }

    @Override
    public void surSalles(List<SalleOuverte> salles) {
        Platform.runLater(() -> listeSalles.getItems().setAll(salles));
    }

    @FXML
    private void rejoindre() {
        String code = codeSalle.getText().trim();
        if (code.isEmpty()) {
            message("Saisissez le code de la partie.");
            return;
        }
        demanderPartie(() -> reseau.rejoindre(code));
    }

    private void demanderPartie(Runnable requete) {
        message("");
        demandeEnCours = true;
        activerMenu(false);
        requete.run();
    }

    // ===== Réponses du serveur (thread réseau -> thread JavaFX) =====

    @Override
    public void surWelcome(String pseudonyme, List<String> reprenables) {
        Platform.runLater(() -> {
            champMotDePasse.clear();
            basculer(true);
            activerMenu(true);
            message("Bienvenue " + pseudonyme + " !");
            actualiserSalles();
        });
    }

    @Override
    public void surEtat(EtatJeu e) {
        Platform.runLater(() -> {
            if (demandeEnCours) {
                demandeEnCours = false;
                ouvrirJeu(e);
            }
        });
    }

    @Override
    public void surErreur(String code, String msg) {
        Platform.runLater(() -> {
            demandeEnCours = false;
            message(switch (code) {
                case "AUTH_FAILED" -> "Pseudo ou mot de passe incorrect.";
                case "USER_EXISTS" -> "Ce pseudo est déjà pris.";
                case "UNKNOWN_SESSION", "TIMEOUT" -> "Cette partie n'est plus disponible.";
                default -> msg != null ? msg : "Erreur " + code;
            });
            if (menuAffiche) activerMenu(true);
            else activerConnexion(true);
        });
    }

    @Override
    public void surDeconnexion(String raison) {
        Platform.runLater(() -> {
            connecte = false;
            message(raison);
            activerMenu(false);
            if (!menuAffiche) {
                // Pas encore authentifié : on peut corriger l'adresse et réessayer
                champHote.setDisable(false);
                champPort.setDisable(false);
                caseTls.setDisable(false);
                activerConnexion(true);
            } else {
                activerConnexion(false);
            }
        });
    }

    @Override
    public void surReconnexion(String texte) {
        Platform.runLater(() -> {
            message(texte);
            activerMenu(false);
        });
    }

    @Override
    public void surReconnecte() {
        Platform.runLater(() -> {
            demandeEnCours = false;   // une demande de partie perdue pendant la coupure est abandonnée
            activerMenu(true);
            message("Connexion rétablie.");
        });
    }

    // ===== Changement de scène =====

    private void ouvrirJeu(EtatJeu etatInitial) {
        try {
            URL url = getClass().getResource("/fxml/jeu_pendu.fxml");
            if (url == null) {
                message("Fichier du jeu introuvable.");
                activerMenu(true);
                return;
            }
            FXMLLoader loader = new FXMLLoader(url);
            JeuController jeu = new JeuController();
            loader.setController(jeu);               // jeu_pendu.fxml n'a pas de fx:controller
            Parent racine = loader.load();
            vueMenu.getScene().setRoot(racine);
            jeu.demarrer(reseau, etatInitial);       // devient l'écouteur et affiche l'état reçu
        } catch (IOException e) {
            e.printStackTrace();
            message("Impossible d'ouvrir le jeu : " + e.getMessage());
            activerMenu(true);
        }
    }

    // ===== Utilitaires =====

    // Le message s'affiche dans le label de la vue visible
    private void message(String t) {
        labelMessage.setText(menuAffiche ? "" : t);
        labelMessage1.setText(menuAffiche ? t : "");
    }

    private void activerConnexion(boolean actif) {
        boutonCommencer.setDisable(!actif);
        boutonInscrire.setDisable(!actif);
    }

    private void activerMenu(boolean actif) {
        boutonJouer.setDisable(!actif);
        boutonJouerMulti.setDisable(!actif);
        boutonRejoindre.setDisable(!actif);
        codeSalle.setDisable(!actif);
        boutonReprendre.setDisable(!actif || !reseau.peutReprendre());   // seulement s'il y a une partie
    }
}
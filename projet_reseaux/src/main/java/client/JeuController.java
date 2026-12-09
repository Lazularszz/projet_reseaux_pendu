package client;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.util.Duration;

import java.io.IOException;
import java.net.URL;
import java.util.*;

public class JeuController implements EcouteurClient {

    private static final int NB_IMAGES_PENDU = 8;     // pendu0.png ... pendu7.png

    // ===== Éléments du FXML (noms = fx:id) =====
    @FXML private BorderPane rootPane;
    @FXML private Label commentaire;
    @FXML private Label labelMot;
    @FXML private Label affichageErreurs;
    @FXML private ImageView imagePendu;
    @FXML private ListView<String> listeChat;
    @FXML private TextField champChat;
    @FXML private HBox boiteSaisieChat;
    private TextField champMot;
    private Button boutonMot;

    private ClientReseau reseau;
    private final Map<Character, Button> boutons = new HashMap<>();
    private final Set<Character> lettresJouees = new HashSet<>();
    private Button derniereLettre;
    private boolean enJeu;
    private boolean partieTerminee;
    private EtatJeu dernierEtat;

    // Chronomètre affiché (décompte local, resynchronisé à chaque STATE)
    private Timeline chrono;
    private long echeanceMs;
    private String texteErreurs = "";

    // Gestionnaire clavier, retiré quand on quitte l'écran
    private EventHandler<KeyEvent> clavier;

    // Appelée automatiquement par le FXMLLoader
    @FXML
    private void initialize() {
        // Les 26 boutons de lettres (texte d'une seule lettre)
        for (Node n : rootPane.lookupAll(".button")) {
            if (n instanceof Button b && b.getText() != null && b.getText().length() == 1) {
                boutons.put(Character.toUpperCase(b.getText().charAt(0)), b);
            }
        }
        activer(false);

        // Menu déroulant
        MenuButton actions = new MenuButton("☰ Partie");
        MenuItem miSauver = new MenuItem("Sauvegarder");
        MenuItem miAbandon = new MenuItem("Abandonner");
        MenuItem miMenu = new MenuItem("Retour au menu");
        miSauver.setOnAction(e -> reseau.sauvegarder());
        miAbandon.setOnAction(e -> reseau.abandonner());
        miMenu.setOnAction(e -> retourMenu());

        // Démonstration de la reconnexion (à retirer si on ne veut pas les montrer)
        MenuItem miCoupure = new MenuItem("Test : couper la connexion");
        MenuItem miPerte = new MenuItem("Test : perdre la réponse du prochain coup");
        miCoupure.setOnAction(e -> reseau.simulerCoupure());
        miPerte.setOnAction(e -> reseau.armerPerteDeReponse());
        actions.getItems().addAll(miSauver, miAbandon, new SeparatorMenuItem(), miMenu,
                new SeparatorMenuItem(), miCoupure, miPerte);

        champMot = new TextField();
        champMot.setPromptText("Proposer le mot entier…");
        champMot.setPrefWidth(220);
        champMot.setOnAction(e -> proposerMot());
        boutonMot = new Button("Proposer");
        boutonMot.setOnAction(e -> proposerMot());
        champMot.setDisable(true);
        boutonMot.setDisable(true);

        HBox haut = new HBox(8);
        haut.setPadding(new Insets(8));
        haut.setAlignment(Pos.CENTER_LEFT);
        haut.getChildren().addAll(actions, champMot, boutonMot);
        rootPane.setTop(haut);

        // Clavier : taper une lettre équivaut à cliquer sur le bouton
        clavier = e -> {
            if (champChat.isFocused() || champMot.isFocused()) return;   // on écrit un texte, pas une lettre
            String c = e.getCharacter();
            if (c.length() == 1 && Character.isLetter(c.charAt(0))) jouer(c.charAt(0));
        };
        rootPane.sceneProperty().addListener((obs, ancienne, scene) -> {
            if (scene != null) scene.addEventHandler(KeyEvent.KEY_TYPED, clavier);
        });

        chrono = new Timeline(new KeyFrame(Duration.seconds(1), e -> majChrono()));
        chrono.setCycleCount(Timeline.INDEFINITE);

        labelMot.setText("");
        affichageErreurs.setText("");
        commentaire.setText("");
    }

    // Appelée par AccueilController : le serveur a déjà répondu, on affiche son état
    public void demarrer(ClientReseau reseau, EtatJeu initial) {
        this.reseau = reseau;
        for (ClientReseau.MessageChat c : reseau.setEcouteurAvecChat(this)) {
            ajouterChat(c.de(), c.texte());   // historique reçu avant l'ouverture de l'écran
        }
        afficher(initial);
    }

    // ===== Actions de l'utilisateur =====

    // Handler déclaré dans le FXML (onAction="#ChoisirLettre")
    @FXML
    private void ChoisirLettre(ActionEvent event) {
        Button b = (Button) event.getSource();
        jouer(b.getText().charAt(0));
    }

    private void jouer(char lettre) {
        Button b = boutons.get(Character.toUpperCase(lettre));
        if (!enJeu || b == null || b.isDisabled()) return;
        b.setDisable(true);
        derniereLettre = b;
        lettresJouees.add(Character.toUpperCase(lettre));
        reseau.proposerLettre(lettre);
    }

    private void proposerMot() {
        String mot = champMot.getText().trim();
        if (mot.isEmpty() || !enJeu) return;
        reseau.proposerMot(mot);
        champMot.clear();
    }

    @FXML
    private void envoyerChat() {
        String texte = champChat.getText().trim();
        if (texte.isEmpty() || partieTerminee) return;
        reseau.envoyerChat(texte);
        ajouterChat("Moi", texte);    // le serveur ne renvoie pas le message à son auteur
        champChat.clear();
    }

    @Override
    public void surChat(String auteur, String texte, boolean historique) {
        Platform.runLater(() -> ajouterChat(auteur, texte));
    }

    private void ajouterChat(String auteur, String texte) {
        listeChat.getItems().add(auteur + " : " + texte);
        listeChat.scrollTo(listeChat.getItems().size() - 1);
    }

    // Retour au menu : une partie en cours est sauvegardée, elle reste reprenable
    private void retourMenu() {
        try {
            URL url = getClass().getResource("/fxml/accueil_pendu.fxml");
            if (url == null) {
                commentaire.setText("Fichier du menu introuvable.");
                return;
            }
            enJeu = false;
            chrono.stop();
            Scene scene = rootPane.getScene();
            if (scene != null && clavier != null) scene.removeEventHandler(KeyEvent.KEY_TYPED, clavier);
            if (!partieTerminee) reseau.sauvegarder();

            FXMLLoader loader = new FXMLLoader(url);
            Parent racine = loader.load();
            AccueilController accueil = loader.getController();
            scene.setRoot(racine);
            accueil.afficherMenu(reseau);
        } catch (IOException e) {
            e.printStackTrace();
            commentaire.setText("Impossible d'ouvrir le menu : " + e.getMessage());
        }
    }

    // ===== Réponses du serveur (thread réseau -> thread JavaFX) =====

    @Override
    public void surWelcome(String pseudonyme, List<String> reprenables) { }

    @Override
    public void surEtat(EtatJeu e) {
        Platform.runLater(() -> afficher(e));
    }

    @Override
    public void surErreur(String code, String message) {
        Platform.runLater(() -> {
            commentaire.setText("Erreur " + code + " : " + message);
            if (derniereLettre != null && enJeu) {    // le coup a été refusé : on réactive la lettre
                derniereLettre.setDisable(false);
                lettresJouees.remove(Character.toUpperCase(derniereLettre.getText().charAt(0)));
                derniereLettre = null;
            }
        });
    }

    @Override
    public void surDeconnexion(String raison) {
        Platform.runLater(() -> {
            enJeu = false;
            chrono.stop();
            activer(false);
            commentaire.setText(raison + ". Relancez l'application et reconnectez-vous pour reprendre.");
        });
    }

    @Override
    public void surReconnexion(String texte) {
        Platform.runLater(() -> {
            if (dernierEtat != null && !dernierEtat.etat().equals("EN_COURS")
                    && !dernierEtat.etat().equals("EN_ATTENTE")) {
                return;   // partie finie ou sauvegardée : rien à reprendre
            }
            enJeu = false;
            chrono.stop();
            activer(false);
            champMot.setDisable(true);
            boutonMot.setDisable(true);
            listeChat.getItems().clear();   // l'historique du chat est renvoyé à la reprise
            commentaire.setText(texte);
        });
    }

    // ===== Affichage =====

    private void afficher(EtatJeu e) {
        dernierEtat = e;
        int max = e.erreurs() + e.restantes();
        texteErreurs = "Erreurs : " + e.erreurs() + " / " + max;
        afficherPendu(e.erreurs(), max);
        lettresJouees.clear();
        for (char c : e.lettres().toCharArray()) {
            lettresJouees.add(Character.toUpperCase(c));
        }
        labelMot.setText(espacer(e.mot()));
        derniereLettre = null;

        boolean multi = !e.joueurs().isEmpty();
        listeChat.setVisible(multi);
        listeChat.setManaged(multi);
        boiteSaisieChat.setVisible(multi);
        boiteSaisieChat.setManaged(multi);
        boolean monTour = e.votreTour() == null || e.votreTour();   // solo : toujours mon tour
        enJeu = false;
        partieTerminee = false;

        switch (e.etat()) {
            case "EN_COURS" -> {
                enJeu = monTour;
                if (!monTour) {
                    commentaire.setText("Tour de l'adversaire…");
                } else if (multi && e.resultat() == null) {
                    commentaire.setText("À vous de jouer !");
                } else {
                    commentaire.setText(texteDuCoup(e.resultat()));
                }
            }
            case "EN_ATTENTE" -> commentaire.setText(e.code() != null
                    ? "Donnez ce code à votre adversaire : " + e.code()
                    : "En attente d'autres joueurs…");
            case "SAUVEGARDEE" -> commentaire.setText(
                    "Partie sauvegardée. Vous pourrez la reprendre plus tard.");
            case "GAGNEE", "PERDUE" -> {
                partieTerminee = true;
                String mot = e.motComplet() != null ? e.motComplet() : e.mot();
                labelMot.setText(espacer(mot));
                if (e.vainqueur() != null) {
                    commentaire.setText(e.vousGagnez()
                            ? "Vous avez gagné ! Le mot était « " + mot + " »."
                            : e.vainqueur() + " a gagné. Le mot était « " + mot + " ».");
                } else if (e.etat().equals("GAGNEE")) {
                    commentaire.setText("Gagné ! Bravo !");
                } else {
                    commentaire.setText("Perdu… le mot était « " + mot + " ».");
                }
            }
            default -> commentaire.setText("État inconnu : " + e.etat());
        }
        boiteSaisieChat.setDisable(partieTerminee);   // le serveur refuse le chat après la fin
        champMot.setDisable(!enJeu);     // seulement quand c'est mon tour
        boutonMot.setDisable(!enJeu);
        activer(enJeu);

        // Chronomètre : seulement pendant une partie en cours
        if (e.etat().equals("EN_COURS") && e.tempsRestant() >= 0) {
            echeanceMs = System.currentTimeMillis() + e.tempsRestant() * 1000L;
            chrono.playFromStart();
            majChrono();
        } else {
            chrono.stop();
            affichageErreurs.setText(texteErreurs);
        }
    }

    private void majChrono() {
        long s = Math.max(0, (echeanceMs - System.currentTimeMillis() + 999) / 1000);
        affichageErreurs.setText(texteErreurs + "\n Temps : " + s + " s");
    }

    private String texteDuCoup(String resultat) {
        if (resultat == null) return "À vous de jouer !";
        return switch (resultat) {
            case "CORRECTE" -> "Bien joué !";
            case "INCORRECTE" -> "Raté…";
            case "DEJA_PROPOSEE" -> "Lettre déjà proposée.";
            default -> "À vous de jouer !";
        };
    }

    // "_e__e" -> "_ e _ _ e" (plus lisible)
    private String espacer(String mot) {
        return String.join(" ", mot.split(""));
    }

    // Active les boutons de lettres, sauf celles déjà jouées
    private void activer(boolean actif) {
        for (Map.Entry<Character, Button> entree : boutons.entrySet()) {
            entree.getValue().setDisable(!actif || lettresJouees.contains(entree.getKey()));
        }
    }

    private void afficherPendu(int erreurs, int max) {
        int index = (max <= 0) ? 0 : Math.min(NB_IMAGES_PENDU - 1, erreurs * (NB_IMAGES_PENDU - 1) / max);
        URL url = getClass().getResource("/images/pendu_" + index + ".png");
        imagePendu.setImage(url == null ? null : new Image(url.toExternalForm()));
    }
}
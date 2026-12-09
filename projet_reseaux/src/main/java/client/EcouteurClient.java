package client;

import java.util.List;

// Appelé depuis le thread de lecture réseau : l'interface doit repasser par Platform.runLater.
public interface EcouteurClient {
    void surWelcome(String pseudonyme, List<String> reprenables);
    void surEtat(EtatJeu etat);
    void surErreur(String code, String message);
    void surDeconnexion(String raison);
    default void surChat(String auteur, String texte, boolean historique) { }
    default void surSalles(List<SalleOuverte> salles) { }
}
package client;

import java.util.List;

// Ce que l'interface affiche, extrait d'un message STATE
public record EtatJeu(String etat, String mot, int erreurs, int restantes,
                      String lettres, String resultat, String motComplet,
                      String code,             // en EN_ATTENTE d'une partie multi
                      List<String> joueurs,    // vide en solo
                      Boolean votreTour,       // null en solo
                      String vainqueur,        // null tant qu'il n'y en a pas
                      boolean vousGagnez,
                      int tempsRestant) { }    // -1 s'il n'y a pas de chronomètre
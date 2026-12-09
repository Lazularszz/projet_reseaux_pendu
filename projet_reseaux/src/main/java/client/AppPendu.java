package client;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;
import java.util.List;

public class AppPendu extends Application {
    private static final String HOTE_PAR_DEFAUT = "localhost";
    private static final int PORT_PAR_DEFAUT = 5000;

    @Override
    public void start(Stage stage) throws IOException {
        ClientReseau reseau = new ClientReseau();

        FXMLLoader loader = new FXMLLoader(AppPendu.class.getResource("/fxml/accueil_pendu.fxml"));
        Scene scene = new Scene(loader.load());          // le loader crée AccueilController lui-même
        AccueilController accueil = loader.getController();

        stage.setTitle("Jeu du pendu");
        stage.setScene(scene);
        stage.setOnCloseRequest(e -> reseau.close());
        stage.show();

        // Arguments facultatifs : hôte port
        List<String> args = getParameters().getRaw();
        String hote = args.size() > 0 ? args.get(0) : HOTE_PAR_DEFAUT;
        int port = args.size() > 1 ? Integer.parseInt(args.get(1)) : PORT_PAR_DEFAUT;

        // Troisième argument facultatif : "tls" active le chiffrement (truststore : voir protocole.Tls)
        if (args.size() > 2 && args.get(2).equalsIgnoreCase("tls")) {
            System.setProperty("pendu.tls", "true");
        }
        accueil.demarrer(reseau, hote, port);
    }
}
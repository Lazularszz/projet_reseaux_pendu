package client;

public record SalleOuverte(String code, String hote, int joueurs, int capacite) {
    @Override
    public String toString() {
        return hote + "  (" + joueurs + "/" + capacite + ")  —  " + code;
    }
}
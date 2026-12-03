    package metier;

    import java.util.Locale;
    import java.util.UUID;

    public class Joueur {
        private final String pseudonyme;

        public Joueur(String pseudonyme) {
            this.pseudonyme = pseudonyme;
        }

        public String getPseudonyme() {
            return pseudonyme;
        }

        private String cle() {
            return pseudonyme.toLowerCase(Locale.ROOT);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Joueur j && cle().equals(j.cle());
        }

        @Override
        public int hashCode() {
            return cle().hashCode();
        }
    }

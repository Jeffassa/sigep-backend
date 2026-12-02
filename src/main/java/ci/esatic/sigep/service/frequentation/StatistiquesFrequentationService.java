package ci.esatic.sigep.service.frequentation;

import ci.esatic.sigep.config.DataInitializer;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Les chiffres de fréquentation du tableau de bord de la plateforme.
 *
 * <p>Trois requêtes en tout, quelle que soit la période : la série jour par jour (période
 * affichée et période précédente, pour l'évolution), les répartitions (provenance, pages,
 * appareils, campagnes) réunies en une seule requête, et les inscriptions par jour. Chaque
 * aller-retour vers la base coûte environ 60 ms en production.
 */
@Service
@RequiredArgsConstructor
public class StatistiquesFrequentationService {

    /** Au-delà, les provenances et les pages les moins fréquentes sont réunies dans « Autres ». */
    static final int RANGS_MAX = 8;

    private static final DateTimeFormatter ETIQUETTE = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH);
    private static final DateTimeFormatter DATE_LONGUE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH);

    /** Le nom lisible de chaque page comptée. */
    private static final Map<String, String> NOMS_DE_PAGES = Map.ofEntries(
            Map.entry("/", "Accueil"),
            Map.entry("/inscription", "Inscription"),
            Map.entry("/inscription/payer", "Paiement de l'inscription"),
            Map.entry("/inscription/paiement", "Suivi du paiement"),
            Map.entry("/cgu", "Conditions générales"),
            Map.entry("/confidentialite", "Confidentialité"),
            Map.entry("/mentions-legales", "Mentions légales"),
            Map.entry("/emargement-qr-code", "Guide : émargement par QR code"),
            Map.entry("/suivi-heures-vacataires", "Guide : heures des vacataires"),
            Map.entry("/etat-heures-paie-enseignants", "Guide : état des heures pour la paie"),
            Map.entry("/logiciel-emargement-cote-d-ivoire", "Guide : logiciel en Côte d'Ivoire"));

    private static final String SERIE = "SELECT jour,"
            + " SUM(CASE WHEN nature = 'PAGE' THEN 1 ELSE 0 END) AS pages,"
            + " SUM(CASE WHEN nature = 'PAGE' AND entree THEN 1 ELSE 0 END) AS visites,"
            + " COUNT(DISTINCT CASE WHEN nature = 'PAGE' THEN visiteur END) AS visiteurs,"
            + " SUM(CASE WHEN nature = 'APK' THEN 1 ELSE 0 END) AS apk"
            + " FROM frequentation WHERE jour >= ? AND jour <= ? GROUP BY jour";

    private static final String REPARTITIONS =
            "SELECT 'source' AS axe, source AS cle, COUNT(*) AS n FROM frequentation"
            + " WHERE nature = 'PAGE' AND entree AND jour >= ? AND jour <= ? GROUP BY source"
            + " UNION ALL SELECT 'page', chemin, COUNT(*) FROM frequentation"
            + " WHERE nature = 'PAGE' AND jour >= ? AND jour <= ? GROUP BY chemin"
            + " UNION ALL SELECT 'appareil', appareil, COUNT(DISTINCT visiteur) FROM frequentation"
            + " WHERE nature = 'PAGE' AND jour >= ? AND jour <= ? GROUP BY appareil"
            + " UNION ALL SELECT 'campagne', campagne, COUNT(*) FROM frequentation"
            + " WHERE nature = 'PAGE' AND entree AND campagne IS NOT NULL AND jour >= ? AND jour <= ? GROUP BY campagne"
            + " UNION ALL SELECT 'debut', CAST(MIN(jour) AS VARCHAR(10)), 0 FROM frequentation";

    private static final String INSCRIPTIONS = "SELECT CAST(date_creation AS DATE) AS jour, COUNT(*) AS n"
            + " FROM etablissements WHERE date_creation >= ? AND slug <> ?"
            + " GROUP BY CAST(date_creation AS DATE)";

    private final JdbcTemplate jdbc;

    public record Totaux(long visiteurs, long visites, long pages, long inscriptions, long telechargements) {
    }

    public record Part(String nom, long valeur, long pourcentage) {
    }

    /**
     * Ce que montre le bloc « Fréquentation du site ».
     *
     * @param mesureDepuis      premier jour mesuré, en toutes lettres ; {@code null} tant que rien n'a été compté
     * @param precedenteMesuree la période précédente était entièrement mesurée : l'évolution a un sens
     */
    public record Rapport(int jours, String du, String au, String mesureDepuis, boolean precedenteMesuree,
                          List<String> dates, List<String> etiquettes,
                          List<Long> visiteurs, List<Long> visites, List<Long> pages,
                          List<Long> inscriptions, List<Long> telechargements,
                          Totaux periode, Totaux precedente,
                          List<Part> sources, List<Part> pagesVues, List<Part> appareils, List<Part> campagnes) {
    }

    private record Jour(long pages, long visites, long visiteurs, long apk) {
    }

    public Rapport rapport(int jours, LocalDate aujourdHui) {
        LocalDate debut = aujourdHui.minusDays(jours - 1L);
        LocalDate debutPrecedent = debut.minusDays(jours);

        Map<LocalDate, Jour> parJour = new HashMap<>();
        jdbc.query(SERIE, rs -> {
            parJour.put(rs.getDate("jour").toLocalDate(), new Jour(rs.getLong("pages"), rs.getLong("visites"),
                    rs.getLong("visiteurs"), rs.getLong("apk")));
        }, Date.valueOf(debutPrecedent), Date.valueOf(aujourdHui));

        Map<LocalDate, Long> inscritsParJour = new HashMap<>();
        jdbc.query(INSCRIPTIONS, rs -> {
            inscritsParJour.put(rs.getDate("jour").toLocalDate(), rs.getLong("n"));
        }, java.sql.Timestamp.valueOf(debutPrecedent.atStartOfDay()), DataInitializer.SLUG_PLATEFORME);

        Map<String, Map<String, Long>> axes = new HashMap<>();
        String[] premierJour = {null};
        Object[] bornes = {Date.valueOf(debut), Date.valueOf(aujourdHui)};
        jdbc.query(REPARTITIONS, rs -> {
            String axe = rs.getString("axe");
            String cle = rs.getString("cle");
            if ("debut".equals(axe)) {
                premierJour[0] = cle;
                return;
            }
            if (cle != null) axes.computeIfAbsent(axe, a -> new HashMap<>()).merge(cle, rs.getLong("n"), Long::sum);
        }, bornes[0], bornes[1], bornes[0], bornes[1], bornes[0], bornes[1], bornes[0], bornes[1]);

        List<String> dates = new ArrayList<>();
        List<String> etiquettes = new ArrayList<>();
        List<Long> visiteurs = new ArrayList<>(), visites = new ArrayList<>(), pages = new ArrayList<>(),
                inscriptions = new ArrayList<>(), telechargements = new ArrayList<>();
        for (LocalDate j = debut; !j.isAfter(aujourdHui); j = j.plusDays(1)) {
            Jour d = parJour.getOrDefault(j, new Jour(0, 0, 0, 0));
            dates.add(j.toString());
            etiquettes.add(j.format(ETIQUETTE).replace(".", ""));
            visiteurs.add(d.visiteurs());
            visites.add(d.visites());
            pages.add(d.pages());
            inscriptions.add(inscritsParJour.getOrDefault(j, 0L));
            telechargements.add(d.apk());
        }

        Totaux periode = totaux(parJour, inscritsParJour, debut, aujourdHui);
        Totaux precedente = totaux(parJour, inscritsParJour, debutPrecedent, debut.minusDays(1));

        String mesureDepuis = null;
        boolean precedenteMesuree = false;
        if (premierJour[0] != null) {
            LocalDate premier = LocalDate.parse(premierJour[0].trim());
            mesureDepuis = premier.format(DATE_LONGUE);
            precedenteMesuree = !premier.isAfter(debutPrecedent);
        }

        Map<String, Long> pagesBrutes = new HashMap<>();
        axes.getOrDefault("page", Map.of()).forEach((chemin, n) ->
                pagesBrutes.merge(NOMS_DE_PAGES.getOrDefault(chemin, chemin), n, Long::sum));

        return new Rapport(jours, debut.format(DATE_LONGUE), aujourdHui.format(DATE_LONGUE), mesureDepuis,
                precedenteMesuree, dates, etiquettes, visiteurs, visites, pages, inscriptions, telechargements,
                periode, precedente,
                classer(axes.getOrDefault("source", Map.of())),
                classer(pagesBrutes),
                appareils(axes.getOrDefault("appareil", Map.of())),
                classer(axes.getOrDefault("campagne", Map.of())));
    }

    private static Totaux totaux(Map<LocalDate, Jour> parJour, Map<LocalDate, Long> inscrits, LocalDate du, LocalDate au) {
        long visiteurs = 0, visites = 0, pages = 0, apk = 0, inscriptions = 0;
        for (LocalDate j = du; !j.isAfter(au); j = j.plusDays(1)) {
            Jour d = parJour.get(j);
            if (d != null) {
                visiteurs += d.visiteurs();
                visites += d.visites();
                pages += d.pages();
                apk += d.apk();
            }
            inscriptions += inscrits.getOrDefault(j, 0L);
        }
        return new Totaux(visiteurs, visites, pages, inscriptions, apk);
    }

    /** Du plus grand au plus petit ; au-delà de {@link #RANGS_MAX}, le reste est réuni dans « Autres ». */
    static List<Part> classer(Map<String, Long> valeurs) {
        long total = valeurs.values().stream().mapToLong(Long::longValue).sum();
        List<Map.Entry<String, Long>> rangs = new ArrayList<>(valeurs.entrySet());
        rangs.sort(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())
                .thenComparing(Map.Entry.comparingByKey()));
        List<Part> parts = new ArrayList<>();
        long autres = 0;
        for (int i = 0; i < rangs.size(); i++) {
            Map.Entry<String, Long> e = rangs.get(i);
            if (i < RANGS_MAX - 1 || rangs.size() <= RANGS_MAX) parts.add(part(e.getKey(), e.getValue(), total));
            else autres += e.getValue();
        }
        if (autres > 0) parts.add(part("Autres", autres, total));
        return parts;
    }

    /** Les appareils gardent leur ordre, d'une période à l'autre : on compare d'un coup d'œil. */
    private static List<Part> appareils(Map<String, Long> valeurs) {
        long total = valeurs.values().stream().mapToLong(Long::longValue).sum();
        List<Part> parts = new ArrayList<>();
        for (String nom : List.of(Provenance.MOBILE, Provenance.ORDINATEUR, Provenance.TABLETTE)) {
            parts.add(part(nom, valeurs.getOrDefault(nom, 0L), total));
        }
        return parts;
    }

    private static Part part(String nom, long valeur, long total) {
        return new Part(nom, valeur, total == 0 ? 0 : Math.round(valeur * 100.0 / total));
    }
}

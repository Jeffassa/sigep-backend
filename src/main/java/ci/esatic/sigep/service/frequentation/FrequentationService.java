package ci.esatic.sigep.service.frequentation;

import ci.esatic.sigep.controller.web.PagesThematiquesController;
import ci.esatic.sigep.security.ClientIpResolver;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Fréquentation du site public : SIGEP la mesure lui-même, sans cookie et sans service tiers.
 *
 * <p>Le navigateur signale chaque page vue (script {@code frequentation.js}) ; le serveur compte
 * aussi les téléchargements de l'application Android. Rien de ce qui désigne une personne n'est
 * écrit : le visiteur est une empreinte de son adresse et de son navigateur, faite avec une clé
 * du jour que la purge de la nuit efface. Une fois la clé disparue, l'empreinte ne se rapproche
 * plus de personne ; elle permet seulement de compter les visiteurs distincts d'une journée.
 *
 * <p>Les pages vues attendent en mémoire et partent en base par lots, toutes les vingt secondes :
 * chaque aller-retour vers la base coûte cher en production, et le signal du navigateur n'attend
 * aucune réponse. L'adresse ne reste en mémoire que jusqu'au lot suivant. Rien ici ne doit faire
 * échouer une requête : un comptage raté est perdu, sans plus.
 */
@Service
@Slf4j
@Lazy(false)   // eager : l'écriture par lots et la purge @Scheduled doivent tourner malgré lazy-init
public class FrequentationService {

    public static final String NATURE_PAGE = "PAGE";
    public static final String NATURE_APK = "APK";

    /** Les pages comptées. Une adresse hors de cette liste est ignorée : un appel forgé n'écrit rien. */
    static final Set<String> PAGES;

    static {
        Set<String> pages = new LinkedHashSet<>(List.of("/", "/inscription", "/inscription/payer",
                "/inscription/paiement", "/cgu", "/confidentialite", "/mentions-legales"));
        pages.addAll(List.of(PagesThematiquesController.CHEMINS));
        PAGES = Set.copyOf(pages);
    }

    /** Durée de conservation : treize mois, puis les lignes sont effacées. */
    static final int CONSERVATION_JOURS = 396;

    /** Signaux acceptés par adresse et par heure : large pour le Wi-Fi d'une école, étroit pour un robot. */
    static final int PLAFOND_PAR_HEURE = 300;

    /** Au-delà, les signaux sont ignorés jusqu'au prochain lot : la mémoire reste bornée. */
    static final int FILE_MAX = 20_000;

    /** Taille maximale d'un signal du navigateur, en octets. */
    public static final int TAILLE_MAX = 2048;

    /** Robots, outils et navigateurs pilotés : ils ne sont pas des visiteurs. */
    private static final Pattern ROBOT = Pattern.compile(
            "bot|crawl|spider|slurp|headless|lighthouse|pagespeed|preview|phantom|puppeteer|playwright"
                    + "|selenium|python|curl|wget|java/|go-http|axios|node-fetch|httpclient|okhttp"
                    + "|facebookexternalhit|embedly|monitor|uptime|scan",
            Pattern.CASE_INSENSITIVE);

    private static final String INSERTION = "INSERT INTO frequentation"
            + " (horodatage, jour, nature, chemin, source, campagne, appareil, visiteur, entree)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private static final SecureRandom HASARD = new SecureRandom();

    /** Un signal en attente du prochain lot. {@code signature} (adresse et navigateur) ne quitte pas la mémoire. */
    record Signal(LocalDateTime horodatage, String nature, String chemin, String source, String campagne,
                  String appareil, String signature, boolean entree) {
    }

    private final JdbcTemplate jdbc;
    private final ClientIpResolver ipResolver;
    private final ObjectMapper json;

    private final ConcurrentLinkedQueue<Signal> file = new ConcurrentLinkedQueue<>();
    private final AtomicInteger enAttente = new AtomicInteger();
    private final Map<LocalDate, byte[]> cles = new ConcurrentHashMap<>();
    private final Cache<String, AtomicInteger> parAdresse = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofHours(1)).maximumSize(100_000).build();

    public FrequentationService(JdbcTemplate jdbc, ClientIpResolver ipResolver, ObjectMapper json) {
        this.jdbc = jdbc;
        this.ipResolver = ipResolver;
        this.json = json;
    }

    /**
     * Une page vue, signalée par le navigateur.
     *
     * @param corps le signal : {@code {"p": chemin, "r": origine de la page précédente,
     *              "s": utm_source, "c": utm_campaign, "e": première page de la visite}}
     */
    public void pageVue(HttpServletRequest requete, String corps) {
        try {
            if (corps == null || corps.isBlank() || corps.length() > TAILLE_MAX) return;
            String userAgent = requete.getHeader("User-Agent");
            if (estRobot(userAgent)) return;

            JsonNode n = json.readTree(corps);
            String chemin = chemin(n.path("p").asString(""));
            if (chemin == null) return;

            String ip = ipResolver.resolve(requete);
            if (depassePlafond(ip)) return;

            String referent = n.path("r").asString("");
            String hote = requete.getServerName();
            boolean interne = Provenance.estInterne(referent, hote);
            boolean entree = n.path("e").asBoolean(true) && !interne;
            String source = interne ? Provenance.INTERNE
                    : Provenance.source(n.path("s").asString(""), referent, hote);
            ajouter(new Signal(LocalDateTime.now(), NATURE_PAGE, chemin, source,
                    Provenance.campagne(n.path("c").asString("")), Provenance.appareil(userAgent),
                    signature(ip, userAgent), entree));
        } catch (Exception e) {
            log.debug("Frequentation : signal ignore ({})", e.getMessage());
        }
    }

    /** Un téléchargement de l'application Android, compté par le serveur. */
    public void telechargement(HttpServletRequest requete, String chemin) {
        try {
            String userAgent = requete.getHeader("User-Agent");
            if (estRobot(userAgent)) return;
            String ip = ipResolver.resolve(requete);
            String hote = requete.getServerName();
            String referent = requete.getHeader("Referer");
            String source = Provenance.estInterne(referent, hote) ? Provenance.INTERNE
                    : Provenance.source(null, referent, hote);
            ajouter(new Signal(LocalDateTime.now(), NATURE_APK, chemin, source, null,
                    Provenance.appareil(userAgent), signature(ip, userAgent), false));
        } catch (Exception e) {
            log.debug("Frequentation : telechargement non compte ({})", e.getMessage());
        }
    }

    /**
     * Écrit les signaux en attente, en un seul lot. Exclusif : un appel qui en croise un autre
     * attend qu'il ait fini, si bien qu'au retour tout ce qui était en attente est en base.
     */
    @Scheduled(fixedDelayString = "${app.frequentation.ecriture-ms:20000}",
            initialDelayString = "${app.frequentation.ecriture-ms:20000}")
    public synchronized void ecrire() {
        List<Signal> lot = new ArrayList<>();
        Signal s;
        while (lot.size() < 5_000 && (s = file.poll()) != null) lot.add(s);
        if (lot.isEmpty()) return;
        enAttente.addAndGet(-lot.size());
        try {
            Map<LocalDate, byte[]> clesDuLot = new HashMap<>();
            List<Object[]> lignes = new ArrayList<>(lot.size());
            for (Signal x : lot) {
                LocalDate jour = x.horodatage().toLocalDate();
                byte[] cle = clesDuLot.computeIfAbsent(jour, this::cleDuJour);
                lignes.add(new Object[] {x.horodatage(), jour, x.nature(), x.chemin(), x.source(),
                        x.campagne(), x.appareil(), empreinte(cle, x.signature()), x.entree()});
            }
            jdbc.batchUpdate(INSERTION, lignes);
        } catch (Exception e) {
            log.warn("Frequentation : {} signal(aux) perdu(s) ({})", lot.size(), e.getMessage());
        }
    }

    /** À l'arrêt du serveur, le dernier lot part avant de fermer. */
    @PreDestroy
    void avantArret() {
        ecrire();
    }

    /**
     * Purge de la nuit : les lignes de plus de treize mois, et les clés des jours passés.
     * Verrou distribué : sur plusieurs instances, la purge ne tourne qu'une fois.
     */
    @Scheduled(cron = "${app.frequentation.purge-cron:0 50 3 * * *}")
    @SchedulerLock(name = "purgeFrequentation", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    public void purger() {
        try {
            LocalDate aujourdHui = LocalDate.now();
            int lignes = jdbc.update("DELETE FROM frequentation WHERE jour < ?",
                    aujourdHui.minusDays(CONSERVATION_JOURS));
            jdbc.update("DELETE FROM frequentation_cle WHERE jour < ?", aujourdHui);
            cles.keySet().removeIf(jour -> jour.isBefore(aujourdHui));
            if (lignes > 0) log.info("Frequentation : {} ligne(s) de plus de 13 mois effacee(s)", lignes);
        } catch (Exception e) {
            log.warn("Frequentation : purge impossible ({})", e.getMessage());
        }
    }

    /** Le chemin d'une page publique, sans paramètres ; {@code null} pour une adresse non comptée. */
    static String chemin(String brut) {
        if (brut == null) return null;
        String p = brut.trim();
        int coupe = p.indexOf('?');
        if (coupe >= 0) p = p.substring(0, coupe);
        coupe = p.indexOf('#');
        if (coupe >= 0) p = p.substring(0, coupe);
        if (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        // La référence d'un paiement n'a rien à faire dans des statistiques.
        if (p.startsWith("/inscription/paiement/")) p = "/inscription/paiement";
        return PAGES.contains(p) ? p : null;
    }

    static boolean estRobot(String userAgent) {
        return userAgent == null || userAgent.isBlank() || ROBOT.matcher(userAgent).find();
    }

    /** Nombre de signaux en attente d'écriture (pour les tests). */
    int enAttente() {
        return enAttente.get();
    }

    private void ajouter(Signal signal) {
        if (enAttente.incrementAndGet() > FILE_MAX) {
            enAttente.decrementAndGet();
            return;
        }
        file.add(signal);
    }

    private boolean depassePlafond(String ip) {
        return parAdresse.get(ip == null ? "?" : ip, k -> new AtomicInteger()).incrementAndGet() > PLAFOND_PAR_HEURE;
    }

    private static String signature(String ip, String userAgent) {
        return (ip == null ? "?" : ip) + '\n' + (userAgent == null ? "" : userAgent);
    }

    /** La clé d'un jour : lue en base, ou créée si c'est le premier signal de la journée. */
    private byte[] cleDuJour(LocalDate jour) {
        return cles.computeIfAbsent(jour, j -> {
            List<String> lues = jdbc.queryForList("SELECT cle FROM frequentation_cle WHERE jour = ?", String.class, j);
            if (!lues.isEmpty()) return HexFormat.of().parseHex(lues.get(0));
            byte[] neuve = new byte[32];
            HASARD.nextBytes(neuve);
            try {
                jdbc.update("INSERT INTO frequentation_cle (jour, cle) VALUES (?, ?)", j, HexFormat.of().formatHex(neuve));
                return neuve;
            } catch (DataIntegrityViolationException dejaCreee) {
                // Une autre instance l'a créée au même moment : on prend la sienne.
                return HexFormat.of().parseHex(jdbc.queryForObject(
                        "SELECT cle FROM frequentation_cle WHERE jour = ?", String.class, j));
            }
        });
    }

    private static String empreinte(byte[] cle, String signature) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(cle, "HmacSHA256"));
        byte[] h = mac.doFinal(signature.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(h, 0, 16);
    }
}

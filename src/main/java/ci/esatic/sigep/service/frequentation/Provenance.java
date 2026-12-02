package ci.esatic.sigep.service.frequentation;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Ce qu'on sait d'une visite sans rien garder de la personne : d'où elle vient, et sur quel
 * genre d'appareil.
 *
 * <p>De l'adresse de provenance, seul le nom du site est lu, jamais le reste : une page de
 * résultats ou un lien partagé peut porter ce que le visiteur a cherché. Un lien de campagne
 * ({@code ?utm_source=whatsapp}) l'emporte sur la provenance : beaucoup d'applications de
 * messagerie n'en transmettent aucune, et leurs visiteurs passeraient sinon pour des accès directs.
 */
public final class Provenance {

    /** Aucune provenance transmise : adresse tapée, favori, ou application qui ne dit rien. */
    public static final String DIRECT = "Accès direct";

    /** Page atteinte depuis une autre page du site : ce n'est pas une arrivée. */
    public static final String INTERNE = "Navigation interne";

    public static final String MOBILE = "Mobile";
    public static final String ORDINATEUR = "Ordinateur";
    public static final String TABLETTE = "Tablette";

    /** Sites connus, par nom de domaine (le domaine lui-même ou l'un de ses sous-domaines). */
    private static final Map<String, String> SITES = new LinkedHashMap<>();

    /** Applications Android, quand le navigateur transmet « android-app://paquet ». */
    private static final Map<String, String> APPLICATIONS = new LinkedHashMap<>();

    /** Valeurs usuelles de utm_source, ramenées au même nom que la provenance. */
    private static final Map<String, String> CAMPAGNES = new LinkedHashMap<>();

    static {
        // Assistants d'abord : gemini.google.com n'est pas une recherche Google.
        for (String d : List.of("chatgpt.com", "chat.openai.com", "perplexity.ai", "claude.ai",
                "gemini.google.com", "copilot.microsoft.com")) SITES.put(d, "Assistant IA");
        for (String d : List.of("mail.google.com", "outlook.live.com", "outlook.office.com",
                "outlook.office365.com", "mail.yahoo.com")) SITES.put(d, "E-mail");
        for (String d : List.of("facebook.com", "fb.com", "fb.me", "messenger.com")) SITES.put(d, "Facebook");
        for (String d : List.of("instagram.com")) SITES.put(d, "Instagram");
        for (String d : List.of("whatsapp.com", "whatsapp.net", "wa.me")) SITES.put(d, "WhatsApp");
        for (String d : List.of("linkedin.com", "lnkd.in")) SITES.put(d, "LinkedIn");
        for (String d : List.of("tiktok.com")) SITES.put(d, "TikTok");
        for (String d : List.of("youtube.com", "youtu.be")) SITES.put(d, "YouTube");
        for (String d : List.of("x.com", "twitter.com", "t.co")) SITES.put(d, "X (Twitter)");
        for (String d : List.of("t.me", "telegram.org", "telegram.me")) SITES.put(d, "Telegram");
        for (String d : List.of("bing.com")) SITES.put(d, "Bing");
        for (String d : List.of("duckduckgo.com")) SITES.put(d, "DuckDuckGo");
        for (String d : List.of("search.yahoo.com", "yahoo.com")) SITES.put(d, "Yahoo");
        for (String d : List.of("g2.com")) SITES.put(d, "G2");

        APPLICATIONS.put("com.whatsapp", "WhatsApp");
        APPLICATIONS.put("com.facebook", "Facebook");
        APPLICATIONS.put("com.instagram", "Instagram");
        APPLICATIONS.put("com.linkedin", "LinkedIn");
        APPLICATIONS.put("com.zhiliaoapp.musically", "TikTok");
        APPLICATIONS.put("com.ss.android.ugc", "TikTok");
        APPLICATIONS.put("com.google.android.gm", "E-mail");
        APPLICATIONS.put("com.microsoft.office.outlook", "E-mail");
        APPLICATIONS.put("com.google.android.googlequicksearchbox", "Google");
        APPLICATIONS.put("com.google.android.youtube", "YouTube");
        APPLICATIONS.put("com.twitter.android", "X (Twitter)");
        APPLICATIONS.put("org.telegram", "Telegram");

        for (String v : List.of("google", "adwords", "gads")) CAMPAGNES.put(v, "Google");
        for (String v : List.of("facebook", "fb", "meta", "messenger")) CAMPAGNES.put(v, "Facebook");
        for (String v : List.of("instagram", "ig")) CAMPAGNES.put(v, "Instagram");
        for (String v : List.of("whatsapp", "wa")) CAMPAGNES.put(v, "WhatsApp");
        for (String v : List.of("linkedin", "li")) CAMPAGNES.put(v, "LinkedIn");
        for (String v : List.of("tiktok", "tt")) CAMPAGNES.put(v, "TikTok");
        for (String v : List.of("youtube", "yt")) CAMPAGNES.put(v, "YouTube");
        for (String v : List.of("twitter", "x")) CAMPAGNES.put(v, "X (Twitter)");
        for (String v : List.of("telegram", "tg")) CAMPAGNES.put(v, "Telegram");
        for (String v : List.of("email", "e-mail", "mail", "courriel", "newsletter")) CAMPAGNES.put(v, "E-mail");
        for (String v : List.of("sms")) CAMPAGNES.put(v, "SMS");
        for (String v : List.of("qr", "qrcode", "qr-code", "qr_code")) CAMPAGNES.put(v, "QR code");
        for (String v : List.of("affiche", "flyer", "brochure", "prospectus")) CAMPAGNES.put(v, "Affiche");
        for (String v : List.of("g2")) CAMPAGNES.put(v, "G2");
    }

    /** Les moteurs de recherche Google, quel que soit le pays : google.com, google.ci, google.co.uk… */
    private static final Pattern GOOGLE = Pattern.compile("(^|\\.)google(\\.[a-z]{2,3}){1,2}$");

    /** Un nom de site plausible : lettres, chiffres, points et tirets. */
    private static final Pattern NOM_DE_SITE = Pattern.compile("[a-z0-9.-]{1,60}");

    /** Ce qu'on garde d'une valeur utm libre : lettres, chiffres, espaces, tirets et soulignés. */
    private static final Pattern HORS_ETIQUETTE = Pattern.compile("[^\\p{L}\\p{N} _-]");

    private Provenance() {
    }

    /**
     * Le nom de la provenance.
     *
     * @param utmSource paramètre utm_source du lien, ou vide
     * @param referent  origine de la page précédente ({@code https://l.facebook.com}), ou vide
     * @param hoteDuSite nom d'hôte de SIGEP, pour reconnaître la navigation interne
     */
    public static String source(String utmSource, String referent, String hoteDuSite) {
        String campagne = depuisUtm(utmSource);
        if (campagne != null) return campagne;
        return depuisReferent(referent, hoteDuSite);
    }

    /** Vrai si la page précédente est une page du site lui-même. */
    public static boolean estInterne(String referent, String hoteDuSite) {
        String hote = hote(referent);
        return hote != null && hoteDuSite != null && sansWww(hote).equals(sansWww(hoteDuSite.toLowerCase(Locale.ROOT)));
    }

    static String depuisUtm(String utmSource) {
        if (utmSource == null) return null;
        String v = utmSource.trim().toLowerCase(Locale.ROOT);
        if (v.isEmpty()) return null;
        String connu = CAMPAGNES.get(v);
        if (connu != null) return connu;
        String propre = HORS_ETIQUETTE.matcher(utmSource.trim()).replaceAll("").trim();
        if (propre.isEmpty()) return null;
        if (propre.length() > 40) propre = propre.substring(0, 40).trim();
        return Character.toUpperCase(propre.charAt(0)) + propre.substring(1);
    }

    static String depuisReferent(String referent, String hoteDuSite) {
        if (referent == null || referent.isBlank()) return DIRECT;
        String r = referent.trim().toLowerCase(Locale.ROOT);
        if (r.startsWith("android-app://")) {
            String paquet = r.substring("android-app://".length());
            int fin = paquet.indexOf('/');
            if (fin >= 0) paquet = paquet.substring(0, fin);
            for (Map.Entry<String, String> a : APPLICATIONS.entrySet()) {
                if (paquet.equals(a.getKey()) || paquet.startsWith(a.getKey() + ".")) return a.getValue();
            }
            return DIRECT;
        }
        String hote = hote(r);
        if (hote == null) return DIRECT;
        if (estInterne(r, hoteDuSite)) return INTERNE;
        for (Map.Entry<String, String> s : SITES.entrySet()) {
            if (hote.equals(s.getKey()) || hote.endsWith("." + s.getKey())) return s.getValue();
        }
        if (GOOGLE.matcher(hote).find()) return "Google";
        String nom = sansWww(hote);
        return NOM_DE_SITE.matcher(nom).matches() ? nom : DIRECT;
    }

    /** Le genre d'appareil, lu dans l'en-tête User-Agent. */
    public static String appareil(String userAgent) {
        if (userAgent == null) return ORDINATEUR;
        String u = userAgent.toLowerCase(Locale.ROOT);
        if (u.contains("ipad") || u.contains("tablet") || (u.contains("android") && !u.contains("mobile"))) {
            return TABLETTE;
        }
        if (u.contains("mobi") || u.contains("iphone") || u.contains("android")) return MOBILE;
        return ORDINATEUR;
    }

    /** La campagne d'un lien (utm_campaign), nettoyée ; {@code null} s'il n'y en a pas. */
    public static String campagne(String utmCampaign) {
        if (utmCampaign == null) return null;
        String propre = HORS_ETIQUETTE.matcher(utmCampaign.trim()).replaceAll("").trim();
        if (propre.isEmpty()) return null;
        return propre.length() > 60 ? propre.substring(0, 60).trim() : propre;
    }

    private static String hote(String adresse) {
        try {
            String h = URI.create(adresse.trim()).getHost();
            return h == null ? null : h.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String sansWww(String hote) {
        return hote.startsWith("www.") ? hote.substring(4) : hote;
    }
}

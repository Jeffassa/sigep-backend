package ci.esatic.sigep.config;

import ci.esatic.sigep.security.JwtAuthenticationFilter;
import ci.esatic.sigep.security.UserDetailsServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthFilter;
    private final UserDetailsServiceImpl userDetailsService;
    private final ci.esatic.sigep.security.RateLimitFilter rateLimitFilter;
    private final ci.esatic.sigep.service.MailService mailService;
    private final ci.esatic.sigep.service.JournalSecuriteService journalSecurite;
    private final ci.esatic.sigep.security.ClientIpResolver clientIpResolver;
    private final ci.esatic.sigep.security.CleApiAuthFilter cleApiAuthFilter;
    private final ci.esatic.sigep.security.AgentAuthFilter agentAuthFilter;
    private final ci.esatic.sigep.security.FreinConnexion freinConnexion;

    /** Voir {@link AdminOtpInterceptor} : interrupteur de secours du second facteur. */
    @org.springframework.beans.factory.annotation.Value("${app.security.admin-otp.enabled:true}")
    private boolean adminOtpActif;

    /** SECURITE : en production, exiger HTTPS (rejette/redirige le trafic non sécurisé).
     *  Désactivé par défaut pour ne pas casser le dev en HTTP local. */
    @org.springframework.beans.factory.annotation.Value("${app.security.require-https:false}")
    private boolean requireHttps;

    /** Chaîne 1 : Interface web admin — form login + sessions HTTP */
    @Bean
    @Order(1)
    public SecurityFilterChain adminWebFilterChain(HttpSecurity http) throws Exception {
        http
                // « /admin-otp » seul ne capte PAS « /admin-otp/renvoyer » : cette URL retombait
                // sur la chaîne API, qui est STATELESS et ignore donc le cookie de session. Le
                // bouton « Je n'ai rien reçu — renvoyer un code » recevait un 401 JSON, alors que
                // c'est l'un des trois filets qui empêchent un administrateur d'être enfermé
                // dehors. La règle .requestMatchers plus bas ne pouvait rien y faire : une chaîne
                // n'arbitre que les URL qu'elle capte.
                .securityMatcher("/admin/**", "/admin-login", "/admin-otp", "/admin-otp/**",
                        "/plateforme/**")
                // CSRF activé : Thymeleaf injecte automatiquement le token dans th:action
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/admin-login").permitAll()
                        // Second facteur : commun aux DEUX profils d'administration. Sans cette
                        // règle, /admin-otp retombe sur anyRequest().hasRole("ADMIN") et le super
                        // administrateur — qui ne porte que ROLE_SUPER_ADMIN — reçoit un 403 sur la
                        // page même qui doit le laisser entrer.
                        .requestMatchers("/admin-otp", "/admin-otp/**")
                                .hasAnyRole("ADMIN", "SUPER_ADMIN", "DIRECTION", "SCOLARITE", "COMPTABILITE")
                        // Espace plateforme (super admin) : strictement séparé de l'admin établissement
                        .requestMatchers("/plateforme/**").hasRole("SUPER_ADMIN")
                        .requestMatchers("/admin/logout", "/admin/mon-compte")
                                .hasAnyRole("ADMIN", "DIRECTION", "SCOLARITE", "COMPTABILITE")
                        // Tout ce qui n'est pas ouvert ci-dessous reste réservé à l'administrateur
                        // principal : une page ajoutée plus tard n'est jamais ouverte par mégarde.
                        .requestMatchers(HttpMethod.GET, ProfilsAdmin.LECTURE_COMMUNE)
                                .hasAnyRole("ADMIN", "DIRECTION", "SCOLARITE", "COMPTABILITE")
                        .requestMatchers(HttpMethod.POST, "/admin/rapports/generer")
                                .hasAnyRole("ADMIN", "DIRECTION", "SCOLARITE", "COMPTABILITE")
                        .requestMatchers(HttpMethod.GET, ProfilsAdmin.LECTURE_DIRECTION)
                                .hasAnyRole("ADMIN", "DIRECTION", "SCOLARITE")
                        .requestMatchers(HttpMethod.GET, "/admin/paie", "/admin/paie/**")
                                .hasAnyRole("ADMIN", "DIRECTION", "COMPTABILITE")
                        .requestMatchers(ProfilsAdmin.SCOLARITE).hasAnyRole("ADMIN", "SCOLARITE")
                        .requestMatchers("/admin/abonnement/**").hasAnyRole("ADMIN", "COMPTABILITE")
                        .anyRequest().hasRole("ADMIN")
                )
                .formLogin(form -> form
                        .loginPage("/admin-login")
                        .loginProcessingUrl("/admin-login")
                        // SA-2 : établissement non validé → connexion refusée avec message dédié.
                        // Sinon, redirection selon le rôle : super admin → plateforme, admin → dashboard.
                        .successHandler((request, response, authentication) -> {
                            if (authentication.getPrincipal() instanceof ci.esatic.sigep.entity.User u
                                    && u.getEtablissement() != null
                                    && u.getEtablissement().getStatut() != null
                                    && u.getEtablissement().getStatut()
                                            != ci.esatic.sigep.entity.StatutEtablissement.VALIDE) {
                                boolean enAttente = u.getEtablissement().getStatut()
                                        == ci.esatic.sigep.entity.StatutEtablissement.EN_ATTENTE;
                                request.getSession().invalidate();
                                org.springframework.security.core.context.SecurityContextHolder.clearContext();
                                response.sendRedirect(enAttente ? "/admin-login?pending=1"
                                                                : "/admin-login?rejected=1");
                                return;
                            }
                            if (authentication.getPrincipal() instanceof ci.esatic.sigep.entity.User u) {
                                ci.esatic.sigep.controller.web.AdminOtpController.preparer(
                                        request.getSession(true), u.getEmail(), mailService,
                                        authentication.getAuthorities().stream().anyMatch(a ->
                                                "ROLE_SUPER_ADMIN".equals(a.getAuthority())));
                            }
                            if (!adminOtpActif) {
                                boolean superAdmin = authentication.getAuthorities().stream()
                                        .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
                                response.sendRedirect(superAdmin ? "/plateforme" : "/admin/dashboard");
                                return;
                            }
                            // Second facteur : la destination réelle (/plateforme ou /admin/dashboard)
                            // est mémorisée par preparer() et rejointe une fois le code validé.
                            // L'interceptor bloque tout accès d'ici là.
                            response.sendRedirect("/admin-otp");
                        })
                        .failureHandler((request, response, exception) -> {
                            if (exception instanceof ci.esatic.sigep.security.FreinConnexion.CompteFreineException) {
                                response.sendRedirect("/admin-login?bloque=1");
                                return;
                            }
                            // Repete depuis une meme IP, c'est une attaque par dictionnaire ;
                            // isole, une simple faute de frappe. Le journal permet de trancher.
                            journalSecurite.enregistrer(
                                    ci.esatic.sigep.entity.TypeEvenement.CONNEXION_ADMIN_ECHOUEE,
                                    ci.esatic.sigep.entity.SeveriteEvenement.ALERTE,
                                    clientIpResolver.resolve(request),
                                    request.getParameter("username"),
                                    "/admin-login",
                                    "Identifiants refuses");
                            response.sendRedirect("/admin-login?error=true");
                        })
                )
                .logout(logout -> logout
                        .logoutUrl("/admin/logout")
                        .logoutSuccessUrl("/admin-login?logout=true")
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                )
                .authenticationProvider(authenticationProvider())
                // Rate-limiting (anti-bruteforce du login admin + filet global) avant l'auth form.
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class);
        appliquerHeadersSecurite(http);
        exigerHttps(http);
        return http.build();
    }

    /**
     * Chaîne 2 : API publique des établissements — authentifiée par clé.
     *
     * <p>Déclarée AVANT la chaîne JWT : sans cela, « /api/public/** » retomberait sur
     * « anyRequest().authenticated() », qui attend un jeton d'enseignant et refuserait toute
     * clé. Ordonner les chaînes est ici une question de fonctionnement, pas de style.
     *
     * <p>Sans état et sans CSRF : ce sont des appels de serveur à serveur, sans navigateur ni
     * session. L'authentification est entièrement portée par le filtre de clé.
     */
    @Bean
    @Order(2)
    public SecurityFilterChain apiPubliqueFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher("/api/public/**")
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole("API"))
                // Le filtre pose l'identité : il doit donc passer avant l'autorisation.
                .addFilterBefore(cleApiAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(ex -> ex.authenticationEntryPoint((requete, reponse, e) -> {
                    reponse.setStatus(jakarta.servlet.http.HttpServletResponse.SC_UNAUTHORIZED);
                    reponse.setContentType("application/json;charset=UTF-8");
                    reponse.getWriter().write(
                            "{\"success\":false,\"message\":\"Clé d'API requise.\"}");
                }));
        appliquerHeadersSecurite(http);
        exigerHttps(http);
        return http.build();
    }

    /**
     * Chaîne 3 : API de l'agent — authentifiée par clé d'agent.
     *
     * <p>Même raison d'ordre que la chaîne 2 : sans elle, « /api/agent/** » retomberait sur la
     * chaîne JWT. L'identité posée par le filtre est l'administrateur lié à la clé ; les règles
     * d'accès s'appliquent à ses rôles, comme dans la console.
     */
    @Bean
    @Order(3)
    public SecurityFilterChain agentFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher("/api/agent/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole("ADMIN"))
                .addFilterBefore(agentAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(ex -> ex.authenticationEntryPoint((requete, reponse, e) -> {
                    reponse.setStatus(jakarta.servlet.http.HttpServletResponse.SC_UNAUTHORIZED);
                    reponse.setContentType("application/json;charset=UTF-8");
                    reponse.getWriter().write(
                            "{\"success\":false,\"message\":\"Clé d'agent requise.\"}");
                }));
        appliquerHeadersSecurite(http);
        exigerHttps(http);
        return http.build();
    }

    /** Chaîne 4 : API REST — JWT stateless */
    @Bean
    @Order(4)
    public SecurityFilterChain apiFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                // CORS câblé DANS la chaîne (source = CorsConfig) : le preflight est traité
                // avant l'authentification, contrairement à un CorsFilter autonome.
                .cors(Customizer.withDefaults())
                .authorizeHttpRequests(auth -> auth
                        // Pages publiques SaaS (accueil + inscription + pages légales) + SEO + statiques
                        .requestMatchers("/", "/inscription", "/error", "/favicon.ico").permitAll()
                        // Suivi du paiement d'une inscription : la référence, imprévisible, en est la clé.
                        .requestMatchers("/inscription/paiement", "/inscription/paiement/**").permitAll()
                        // Page de paiement d'une inscription : le jeton signé en est la clé.
                        .requestMatchers("/inscription/payer").permitAll()
                        .requestMatchers("/mentions-legales", "/confidentialite", "/cgu").permitAll()
                        .requestMatchers(ci.esatic.sigep.controller.web.PagesThematiquesController.CHEMINS).permitAll()
                        // Application Android : le lien envoyé aux enseignants, avant toute connexion.
                        .requestMatchers(HttpMethod.GET, ci.esatic.sigep.controller.web.ApplicationMobileController.CHEMIN).permitAll()
                        .requestMatchers("/robots.txt", "/sitemap.xml").permitAll()
                        .requestMatchers("/css/**", "/js/**", "/images/**", "/webjars/**").permitAll()
                        // Mesure de fréquentation : le signal d'une page vue, envoyé par tout visiteur.
                        .requestMatchers(HttpMethod.POST, ci.esatic.sigep.controller.FrequentationController.CHEMIN).permitAll()
                        .requestMatchers("/api/auth/**").permitAll()
                        // Onboarding SaaS : inscription publique d'un établissement (rate-limité)
                        .requestMatchers("/api/saas/**").permitAll()
                        .requestMatchers("/api/qr/display").permitAll()
                        // Webhook Stripe : public, protégé par la vérification de signature
                        .requestMatchers("/api/stripe/webhook").permitAll()
                        // Webhook NovaSend : public, protégé par signature HMAC-SHA256 du corps
                        .requestMatchers("/api/paiement/novasend/webhook").permitAll()
                        // Webhook Jèko : public, protégé par signature HMAC-SHA256 du corps
                        .requestMatchers("/api/paiement/jeko/webhook").permitAll()
                        // Sondes de supervision publiques ; le reste de l'actuator (metrics…)
                        // couvre toute la plateforme : réservé au super administrateur.
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/actuator/**").hasRole("SUPER_ADMIN")
                        // Doc OpenAPI/Swagger : réservée ADMIN (désactivée en prod, cf. application-prod.yml).
                        // Évite qu'un simple compte enseignant énumère toute la surface API.
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").hasRole("ADMIN")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                // Requête API non authentifiée (token absent/expiré/invalide) → 401 (et non 403),
                // ce qui permet au client mobile de déclencher le rafraîchissement du token.
                .exceptionHandling(ex -> ex.authenticationEntryPoint((request, response, authEx) -> {
                    // Une adresse qui n'existe pas tombe ici, faute d'être servie par une route :
                    // « anyRequest().authenticated() » la bloque avant même le contrôleur. Un
                    // visiteur qui suivait un lien mort recevait donc du JSON brut, et un moteur
                    // de recherche un 401 là où un 404 lui aurait permis de retirer l'adresse de
                    // son index — un 401 partout peut même passer pour un site fermé.
                    if (estNavigation(request)) {
                        response.sendError(jakarta.servlet.http.HttpServletResponse.SC_NOT_FOUND);
                        return;
                    }
                    response.setStatus(jakarta.servlet.http.HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"success\":false,\"message\":\"Authentification requise\"}");
                }))
                .authenticationProvider(authenticationProvider())
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        appliquerHeadersSecurite(http);
        exigerHttps(http);
        return http.build();
    }

    /**
     * Redirige le trafic en clair vers HTTPS, quel que soit le port d'écoute.
     *
     * <p>Le filtre de Spring Security lève une exception — donc un 500 — pour tout port absent de
     * sa table, qui ne connaît que 80 et 8080. Or l'hébergeur impose le sien ({@code ${PORT}}), et
     * une requête interne sans {@code X-Forwarded-Proto}, comme une sonde de santé, y arrive
     * directement. Le port public HTTPS, lui, est toujours 443 : c'est le proxy qui termine le TLS.
     */
    private void exigerHttps(HttpSecurity http) throws Exception {
        if (!requireHttps) {
            return;
        }
        http.portMapper(ports -> ports.portMapper(new org.springframework.security.web.PortMapper() {
                    @Override
                    public Integer lookupHttpPort(Integer httpsPort) {
                        return 80;
                    }

                    @Override
                    public Integer lookupHttpsPort(Integer httpPort) {
                        return 443;
                    }
                }))
                .redirectToHttps(Customizer.withDefaults());
    }

    /**
     * En-têtes de sécurité communs aux chaînes (défense en profondeur).
     * CSP à nonce sur les scripts ({@link ci.esatic.sigep.security.CspNonceFilter}) : seuls les
     * scripts émis par le serveur pour CETTE réponse s'exécutent. Styles, images et polices ne
     * sont pas restreints. S'ajoute aux défauts Spring (X-Frame-Options DENY,
     * X-Content-Type-Options nosniff, HSTS en HTTPS).
     */
    private void appliquerHeadersSecurite(HttpSecurity http) throws Exception {
        http.headers(h -> h
                .addHeaderWriter((requete, reponse) -> {
                    if (reponse.containsHeader("Content-Security-Policy")) return;
                    Object nonce = requete.getAttribute(ci.esatic.sigep.security.CspNonceFilter.ATTRIBUT);
                    reponse.setHeader("Content-Security-Policy",
                            (nonce == null || ci.esatic.sigep.security.CspNonceFilter.horsPolitiqueStricte(requete)
                                    ? ci.esatic.sigep.security.CspNonceFilter.POLITIQUE_SANS_NONCE
                                    : ci.esatic.sigep.security.CspNonceFilter.politique(nonce.toString()))
                                    + ci.esatic.sigep.security.CspNonceFilter.formAction(requete));
                })
                .referrerPolicy(r -> r.policy(
                        org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                // La localisation n'est ouverte qu'à la page où l'administrateur relève la position
                // de l'établissement (zone d'émargement), et pour ce seul site.
                .addHeaderWriter((requete, reponse) -> reponse.setHeader("Permissions-Policy",
                        "/admin/ecran-emargement".equals(requete.getRequestURI())
                                ? "geolocation=(self), microphone=(), camera=(), payment=(), usb=()"
                                : "geolocation=(), microphone=(), camera=(), payment=(), usb=()"))
                // Le cache par défaut de Spring Security posait « no-store » sur TOUT — feuilles
                // de style, images et jusqu'au robots.txt étaient retéléchargés à chaque page.
                // Sur les connexions mobiles de nos utilisateurs, c'est un coût réel, et « no-store »
                // prive en plus le navigateur de son cache de retour arrière. On reprend donc la
                // main : le refus de cache reste le DÉFAUT, et seules les ressources publiques
                // énumérées ci-dessous y échappent.
                .cacheControl(cache -> cache.disable())
                .addHeaderWriter(SecurityConfig::ecrireCacheControl)
        );
    }

    /**
     * Cette requête est-elle une navigation dans un navigateur, plutôt qu'un appel programmatique ?
     *
     * <p>La distinction commande la réponse à donner à un accès refusé. Le client mobile a besoin
     * d'un <b>401</b> sur les routes d'API : c'est ce code qui déclenche chez lui le
     * rafraîchissement du jeton, et le lui retirer casserait le renouvellement silencieux des
     * sessions. Les espaces techniques — supervision, documentation OpenAPI — gardent eux aussi
     * leur 401, plus juste pour un outil ou un administrateur qui s'est trompé d'adresse.
     *
     * <p>Tout le reste, demandé en HTML, ne peut être qu'une adresse qui n'existe pas : les pages
     * publiques sont explicitement autorisées, et l'administration relève de l'autre chaîne.
     */
    private static boolean estNavigation(jakarta.servlet.http.HttpServletRequest requete) {
        String chemin = requete.getRequestURI();
        if (chemin == null) {
            return false;
        }
        if (chemin.startsWith("/api/") || chemin.startsWith("/actuator")
                || chemin.startsWith("/v3/api-docs") || chemin.startsWith("/swagger-ui")) {
            return false;
        }
        String accept = requete.getHeader("Accept");
        return accept != null && accept.contains("text/html");
    }

    /** Chemins publics par nature : aucun ne dépend de l'utilisateur connecté. */
    private static final String[] STATIQUES_PUBLICS =
            {"/css/", "/js/", "/images/", "/webjars/"};

    private static final java.util.Set<String> FICHIERS_PUBLICS =
            java.util.Set.of("/favicon.ico", "/robots.txt", "/sitemap.xml");

    private static final java.util.Set<String> PAGES_PUBLIQUES =
            java.util.stream.Stream.concat(
                    java.util.stream.Stream.of("/", "/inscription", "/mentions-legales", "/confidentialite", "/cgu"),
                    java.util.Arrays.stream(ci.esatic.sigep.controller.web.PagesThematiquesController.CHEMINS))
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());

    /**
     * Politique de cache, décidée sur le seul chemin demandé.
     *
     * <p>Le défaut refuse toute conservation : une réponse d'administration ou d'API ne doit
     * jamais être retenue par un navigateur ni par un intermédiaire. L'exception est étroite et
     * ne porte que sur ce qui est identique pour tout le monde.
     *
     * <p>Les pages publiques reçoivent {@code max-age=0, must-revalidate} plutôt que
     * {@code no-store} : le contenu reste revalidé à chaque visite — il ne se périme donc pas —
     * mais le navigateur retrouve le droit de restituer instantanément la page lors d'un retour
     * arrière, ce que {@code no-store} lui interdisait.
     */
    private static void ecrireCacheControl(jakarta.servlet.http.HttpServletRequest requete,
                                           jakarta.servlet.http.HttpServletResponse reponse) {
        String chemin = requete.getRequestURI();
        if (chemin == null) {
            chemin = "";
        }

        boolean statique = FICHIERS_PUBLICS.contains(chemin);
        if (!statique) {
            for (String prefixe : STATIQUES_PUBLICS) {
                if (chemin.startsWith(prefixe)) {
                    statique = true;
                    break;
                }
            }
        }

        if (statique) {
            // Une heure : assez pour épargner les rechargements d'une même visite, assez court
            // pour qu'une correction de style parvienne aux visiteurs sans purge manuelle —
            // ces fichiers ne portent pas d'empreinte de version dans leur nom.
            reponse.setHeader("Cache-Control", "public, max-age=3600");
            return;
        }

        if (PAGES_PUBLIQUES.contains(chemin)) {
            reponse.setHeader("Cache-Control", "public, max-age=0, must-revalidate");
            return;
        }

        reponse.setHeader("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate");
        reponse.setHeader("Pragma", "no-cache");
        reponse.setHeader("Expires", "0");
    }

    /** Provider username/password (DAO). Volontairement NON exposé en @Bean : sinon Spring
     *  signale "Global AuthenticationManager configured with an AuthenticationProvider bean.
     *  UserDetailsService beans will not be used...". Sans bean global, le manager global se
     *  base sur UserDetailsService + PasswordEncoder (cf. authenticationManager), et chaque
     *  chaîne HTTP reçoit explicitement ce provider ci-dessous. */
    private AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider dao = new DaoAuthenticationProvider(userDetailsService);
        dao.setPasswordEncoder(passwordEncoder());
        // Le frein par compte enveloppe la vérification du mot de passe : la console comme
        // l'application passent par ici, donc une attaque ne peut pas changer de porte.
        return new AuthenticationProvider() {
            @Override
            public org.springframework.security.core.Authentication authenticate(
                    org.springframework.security.core.Authentication demande) {
                String compte = demande.getName();
                freinConnexion.verifier(compte);
                try {
                    var resultat = dao.authenticate(demande);
                    freinConnexion.succes(compte);
                    return resultat;
                } catch (org.springframework.security.authentication.BadCredentialsException e) {
                    freinConnexion.echec(compte);
                    throw e;
                }
            }

            @Override
            public boolean supports(Class<?> type) {
                return dao.supports(type);
            }
        };
    }

    /** Le gestionnaire de la connexion de l'application : même fournisseur, donc même frein. */
    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) {
        return new org.springframework.security.authentication.ProviderManager(authenticationProvider());
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}

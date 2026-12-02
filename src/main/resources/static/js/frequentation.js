/*
 * Mesure de fréquentation du site public, tenue par SIGEP lui-même.
 *
 * Ni cookie, ni service extérieur, ni identifiant. Le navigateur signale l'adresse de la page vue,
 * le nom du site d'où vient le visiteur (pas le reste de son adresse, qui peut contenir une
 * recherche) et, pour un lien de campagne, ses paramètres utm_source et utm_campaign. Les autres
 * paramètres de l'adresse, comme le jeton d'un paiement, ne partent jamais.
 *
 * La seule chose gardée dans le navigateur : une marque de session, effacée à la fermeture de
 * l'onglet, qui distingue la première page d'une visite des suivantes.
 */
(function () {
    'use strict';

    // Un navigateur piloté par un programme (tests, captures) n'est pas un visiteur.
    if (navigator.webdriver) return;
    // Le super administrateur ne se compte pas lui-même (marque posée par son tableau de bord).
    try { if (localStorage.getItem('sigep-frequentation-ignorer') === '1') return; } catch (e) { /* stockage refusé */ }

    function provenance() {
        try {
            if (!document.referrer) return '';
            var u = new URL(document.referrer);
            return u.protocol + '//' + u.host;
        } catch (e) { return ''; }
    }

    function premierePage() {
        try {
            if (sessionStorage.getItem('sigep-visite')) return false;
            sessionStorage.setItem('sigep-visite', '1');
        } catch (e) { /* sans stockage, le serveur s'en remet à la provenance */ }
        return true;
    }

    function signaler() {
        var parametres = new URLSearchParams(location.search);
        var corps = JSON.stringify({
            p: location.pathname,
            r: provenance(),
            s: (parametres.get('utm_source') || '').slice(0, 60),
            c: (parametres.get('utm_campaign') || '').slice(0, 60),
            e: premierePage()
        });
        try {
            if (navigator.sendBeacon && navigator.sendBeacon('/frequentation', corps)) return;
        } catch (e) { /* on retombe sur fetch */ }
        try {
            fetch('/frequentation', { method: 'POST', body: corps, keepalive: true, credentials: 'omit',
                headers: { 'Content-Type': 'text/plain' } }).catch(function () {});
        } catch (e) { /* tant pis : une page non comptée ne gêne personne */ }
    }

    // Une page préparée d'avance par le navigateur ne compte qu'une fois montrée.
    if (document.prerendering) {
        document.addEventListener('prerenderingchange', signaler, { once: true });
    } else {
        signaler();
    }
})();

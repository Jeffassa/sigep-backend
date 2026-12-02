/*
 * Bloc « Fréquentation du site » du tableau de bord de la plateforme.
 *
 * Les chiffres viennent de /plateforme/frequentation, lus une fois la page affichée : le tableau
 * de bord ne gagne aucune requête, et changer de période ne recalcule que ce bloc. La navigation
 * instantanée ne rejoue pas un script déjà chargé : ce fichier ne fait donc que déclarer
 * « monter », que la page appelle à chaque affichage.
 */
(function () {
    'use strict';

    var NOMBRE = new Intl.NumberFormat('fr-FR');

    function nombre(n) { return NOMBRE.format(n || 0); }

    function texte(balise, classe, contenu) {
        var el = document.createElement(balise);
        if (classe) el.className = classe;
        if (contenu != null) el.textContent = contenu;
        return el;
    }

    function echapper(s) {
        return String(s).replace(/[&<>"']/g, function (c) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
        });
    }

    function versRgb(h) {
        h = h.replace('#', '');
        if (h.length === 3) h = h.split('').map(function (c) { return c + c; }).join('');
        return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16)];
    }

    function rgba(h, a) {
        if (!/^#?[0-9a-f]{3,6}$/i.test(h)) return h;
        var c = versRgb(h);
        return 'rgba(' + c[0] + ',' + c[1] + ',' + c[2] + ',' + a + ')';
    }

    /* L'évolution d'un total par rapport à la période d'avant, en toutes lettres. */
    function evolution(courant, precedent, comparable, jours) {
        if (!comparable) return 'première période mesurée';
        var avant = 'les ' + jours + ' jours précédents';
        if (precedent === 0) return courant === 0 ? 'aucun sur ' + avant : 'contre aucun sur ' + avant;
        var pct = Math.round((courant - precedent) / precedent * 100);
        if (pct === 0) return 'stable par rapport aux ' + jours + ' jours précédents';
        return (pct > 0 ? '+' : '−') + Math.abs(pct) + ' % sur ' + avant;
    }

    function monter() {
        var racine = document.getElementById('frequentation');
        var cadre = document.getElementById('chartFrequentation');
        if (!racine || !cadre) return;
        if (!window.echarts) { racine.removeAttribute('aria-busy'); return; }

        // Le super administrateur ne se compte pas lui-même sur le site public, depuis ce navigateur.
        try { localStorage.setItem('sigep-frequentation-ignorer', '1'); } catch (e) { /* stockage refusé */ }

        var doc = document.documentElement;
        var graphe = echarts.init(cadre);
        var donnees = null;
        var demande = 0;

        function css(nom) { return getComputedStyle(doc).getPropertyValue(nom).trim(); }

        function palette() {
            return {
                accent: css('--c-bar1'), contexte: css('--c-bar2'), ink: css('--c-ink'),
                muted: css('--c-muted'), line: css('--c-line'), surface: css('--c-surface')
            };
        }

        function dessiner() {
            if (!donnees) return;
            var p = palette(), d = donnees;
            var vide = d.visites.every(function (v) { return v === 0; }) && d.pages.every(function (v) { return v === 0; });
            graphe.setOption({
                animationDuration: 600,
                grid: { left: 6, right: 28, top: 36, bottom: 6, containLabel: true },
                legend: {
                    top: 0, right: 8, itemWidth: 16, itemHeight: 3, icon: 'rect', itemGap: 18,
                    textStyle: { color: p.muted, fontFamily: 'DM Mono, monospace', fontSize: 11 },
                    data: ['Visites', 'Pages vues']
                },
                tooltip: {
                    trigger: 'axis',
                    axisPointer: { type: 'line', lineStyle: { color: p.muted, width: 1, type: 'solid' } },
                    backgroundColor: p.surface, borderColor: p.line, borderWidth: 1,
                    textStyle: { color: p.ink, fontFamily: 'DM Mono, monospace', fontSize: 12 },
                    extraCssText: 'border-radius:8px; box-shadow:0 8px 28px rgba(0,0,0,.14);',
                    formatter: function (items) {
                        var i = items && items.length ? items[0].dataIndex : 0;
                        function ligne(cle, valeur, nom) {
                            var trait = cle ? '<span style="display:inline-block;width:12px;height:2px;margin-right:8px;vertical-align:middle;background:' + cle + '"></span>'
                                            : '<span style="display:inline-block;width:12px;margin-right:8px"></span>';
                            return '<div style="margin-top:3px">' + trait + '<b>' + echapper(nombre(valeur)) + '</b> '
                                + '<span style="color:' + p.muted + '">' + echapper(nom) + '</span></div>';
                        }
                        return '<div style="margin-bottom:4px;color:' + p.muted + '">' + echapper(d.etiquettes[i]) + '</div>'
                            + ligne(p.accent, d.visites[i], 'visites')
                            + ligne(p.contexte, d.pages[i], 'pages vues')
                            + ligne(null, d.visiteurs[i], 'visiteurs')
                            + ligne(null, d.inscriptions[i], 'inscriptions')
                            + ligne(null, d.telechargements[i], 'téléchargements');
                    }
                },
                xAxis: {
                    type: 'category', data: d.etiquettes, boundaryGap: false,
                    axisTick: { show: false }, axisLine: { lineStyle: { color: p.line } },
                    axisLabel: { color: p.muted, fontFamily: 'DM Mono, monospace', fontSize: 11, hideOverlap: true }
                },
                yAxis: {
                    type: 'value', minInterval: 1, splitNumber: 4,
                    axisLine: { show: false }, axisTick: { show: false },
                    axisLabel: { color: p.muted, fontFamily: 'DM Mono, monospace', fontSize: 11 },
                    splitLine: { lineStyle: { color: p.line, width: 1, type: 'solid' } }
                },
                series: [
                    {
                        name: 'Visites', type: 'line', data: d.visites, z: 3,
                        showSymbol: false, symbol: 'circle', symbolSize: 8,
                        lineStyle: { color: p.accent, width: 2, cap: 'round', join: 'round' },
                        itemStyle: { color: p.accent, borderColor: p.surface, borderWidth: 2 },
                        areaStyle: { color: rgba(p.accent, 0.10) },
                        endLabel: {
                            show: !vide, formatter: function (x) { return nombre(x.value); },
                            color: p.ink, fontFamily: 'DM Mono, monospace', fontSize: 11, distance: 6
                        }
                    },
                    {
                        name: 'Pages vues', type: 'line', data: d.pages, z: 2,
                        showSymbol: false, symbol: 'circle', symbolSize: 8,
                        lineStyle: { color: p.contexte, width: 2, cap: 'round', join: 'round' },
                        itemStyle: { color: p.contexte, borderColor: p.surface, borderWidth: 2 }
                    }
                ],
                graphic: vide ? [{
                    type: 'text', left: 'center', top: 'middle', silent: true,
                    style: {
                        text: d.mesureDepuis ? 'Aucune visite comptée sur cette période'
                                             : 'Les premières visites apparaîtront ici une minute après leur arrivée',
                        fill: p.muted, font: '13px "DM Mono", monospace'
                    }
                }] : []
            }, true);
        }

        function remplir(d) {
            var t = d.periode, avant = d.precedente;
            var comparable = !!d.precedenteMesuree;
            var totaux = {
                visites: [t.visites, avant.visites, comparable],
                visiteurs: [t.visiteurs, avant.visiteurs, comparable],
                pages: [t.pages, avant.pages, comparable],
                inscriptions: [t.inscriptions, avant.inscriptions, true],
                telechargements: [t.telechargements, avant.telechargements, comparable]
            };
            Object.keys(totaux).forEach(function (cle) {
                var v = totaux[cle];
                var chiffre = racine.querySelector('[data-total="' + cle + '"]');
                var note = racine.querySelector('[data-evolution="' + cle + '"]');
                if (chiffre) chiffre.textContent = nombre(v[0]);
                if (note) note.textContent = evolution(v[0], v[1], v[2], d.jours);
            });
            // Les inscriptions se lisent mieux rapportées aux visiteurs qu'à la période d'avant.
            var noteInscriptions = racine.querySelector('[data-evolution="inscriptions"]');
            if (noteInscriptions && t.visiteurs > 0) {
                var taux = t.inscriptions * 100 / t.visiteurs;
                noteInscriptions.textContent = 'soit ' + taux.toLocaleString('fr-FR', { maximumFractionDigits: 1 })
                    + ' % des visiteurs';
            }

            var note = racine.querySelector('[data-frequentation-note]');
            if (note) {
                note.textContent = 'Du ' + d.du + ' au ' + d.au + '. Mesurée par SIGEP lui-même, sans cookie ni service extérieur'
                    + (d.mesureDepuis ? ', depuis le ' + d.mesureDepuis : '')
                    + '. Vos propres visites, depuis ce navigateur, ne sont pas comptées.';
            }

            ['sources', 'pagesVues', 'appareils', 'campagnes'].forEach(function (axe) {
                var liste = racine.querySelector('[data-parts="' + axe + '"]');
                if (!liste) return;
                var parts = d[axe] || [];
                liste.textContent = '';
                if (axe === 'campagnes') {
                    var titre = racine.querySelector('[data-campagnes-titre]');
                    liste.hidden = parts.length === 0;
                    if (titre) titre.hidden = parts.length === 0;
                }
                var total = parts.reduce(function (s, x) { return s + x.valeur; }, 0);
                if (total === 0) {
                    liste.appendChild(texte('li', 'vide', 'Rien sur cette période.'));
                    return;
                }
                var max = Math.max.apply(null, parts.map(function (x) { return x.valeur; }));
                parts.forEach(function (x) {
                    var li = texte('li');
                    var nom = texte('span', 'nom', x.nom);
                    nom.title = x.nom;
                    var valeur = texte('span', 'valeur', nombre(x.valeur));
                    valeur.appendChild(texte('small', null, x.pourcentage + ' %'));
                    var barre = texte('span', 'barre');
                    barre.setAttribute('aria-hidden', 'true');
                    var plein = texte('span');
                    plein.style.width = (max > 0 ? x.valeur / max * 100 : 0) + '%';
                    barre.appendChild(plein);
                    li.appendChild(nom);
                    li.appendChild(valeur);
                    li.appendChild(barre);
                    liste.appendChild(li);
                });
            });

            var corps = racine.querySelector('[data-frequentation-jours]');
            if (corps) {
                corps.textContent = '';
                for (var i = d.dates.length - 1; i >= 0; i--) {
                    var tr = document.createElement('tr');
                    [d.etiquettes[i], nombre(d.visites[i]), nombre(d.visiteurs[i]), nombre(d.pages[i]),
                        nombre(d.inscriptions[i]), nombre(d.telechargements[i])].forEach(function (v, k) {
                        tr.appendChild(texte('td', k === 0 ? null : 'code', v));
                    });
                    corps.appendChild(tr);
                }
            }
        }

        function charger(jours) {
            var numero = ++demande;
            racine.setAttribute('aria-busy', 'true');
            racine.querySelectorAll('[data-jours]').forEach(function (b) {
                var actif = String(jours) === b.getAttribute('data-jours');
                b.classList.toggle('actif', actif);
                b.setAttribute('aria-pressed', actif ? 'true' : 'false');
            });
            fetch('/plateforme/frequentation?jours=' + jours, {
                credentials: 'same-origin', headers: { 'Accept': 'application/json', 'X-Requested-With': 'fetch' }
            })
                .then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); return r.json(); })
                .then(function (d) {
                    if (numero !== demande) return;   // une période plus récente a été demandée
                    donnees = d;
                    remplir(d);
                    dessiner();
                })
                .catch(function () {
                    if (numero !== demande) return;
                    var note = racine.querySelector('[data-frequentation-note]');
                    if (note) note.textContent = 'Les chiffres de fréquentation n’ont pas pu être chargés. Rechargez la page pour réessayer.';
                })
                .finally(function () { if (numero === demande) racine.removeAttribute('aria-busy'); });
        }

        function surClic(e) {
            var bouton = e.target.closest('[data-jours]');
            if (!bouton || !racine.contains(bouton)) return;
            charger(parseInt(bouton.getAttribute('data-jours'), 10));
        }

        racine.addEventListener('click', surClic);
        var surRedimensionnement = function () { graphe.resize(); };
        window.addEventListener('resize', surRedimensionnement);
        // Suivre le thème clair ou sombre (classe .dark sur <html>).
        var observateur = new MutationObserver(dessiner);
        observateur.observe(doc, { attributes: true, attributeFilter: ['class'] });

        var actif = racine.querySelector('[data-jours].actif');
        charger(actif ? parseInt(actif.getAttribute('data-jours'), 10) : 30);

        // La page est remplacée sans rechargement : ce qu'elle met en route doit savoir s'arrêter.
        if (window.__surDemontage) window.__surDemontage(function () {
            demande++;
            racine.removeEventListener('click', surClic);
            window.removeEventListener('resize', surRedimensionnement);
            observateur.disconnect();
            graphe.dispose();
        });
    }

    window.SigepFrequentation = { monter: monter };
})();

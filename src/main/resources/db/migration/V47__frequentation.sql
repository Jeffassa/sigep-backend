-- Fréquentation du site public, mesurée par SIGEP lui-même : sans cookie et sans service tiers.
--
-- Une ligne par page vue (nature PAGE) ou par téléchargement de l'application Android
-- (nature APK). Aucune adresse IP n'est conservée : « visiteur » est une empreinte calculée avec
-- la clé du jour (table frequentation_cle). Cette clé est effacée le lendemain ; l'empreinte ne
-- peut alors plus être rapprochée de personne et ne sert qu'à compter les visiteurs d'une journée.
CREATE TABLE frequentation (
    id         BIGSERIAL    PRIMARY KEY,
    horodatage TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    jour       DATE         NOT NULL,
    nature     VARCHAR(8)   NOT NULL,
    chemin     VARCHAR(120) NOT NULL,
    source     VARCHAR(60)  NOT NULL,
    campagne   VARCHAR(60),
    appareil   VARCHAR(12)  NOT NULL,
    visiteur   VARCHAR(32)  NOT NULL,
    entree     BOOLEAN      NOT NULL
);

CREATE INDEX idx_frequentation_jour ON frequentation (jour);

-- La clé du jour : celles des jours passés sont effacées chaque nuit.
CREATE TABLE frequentation_cle (
    jour DATE        PRIMARY KEY,
    cle  VARCHAR(64) NOT NULL
);

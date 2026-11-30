-- Téléphone de confiance : chaque enseignant émarge depuis un téléphone validé par
-- l'administration. Le téléphone garde dans sa puce de sécurité une clé qu'il ne livre jamais ;
-- elle signe chaque émargement, après l'empreinte de son titulaire quand le téléphone en a une.
--
-- On ne garde ici que la partie publique de cette clé, ce que le certificat d'Android en dit, le
-- modèle du téléphone et une empreinte de son identifiant : ni empreinte digitale, ni position.

CREATE TABLE IF NOT EXISTS telephones_confiance (
    id                   BIGSERIAL PRIMARY KEY,
    etablissement_id     BIGINT       NOT NULL REFERENCES etablissements (id) ON DELETE CASCADE,
    enseignant_id        BIGINT       NOT NULL REFERENCES enseignants (id) ON DELETE CASCADE,
    -- Clé publique (SubjectPublicKeyInfo, DER en base64) et son empreinte SHA-256.
    cle_publique         TEXT         NOT NULL,
    empreinte_cle        VARCHAR(64)  NOT NULL,
    -- SHA-256 de l'identifiant Android, qui est propre à l'application SIGEP sur ce téléphone.
    appareil_hache       VARCHAR(64),
    fabricant            VARCHAR(80),
    modele               VARCHAR(80),
    version_android      VARCHAR(20),
    statut               VARCHAR(20)  NOT NULL,
    motif                VARCHAR(20),
    -- Ce que le certificat d'Android atteste.
    biometrie            BOOLEAN      NOT NULL DEFAULT FALSE,
    certifie             BOOLEAN      NOT NULL DEFAULT FALSE,
    niveau_securite      VARCHAR(20),
    demarrage_verifie    BOOLEAN      NOT NULL DEFAULT FALSE,
    appli_officielle     BOOLEAN      NOT NULL DEFAULT FALSE,
    raison_non_certifie  VARCHAR(255),
    demande_le           TIMESTAMP    NOT NULL,
    decide_le            TIMESTAMP,
    decide_par           VARCHAR(255),
    derniere_utilisation TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_telephones_confiance_enseignant
    ON telephones_confiance (enseignant_id);
CREATE INDEX IF NOT EXISTS idx_telephones_confiance_etab_statut
    ON telephones_confiance (etablissement_id, statut);
CREATE INDEX IF NOT EXISTS idx_telephones_confiance_appareil
    ON telephones_confiance (etablissement_id, appareil_hache);

-- Un seul téléphone actif, et une seule demande en attente, par fiche d'enseignant.
CREATE UNIQUE INDEX IF NOT EXISTS uk_telephone_confiance_actif
    ON telephones_confiance (enseignant_id) WHERE statut = 'ACTIF';
CREATE UNIQUE INDEX IF NOT EXISTS uk_telephone_confiance_en_attente
    ON telephones_confiance (enseignant_id) WHERE statut = 'EN_ATTENTE';

-- Le téléphone qui a signé l'émargement, quand il y en a un.
ALTER TABLE emargements ADD COLUMN IF NOT EXISTS telephone_id BIGINT
    REFERENCES telephones_confiance (id) ON DELETE SET NULL;

-- Chaque établissement choisit d'exiger le téléphone de confiance ; on garde qui l'a décidé, et quand.
ALTER TABLE etablissements ADD COLUMN IF NOT EXISTS telephone_exige BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE etablissements ADD COLUMN IF NOT EXISTS telephone_exige_le TIMESTAMP;
ALTER TABLE etablissements ADD COLUMN IF NOT EXISTS telephone_exige_par VARCHAR(255);

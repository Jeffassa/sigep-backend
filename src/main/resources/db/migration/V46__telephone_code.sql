-- Téléphone de confiance sans lecteur d'empreinte : la puce exige alors le code de verrouillage du
-- téléphone (code, schéma ou mot de passe) avant chaque émargement, quand le certificat d'Android
-- l'atteste. Le code n'est jamais transmis : seule la puce le vérifie.
ALTER TABLE telephones_confiance ADD COLUMN IF NOT EXISTS code_appareil BOOLEAN NOT NULL DEFAULT FALSE;

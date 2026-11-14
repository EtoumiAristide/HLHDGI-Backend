-- ============================================================================
-- Remplit le registre d'idempotence tickets_zino_traites avec les tickets déjà
-- traités AVANT la mise en place de l'idempotence.
--
-- Un ticket est repris s'il a été accepté par la FNE :
--   (a) son fichier source est au statut SENT (tout le lot a été accepté), ou
--   (b) une facture ZINO_<n° ticket>_* du même fichier existe dans factures_hlh
--       (cas d'un lot partiellement accepté, statut ERROR).
-- Clé d'unicité : (code_etablissement, num_ticket). Les doublons sont fusionnés
-- (on garde le premier traitement) et le script peut être relancé sans risque
-- (ON CONFLICT DO NOTHING).
--
-- Tickets ignorés : ceux dont le fichier n'a pas de code_etablissement (fichiers
-- traités avant l'ajout de cette colonne, ou par le batch) : voir le contrôle 3.
--
-- À exécuter une fois par base (rec, puis prod), de préférence hors heures de
-- traitement. Tout le script est dans une transaction : COMMIT à la dernière ligne.
-- ============================================================================

BEGIN;

-- Lecture sûre d'une clé JSON dans un texte (retourne NULL si le texte n'est pas du JSON valide)
CREATE OR REPLACE FUNCTION pg_temp.json_texte(contenu TEXT, cle TEXT) RETURNS TEXT AS $$
BEGIN
    RETURN (contenu::jsonb) ->> cle;
EXCEPTION WHEN others THEN
    RETURN NULL;
END;
$$ LANGUAGE plpgsql IMMUTABLE;

-- Contrôle 1 : situation avant remplissage
SELECT 'registre avant' AS controle, COUNT(*) AS nombre FROM tickets_zino_traites;

-- Tickets candidats : un enregistrement par (code établissement, n° ticket)
CREATE TEMP TABLE tmp_tickets_a_reprendre ON COMMIT DROP AS
SELECT DISTINCT ON (TRIM(f.code_etablissement), TRIM(t.num_ticket))
       TRIM(f.code_etablissement)  AS code_etablissement,
       TRIM(t.num_ticket)          AS num_ticket,
       t.nom_fichier_source        AS nom_fichier_source,
       fa.reference                AS reference_fne,
       pg_temp.json_texte(fa.reponse_fne, 'token') AS lien_fne,
       COALESCE(t.date_import, f.date_creation, NOW()) AS date_traitement
FROM tickets_vente_zino t
JOIN fichiers_source f
       ON f.nom_fichier = t.nom_fichier_source
LEFT JOIN LATERAL (
       SELECT h.reference, h.reponse_fne
       FROM factures_hlh h
       WHERE h.automatisation_file_name = t.nom_fichier_source
         AND h.num_facture LIKE 'ZINO\_' || TRIM(t.num_ticket) || '\_%'
         AND COALESCE(h.isdelete, FALSE) = FALSE
       ORDER BY h.id
       LIMIT 1
) fa ON TRUE
WHERE f.code_etablissement IS NOT NULL
  AND TRIM(f.code_etablissement) <> ''
  AND t.num_ticket IS NOT NULL
  AND TRIM(t.num_ticket) <> ''
  AND (f.statut = 'SENT' OR fa.reference IS NOT NULL OR fa.reponse_fne IS NOT NULL)
ORDER BY TRIM(f.code_etablissement), TRIM(t.num_ticket),
         (fa.reference IS NULL),            -- on préfère le traitement dont la référence FNE est connue
         t.date_import NULLS LAST, t.id;    -- sinon le plus ancien

INSERT INTO tickets_zino_traites
       (code_etablissement, num_ticket, statut, nom_fichier_source, reference_fne, lien_fne, date_creation, date_traitement)
SELECT code_etablissement, num_ticket, 'TRAITE', nom_fichier_source, reference_fne, lien_fne, date_traitement, date_traitement
FROM tmp_tickets_a_reprendre
ON CONFLICT (code_etablissement, num_ticket) DO NOTHING;

-- Contrôle 2 : résultat
SELECT 'registre après' AS controle, COUNT(*) AS nombre FROM tickets_zino_traites;
SELECT 'tickets candidats (sans doublon)' AS controle, COUNT(*) AS nombre FROM tmp_tickets_a_reprendre;
SELECT 'dont référence FNE retrouvée' AS controle, COUNT(*) AS nombre FROM tmp_tickets_a_reprendre WHERE reference_fne IS NOT NULL;

-- Contrôle 3 : tickets ignorés faute de code établissement (à traiter à part si besoin)
SELECT 'tickets ignorés (fichier sans code établissement)' AS controle, COUNT(DISTINCT t.num_ticket) AS nombre
FROM tickets_vente_zino t
JOIN fichiers_source f ON f.nom_fichier = t.nom_fichier_source
WHERE f.code_etablissement IS NULL OR TRIM(f.code_etablissement) = '';

-- Contrôle 4 : tickets présents plusieurs fois en base (doublons déjà constatés) ; ceux acceptés par la FNE sont fusionnés en une ligne du registre
SELECT 'tickets présents plusieurs fois en base' AS controle, COUNT(*) AS nombre FROM (
    SELECT TRIM(f.code_etablissement), TRIM(t.num_ticket)
    FROM tickets_vente_zino t
    JOIN fichiers_source f ON f.nom_fichier = t.nom_fichier_source
    WHERE f.code_etablissement IS NOT NULL
    GROUP BY 1, 2 HAVING COUNT(*) > 1
) d;

COMMIT;

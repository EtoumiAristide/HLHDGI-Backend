-- ============================================================================
-- Répartition des tickets Carte bancaire / Mobile money par boutique
-- pour une date de vente donnée (à l'image du fichier « vente_10-11-2026 »).
--
-- Source : tickets_vente_zino (tickets entrés dans le système) + fichiers_source
--          (code établissement = code boutique, ex. 304 = « 304 CS PARFUMERIE »).
-- Règles :
--   * un ticket n'est compté qu'une fois par (code établissement, n° de ticket) :
--     les doublons éventuels de la table sont écartés ;
--   * « Carte cadeaux » n'est PAS de la carte bancaire ;
--   * Mobile money = Orange Money + Wave (+ MTN / Moov / « mobile money » éventuels) ;
--   * les montants sont en TTC, les avoirs (montants négatifs) sont déduits.
-- Pour une autre date : changer la date dans la ligne « date_cible » ci-dessous.
-- Trois requêtes : (0) contrôle des modes de paiement, (1) répartition par boutique,
-- (2) détail ticket par ticket avec la référence FNE, pour le croisement.
-- ============================================================================

-- ----------------------------------------------------------------------------
-- (0) CONTRÔLE : modes de paiement réellement présents ce jour-là (à vérifier une fois)
-- ----------------------------------------------------------------------------
SELECT t.mode_paiement, COUNT(*) AS nb_lignes, SUM(t.montant_ttc) AS montant_ttc
FROM tickets_vente_zino t
WHERE t.date_vente = DATE '2026-11-10'
GROUP BY t.mode_paiement
ORDER BY 2 DESC;

-- ----------------------------------------------------------------------------
-- (0b) CONTRÔLE DES DOUBLONS : couples (code établissement, n° ticket) présents plusieurs fois.
--      Ils ne sont comptés qu'une fois dans les requêtes (1) et (2).
--      nb_factures_certifiees >= 2 : ticket certifié plusieurs fois par la FNE (vrai doublon FNE).
--      nb_factures_certifiees <= 1 : simple doublon dans la table, sans impact FNE.
--      nb_modes > 1 : le même ticket porte des modes de paiement différents (à examiner).
-- ----------------------------------------------------------------------------
WITH doublons AS (
    SELECT TRIM(f.code_etablissement) AS code, TRIM(t.num_ticket) AS num_ticket,
           COUNT(*) AS nb_lignes,
           COUNT(DISTINCT t.mode_paiement) AS nb_modes,
           COUNT(DISTINCT f.id) AS nb_fichiers,
           STRING_AGG(t.mode_paiement || ' = ' || COALESCE(t.montant_ttc, 0), ' | ' ORDER BY t.id) AS lignes
    FROM tickets_vente_zino t
    JOIN fichiers_source f ON f.nom_fichier = t.nom_fichier_source
    WHERE t.date_vente = DATE '2026-11-10'
      AND t.num_ticket IS NOT NULL AND f.code_etablissement IS NOT NULL
    GROUP BY TRIM(f.code_etablissement), TRIM(t.num_ticket)
    HAVING COUNT(*) > 1
)
SELECT d.code, d.num_ticket, d.nb_lignes, d.nb_modes, d.nb_fichiers, d.lignes,
       (SELECT COUNT(*) FROM factures_hlh h
         JOIN fichiers_source f2 ON f2.nom_fichier = h.automatisation_file_name
        WHERE h.num_facture LIKE 'ZINO\_' || d.num_ticket || '\_%'
          AND TRIM(f2.code_etablissement) = d.code
          AND h.reference IS NOT NULL
          AND COALESCE(h.isdelete, FALSE) = FALSE) AS nb_factures_certifiees
FROM doublons d
ORDER BY nb_factures_certifiees DESC, d.code, d.num_ticket;

-- ----------------------------------------------------------------------------
-- (1) RÉPARTITION PAR BOUTIQUE
-- ----------------------------------------------------------------------------
WITH params AS (
    SELECT DATE '2026-11-10' AS date_cible
),
-- 1) Tickets de la date, dédoublonnés, rattachés à leur boutique et classés par mode
tickets AS (
    SELECT DISTINCT ON (TRIM(f.code_etablissement), TRIM(t.num_ticket))
           TRIM(f.code_etablissement) AS code_boutique,
           TRIM(t.num_ticket)         AS num_ticket,
           COALESCE(t.montant_ttc, 0) AS montant_ttc,
           CASE
               WHEN t.mode_paiement ILIKE '%cadeau%'                                   THEN 'AUTRE'
               WHEN t.mode_paiement ILIKE '%orange%'                                   THEN 'ORANGE'
               WHEN t.mode_paiement ILIKE '%wave%'                                     THEN 'WAVE'
               WHEN t.mode_paiement ~* '(mobile|mtn|moov|money)'                       THEN 'MOBILE_AUTRE'
               WHEN t.mode_paiement ~* '(carte|bancaire|card)'                         THEN 'CARTE'
               ELSE 'AUTRE'
           END AS mode
    FROM tickets_vente_zino t
    JOIN fichiers_source f ON f.nom_fichier = t.nom_fichier_source
    CROSS JOIN params p
    WHERE t.date_vente = p.date_cible
      AND t.num_ticket IS NOT NULL
      AND f.code_etablissement IS NOT NULL
    ORDER BY TRIM(f.code_etablissement), TRIM(t.num_ticket), t.id
),
-- 2) Libellés des boutiques (ceux du fichier de ventes)
boutiques(code_boutique, libelle) AS (
    VALUES ('100','100 RDJ ZINO'), ('101','101 RDJ CAVE JOUR'), ('102','102 RDJ CAVE NUIT'),
           ('105','105 RDJ PARFUMERIE'), ('200','200 CN ZINO'), ('202','202 CN CAVE'),
           ('300','300 CS HORLOGERIE'), ('301','301 CS CUIR'), ('302','302 CS SWAROVSKI'),
           ('303','303 CS MAC'), ('304','304 CS PARFUMERIE'), ('305','305 CS MONTBLANC'),
           ('306','306 CS SWATCH'), ('307','307 CS FESTINA'), ('308','308 CS CAVE'),
           ('350','350 Z4 CAVE'), ('400','400 COSMOS ZINO'), ('600','600 SOFITEL CAVE'),
           ('601','601 SOFITEL PARFUMERIE'), ('700','700 PLATEAU ZINO')
),
-- 3) Agrégation par boutique
par_boutique AS (
    SELECT code_boutique,
           COUNT(*) FILTER (WHERE mode = 'CARTE')                                   AS nb_carte,
           COALESCE(SUM(montant_ttc) FILTER (WHERE mode = 'CARTE'), 0)              AS carte_bancaire,
           COUNT(*) FILTER (WHERE mode = 'ORANGE')                                  AS nb_orange,
           COALESCE(SUM(montant_ttc) FILTER (WHERE mode = 'ORANGE'), 0)             AS orange_money,
           COUNT(*) FILTER (WHERE mode = 'WAVE')                                    AS nb_wave,
           COALESCE(SUM(montant_ttc) FILTER (WHERE mode = 'WAVE'), 0)               AS wave,
           COUNT(*) FILTER (WHERE mode IN ('ORANGE','WAVE','MOBILE_AUTRE'))         AS nb_mobile_money,
           COALESCE(SUM(montant_ttc) FILTER (WHERE mode IN ('ORANGE','WAVE','MOBILE_AUTRE')), 0) AS mobile_money
    FROM tickets
    GROUP BY code_boutique
),
resultat AS (
    SELECT COALESCE(b.libelle, p.code_boutique) AS boutique,
           COALESCE(p.nb_carte, 0) AS nb_carte,         COALESCE(p.carte_bancaire, 0) AS carte_bancaire,
           COALESCE(p.nb_orange, 0) AS nb_orange,       COALESCE(p.orange_money, 0) AS orange_money,
           COALESCE(p.nb_wave, 0) AS nb_wave,           COALESCE(p.wave, 0) AS wave,
           COALESCE(p.nb_mobile_money, 0) AS nb_mm,     COALESCE(p.mobile_money, 0) AS mobile_money
    FROM par_boutique p
    FULL JOIN boutiques b ON b.code_boutique = p.code_boutique
)
SELECT boutique AS "BOUTIQUE", (SELECT date_cible FROM params) AS "DATE",
       nb_carte AS "Nb tickets carte", carte_bancaire AS "Carte Bancaire Franc CFA",
       nb_orange AS "Nb tickets Orange", orange_money AS "Orange Money",
       nb_wave AS "Nb tickets Wave", wave AS "Wave",
       nb_mm AS "Nb tickets mobile money", mobile_money AS "Mobile money (Orange + Wave)",
       carte_bancaire + mobile_money AS "TOTAL carte + mobile money"
FROM (
    SELECT 0 AS ordre, r.* FROM resultat r
    UNION ALL
    SELECT 1, 'TOTAL', SUM(nb_carte), SUM(carte_bancaire), SUM(nb_orange), SUM(orange_money),
           SUM(nb_wave), SUM(wave), SUM(nb_mm), SUM(mobile_money)
    FROM resultat
) x
ORDER BY ordre, boutique;

-- ----------------------------------------------------------------------------
-- (2) DÉTAIL TICKET PAR TICKET (carte et mobile money), avec la facture FNE correspondante :
--     la colonne « reference_fne » permet le croisement avec l'export FNE (colonne « Référence »).
-- ----------------------------------------------------------------------------
WITH params AS (SELECT DATE '2026-11-10' AS date_cible),
tickets AS (
    SELECT DISTINCT ON (TRIM(f.code_etablissement), TRIM(t.num_ticket))
           TRIM(f.code_etablissement) AS code_boutique,
           TRIM(t.num_ticket)         AS num_ticket,
           t.mode_paiement,
           COALESCE(t.montant_ttc, 0) AS montant_ttc,
           CASE
               WHEN t.mode_paiement ILIKE '%cadeau%'            THEN 'AUTRE'
               WHEN t.mode_paiement ~* '(orange|wave|mobile|mtn|moov|money)' THEN 'MOBILE MONEY'
               WHEN t.mode_paiement ~* '(carte|bancaire|card)'  THEN 'CARTE BANCAIRE'
               ELSE 'AUTRE'
           END AS famille
    FROM tickets_vente_zino t
    JOIN fichiers_source f ON f.nom_fichier = t.nom_fichier_source
    CROSS JOIN params p
    WHERE t.date_vente = p.date_cible AND t.num_ticket IS NOT NULL AND f.code_etablissement IS NOT NULL
    ORDER BY TRIM(f.code_etablissement), TRIM(t.num_ticket), t.id
)
SELECT t.code_boutique, t.num_ticket, t.mode_paiement, t.famille, t.montant_ttc,
       fa.num_facture, fa.reference AS reference_fne,
       CASE WHEN fa.reference IS NOT NULL THEN 'CERTIFIÉ FNE' ELSE 'NON CERTIFIÉ' END AS statut_fne
FROM tickets t
LEFT JOIN LATERAL (
    SELECT h.num_facture, h.reference
    FROM factures_hlh h
    JOIN fichiers_source f2 ON f2.nom_fichier = h.automatisation_file_name
    WHERE h.num_facture LIKE 'ZINO\_' || t.num_ticket || '\_%'
      AND TRIM(f2.code_etablissement) = t.code_boutique
      AND COALESCE(h.isdelete, FALSE) = FALSE
      AND h.reference IS NOT NULL
    ORDER BY h.id
    LIMIT 1
) fa ON TRUE
WHERE t.famille <> 'AUTRE'
ORDER BY t.code_boutique, t.famille, LPAD(t.num_ticket, 12, '0');

package com.elpandor.hlh.modules.impressionzino.application;

import com.elpandor.hlh.modules.impressionzino.application.dto.TicketAImprimer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Conventions des jobs « facture A4 » : type de document, numéro de job, contenu. */
public final class FactureA4Payload {

    /** Type de document du job ; l'agent s'en sert pour choisir imprimante et mode de rendu. */
    public static final String TYPE_DOCUMENT = "FACTURE_A4";

    /** Suffixe ajouté au numéro de facture : la contrainte d'unicité de {@code print_jobs} porte sur ce numéro. */
    public static final String SUFFIXE = "_A4";

    private static final String TYPE_VENTE = "FACTURE_VENTE";
    private static final String TYPE_AVOIR = "FACTURE_AVOIR";

    private FactureA4Payload() {
    }

    /** Factures de vente et avoirs dont on possède la réponse FNE ont une version A4. */
    public static boolean eligible(TicketAImprimer ticket) {
        return (TYPE_VENTE.equals(ticket.typeDocument()) || TYPE_AVOIR.equals(ticket.typeDocument()))
                && ticket.reponseFne() != null && !ticket.reponseFne().isBlank();
    }

    /** Numéro du job A4 ; {@code rang} > 1 pour une réimpression (A4, A4_2, A4_3...). */
    public static String numeroJob(String numeroFacture, int rang) {
        return numeroFacture + SUFFIXE + (rang > 1 ? "_" + rang : "");
    }

    /** Contenu du job : la réponse FNE de la facture, dont le PDF est rendu à la demande de l'agent. */
    public static String construire(String numeroFacture, String reponseFne, ObjectMapper mapper) {
        return construire(numeroFacture, reponseFne, null, mapper);
    }

    /** Idem, avec la référence de la facture d'origine pour un avoir. */
    public static String construire(String numeroFacture, String reponseFne, String factureInitiale, ObjectMapper mapper) {
        try {
            ObjectNode racine = mapper.createObjectNode();
            racine.put("numeroFacture", numeroFacture);
            if (factureInitiale != null && !factureInitiale.isBlank()) {
                racine.put("factureInitiale", factureInitiale);
            }
            racine.set("fneResponse", mapper.readTree(reponseFne));
            return mapper.writeValueAsString(racine);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Réponse FNE illisible pour la facture " + numeroFacture, e);
        }
    }

    /** Réponse FNE (JSON) contenue dans le payload d'un job A4. */
    public static String reponseFne(String payloadJson, ObjectMapper mapper) {
        try {
            JsonNode noeud = mapper.readTree(payloadJson).path("fneResponse");
            if (noeud.isMissingNode() || noeud.isNull()) {
                throw new IllegalStateException("Job A4 sans réponse FNE");
            }
            return mapper.writeValueAsString(noeud);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Payload du job A4 illisible", e);
        }
    }

    /** Référence de la facture d'origine (avoir), ou {@code null}. */
    public static String factureInitiale(String payloadJson, ObjectMapper mapper) {
        try {
            String v = mapper.readTree(payloadJson).path("factureInitiale").asText(null);
            return v == null || v.isBlank() ? null : v;
        } catch (JsonProcessingException e) {
            return null;
        }
    }
}

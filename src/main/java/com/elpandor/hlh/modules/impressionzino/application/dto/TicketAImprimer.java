package com.elpandor.hlh.modules.impressionzino.application.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * Ticket prêt à être imprimé : une facture acceptée par la FNE, déjà sérialisée au format
 * attendu par l'agent d'impression (JSON du {@code FactureDto} de l'application desktop).
 *
 * @param numeroFacture numéro de facture (clé d'idempotence du job d'impression)
 * @param typeDocument  type de document, ex. {@code FACTURE_VENTE}
 * @param payloadJson   JSON complet du ticket (lignes, totaux, référence et lien FNE...)
 * @param reponseFne    réponse brute de la FNE (JSON), nécessaire à la facture A4 optionnelle ; {@code null} si
 *                      inconnue. Jamais sérialisée dans les réponses de l'API.
 * @param factureInitiale référence FNE de la facture d'origine, pour un avoir ({@code null} sinon)
 */
public record TicketAImprimer(String numeroFacture, String typeDocument, String payloadJson,
                              @JsonIgnore String reponseFne, @JsonIgnore String factureInitiale) {

    public TicketAImprimer(String numeroFacture, String typeDocument, String payloadJson) {
        this(numeroFacture, typeDocument, payloadJson, null, null);
    }

    public TicketAImprimer(String numeroFacture, String typeDocument, String payloadJson, String reponseFne) {
        this(numeroFacture, typeDocument, payloadJson, reponseFne, null);
    }
}

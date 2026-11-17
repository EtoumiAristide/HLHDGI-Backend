package com.elpandor.hlh.modules.hlh.model.dto;

import lombok.Value;

/**
 * Informations du vendeur imprimées dans l'en-tête de la facture A4. Ce ne sont pas des données renvoyées par la
 * FNE : elles viennent de la configuration ({@code impression.facture-a4.vendeur.*}). Toute valeur peut être vide.
 * <p>
 * Classe à accesseurs {@code getX()} (et non un {@code record}) : le gabarit Thymeleaf lit ces propriétés par SpEL.
 */
@Value
public class FactureEmetteur {
    String raisonSociale;
    String ncc;
    String regime;
    String centreImpots;
    String rccm;
    String referencesBancaires;
    String etablissement;
    String adresse;
    String telephone;
    String email;
    String nomVendeur;
    /** Logo de l'entreprise, déjà encodé en {@code data:image/...;base64,...} (vide : pas de logo). */
    String logoDataUri;
    /** Badge « Facture normalisée électronique », encodé de la même façon. */
    String badgeFneDataUri;
}

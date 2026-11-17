package com.elpandor.hlh.modules.impressionzino.application;

import com.elpandor.hlh.modules.hlh.model.dto.FactureEmetteur;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.Base64;
import java.util.Locale;

/**
 * Informations du vendeur de la facture A4 (valeurs de REPLI : l'organisation, l'établissement et le point de vente
 * ont la priorité, voir {@link FactureA4Service}), lues dans {@code impression.facture-a4.vendeur.*}, par défaut ou
 * propres à un NCC ({@code impression.facture-a4.vendeur.<NCC>.*}).
 * <p>
 * L'activation de la facture A4 se règle par agent (poste), pas ici.
 */
@Slf4j
@Component
public class FactureA4Settings {

    private static final String PREFIXE = "impression.facture-a4.vendeur.";

    private final Environment environment;
    private final DefaultResourceLoader chargeur = new DefaultResourceLoader();

    public FactureA4Settings(Environment environment) {
        this.environment = environment;
    }

    /** Vendeur à imprimer pour ce NCC (valeurs propres au NCC, sinon valeurs par défaut). */
    public FactureEmetteur emetteur(String ncc, String raisonSocialeParDefaut) {
        String raison = valeur(ncc, "raison-sociale");
        return new FactureEmetteur(
                raison != null ? raison : raisonSocialeParDefaut,
                ncc,
                valeur(ncc, "regime"),
                valeur(ncc, "centre-impots"),
                valeur(ncc, "rccm"),
                valeur(ncc, "references-bancaires"),
                valeur(ncc, "etablissement"),
                valeur(ncc, "adresse"),
                valeur(ncc, "telephone"),
                valeur(ncc, "email"),
                valeur(ncc, "nom-vendeur"),
                image(valeur(ncc, "logo")),
                image(valeurOu(ncc, "badge-fne", "classpath:facture-a4/badge-fne.png")));
    }

    private String valeurOu(String ncc, String cle, String parDefaut) {
        String v = valeur(ncc, cle);
        return v != null ? v : parDefaut;
    }

    /** Image encodée en data URI (png ou jpg selon l'extension du nom). */
    public static String dataUri(byte[] contenu, String nomFichier) {
        String nom = nomFichier == null ? "" : nomFichier.toLowerCase(Locale.ROOT);
        String type = nom.endsWith(".png") ? "image/png" : "image/jpeg";
        return "data:" + type + ";base64," + Base64.getEncoder().encodeToString(contenu);
    }

    private String valeur(String ncc, String cle) {
        String v = null;
        if (ncc != null && !ncc.isBlank()) {
            v = environment.getProperty(PREFIXE + ncc.trim().toUpperCase(Locale.ROOT) + "." + cle);
        }
        if (v == null || v.isBlank()) {
            v = environment.getProperty(PREFIXE + cle);
        }
        return v == null || v.isBlank() ? null : v.trim();
    }

    /** Image (classpath: ou file:) encodée en data URI ; {@code null} si absente ou illisible (la facture sort sans). */
    private String image(String emplacement) {
        if (emplacement == null) {
            return null;
        }
        try {
            Resource ressource = chargeur.getResource(emplacement);
            if (!ressource.exists()) {
                log.warn("Image de facture A4 introuvable : {}", emplacement);
                return null;
            }
            try (InputStream in = ressource.getInputStream()) {
                return dataUri(in.readAllBytes(), emplacement);
            }
        } catch (Exception e) {
            log.warn("Image de facture A4 illisible ({}) : {}", emplacement, e.getMessage());
            return null;
        }
    }
}

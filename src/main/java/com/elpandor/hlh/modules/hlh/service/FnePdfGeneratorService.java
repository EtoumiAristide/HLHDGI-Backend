package com.elpandor.hlh.modules.hlh.service;

import com.elpandor.hlh.modules.hlh.model.dto.FactureEmetteur;
import com.elpandor.hlh.modules.hlh.model.dto.FneResponse;
import com.elpandor.hlh.modules.hlh.model.dto.InvoiceDto;
import com.elpandor.hlh.modules.hlh.model.dto.ItemDto;
import com.elpandor.hlh.modules.hlh.model.dto.TaxDto;
import com.elpandor.hlh.modules.parametrage.organisations.dto.OrganisationDto;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.io.ByteArrayOutputStream;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Génère la facture FNE au format A4 (PDF) à partir de la réponse de la FNE : mêmes données et même mise en page
 * que le PDF produit par la page de vérification du QR code.
 */
@Service
public class FnePdfGeneratorService {

    private static final char ESPACE_INSECABLE = '\u00A0';

    private final TemplateEngine templateEngine;
    private final QrCodeGenerator qrCodeGenerator;

    public FnePdfGeneratorService(TemplateEngine templateEngine, QrCodeGenerator qrCodeGenerator) {
        this.templateEngine = templateEngine;
        this.qrCodeGenerator = qrCodeGenerator;
    }

    /** Conservé pour {@code POST /pdf} : vendeur réduit à ce que contient l'organisation. */
    public byte[] genererPdf(FneResponse fne, OrganisationDto organisation) throws Exception {
        FactureEmetteur emetteur = new FactureEmetteur(
                organisation != null ? organisation.getRaisonSocial() : null,
                organisation != null ? organisation.getNumcc() : fne.ncc(),
                null, null, null, null, null, null, null, null, null, null, null);
        return genererPdf(fne, emetteur);
    }

    public byte[] genererPdf(FneResponse fne, FactureEmetteur emetteur) throws Exception {
        return genererPdf(fne, emetteur, null);
    }

    /**
     * @param factureInitiale référence de la facture d'origine : à renseigner pour un avoir (titre « Facture
     *                        d'avoir » et mention « Facture initiale »)
     */
    public byte[] genererPdf(FneResponse fne, FactureEmetteur emetteur, String factureInitiale) throws Exception {
        if (fne == null || fne.invoice() == null) {
            throw new IllegalArgumentException("Réponse FNE sans facture : impossible de générer le PDF");
        }
        InvoiceDto invoice = fne.invoice();
        List<ItemDto> items = invoice.items() != null ? invoice.items() : List.of();
        boolean prixUnitaire = montantsSontDesPrixUnitaires(items, invoice.totalBeforeTaxes());

        Context ctx = new Context();
        ctx.setVariable("emetteur", emetteur);
        ctx.setVariable("reference", fne.reference());
        // Les références d'avoir commencent par « A » (ex. A1733438Y2600000073), celles des ventes par le NCC
        boolean avoir = !vide(factureInitiale) || (fne.reference() != null && fne.reference().matches("^A\\d.*"));
        ctx.setVariable("titre", avoir ? "Facture d'avoir N° " : "Facture de vente N° ");
        ctx.setVariable("factureInitiale", vide(factureInitiale) ? null : factureInitiale);
        ctx.setVariable("dateHeure", formaterDate(invoice.date()));
        ctx.setVariable("modePaiement", libellePaiement(invoice.paymentMethod()));
        ctx.setVariable("pointDeVente", invoice.clientPointOfSale());
        ctx.setVariable("commercialMessage", vide(invoice.commercialMessage()) ? null : invoice.commercialMessage());
        ctx.setVariable("clientNom", invoice.clientCompanyName());
        ctx.setVariable("clientNcc", invoice.clientNcc());
        ctx.setVariable("clientRegime", invoice.clientTaxRegime());

        ctx.setVariable("lignes", construireLignes(items, prixUnitaire));
        // Remise : « TOTAL HT » est le brut (prix unitaire x quantité), « TOTAL HT APRÈS REMISE » le net, et la TVA
        // se calcule sur le net (même présentation que la page FNE).
        double brut = 0;
        double net = 0;
        for (ItemDto item : items) {
            brut += montantBrut(item, prixUnitaire);
            net += montantLigne(item, prixUnitaire);
        }
        boolean avecRemise = brut - net > 0.5;
        double totalHt = invoice.totalBeforeTaxes();
        double htApresRemise = invoice.totalBeforeTaxes();
        if (avecRemise) {
            // Les totaux de la FNE font foi quand ils concordent avec les lignes (à 1 FCFA près d'arrondi)
            totalHt = Math.abs(invoice.totalBeforeTaxes() - brut) <= 1 ? invoice.totalBeforeTaxes() : brut;
            htApresRemise = Math.abs(invoice.totalBeforeTaxes() - net) <= 1 ? invoice.totalBeforeTaxes() : net;
        }
        ctx.setVariable("avecRemise", avecRemise);
        ctx.setVariable("totalHt", montant(totalHt));
        ctx.setVariable("remise", montant(totalHt - htApresRemise));
        ctx.setVariable("totalHtApresRemise", montant(htApresRemise));
        ctx.setVariable("totalTva", montant(invoice.vatAmount()));
        ctx.setVariable("totalTtc", montant(htApresRemise + invoice.vatAmount()));
        ctx.setVariable("autresTaxes", montant(invoice.totalCustomTaxes()));
        ctx.setVariable("timbre", montant(invoice.fiscalStamp()));
        ctx.setVariable("avecTimbre", invoice.fiscalStamp() != 0);
        ctx.setVariable("totalAPayer", montant(invoice.totalDue()));
        ctx.setVariable("resume", construireResumeTaxes(items, prixUnitaire));

        ctx.setVariable("qrCodeBase64", fne.token() != null ? qrCodeGenerator.genererQrCodeBase64(fne.token()) : null);

        String html = templateEngine.process("facture-fne", ctx);

        ByteArrayOutputStream os = new ByteArrayOutputStream();
        PdfRendererBuilder builder = new PdfRendererBuilder();
        builder.useFastMode();
        // Toutes les images sont intégrées (data URI) : aucune ressource externe à résoudre
        builder.withHtmlContent(html, null);
        builder.toStream(os);
        builder.run();
        return os.toByteArray();
    }

    // ------------------------------------------------------------------ lignes et résumé

    /** Une ligne de tableau déjà formatée (le gabarit n'a aucun calcul à faire). */
    @lombok.Value
    public static class LigneView {
        String reference;
        String designation;
        String prixUnitaire;
        String quantite;
        String unite;
        String taxes;
        String remise;
        String montantHt;
    }

    /** Une ligne du résumé par catégorie de taxe. */
    @lombok.Value
    public static class ResumeView {
        String categorie;
        String sousTotal;
        String taux;
        String totalTaxes;
    }

    /**
     * Dans la réponse FNE, {@code amount} d'une ligne est le prix unitaire HT (requête rejouée) ; on vérifie sur le total
     * HT de la facture plutôt que de le supposer : la lecture qui retombe sur {@code totalBeforeTaxes} l'emporte.
     */
    static boolean montantsSontDesPrixUnitaires(List<ItemDto> items, double totalHt) {
        double commeMontantLigne = 0;
        double netUnitaire = 0;
        double brutUnitaire = 0;
        for (ItemDto item : items) {
            commeMontantLigne += item.amount();
            netUnitaire += montantLigne(item, true);
            brutUnitaire += montantBrut(item, true);
        }
        // Le total HT de la FNE peut être avant ou après remise : on retient la lecture la plus proche des deux
        double ecartUnitaire = Math.min(Math.abs(netUnitaire - totalHt), Math.abs(brutUnitaire - totalHt));
        return ecartUnitaire <= Math.abs(commeMontantLigne - totalHt);
    }

    /** Montant net de remise d'une ligne. */
    static double montantLigne(ItemDto item, boolean prixUnitaire) {
        if (!prixUnitaire) {
            return item.amount();
        }
        double remise = item.discount() > 0 ? (1 - item.discount() / 100.0) : 1;
        return arrondi(montantBrut(item, true) * remise);
    }

    /** Montant avant remise d'une ligne (colonne « Montant HT » de la page FNE). */
    static double montantBrut(ItemDto item, boolean prixUnitaire) {
        if (!prixUnitaire) {
            return item.amount();
        }
        return arrondi(item.amount() * (item.quantity() == 0 ? 1 : item.quantity()));
    }

    private List<LigneView> construireLignes(List<ItemDto> items, boolean prixUnitaire) {
        List<LigneView> lignes = new ArrayList<>();
        for (ItemDto item : items) {
            double quantite = item.quantity() == 0 ? 1 : item.quantity();
            double montant = montantBrut(item, prixUnitaire);
            double pu = prixUnitaire ? item.amount() : item.amount() / quantite;
            lignes.add(new LigneView(
                    texte(item.reference()), texte(item.description()), montant(pu), nombre(quantite),
                    texte(item.measurementUnit()), libelleTaxes(item.taxes()), nombre(item.discount()), montant(montant)));
        }
        return lignes;
    }

    private String libelleTaxes(List<TaxDto> taxes) {
        if (taxes == null || taxes.isEmpty()) {
            return "";
        }
        List<String> parties = new ArrayList<>();
        for (TaxDto taxe : taxes) {
            parties.add(texte(taxe.name()) + " (" + nombre(taxe.amount()) + ")");
        }
        return String.join(", ", parties);
    }

    private List<ResumeView> construireResumeTaxes(List<ItemDto> items, boolean prixUnitaire) {
        Map<String, double[]> parCategorie = new LinkedHashMap<>();   // clé : nom de taxe ; [sous-total, taux]
        for (ItemDto item : items) {
            if (item.taxes() == null) {
                continue;
            }
            double montant = montantLigne(item, prixUnitaire);
            for (TaxDto taxe : item.taxes()) {
                double[] cumul = parCategorie.computeIfAbsent(texte(taxe.name()), k -> new double[]{0, taxe.amount()});
                cumul[0] += montant;
            }
        }
        List<ResumeView> resume = new ArrayList<>();
        parCategorie.forEach((nom, v) -> resume.add(new ResumeView(
                libelleCategorie(nom, v[1]), montant(v[0]), nombre(v[1]) + "%", montant(v[0] * v[1] / 100.0))));
        return resume;
    }

    /** Libellés officiels des catégories de TVA, tels qu'imprimés par la page FNE. */
    private String libelleCategorie(String nom, double taux) {
        String t = String.format(Locale.FRANCE, "%05.2f", taux) + "%";
        return switch (nom.toUpperCase(Locale.ROOT)) {
            case "TVA" -> "TVA normal - TVA sur HT " + t + " - A";
            case "TVAB" -> "TVA réduit - TVA sur HT " + t + " - B";
            case "TVAC" -> "TVA exo.conv - TVA sur HT " + t + " - C";
            case "TVAD" -> "TVA exonération légale - TVA sur HT " + t + " - D";
            default -> nom;
        };
    }

    // ------------------------------------------------------------------ formats

    /** Arrondi à l'entier supérieur dès 0,5 (0,5 -> 1 ; 2,5 -> 3), et non à l'entier pair. */
    static double arrondi(double valeur) {
        // Passage par 6 décimales : neutralise le bruit des flottants (ex. 1372.4999999999998 pour 1372,5)
        return java.math.BigDecimal.valueOf(valeur).setScale(6, java.math.RoundingMode.HALF_UP)
                .setScale(0, java.math.RoundingMode.HALF_UP).doubleValue();
    }

    /** Montant en FCFA : entier arrondi dès 0,5. */
    private static String montant(double valeur) {
        return nombre(arrondi(valeur));
    }

    /** Quantité, taux, remise : entiers tels quels, sinon jusqu'à 3 décimales (arrondi dès 0,5). */
    private static String nombre(double valeur) {
        DecimalFormatSymbols symboles = new DecimalFormatSymbols(Locale.FRANCE);
        symboles.setGroupingSeparator(ESPACE_INSECABLE);
        symboles.setDecimalSeparator(',');
        DecimalFormat format = new DecimalFormat(Math.abs(valeur - Math.rint(valeur)) < 0.0005 ? "#,##0" : "#,##0.###", symboles);
        format.setRoundingMode(java.math.RoundingMode.HALF_UP);
        return format.format(valeur);
    }

    private static String formaterDate(String isoDate) {
        if (vide(isoDate)) {
            return "";
        }
        try {
            return OffsetDateTime.parse(isoDate).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"));
        } catch (RuntimeException e) {
            return isoDate;
        }
    }

    private static String libellePaiement(String code) {
        if (code == null) {
            return "";
        }
        return switch (code.toLowerCase(Locale.ROOT).replace('_', '-')) {
            case "cash" -> "Espèces";
            case "card" -> "Carte bancaire";
            case "mobile-money" -> "Mobile-Money";
            case "cheque" -> "Chèque";
            case "transfer" -> "Virement";
            case "deferred" -> "A terme";
            default -> code;
        };
    }

    private static boolean vide(String s) {
        return s == null || s.isBlank() || "null".equalsIgnoreCase(s.trim());
    }

    private static String texte(String s) {
        return vide(s) ? "" : s;
    }
}

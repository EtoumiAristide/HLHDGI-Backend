package com.elpandor.hlh.modules.impressionzino.application;

import com.elpandor.hlh.modules.hlh.model.Facture;
import com.elpandor.hlh.modules.hlh.model.dto.FactureEmetteur;
import com.elpandor.hlh.modules.hlh.model.dto.FneResponse;
import com.elpandor.hlh.modules.hlh.repository.FactureRepository;
import com.elpandor.hlh.modules.hlh.service.FnePdfGeneratorService;
import com.elpandor.hlh.modules.impressionzino.application.dto.TicketAImprimer;
import com.elpandor.hlh.modules.impressionzino.infrastructure.PrintJobEntity;
import com.elpandor.hlh.modules.impressionzino.infrastructure.PrintJobJpaRepository;
import com.elpandor.hlh.common.service.FileStorageService;
import com.elpandor.hlh.modules.parametrage.organisations.dto.EtablissementDto;
import com.elpandor.hlh.modules.parametrage.organisations.dto.OrganisationDto;
import com.elpandor.hlh.modules.parametrage.organisations.dto.PointVenteDto;
import com.elpandor.hlh.modules.parametrage.organisations.service.PointVenteService;
import com.elpandor.hlh.modules.parametrage.organisations.service.OrganisationService;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Facture FNE au format A4 : rendu du PDF et création des jobs d'impression correspondants (impression à la demande).
 * L'impression automatique, elle, est déclenchée par {@link PrintJobService#planifier}.
 */
@Slf4j
@Service
public class FactureA4Service {

    private final FnePdfGeneratorService generateur;
    private final FactureA4Settings settings;
    private final OrganisationService organisationService;
    private final FactureRepository factureRepository;
    private final PrintJobJpaRepository jobs;
    private final PrintJobService printJobService;
    private final ObjectMapper mapper;
    private final PointVenteService pointVenteService;
    private final FileStorageService fileStorageService;

    public FactureA4Service(FnePdfGeneratorService generateur, FactureA4Settings settings,
                            OrganisationService organisationService, FactureRepository factureRepository,
                            PrintJobJpaRepository jobs, PrintJobService printJobService, ObjectMapper mapper,
                            PointVenteService pointVenteService, FileStorageService fileStorageService) {
        this.generateur = generateur;
        this.settings = settings;
        this.organisationService = organisationService;
        this.factureRepository = factureRepository;
        this.jobs = jobs;
        this.printJobService = printJobService;
        this.pointVenteService = pointVenteService;
        this.fileStorageService = fileStorageService;
        this.mapper = mapper.copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    // ------------------------------------------------------------------ rendu

    /** PDF A4 d'une réponse FNE (JSON brut tel que renvoyé par la FNE et stocké dans {@code reponse_fne}). */
    public byte[] rendre(String reponseFneJson, String factureInitiale) {
        try {
            FneResponse fne = mapper.readValue(reponseFneJson, FneResponse.class);
            return generateur.genererPdf(fne, emetteur(fne), factureInitiale);
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            log.error("Génération de la facture A4 impossible : {}", e.getMessage(), e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Génération de la facture A4 impossible : " + e.getMessage());
        }
    }

    /** PDF d'un job {@code FACTURE_A4}, rendu à la demande de l'agent (le contenu ne change jamais entre deux essais). */
    public byte[] rendrePourJob(PrintJobEntity job) {
        return rendre(FactureA4Payload.reponseFne(job.getPayloadJson(), mapper),
                FactureA4Payload.factureInitiale(job.getPayloadJson(), mapper));
    }

    /** PDF d'une facture déjà émise (aperçu administrateur). */
    public byte[] rendrePourFacture(String numeroFacture) {
        return rendre(reponseFneStockee(numeroFacture), factureInitialeStockee(numeroFacture));
    }

    /**
     * Vendeur imprimé en en-tête. Chaque champ prend, dans l'ordre : le point de vente, l'établissement, l'organisation
     * (écrans de paramétrage), puis la configuration {@code impression.facture-a4.vendeur.*}. Le logo est celui de
     * l'organisation.
     */
    private FactureEmetteur emetteur(FneResponse fne) {
        String ncc = fne.ncc();
        PointVenteDto pdv = null;
        try {
            String nomPdv = fne.invoice() != null ? fne.invoice().clientPointOfSale() : null;
            pdv = nomPdv == null || nomPdv.isBlank() ? null : pointVenteService.findByNom(nomPdv.trim());
        } catch (Exception e) {
            log.debug("Point de vente introuvable pour la facture A4 : {}", e.getMessage());
        }
        EtablissementDto etab = pdv != null ? pdv.getEtablissement() : null;
        OrganisationDto org = etab != null ? etab.getOrganisation() : null;
        if (org == null) {
            try {
                org = ncc != null ? organisationService.findByNumcc(ncc) : null;
            } catch (Exception e) {
                log.debug("Organisation introuvable pour le NCC {} : {}", ncc, e.getMessage());
            }
        }

        FactureEmetteur repli = settings.emetteur(ncc, null);
        String logo = logoOrganisation(org);
        return new FactureEmetteur(
                premier(org != null ? org.getRaisonSocial() : null, repli.getRaisonSociale()),
                premier(org != null ? org.getNumcc() : null, ncc),
                premier(org != null ? org.getRegimeImposition() : null, repli.getRegime()),
                premier(org != null ? org.getCentreImpots() : null, repli.getCentreImpots()),
                premier(org != null ? org.getRccm() : null, repli.getRccm()),
                premier(etab != null ? etab.getReferencesBancaires() : null,
                        org != null ? org.getReferencesBancaires() : null, repli.getReferencesBancaires()),
                premier(etab != null ? etab.getNom() : null, repli.getEtablissement()),
                premier(pdv != null ? pdv.getAdresse() : null, etab != null ? etab.getAdresse() : null,
                        org != null ? org.getAdresse() : null, repli.getAdresse()),
                premier(pdv != null ? pdv.getTelephone() : null, etab != null ? etab.getTelephone() : null,
                        org != null ? org.getTelephone() : null, repli.getTelephone()),
                premier(etab != null ? etab.getEmail() : null, org != null ? org.getEmail() : null, repli.getEmail()),
                premier(pdv != null ? pdv.getNomVendeur() : null, repli.getNomVendeur()),
                logo != null ? logo : repli.getLogoDataUri(),
                repli.getBadgeFneDataUri());
    }

    /** Logo de l'organisation (fichier enregistré via l'écran Organisations), en data URI ; {@code null} si absent. */
    private String logoOrganisation(OrganisationDto org) {
        if (org == null || org.getLogo() == null || org.getLogo().isBlank()) {
            return null;
        }
        try {
            // Le DTO peut porter l'URL publique du logo : on ne garde que le nom du fichier
            String nom = org.getLogo().substring(org.getLogo().lastIndexOf('/') + 1);
            String minuscule = nom.toLowerCase(java.util.Locale.ROOT);
            if (!(minuscule.endsWith(".png") || minuscule.endsWith(".jpg") || minuscule.endsWith(".jpeg"))) {
                log.warn("Logo {} ignoré sur la facture A4 : seuls les formats PNG et JPG sont pris en charge", nom);
                return null;
            }
            try (java.io.InputStream in = fileStorageService.loadFileAsResource(nom).getInputStream()) {
                return FactureA4Settings.dataUri(in.readAllBytes(), nom);
            }
        } catch (Exception e) {
            log.warn("Logo de l'organisation illisible ({}) : {}", org.getLogo(), e.getMessage());
            return null;
        }
    }

    private static String premier(String... valeurs) {
        for (String v : valeurs) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ à la demande

    /**
     * Met en file l'impression A4 d'une facture déjà émise. Chaque appel crée un nouveau job (réimpression
     * possible) : l'agent ne réimprime jamais deux fois un même job.
     *
     * @param codeEtablissement poste cible ; par défaut celui du ticket déjà imprimé pour cette facture
     */
    public PrintJobEntity imprimerSurDemande(String numeroFacture, String codeEtablissement) {
        String reponseFne = reponseFneStockee(numeroFacture);

        String code = codeEtablissement;
        if (code == null || code.isBlank()) {
            code = jobs.findFirstByNumeroFacture(numeroFacture).map(PrintJobEntity::getCodeEtablissement)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Aucun ticket imprimé connu pour cette facture : préciser le code établissement (paramètre code)"));
        }

        int rang = 1;
        while (jobs.existsByNumeroFacture(FactureA4Payload.numeroJob(numeroFacture, rang))) {
            rang++;
        }
        String numeroJob = FactureA4Payload.numeroJob(numeroFacture, rang);
        int crees = printJobService.planifier(code, null, "A4_SUR_DEMANDE", List.of(new TicketAImprimer(
                numeroJob, FactureA4Payload.TYPE_DOCUMENT,
                FactureA4Payload.construire(numeroFacture, reponseFne, factureInitialeStockee(numeroFacture), mapper))));
        if (crees == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Job A4 non créé pour la facture " + numeroFacture);
        }
        log.info("Impression A4 demandée pour la facture {} (poste {}, job {})", numeroFacture, code, numeroJob);
        return jobs.findFirstByNumeroFacture(numeroJob).orElseThrow();
    }

    /**
     * Pour un avoir, référence FNE de la facture d'origine : à l'enregistrement d'un avoir, la réponse FNE de la
     * facture d'origine est conservée dans {@code data_send}. {@code null} pour une facture de vente.
     */
    private String factureInitialeStockee(String numeroFacture) {
        Facture facture = factureRepository.findFirstByNumFactureOrderByIdDesc(numeroFacture).orElse(null);
        if (facture == null || facture.getTypeFacture() != com.elpandor.hlh.modules.hlh.model.TypeFacture.FACTURE_AVOIR
                || facture.getDataSend() == null) {
            return null;
        }
        try {
            String reference = mapper.readTree(facture.getDataSend()).path("reference").asText(null);
            return reference == null || reference.isBlank() ? null : reference;
        } catch (Exception e) {
            log.debug("Facture initiale illisible pour l'avoir {} : {}", numeroFacture, e.getMessage());
            return null;
        }
    }

    private String reponseFneStockee(String numeroFacture) {
        Facture facture = factureRepository.findFirstByNumFactureOrderByIdDesc(numeroFacture).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Facture inconnue : " + numeroFacture));
        if (facture.getReponseFNE() == null || facture.getReponseFNE().isBlank()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "La facture " + numeroFacture + " n'a pas de réponse FNE enregistrée (non certifiée ?)");
        }
        return facture.getReponseFNE();
    }
}

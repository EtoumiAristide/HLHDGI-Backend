package com.elpandor.hlh.modules.automatisationzino.application.usecases;

import com.elpandor.hlh.modules.automatisationzino.application.dto.ResultatEnvoiFNE;
import com.elpandor.hlh.modules.automatisationzino.application.dto.TraiterTicketsZinoRequest;
import com.elpandor.hlh.modules.automatisationzino.application.dto.TraiterTicketsZinoResponse;
import com.elpandor.hlh.modules.automatisationzino.batch.processor.FichierProcessor;
import com.elpandor.hlh.modules.automatisationzino.domain.exception.EnvoiFNEException;
import com.elpandor.hlh.modules.automatisationzino.domain.model.FichierSource;
import com.elpandor.hlh.modules.automatisationzino.domain.repository.FichierSourceRepository;
import com.elpandor.hlh.modules.automatisationzino.infrastructure.parser.TicketVenteZino;
import com.elpandor.hlh.modules.automatisationzino.infrastructure.repositories.entity.TicketTraiteEntity;
import com.elpandor.hlh.modules.impressionzino.application.PrintJobService;
import com.elpandor.hlh.modules.impressionzino.application.dto.TicketAImprimer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Orchestration du même pipeline métier que le batch ({@code FichierProcessor}),
 * mais à partir de tickets déjà fournis en JSON (sans téléchargement ni parsing de fichier).
 * <p>
 * Étapes :
 * <ol>
 *   <li>Envoi à la FNE ({@link EnvoyerFactureZinoUseCase})</li>
 *   <li>Persistance des tickets + répartition paiements ({@link PersisterFactureUseCase})</li>
 *   <li>Historisation de l'envoi ({@link HistoriserEnvoiUseCase})</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TraiterTicketsZinoManuellementUseCase {

    private static final DateTimeFormatter NOM_SOURCE_FMT =
            DateTimeFormatter.ofPattern("'MANUEL_'yyyyMMdd_HHmmss_SSS");

    private final EnvoyerFactureZinoUseCase envoyerFactureZinoUseCase;
    private final PersisterFactureUseCase persisterFactureUseCase;
    private final HistoriserEnvoiUseCase historiserEnvoiUseCase;
    private final FichierProcessor processor;
    private final FichierSourceRepository fichierSourceRepository;
    private final PrintJobService printJobService;
    private final IdempotenceTicketService idempotenceTicketService;

    @Transactional
    public TraiterTicketsZinoResponse executer(TraiterTicketsZinoRequest request) {
        long startTime = System.currentTimeMillis();

        List<TicketVenteZino> tickets = request.getTickets();
        String nomFichierSource = resoudreNomFichierSource(request.getNomFichierSource());
        request.setNomFichierSource(nomFichierSource);
        log.info("Traitement manuel de {} tickets Zino (source: {})", tickets.size(), nomFichierSource);

        // Idempotence : un ticket (code établissement + numéro de ticket) n'est envoyé qu'une fois à la FNE
        String codeEtablissement = request.getCodeEtabblissement();
        IdempotenceTicketService.Reservation reservation =
                idempotenceTicketService.reserver(codeEtablissement, tickets, nomFichierSource);
        List<TicketVenteZino> aTraiter = reservation.aTraiter();
        List<TicketTraiteEntity> dejaTraites = reservation.dejaTraites();

        if (aTraiter.isEmpty()) {
            log.info("Tous les tickets ({}) sont déjà traités pour l'établissement {} : aucun envoi à la FNE",
                    dejaTraites.size(), codeEtablissement);
            return reponseTicketsDejaTraites(nomFichierSource, tickets.size(), dejaTraites, startTime);
        }
        request.setTickets(aTraiter);

        ResultatEnvoiFNE resultat = processor.manuelProcess(request);
        // Les tickets acceptés par la FNE sont confirmés ; les autres sont libérés (nouvel envoi possible)
        idempotenceTicketService.finaliser(codeEtablissement, aTraiter, resultat.getFacturesImprimables());

        // Impression asynchrone : on place les tickets dans la file du point de vente ; la réponse ci-dessous
        // (message au client appelant) n'attend pas l'impression physique.
        int ticketsEnFileImpression = planifierImpressions(request, nomFichierSource, resultat);

        long executionTime = System.currentTimeMillis() - startTime;

        List<Map<String, String>> liens = resultat.getLiensFactureFNE();
        String details = resultat.getDetails();
        if (!dejaTraites.isEmpty()) {
            liens = new ArrayList<>(liens != null ? liens : List.of());
            liens.addAll(liensDesTicketsDejaTraites(dejaTraites));
            details = (details != null ? details + " - " : "") + dejaTraites.size()
                    + " ticket(s) déjà traité(s), non renvoyé(s) à la FNE";
        }

        return TraiterTicketsZinoResponse.builder()
                .succes(resultat.isSucces())
                .message(resultat.getMessage())
                .nomFichierSource(nomFichierSource)
                .nombreTicketsRecus(tickets.size())
                .idTransaction(resultat.getIdTransaction())
                .codeErreur(resultat.getCodeErreur())
                .details(details)
                .tempsExecutionMs(executionTime)
                .liensFactureFNE(liens)
                .ticketsEnFileImpression(ticketsEnFileImpression)
                .build();

    }

    /**
     * Réponse quand tous les tickets de la requête ont déjà été traités : même forme et même message de succès
     * qu'un traitement nouveau, avec les références FNE d'origine (aucune nouvelle facture, aucune réimpression).
     */
    private TraiterTicketsZinoResponse reponseTicketsDejaTraites(String nomFichierSource, int nombreRecus,
                                                                 List<TicketTraiteEntity> dejaTraites, long startTime) {
        int n = dejaTraites.size();
        return TraiterTicketsZinoResponse.builder()
                .succes(true)
                .message(String.format("Envoi terminé: %d succès, 0 échecs sur %d factures", n, n))
                .nomFichierSource(nomFichierSource)
                .nombreTicketsRecus(nombreRecus)
                .idTransaction("ZINO-BATCH-" + System.currentTimeMillis())
                .details(String.format("Total tickets: %d, Factures générées: 0 - %d ticket(s) déjà traité(s), non renvoyé(s) à la FNE",
                        nombreRecus, n))
                .tempsExecutionMs(System.currentTimeMillis() - startTime)
                .liensFactureFNE(liensDesTicketsDejaTraites(dejaTraites))
                .ticketsEnFileImpression(0)
                .build();
    }

    private List<Map<String, String>> liensDesTicketsDejaTraites(List<TicketTraiteEntity> dejaTraites) {
        List<Map<String, String>> liens = new ArrayList<>();
        for (TicketTraiteEntity t : dejaTraites) {
            if (t.getReferenceFne() != null && t.getLienFne() != null) {
                Map<String, String> data = new HashMap<>();
                data.put("referenceFNE", t.getReferenceFne());
                data.put("lienFNE", t.getLienFne());
                liens.add(data);
            }
        }
        return liens;
    }

    /**
     * Crée un job d'impression par facture acceptée par la FNE (même si le lot est partiellement en échec : une
     * facture acceptée est un document fiscal réel dont le client attend le ticket).
     * <p>
     * Le code établissement est relu dans {@code fichiers_source}, où il a été enregistré à la réception de la
     * requête : c'est la clé de routage vers le poste du point de vente. Un incident ici ne doit jamais faire
     * échouer la réponse : les factures sont déjà émises, l'erreur est journalisée.
     */
    private int planifierImpressions(TraiterTicketsZinoRequest request, String nomFichierSource, ResultatEnvoiFNE resultat) {
        List<TicketAImprimer> aImprimer = resultat.getFacturesImprimables();
        if (aImprimer == null || aImprimer.isEmpty()) {
            return 0;
        }
        try {
            Optional<FichierSource> source = fichierSourceRepository.findByNomFichier(nomFichierSource);
            String codeEtablissement = source.map(FichierSource::getCodeEtabblissement)
                    .orElse(request.getCodeEtabblissement());
            Long fichierSourceId = source.map(FichierSource::getId).orElse(null);
            return printJobService.planifier(codeEtablissement, fichierSourceId, nomFichierSource, aImprimer);
        } catch (Exception e) {
            log.error("{} facture(s) acceptée(s) par la FNE mais impression NON planifiée (source {}) : {}",
                    aImprimer.size(), nomFichierSource, e.getMessage(), e);
            return 0;
        }
    }

    /**
     * Nom logique de la source, unique dans {@code fichiers_source} (contrainte d'unicité sur {@code nom_fichier}).
     * Deux requêtes reçues dans la même seconde, ou un nom fourni déjà utilisé, ne doivent pas se heurter : un suffixe
     * aléatoire est ajouté au besoin.
     */
    private String resoudreNomFichierSource(String nomFourni) {
        String base = (nomFourni != null && !nomFourni.isBlank())
                ? nomFourni.trim()
                : NOM_SOURCE_FMT.format(LocalDateTime.now()) + "_" + java.util.UUID.randomUUID().toString().substring(0, 4);
        String nom = base;
        while (fichierSourceRepository.findByNomFichier(nom).isPresent()) {
            nom = base + "_" + java.util.UUID.randomUUID().toString().substring(0, 6);
        }
        if (!nom.equals(base)) {
            log.info("Nom de source « {} » déjà utilisé : « {} » retenu", base, nom);
        }
        return nom;
    }

    /**
     * Reprend le premier code produit non null des détails, comme indicateur principal
     * pour l'historique (équivalent approximatif de {@code FichierSource.codeProduitPrincipal}).
     */
    private String extraireCodeProduitPrincipal(List<TicketVenteZino> tickets) {
        if (tickets == null) {
            return null;
        }
        for (TicketVenteZino ticket : tickets) {
            if (ticket.getCodeProduitPrincipal() != null && !ticket.getCodeProduitPrincipal().isBlank()) {
                return ticket.getCodeProduitPrincipal();
            }
            if (ticket.getDetails() != null) {
                for (var detail : ticket.getDetails()) {
                    if (detail.getCodeProduit() != null && !detail.getCodeProduit().isBlank()) {
                        return detail.getCodeProduit();
                    }
                }
            }
        }
        return null;
    }
}

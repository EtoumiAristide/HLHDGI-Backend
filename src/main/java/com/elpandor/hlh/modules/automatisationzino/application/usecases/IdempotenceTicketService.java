package com.elpandor.hlh.modules.automatisationzino.application.usecases;

import com.elpandor.hlh.modules.automatisationzino.infrastructure.parser.TicketVenteZino;
import com.elpandor.hlh.modules.automatisationzino.infrastructure.repositories.entity.TicketTraiteEntity;
import com.elpandor.hlh.modules.impressionzino.application.dto.TicketAImprimer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Idempotence des tickets Zino : l'unicité d'un ticket est vérifiée sur le couple (code établissement, numéro de ticket).
 * <ol>
 *   <li>{@link #reserver} : avant l'envoi à la FNE, chaque ticket est réservé (contrainte d'unicité en base) ;
 *       les tickets déjà traités ou en cours de traitement sont écartés.</li>
 *   <li>{@link #finaliser} : après l'envoi, les tickets acceptés par la FNE sont confirmés (avec référence et lien FNE),
 *       les autres sont libérés pour qu'un nouvel envoi soit possible.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IdempotenceTicketService {

    /** Numéro de ticket dans un numéro de facture : ZINO_<ticket>_<horodatage> ou AVOIR_<ticket>_<référence>. */
    private static final Pattern NUMERO_FACTURE = Pattern.compile("^(?:ZINO|AVOIR)_(\\d+)_.*$");

    private final TicketTraiteStore store;
    private final ObjectMapper objectMapper;

    /** Au-delà, une réservation EN_COURS est considérée comme abandonnée (traitement interrompu) et peut être reprise. */
    @Value("${zino.idempotence.expiration-minutes:10}")
    private int expirationMinutes;

    /** Tickets à traiter, et tickets écartés car déjà traités (avec leur référence FNE d'origine). */
    public record Reservation(List<TicketVenteZino> aTraiter, List<TicketTraiteEntity> dejaTraites) {
    }

    public Reservation reserver(String codeEtablissement, List<TicketVenteZino> tickets, String nomFichierSource) {
        String code = normaliser(codeEtablissement);
        List<TicketVenteZino> aTraiter = new ArrayList<>();
        List<TicketTraiteEntity> dejaTraites = new ArrayList<>();
        Set<String> vusDansLaRequete = new HashSet<>();

        for (TicketVenteZino ticket : tickets) {
            if (ticket.getNumTicket() == null) {
                aTraiter.add(ticket); // pas de numéro : impossible à dédoublonner
                continue;
            }
            String num = String.valueOf(ticket.getNumTicket());
            if (!vusDansLaRequete.add(num)) {
                log.warn("Ticket {} présent plusieurs fois dans la requête (établissement {}) : doublon ignoré", num, code);
                continue;
            }
            try {
                store.reserver(code, num, nomFichierSource);
                aTraiter.add(ticket);
            } catch (DataIntegrityViolationException existant) {
                Optional<TicketTraiteEntity> enBase = store.trouver(code, num);
                if (enBase.isPresent() && estReprenable(enBase.get())
                        && store.reprendre(enBase.get().getId(), limite(), nomFichierSource)) {
                    log.warn("Ticket {} (établissement {}) : réservation abandonnée reprise", num, code);
                    aTraiter.add(ticket);
                } else {
                    log.info("Ticket {} (établissement {}) déjà traité ou en cours : non renvoyé à la FNE", num, code);
                    dejaTraites.add(enBase.orElseGet(() -> TicketTraiteEntity.builder()
                            .codeEtablissement(code).numTicket(num).statut(TicketTraiteEntity.EN_COURS).build()));
                }
            }
        }
        return new Reservation(aTraiter, dejaTraites);
    }

    /** Confirme les tickets acceptés par la FNE et libère les autres. */
    public void finaliser(String codeEtablissement, List<TicketVenteZino> reserves, List<TicketAImprimer> acceptes) {
        String code = normaliser(codeEtablissement);
        Set<String> confirmes = new HashSet<>();
        if (acceptes != null) {
            for (TicketAImprimer facture : acceptes) {
                Matcher m = NUMERO_FACTURE.matcher(facture.numeroFacture() != null ? facture.numeroFacture() : "");
                if (!m.matches()) {
                    continue;
                }
                String num = m.group(1);
                String reference = null;
                String lien = null;
                try {
                    JsonNode json = objectMapper.readTree(facture.payloadJson());
                    reference = json.path("referenceFNE").asText(null);
                    lien = json.path("lienFNE").asText(null);
                } catch (Exception e) {
                    log.warn("Référence FNE illisible pour la facture {} : {}", facture.numeroFacture(), e.getMessage());
                }
                store.confirmer(code, num, reference, lien);
                confirmes.add(num);
            }
        }
        for (TicketVenteZino ticket : reserves) {
            if (ticket.getNumTicket() != null && !confirmes.contains(String.valueOf(ticket.getNumTicket()))) {
                store.liberer(code, String.valueOf(ticket.getNumTicket()));
                log.info("Ticket {} non accepté par la FNE : réservation libérée, un nouvel envoi est possible", ticket.getNumTicket());
            }
        }
    }

    /** Libère toutes les réservations (échec avant tout résultat). */
    public void liberer(String codeEtablissement, List<TicketVenteZino> reserves) {
        finaliser(codeEtablissement, reserves, null);
    }

    private boolean estReprenable(TicketTraiteEntity t) {
        return TicketTraiteEntity.EN_COURS.equals(t.getStatut())
                && t.getDateCreation() != null && t.getDateCreation().isBefore(limite());
    }

    private LocalDateTime limite() {
        return LocalDateTime.now().minusMinutes(expirationMinutes);
    }

    private static String normaliser(String code) {
        return code == null ? "" : code.trim();
    }
}

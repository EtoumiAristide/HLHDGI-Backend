package com.elpandor.hlh.modules.impressionzino.rest;

import com.elpandor.hlh.modules.impressionzino.application.FactureA4Payload;
import com.elpandor.hlh.modules.impressionzino.application.FactureA4Service;
import com.elpandor.hlh.modules.impressionzino.application.PrintJobService;
import com.elpandor.hlh.modules.impressionzino.application.PrintSignalRegistry;
import com.elpandor.hlh.modules.impressionzino.application.dto.PrintAckRequest;
import com.elpandor.hlh.modules.impressionzino.application.dto.PrintJobDto;
import com.elpandor.hlh.modules.impressionzino.infrastructure.PrintAgentEntity;
import com.elpandor.hlh.modules.impressionzino.infrastructure.PrintAgentJpaRepository;
import com.elpandor.hlh.modules.impressionzino.infrastructure.PrintJobEntity;
import com.elpandor.hlh.modules.impressionzino.security.PrintAgentAuthFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.DeferredResult;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * API consommée par les agents d'impression (application desktop des points de vente).
 * Toutes les connexions sont initiées par le poste : aucun port à ouvrir chez le client.
 * <p>
 * Authentification : en-tête {@code X-Agent-Key} (voir {@code PrintAgentAuthFilter}).
 * <ul>
 *   <li>{@code GET  /me}            : identité de l'agent (vérification de la clé au démarrage)</li>
 *   <li>{@code POST /jobs/poll}     : long-polling, renvoie les jobs de SON établissement (204 si rien)</li>
 *   <li>{@code POST /jobs/{id}/ack} : accusé de réception PRINTED / FAILED</li>
 * </ul>
 * Le long-polling est asynchrone ({@code DeferredResult}) : pendant l'attente (50 s maximum, sous le délai usuel de
 * 60 s des reverse proxies), ni thread du serveur ni connexion à la base ne sont retenus.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/print-agent")
@RequiredArgsConstructor
public class PrintAgentApi {

    private static final int ATTENTE_MAX_SECONDES = 50;
    private static final int LOT_MAX = 20;

    /** Threads qui réservent les jobs au réveil d'un agent en attente (courte requête en base). */
    private static final ExecutorService REVEIL_EXECUTOR = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "print-agent-reveil");
        t.setDaemon(true);
        return t;
    });

    private final PrintJobService printJobService;
    private final PrintSignalRegistry signalRegistry;
    private final PrintAgentJpaRepository agentRepository;
    private final ObjectMapper objectMapper;
    private final FactureA4Service factureA4Service;

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me(HttpServletRequest request) {
        PrintAgentEntity agent = agentCourant(request);
        agentRepository.toucher(agent.getId(), LocalDateTime.now());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("agentId", agent.getAgentId());
        body.put("codeEtablissement", agent.getCodeEtablissement());
        body.put("serverTime", LocalDateTime.now().toString());
        return ResponseEntity.ok(body);
    }

    @PostMapping("/jobs/poll")
    public DeferredResult<ResponseEntity<List<PrintJobDto>>> poll(
            HttpServletRequest request,
            @RequestParam(name = "waitSeconds", defaultValue = "25") int waitSeconds,
            @RequestParam(name = "max", defaultValue = "5") int max) {

        PrintAgentEntity agent = agentCourant(request);
        String code = agent.getCodeEtablissement();
        int attente = Math.max(0, Math.min(waitSeconds, ATTENTE_MAX_SECONDES));
        int lot = Math.max(1, Math.min(max, LOT_MAX));

        // Traitement asynchrone : l'attente se fait SANS thread du serveur ni connexion à la base. Avec un retour
        // synchrone, l'« open session in view » garde la connexion JDBC prise par les requêtes ci-dessous pendant
        // toute l'attente (25 s), et quelques postes en attente suffisent à vider le pool de connexions.
        DeferredResult<ResponseEntity<List<PrintJobDto>>> resultat = new DeferredResult<>(
                (attente + 10) * 1000L, ResponseEntity.<List<PrintJobDto>>noContent().build());

        agentRepository.toucher(agent.getId(), LocalDateTime.now());

        List<PrintJobEntity> jobs = printJobService.reserver(code, agent.getAgentId(), lot);
        if (!jobs.isEmpty() || attente == 0) {
            resultat.setResult(reponse(jobs, agent, code));
            return resultat;
        }

        CompletableFuture<Void> signal = signalRegistry.enregistrer(code);
        resultat.onCompletion(() -> signalRegistry.retirer(code, signal));
        try {
            // Revérification APRÈS enregistrement : évite de rater un job créé entre les deux étapes.
            jobs = printJobService.reserver(code, agent.getAgentId(), lot);
        } catch (RuntimeException e) {
            signalRegistry.retirer(code, signal);
            throw e;
        }
        if (!jobs.isEmpty()) {
            resultat.setResult(reponse(jobs, agent, code));
            return resultat;
        }

        // Réveil par un nouveau job ou fin du délai (cas normal : l'agent se reconnectera)
        signal.orTimeout(attente, TimeUnit.SECONDS).whenCompleteAsync((v, erreur) -> {
            try {
                resultat.setResult(reponse(printJobService.reserver(code, agent.getAgentId(), lot), agent, code));
            } catch (Exception e) {
                log.warn("Réservation des jobs impossible pour l'agent {} : {}", agent.getAgentId(), e.getMessage());
                resultat.setErrorResult(e);
            }
        }, REVEIL_EXECUTOR);
        return resultat;
    }

    private ResponseEntity<List<PrintJobDto>> reponse(List<PrintJobEntity> jobs, PrintAgentEntity agent, String code) {
        if (jobs.isEmpty()) {
            return ResponseEntity.noContent().build();
        }
        log.info("{} job(s) d'impression remis à l'agent {} (établissement {})", jobs.size(), agent.getAgentId(), code);
        return ResponseEntity.ok(jobs.stream().map(j -> PrintJobDto.from(j, objectMapper)).toList());
    }

    @PostMapping("/jobs/{id}/ack")
    public ResponseEntity<Map<String, Object>> ack(HttpServletRequest request,
                                                   @PathVariable("id") UUID id,
                                                   @RequestBody PrintAckRequest body) {
        PrintAgentEntity agent = agentCourant(request);
        String statut = body.statut() == null ? "" : body.statut().trim().toUpperCase(Locale.ROOT);
        if (!PrintJobService.ACK_PRINTED.equals(statut) && !PrintJobService.ACK_FAILED.equals(statut)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "statut attendu : PRINTED ou FAILED");
        }

        PrintJobEntity job = printJobService.acquitter(id, agent.getCodeEtablissement(), agent.getAgentId(),
                statut, body.imprimante(), body.message());

        Map<String, Object> reponse = new LinkedHashMap<>();
        reponse.put("jobId", job.getId().toString());
        reponse.put("statut", job.getStatut().name());
        return ResponseEntity.ok(reponse);
    }

    /**
     * PDF d'un job {@code FACTURE_A4}. Rendu à chaque appel (aucun fichier stocké) ; réservé à l'agent de
     * l'établissement concerné.
     */
    @GetMapping("/jobs/{id}/document")
    public ResponseEntity<byte[]> document(HttpServletRequest request, @PathVariable("id") UUID id) {
        PrintAgentEntity agent = agentCourant(request);
        PrintJobEntity job = printJobService.chargerPourAgent(id, agent.getCodeEtablissement());
        if (!FactureA4Payload.TYPE_DOCUMENT.equals(job.getTypeDocument())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ce job n'a pas de document PDF");
        }
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + job.getNumeroFacture() + ".pdf\"")
                .body(factureA4Service.rendrePourJob(job));
    }

    private PrintAgentEntity agentCourant(HttpServletRequest request) {
        Object agent = request.getAttribute(PrintAgentAuthFilter.ATTR_AGENT);
        if (agent instanceof PrintAgentEntity entity) {
            return entity;
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Agent non authentifié");
    }
}

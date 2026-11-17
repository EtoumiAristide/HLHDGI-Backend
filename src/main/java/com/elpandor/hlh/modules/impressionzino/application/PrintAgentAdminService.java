package com.elpandor.hlh.modules.impressionzino.application;

import com.elpandor.hlh.modules.impressionzino.infrastructure.PrintAgentEntity;
import com.elpandor.hlh.modules.impressionzino.infrastructure.PrintAgentJpaRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * Gestion des agents d'impression : enregistrement d'un poste, rotation et révocation de sa clé.
 * La clé d'API n'est renvoyée qu'une fois, à la création ou à la rotation ; seule son empreinte est conservée.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PrintAgentAdminService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final PrintAgentJpaRepository repository;

    /** Résultat d'une création ou d'une rotation : la clé en clair n'est disponible qu'ici. */
    public record AgentAvecCle(String agentId, String codeEtablissement, String apiKey) {
    }

    @Transactional
    public AgentAvecCle creer(String agentId, String codeEtablissement) {
        String id = agentId == null ? "" : agentId.trim();
        String code = CodeEtablissement.normaliser(codeEtablissement);
        if (id.isEmpty() || code == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "agentId et codeEtablissement sont obligatoires");
        }
        if (repository.findByAgentId(id).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Un agent « " + id + " » existe déjà");
        }
        String cle = genererCle();
        repository.save(PrintAgentEntity.builder()
                .agentId(id)
                .codeEtablissement(code)
                .apiKeyHash(hash(cle))
                .actif(true)
                .build());
        log.info("Agent d'impression {} créé pour l'établissement {}", id, code);
        return new AgentAvecCle(id, code, cle);
    }

    @Transactional
    public AgentAvecCle regenererCle(String agentId) {
        PrintAgentEntity agent = trouver(agentId);
        String cle = genererCle();
        agent.setApiKeyHash(hash(cle));
        agent.setActif(true);
        log.info("Clé de l'agent d'impression {} régénérée", agent.getAgentId());
        return new AgentAvecCle(agent.getAgentId(), agent.getCodeEtablissement(), cle);
    }

    @Transactional
    public void revoquer(String agentId) {
        PrintAgentEntity agent = trouver(agentId);
        agent.setActif(false);
        log.info("Agent d'impression {} révoqué", agent.getAgentId());
    }

    /**
     * Modifie l'identifiant et/ou le code établissement d'un agent. La clé d'API est inchangée : le poste continue de
     * fonctionner sans reconfiguration. Les jobs déjà en file suivent le nouveau code (routage par établissement).
     */
    @Transactional
    public PrintAgentEntity modifier(String agentIdActuel, String nouvelAgentId, String codeEtablissement) {
        PrintAgentEntity agent = trouver(agentIdActuel);
        String id = nouvelAgentId == null ? "" : nouvelAgentId.trim();
        String code = CodeEtablissement.normaliser(codeEtablissement);
        if (id.isEmpty() || code == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "agentId et codeEtablissement sont obligatoires");
        }
        if (!id.equals(agent.getAgentId())) {
            repository.findByAgentId(id).ifPresent(autre -> {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Un agent « " + id + " » existe déjà");
            });
            agent.setAgentId(id);
        }
        agent.setCodeEtablissement(code);
        log.info("Agent d'impression {} modifié (établissement {})", agent.getAgentId(), code);
        return agent;
    }

    /**
     * Suppression logique : l'agent est désactivé, masqué des listes et sa clé ne fonctionne plus. La ligne est
     * conservée. Son identifiant est libéré (suffixe horodaté) pour permettre de recréer plus tard un agent du même nom.
     */
    /** Règle la facture A4 de ce poste ; un champ {@code null} ne change pas. */
    @Transactional
    public PrintAgentEntity reglerFactureA4(String agentId, Boolean actif, Boolean ticketThermique) {
        PrintAgentEntity agent = repository.findByAgentId(agentId)
                .filter(a -> !a.isSupprime())
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Agent inconnu : " + agentId));
        if (actif != null) {
            agent.setFactureA4Actif(actif);
        }
        if (ticketThermique != null) {
            agent.setTicketThermique(ticketThermique);
        }
        return agent;
    }

    @Transactional
    public void supprimer(String agentId) {
        PrintAgentEntity agent = trouver(agentId);
        String ancien = agent.getAgentId();
        String base = ancien.length() > 60 ? ancien.substring(0, 60) : ancien;
        agent.setActif(false);
        agent.setSupprime(true);
        agent.setDateSuppression(LocalDateTime.now());
        agent.setAgentId(base + "~supprime~" + System.currentTimeMillis());
        log.info("Agent d'impression {} supprimé (logiquement)", ancien);
    }

    /** Agents non supprimés. */
    @Transactional(readOnly = true)
    public List<PrintAgentEntity> lister() {
        return repository.findBySupprimeFalseOrderByDateCreationDesc();
    }

    private PrintAgentEntity trouver(String agentId) {
        return repository.findByAgentId(agentId == null ? "" : agentId.trim())
                .filter(a -> !a.isSupprime())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent d'impression inconnu"));
    }

    private static String genererCle() {
        byte[] octets = new byte[32];
        RANDOM.nextBytes(octets);
        return "zpa_" + Base64.getUrlEncoder().withoutPadding().encodeToString(octets);
    }

    /** Empreinte SHA-256 (hexadécimale) d'une clé d'API. */
    public static String hash(String cle) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(cle.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponible", e);
        }
    }
}

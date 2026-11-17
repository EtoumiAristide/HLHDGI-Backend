package com.elpandor.hlh.modules.impressionzino.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Agent d'impression = une installation de l'application desktop sur le poste d'un point de vente.
 * Il est rattaché à UN code établissement ; la clé d'API n'est jamais stockée en clair (hash SHA-256).
 */
@Entity
@Table(name = "print_agents",
        uniqueConstraints = @UniqueConstraint(name = "uk_print_agents_agent_id", columnNames = "agent_id"),
        indexes = @Index(name = "idx_print_agents_cle", columnList = "api_key_hash", unique = true))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PrintAgentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "agent_id", nullable = false, length = 100)
    private String agentId;

    @Column(name = "code_etablissement", nullable = false, length = 50)
    private String codeEtablissement;

    @Column(name = "api_key_hash", nullable = false, length = 64)
    private String apiKeyHash;

    @Column(name = "actif", nullable = false)
    private boolean actif;

    /** Suppression logique : l'agent n'apparaît plus et ne peut plus s'authentifier, mais reste en base (historique des jobs). */
    @Column(name = "supprime", nullable = false, columnDefinition = "BOOLEAN NOT NULL DEFAULT FALSE")
    private boolean supprime;

    @Column(name = "date_suppression")
    private LocalDateTime dateSuppression;

    /** Facture A4 optionnelle pour le point de vente de cet agent (désactivée par défaut). */
    @Builder.Default
    @Column(name = "facture_a4_actif", nullable = false, columnDefinition = "BOOLEAN NOT NULL DEFAULT FALSE")
    private boolean factureA4Actif = false;

    /** Tant que l'A4 est actif : garder (true) ou non le ticket 80 mm habituel. */
    @Builder.Default
    @Column(name = "ticket_thermique", nullable = false, columnDefinition = "BOOLEAN NOT NULL DEFAULT TRUE")
    private boolean ticketThermique = true;

    /** Dernier contact de l'agent (chaque poll le met à jour) : sert à détecter un poste hors ligne. */
    @Column(name = "last_seen_at")
    private LocalDateTime lastSeenAt;

    @Column(name = "date_creation", nullable = false, updatable = false)
    private LocalDateTime dateCreation;

    @PrePersist
    void onCreate() {
        dateCreation = LocalDateTime.now();
    }
}

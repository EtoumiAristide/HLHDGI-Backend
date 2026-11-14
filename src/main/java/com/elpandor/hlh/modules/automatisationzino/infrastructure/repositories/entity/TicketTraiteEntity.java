package com.elpandor.hlh.modules.automatisationzino.infrastructure.repositories.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Registre d'idempotence : un ticket Zino (code établissement + numéro de ticket) n'est envoyé qu'une fois à la FNE.
 * La contrainte d'unicité est portée par la base : deux requêtes simultanées ne peuvent pas réserver le même ticket.
 */
@Entity
@Table(name = "tickets_zino_traites",
        uniqueConstraints = @UniqueConstraint(name = "uk_tickets_zino_traites", columnNames = {"code_etablissement", "num_ticket"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TicketTraiteEntity {

    public static final String EN_COURS = "EN_COURS";
    public static final String TRAITE = "TRAITE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code_etablissement", nullable = false, length = 50)
    private String codeEtablissement;

    @Column(name = "num_ticket", nullable = false, length = 50)
    private String numTicket;

    /** EN_COURS (réservé, envoi FNE en cours) ou TRAITE (facture/avoir accepté par la FNE). */
    @Column(name = "statut", nullable = false, length = 20)
    private String statut;

    @Column(name = "nom_fichier_source")
    private String nomFichierSource;

    @Column(name = "reference_fne", length = 255)
    private String referenceFne;

    @Column(name = "lien_fne", length = 1000)
    private String lienFne;

    @Column(name = "date_creation", nullable = false)
    private LocalDateTime dateCreation;

    @Column(name = "date_traitement")
    private LocalDateTime dateTraitement;
}

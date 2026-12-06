package com.elpandor.hlh.modules.automatisationzino.domain.repository;

import com.elpandor.hlh.modules.automatisationzino.infrastructure.parser.TicketVenteZino;

import java.util.List;

/**
 * Port de persistance des tickets de vente Zino extraits des fichiers CSV.
 */
public interface TicketVenteRepository {

    /**
     * Persiste un lot de tickets, en les rattachant au nom du fichier source d'origine.
     */
    List<TicketVenteZino> saveAll(List<TicketVenteZino> tickets, String nomFichierSource);

    List<TicketVenteZino> findByNomFichierSource(String nomFichierSource);

    /** Nombre de tickets d'un fichier, sans charger les tickets. */
    long countByNomFichierSource(String nomFichierSource);

    /**
     * Nombre de tickets des fichiers créés dans l'intervalle [debut, fin], éventuellement limité à un statut de
     * fichier ({@code null} ou vide = tous les statuts).
     */
    long compterPourFichiersDeLaPeriode(java.time.LocalDateTime debut, java.time.LocalDateTime fin, String statut);
}

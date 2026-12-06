package com.elpandor.hlh.modules.automatisationzino.domain.repository;

import com.elpandor.hlh.modules.automatisationzino.domain.model.FichierSource;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface FichierSourceRepository {
    List<FichierSource> findAll();
    List<FichierSource> findByStatut(String statut);
    Optional<FichierSource> findById(Long id);
    Optional<FichierSource> findByNomFichier(String nomFichier);
    boolean existsByNomFichier(String nomFichier);
    FichierSource save(FichierSource fichierSource);
    void updateStatut(Long id, String statut, String messageErreur);
    void incrementerTentative(Long id);

    void sauvegarderDonneesExtraites(Long id, String jsonData);

    /**
     * Compte les fichiers ayant le statut donné et modifiés après la date indiquée.
     * Utilisé pour détecter, à la fin d'un run, les fichiers passés en erreur pendant CE run.
     */
    long countByStatutDepuis(String statut, java.time.LocalDateTime depuis);

    /**
     * Fichiers créés dans l'intervalle [debut, fin], triés par date de création croissante.
     * Utilisé pour le rapport d'état des extractions.
     */
    List<FichierSource> findByPeriode(java.time.LocalDateTime debut, java.time.LocalDateTime fin);

    /**
     * Page de fichiers créés dans l'intervalle [debut, fin], éventuellement filtrés par statut
     * (insensible à la casse ; {@code null} ou vide = tous les statuts). Le tri est porté par {@code pageable}.
     */
    /** Nombre de fichiers créés dans l'intervalle [debut, fin], par statut (statut absent = clé vide). */
    Map<String, Long> compterParStatut(java.time.LocalDateTime debut, java.time.LocalDateTime fin);

    Page<FichierSource> findByPeriodePagine(java.time.LocalDateTime debut, java.time.LocalDateTime fin,
                                            String statut, Pageable pageable);
}
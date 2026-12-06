package com.elpandor.hlh.modules.automatisationzino.infrastructure.repositories.jpa;

import com.elpandor.hlh.modules.automatisationzino.infrastructure.repositories.entity.TicketVenteEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TicketVenteJpaRepository extends JpaRepository<TicketVenteEntity, Long> {

    List<TicketVenteEntity> findByNomFichierSource(String nomFichierSource);

    List<TicketVenteEntity> findByModePaiement(String modePaiement);

    long countByNomFichierSource(String nomFichierSource);

    /** Nombre de tickets rattachés aux fichiers créés sur la période (tous statuts). */
    @Query("""
            SELECT COUNT(t) FROM TicketVenteEntity t
            WHERE t.nomFichierSource IN (
                SELECT f.nomFichier FROM FichierSourceEntity f
                WHERE f.dateCreation BETWEEN :debut AND :fin)
            """)
    long compterPourFichiersDeLaPeriode(@Param("debut") java.time.LocalDateTime debut,
                                        @Param("fin") java.time.LocalDateTime fin);

    /** Idem, limité aux fichiers d'un statut donné (insensible à la casse). */
    @Query("""
            SELECT COUNT(t) FROM TicketVenteEntity t
            WHERE t.nomFichierSource IN (
                SELECT f.nomFichier FROM FichierSourceEntity f
                WHERE f.dateCreation BETWEEN :debut AND :fin AND UPPER(f.statut) = UPPER(:statut))
            """)
    long compterPourFichiersDeLaPeriodeEtStatut(@Param("debut") java.time.LocalDateTime debut,
                                                @Param("fin") java.time.LocalDateTime fin,
                                                @Param("statut") String statut);
}

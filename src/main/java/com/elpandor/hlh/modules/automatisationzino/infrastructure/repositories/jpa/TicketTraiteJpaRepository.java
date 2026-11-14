package com.elpandor.hlh.modules.automatisationzino.infrastructure.repositories.jpa;

import com.elpandor.hlh.modules.automatisationzino.infrastructure.repositories.entity.TicketTraiteEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface TicketTraiteJpaRepository extends JpaRepository<TicketTraiteEntity, Long> {

    Optional<TicketTraiteEntity> findByCodeEtablissementAndNumTicket(String codeEtablissement, String numTicket);

    /** Libère une réservation (uniquement si le ticket n'a pas été confirmé), pour permettre un nouvel essai. */
    @Modifying
    @Query("DELETE FROM TicketTraiteEntity t WHERE t.codeEtablissement = :code AND t.numTicket = :num AND t.statut = 'EN_COURS'")
    int libererReservation(@Param("code") String code, @Param("num") String num);
}

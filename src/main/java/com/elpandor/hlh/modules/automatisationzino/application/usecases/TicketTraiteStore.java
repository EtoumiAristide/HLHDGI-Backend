package com.elpandor.hlh.modules.automatisationzino.application.usecases;

import com.elpandor.hlh.modules.automatisationzino.infrastructure.repositories.entity.TicketTraiteEntity;
import com.elpandor.hlh.modules.automatisationzino.infrastructure.repositories.jpa.TicketTraiteJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Accès au registre d'idempotence, chaque opération dans sa propre transaction validée immédiatement
 * (indépendante de la transaction de traitement) : une réservation est visible aussitôt par les requêtes concurrentes
 * et reste acquise même si le traitement principal est annulé.
 */
@Component
@RequiredArgsConstructor
public class TicketTraiteStore {

    private final TicketTraiteJpaRepository repository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<TicketTraiteEntity> trouver(String code, String num) {
        return repository.findByCodeEtablissementAndNumTicket(code, num);
    }

    /** Insère la réservation ; lève {@code DataIntegrityViolationException} si le ticket existe déjà. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void reserver(String code, String num, String nomFichierSource) {
        repository.saveAndFlush(TicketTraiteEntity.builder()
                .codeEtablissement(code)
                .numTicket(num)
                .statut(TicketTraiteEntity.EN_COURS)
                .nomFichierSource(nomFichierSource)
                .dateCreation(LocalDateTime.now())
                .build());
    }

    /** Reprend une réservation abandonnée (traitement interrompu) : renvoie false si elle a changé entre-temps. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean reprendre(Long id, LocalDateTime limite, String nomFichierSource) {
        return repository.findById(id)
                .filter(t -> TicketTraiteEntity.EN_COURS.equals(t.getStatut()) && t.getDateCreation().isBefore(limite))
                .map(t -> {
                    t.setDateCreation(LocalDateTime.now());
                    t.setNomFichierSource(nomFichierSource);
                    repository.saveAndFlush(t);
                    return true;
                }).orElse(false);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void confirmer(String code, String num, String reference, String lien) {
        repository.findByCodeEtablissementAndNumTicket(code, num).ifPresent(t -> {
            t.setStatut(TicketTraiteEntity.TRAITE);
            t.setReferenceFne(reference);
            t.setLienFne(lien);
            t.setDateTraitement(LocalDateTime.now());
            repository.save(t);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void liberer(String code, String num) {
        repository.libererReservation(code, num);
    }
}

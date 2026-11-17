package com.elpandor.hlh.modules.parametrage.organisations.model;

import com.elpandor.hlh.common.entities.AuditModel;
import jakarta.persistence.*;
import jakarta.persistence.Table;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.*;
import org.hibernate.annotations.Cache;
import org.springframework.cache.annotation.Cacheable;

@Getter
@Setter
@Entity
@Cacheable(cacheNames = "organisations")
@Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
@SQLDelete(sql = "UPDATE organisations SET isdelete = true WHERE id=?")
@SQLRestriction("isdelete = false")
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "organisations")
public class Organisation extends AuditModel {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Integer id;

    @Size(max = 50)
    @Column(name = "num_cc", length = 50)
    private String numcc;

    @Size(max = 200)
    @Column(name = "raison_social", length = 200)
    private String raisonSocial;

    @Size(max = 200)
    @Column(name = "logo", length = 200)
    private String logo;

    @Size(max = 50)
    @Column(name = "sigle", length = 50)
    private String sigle;

    @Column(name = "isdelete")
    private Boolean isdelete;

    // --- Identité du vendeur imprimée sur la facture A4 ---
    @Size(max = 100)
    @Column(name = "regime_imposition", length = 100)
    private String regimeImposition;

    @Size(max = 150)
    @Column(name = "centre_impots", length = 150)
    private String centreImpots;

    @Size(max = 150)
    @Column(name = "rccm", length = 150)
    private String rccm;

    @Size(max = 250)
    @Column(name = "references_bancaires", length = 250)
    private String referencesBancaires;

    @Size(max = 250)
    @Column(name = "adresse", length = 250)
    private String adresse;

    @Size(max = 50)
    @Column(name = "telephone", length = 50)
    private String telephone;

    @Size(max = 150)
    @Column(name = "email", length = 150)
    private String email;

    private Integer indexLectureFichier;
    private Boolean isOrderedByPaiementMethod;
    private Boolean isPrixUnitaireDefined;
    private Boolean isFactureInitiale;
    private Boolean isTDTBaseTVA = Boolean.FALSE;
    private Boolean isFacturationMultiple = Boolean.FALSE;
    private Boolean isAvoirFirstVersion = Boolean.FALSE;
    private Boolean isBkWorkflow = Boolean.FALSE;

    private Double valeurTVA;
    private Double valeurTDT;
    private Double valeurTCN;

}
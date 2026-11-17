package com.elpandor.hlh.modules.parametrage.organisations.dto;

import jakarta.validation.constraints.Size;
import lombok.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.Serializable;

@Data
public class OrganisationDto implements Serializable {
    private Integer id;

    @Size(max = 50)
    private String numcc;

    @Size(max = 200)
    private String raisonSocial;

    @Size(max = 200)
    private String logo;

    private String sigle;

    @Size(max = 100)
    private String regimeImposition;

    @Size(max = 150)
    private String centreImpots;

    @Size(max = 150)
    private String rccm;

    @Size(max = 250)
    private String referencesBancaires;

    @Size(max = 250)
    private String adresse;

    @Size(max = 50)
    private String telephone;

    @Size(max = 150)
    private String email;

    private Integer indexLectureFichier;
    private Boolean isOrderedByPaiementMethod;
    private Boolean isPrixUnitaireDefined;
    private Boolean isFactureInitiale;
    private Boolean isTDTBaseTVA;
    private Boolean isFacturationMultiple;

    private Boolean isAvoirFirstVersion;
    private Boolean isBkWorkflow;

    private Double valeurTVA;
    private Double valeurTDT;
    private Double valeurTCN;

//    private MultipartFile image;
}

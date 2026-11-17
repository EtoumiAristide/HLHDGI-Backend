package com.elpandor.hlh.modules.parametrage.organisations.dto;

import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@ToString
public class EtablissementDto {
    private Integer id;

    @Size(max = 150)
    private String nom;

    private OrganisationDto organisation;

    @Size(max = 250)
    private String adresse;

    @Size(max = 50)
    private String telephone;

    @Size(max = 150)
    private String email;

    @Size(max = 250)
    private String referencesBancaires;

}

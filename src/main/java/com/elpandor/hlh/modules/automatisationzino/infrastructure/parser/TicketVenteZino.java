package com.elpandor.hlh.modules.automatisationzino.infrastructure.parser;

import com.elpandor.hlh.modules.automatisation.model.zino.dto.Detail;
import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.Data;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.List;

@Data
@Component
public class TicketVenteZino {
    private Date date;
    private String nomClient;
    private String modePaiement;
    private Double montantHT;
    private Double tva;
    private Double montantTTC;
    private String codeProduitPrincipal;
    private String designationPrincipale;
    private Integer numTicket;
    private String numCompteClient;

    /** Client entreprise (B2B) : e-mail, téléphone et NCC (facultatifs). Le nom (raison sociale) reste dans {@code nomClient}. */
    @JsonAlias({"emailClient"})
    private String email;
    @JsonAlias({"telClient"})
    private String telephone;
    @JsonAlias({"nccClient"})
    private String ncc;

    private List<DetailZino> details;
}
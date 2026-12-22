package com.HomeRentSolution.MS_Pagos.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

// Seguro de una reserva, tal como lo entrega MS-Seguros (solo los campos que usa MS-Pagos)
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SeguroDTO {
    private Long idSeguro;
    private Long idReserva;
    private String tipo;
    private Double precio;
}

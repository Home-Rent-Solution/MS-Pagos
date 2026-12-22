package com.HomeRentSolution.MS_Pagos.dto;

import lombok.Data;
import org.springframework.hateoas.RepresentationModel;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// Datos de una reserva: llegan en los eventos de MS-Reservas (reserva.creada, reserva.cancelada)
// y en la respuesta de GET /api/v1/reservas/{id}
@Data
public class ReservaDTO extends RepresentationModel<ReservaDTO>{
    private Long idReserva;
    private Long idPropiedad;
    private Long idInquilino;
    private BigDecimal montoTotal;
    private BigDecimal montoReembolso;
    private LocalDateTime fechaVencimiento; // en los eventos: el plazo para pagar
    private LocalDateTime fechaLimitesPago; // en GET /reservas/{id}: el mismo plazo
    private String estadoReserva;           // en GET /reservas/{id}: PENDIENTE, CONFIRMADA...
}

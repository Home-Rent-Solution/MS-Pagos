package com.HomeRentSolution.MS_Pagos.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

// Lo único que envía el navegador para pagar: qué reserva. El monto lo fija MS-Pagos.
@Data
@NoArgsConstructor
@AllArgsConstructor
public class IniciarPagoRequest {
    private Long idReserva;
}

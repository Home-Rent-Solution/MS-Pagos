package com.HomeRentSolution.MS_Pagos.client;

import com.HomeRentSolution.MS_Pagos.dto.ReservaDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "ms-reservas", url = "${ms.reservas.url}")
public interface ReservaClient {

    // Llamada interna, sin cabeceras de sesión: MS-Reservas entrega la reserva sin restricciones
    @GetMapping("/api/v1/reservas/{id}")
    ReservaDTO obtenerPorIdReserva(@PathVariable("id") Long idReserva);

    // Con las cabeceras de la sesión que pone el API Gateway: MS-Reservas responde 403
    // si un inquilino pide una reserva que no es suya
    @GetMapping("/api/v1/reservas/{id}")
    ReservaDTO buscarReservaDeUsuario(
            @PathVariable("id") Long idReserva,
            @RequestHeader(value = "X-Usuario-Rol", required = false) String rol,
            @RequestHeader(value = "X-Usuario-Correo", required = false) String correo
    );

    // Cuando Webpay aprueba el pago, la reserva pasa a Confirmada
    @PutMapping("/api/v1/reservas/{id}/confirmar")
    void confirmarReserva(@PathVariable("id") Long idReserva);
}

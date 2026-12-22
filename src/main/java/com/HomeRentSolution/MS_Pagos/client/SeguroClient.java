package com.HomeRentSolution.MS_Pagos.client;

import com.HomeRentSolution.MS_Pagos.dto.SeguroDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;

@FeignClient(name = "ms-seguros", url = "${ms.seguros.url}")
public interface SeguroClient {

    // Seguro contratado para la reserva: lista vacía si no tiene. Su precio se suma al pago.
    @GetMapping("/api/v1/seguros/reserva/{id}")
    List<SeguroDTO> buscarPorReserva(@PathVariable("id") Long idReserva);
}

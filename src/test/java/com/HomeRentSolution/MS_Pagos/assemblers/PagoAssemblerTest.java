package com.HomeRentSolution.MS_Pagos.assemblers;

import com.HomeRentSolution.MS_Pagos.dto.PagoResponseDTO;
import com.HomeRentSolution.MS_Pagos.model.EstadoPago;
import com.HomeRentSolution.MS_Pagos.model.Pago;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class PagoAssemblerTest {

    private final PagoAssembler assembler = new PagoAssembler();

    @Test
    void convierteEntidadEnDtoConEnlaceSelf() {
        LocalDateTime fechaPago = LocalDateTime.now();
        Pago pago = new Pago();
        pago.setIdPago(1L);
        pago.setIdReserva(2L);
        pago.setIdPropiedad(3L);
        pago.setIdInquilino(4L);
        pago.setMontoTotal(new BigDecimal("150000"));
        pago.setMontoPagado(new BigDecimal("150000"));
        pago.setMontoReembolso(BigDecimal.ZERO);
        pago.setEstadoPago(EstadoPago.PAGADO);
        pago.setFechaPago(fechaPago);
        pago.setFechaVencimiento(fechaPago.plusDays(3));
        pago.setCodigoAutorizacion("1213");
        pago.setUltimosDigitosTarjeta("6623");

        PagoResponseDTO dto = assembler.toModel(pago);

        assertAll(
                () -> assertEquals(1L, dto.getIdPago()),
                () -> assertEquals(2L, dto.getIdReserva()),
                () -> assertEquals(EstadoPago.PAGADO, dto.getEstadoPago()),
                () -> assertEquals(new BigDecimal("150000"), dto.getMontoPagado()),
                () -> assertEquals("1213", dto.getCodigoAutorizacion()),
                () -> assertEquals("6623", dto.getUltimosDigitosTarjeta()),
                () -> assertTrue(dto.getLink("self").isPresent())
        );
    }
}
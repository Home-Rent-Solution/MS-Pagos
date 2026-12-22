package com.HomeRentSolution.MS_Pagos.controller;

import com.HomeRentSolution.MS_Pagos.assemblers.PagoAssembler;
import com.HomeRentSolution.MS_Pagos.dto.IniciarPagoRequest;
import com.HomeRentSolution.MS_Pagos.dto.PagoResponseDTO;
import com.HomeRentSolution.MS_Pagos.dto.PagoWebpayResponse;
import com.HomeRentSolution.MS_Pagos.dto.ReservaDTO;
import com.HomeRentSolution.MS_Pagos.model.EstadoPago;
import com.HomeRentSolution.MS_Pagos.model.Pago;
import com.HomeRentSolution.MS_Pagos.service.PagoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class PagoControllerTest {

    @Mock
    private PagoService pagoServicios;

    @Mock
    private PagoAssembler assembler;

    @InjectMocks
    private PagoController pagoController;

    private Pago pago;
    private PagoResponseDTO pagoResponseDTO;
    private ReservaDTO reservaDTO;

    @BeforeEach
    void setUp() {
        pago = new Pago();
        pago.setIdPago(1L);
        pago.setIdReserva(1L);
        pago.setIdPropiedad(2L);
        pago.setIdInquilino(3L);
        pago.setMontoTotal(new BigDecimal("100000"));
        pago.setMontoPagado(BigDecimal.ZERO);
        pago.setMontoReembolso(BigDecimal.ZERO);
        pago.setEstadoPago(EstadoPago.PENDIENTE);
        pago.setFechaVencimiento(LocalDateTime.now().plusDays(3));

        pagoResponseDTO = new PagoResponseDTO();
        pagoResponseDTO.setIdPago(1L);
        pagoResponseDTO.setIdReserva(1L);
        pagoResponseDTO.setEstadoPago(EstadoPago.PENDIENTE);

        reservaDTO = new ReservaDTO();
        reservaDTO.setIdReserva(1L);
        reservaDTO.setIdPropiedad(2L);
        reservaDTO.setIdInquilino(3L);
        reservaDTO.setMontoTotal(new BigDecimal("100000"));
    }

    @Test
    void crearPago_debeRetornar201() {
        when(pagoServicios.crearPago(any(ReservaDTO.class))).thenReturn(pagoResponseDTO);

        ResponseEntity<Void> respuesta = pagoController.crearPago(reservaDTO);

        assertEquals(HttpStatus.CREATED, respuesta.getStatusCode());
        verify(pagoServicios, times(1)).crearPago(any(ReservaDTO.class));
    }

    @Test
    void obtenerPorId_debeRetornarElPago() {
        when(pagoServicios.obtenerEntidadPorId(1L)).thenReturn(pago);
        when(pagoServicios.toResponse(pago)).thenReturn(pagoResponseDTO);

        ResponseEntity<PagoResponseDTO> respuesta = pagoController.obtenerPorId(1L);

        assertEquals(HttpStatus.OK, respuesta.getStatusCode());
        assertEquals(1L, respuesta.getBody().getIdPago());
    }

    @Test
    void obtenerPorReserva_devuelveElPagoOListaVacia() {
        when(pagoServicios.obtenerPorReserva(1L)).thenReturn(Optional.of(pago));
        when(pagoServicios.obtenerPorReserva(9L)).thenReturn(Optional.empty());
        when(pagoServicios.toResponse(pago)).thenReturn(pagoResponseDTO);

        assertEquals(1, pagoController.obtenerPorReserva(1L).getBody().size());
        assertTrue(pagoController.obtenerPorReserva(9L).getBody().isEmpty());
    }

    @Test
    void obtenerCuentaPorInquilino_debeRetornarLista() {
        when(pagoServicios.obtenerPorInquilino(3L)).thenReturn(List.of(pago));
        when(pagoServicios.toResponse(pago)).thenReturn(pagoResponseDTO);

        ResponseEntity<List<PagoResponseDTO>> respuesta = pagoController.obtenerCuentaPorInquilino(3L);

        assertEquals(HttpStatus.OK, respuesta.getStatusCode());
        assertEquals(1, respuesta.getBody().size());
    }

    @Test
    void buscarTodosLosPagos_debeRetornarListaConEnlaces() {
        when(pagoServicios.obtenerTodos()).thenReturn(List.of(pago));
        when(assembler.toModel(pago)).thenReturn(pagoResponseDTO);

        ResponseEntity<List<PagoResponseDTO>> respuesta = pagoController.buscarTodosLosPagos();

        assertEquals(HttpStatus.OK, respuesta.getStatusCode());
        assertFalse(respuesta.getBody().isEmpty());
        verify(assembler, times(1)).toModel(pago);
    }

    @Test
    void eliminarPago_debeRetornar204() {
        doNothing().when(pagoServicios).eliminarPago(1L);

        ResponseEntity<Void> respuesta = pagoController.eliminarPago(1L);

        assertEquals(HttpStatus.NO_CONTENT, respuesta.getStatusCode());
        verify(pagoServicios, times(1)).eliminarPago(1L);
    }

    @Test
    void cancelarPago_pasaElReembolsoAlServicio() {
        reservaDTO.setMontoReembolso(new BigDecimal("50000"));

        ResponseEntity<Void> respuesta = pagoController.cancelarPago(1L, reservaDTO);

        assertEquals(HttpStatus.NO_CONTENT, respuesta.getStatusCode());
        verify(pagoServicios).cancelarPorReserva(1L, new BigDecimal("50000"));
    }

    @Test
    void iniciarPagoWebpay_usaLaReservaYLaSesionDelGateway() {
        when(pagoServicios.iniciarPagoWebpay(1L, "INQUILINO", "inquilino@duoc.cl"))
                .thenReturn(new PagoWebpayResponse("https://webpay/init", "token-123"));

        ResponseEntity<PagoWebpayResponse> respuesta =
                pagoController.iniciarPagoWebpay(new IniciarPagoRequest(1L), "INQUILINO", "inquilino@duoc.cl");

        assertEquals(HttpStatus.OK, respuesta.getStatusCode());
        assertEquals("token-123", respuesta.getBody().getToken());
    }

    @Test
    void retornoWebpay_redirigeAlFrontend() {
        when(pagoServicios.procesarRetornoWebpay("token-123", null, null))
                .thenReturn("http://localhost:5173/pago/resultado?estado=aprobado&reserva=1");

        ResponseEntity<Void> respuesta = pagoController.retornoWebpay("token-123", null, null);

        assertEquals(HttpStatus.FOUND, respuesta.getStatusCode());
        assertEquals("http://localhost:5173/pago/resultado?estado=aprobado&reserva=1",
                respuesta.getHeaders().getLocation().toString());
    }
}
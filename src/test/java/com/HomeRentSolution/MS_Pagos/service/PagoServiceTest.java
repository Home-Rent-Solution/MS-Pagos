package com.HomeRentSolution.MS_Pagos.service;

import cl.transbank.model.CardDetail;
import cl.transbank.webpay.exception.TransactionCommitException;
import cl.transbank.webpay.exception.TransactionCreateException;
import cl.transbank.webpay.webpayplus.WebpayPlus;
import cl.transbank.webpay.webpayplus.responses.WebpayPlusTransactionCommitResponse;
import cl.transbank.webpay.webpayplus.responses.WebpayPlusTransactionCreateResponse;
import com.HomeRentSolution.MS_Pagos.client.ReservaClient;
import com.HomeRentSolution.MS_Pagos.client.SeguroClient;
import com.HomeRentSolution.MS_Pagos.config.AppConfig;
import com.HomeRentSolution.MS_Pagos.dto.PagoCancelacionEvento;
import com.HomeRentSolution.MS_Pagos.dto.PagoResponseDTO;
import com.HomeRentSolution.MS_Pagos.dto.PagoWebpayResponse;
import com.HomeRentSolution.MS_Pagos.dto.ReservaDTO;
import com.HomeRentSolution.MS_Pagos.dto.SeguroDTO;
import com.HomeRentSolution.MS_Pagos.exception.PagoNoEncontradoException;
import com.HomeRentSolution.MS_Pagos.exception.WebpayException;
import com.HomeRentSolution.MS_Pagos.model.EstadoPago;
import com.HomeRentSolution.MS_Pagos.model.Pago;
import com.HomeRentSolution.MS_Pagos.repository.PagoRepository;
import feign.FeignException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class PagoServiceTest {

    private static final String URL_RETORNO = "http://localhost:8090/api/v1/pagos/webpay/retorno";
    private static final String URL_FRONTEND = "http://localhost:5173";

    // @Mock crea objetos falsos: no usan base de datos, RabbitMQ, MS-Reservas, MS-Seguros ni Transbank reales
    @Mock
    private PagoRepository pagoRepository;

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Mock
    private ReservaClient reservaClient;

    // Sin configurar, un mock que devuelve List entrega una lista vacía: la reserva no tiene seguro
    @Mock
    private SeguroClient seguroClient;

    @Mock
    private WebpayPlus.Transaction webpay;

    private PagoService pagoService;
    private ReservaDTO reservaDTO;
    private Pago pago;

    // @BeforeEach se ejecuta antes de cada prueba: aquí se preparan los datos
    @BeforeEach
    void setUp() {
        pagoService = new PagoService(pagoRepository, rabbitTemplate, reservaClient, seguroClient, webpay, URL_RETORNO, URL_FRONTEND);

        reservaDTO = new ReservaDTO();
        reservaDTO.setIdReserva(1L);
        reservaDTO.setIdPropiedad(2L);
        reservaDTO.setIdInquilino(3L);
        reservaDTO.setMontoTotal(new BigDecimal("100000"));
        reservaDTO.setFechaVencimiento(LocalDateTime.now().plusDays(3));
        reservaDTO.setFechaLimitesPago(LocalDateTime.now().plusDays(3));
        reservaDTO.setEstadoReserva("PENDIENTE");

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
    }

    // ─── Crear ───────────────────────────────────────────────────────────────────

    @Test
    void crearPago_debeRetornarPagoConEstadoPendiente() {
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.empty());
        when(reservaClient.obtenerPorIdReserva(1L)).thenReturn(reservaDTO);

        PagoResponseDTO resultado = pagoService.crearPago(reservaDTO);

        assertEquals(EstadoPago.PENDIENTE, resultado.getEstadoPago());
        assertEquals(new BigDecimal("100000"), resultado.getMontoTotal());
        verify(pagoRepository, times(1)).save(any(Pago.class));
        verify(rabbitTemplate).convertAndSend(eq(AppConfig.PAGOS_EXCHANGE), eq(AppConfig.ROUTING_CREADO), any(Object.class));
    }

    @Test
    void crearPago_usaElPlazoDePagoDeLaReserva() {
        LocalDateTime plazo = LocalDateTime.of(2027, 1, 10, 12, 0);
        reservaDTO.setFechaVencimiento(plazo);
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.empty());
        when(reservaClient.obtenerPorIdReserva(1L)).thenReturn(reservaDTO);

        PagoResponseDTO resultado = pagoService.crearPago(reservaDTO);

        assertEquals(plazo, resultado.getFechaVencimiento());
    }

    @Test
    void crearPago_siLaReservaYaTienePago_noCreaOtro() {
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.of(pago));

        PagoResponseDTO resultado = pagoService.crearPago(reservaDTO);

        assertEquals(1L, resultado.getIdPago());
        verify(pagoRepository, never()).save(any(Pago.class));
        verifyNoInteractions(reservaClient, rabbitTemplate);
    }

    @Test
    void crearPago_sinRabbitMQ_igualGuardaElPago() {
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.empty());
        when(reservaClient.obtenerPorIdReserva(1L)).thenReturn(reservaDTO);
        doThrow(new AmqpConnectException(new java.net.ConnectException("sin RabbitMQ")))
                .when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class));

        PagoResponseDTO resultado = pagoService.crearPago(reservaDTO);

        assertEquals(EstadoPago.PENDIENTE, resultado.getEstadoPago());
        verify(pagoRepository).save(any(Pago.class));
    }

    @Test
    void crearPago_debeRechazarRespuestaRemotaInvalida() {
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.empty());
        when(reservaClient.obtenerPorIdReserva(1L)).thenReturn(null);

        assertThrows(IllegalStateException.class, () -> pagoService.crearPago(reservaDTO));
        verify(pagoRepository, never()).save(any(Pago.class));
        verifyNoInteractions(rabbitTemplate);
    }

    @Test
    void crearPago_debeManejarErrorRemoto() {
        FeignException errorRemoto = mock(FeignException.class);
        when(errorRemoto.status()).thenReturn(503);
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.empty());
        when(reservaClient.obtenerPorIdReserva(1L)).thenThrow(errorRemoto);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> pagoService.crearPago(reservaDTO));

        assertTrue(error.getMessage().contains("MS-Reservas"));
        verify(pagoRepository, never()).save(any(Pago.class));
        verifyNoInteractions(rabbitTemplate);
    }

    // ─── Cancelar ────────────────────────────────────────────────────────────────

    @Test
    void cancelarPorReserva_pagoPagado_guardaElReembolso() {
        pago.setEstadoPago(EstadoPago.PAGADO);
        pago.setMontoPagado(new BigDecimal("100000"));
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.of(pago));

        pagoService.cancelarPorReserva(1L, new BigDecimal("50000"));

        assertEquals(EstadoPago.CANCELADO, pago.getEstadoPago());
        assertEquals(new BigDecimal("50000"), pago.getMontoReembolso());
        verify(pagoRepository).save(pago);
        ArgumentCaptor<PagoCancelacionEvento> evento = ArgumentCaptor.forClass(PagoCancelacionEvento.class);
        verify(rabbitTemplate).convertAndSend(eq(AppConfig.PAGOS_EXCHANGE), eq(AppConfig.ROUTING_ELIMINADO), evento.capture());
        assertEquals(new BigDecimal("50000"), evento.getValue().getMontoReembolso());
    }

    @Test
    void cancelarPorReserva_pagoPendiente_noDevuelveDinero() {
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.of(pago));

        pagoService.cancelarPorReserva(1L, new BigDecimal("100000"));

        assertEquals(EstadoPago.CANCELADO, pago.getEstadoPago());
        assertEquals(BigDecimal.ZERO, pago.getMontoReembolso());
    }

    @Test
    void cancelarPorReserva_sinPago_noLanzaError() {
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> pagoService.cancelarPorReserva(1L, BigDecimal.ZERO));
        verify(pagoRepository, never()).save(any(Pago.class));
        verify(pagoRepository, never()).delete(any(Pago.class));
    }

    // ─── Confirmar a mano ────────────────────────────────────────────────────────

    @Test
    void confirmarPago_marcaComoPagado() {
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.of(pago));

        pagoService.confirmarPago(1L);

        assertEquals(EstadoPago.PAGADO, pago.getEstadoPago());
        assertEquals(new BigDecimal("100000"), pago.getMontoPagado());
        assertNotNull(pago.getFechaPago());
    }

    @Test
    void confirmarPago_siYaEstabaPagado_noLoCambia() {
        pago.setEstadoPago(EstadoPago.PAGADO);
        pago.setCodigoAutorizacion("1213");
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.of(pago));

        pagoService.confirmarPago(1L);

        assertEquals("1213", pago.getCodigoAutorizacion());
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    // ─── Webpay: iniciar ─────────────────────────────────────────────────────────

    @Test
    void iniciarPagoWebpay_creaLaTransaccionPorElTotalDeLaReserva() throws Exception {
        when(reservaClient.buscarReservaDeUsuario(1L, "INQUILINO", "inquilino@duoc.cl")).thenReturn(reservaDTO);
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.of(pago));
        when(webpay.create(anyString(), anyString(), anyDouble(), anyString()))
                .thenReturn(new WebpayPlusTransactionCreateResponse("token-123", "https://webpay/init"));

        PagoWebpayResponse respuesta = pagoService.iniciarPagoWebpay(1L, "INQUILINO", "inquilino@duoc.cl");

        assertEquals("https://webpay/init", respuesta.getUrl());
        assertEquals("token-123", respuesta.getToken());
        verify(webpay).create(startsWith("HRS-1-"), eq("reserva-1"), eq(100000.0), eq(URL_RETORNO));
        assertEquals("token-123", pago.getTokenPasarela());
        assertTrue(pago.getOrdenCompra().length() <= 26);
        assertEquals(0, BigDecimal.ZERO.compareTo(pago.getMontoSeguro()));
        verify(pagoRepository).save(pago);
    }

    @Test
    void iniciarPagoWebpay_conSeguro_sumaElSeguroAlMonto() throws Exception {
        when(reservaClient.buscarReservaDeUsuario(1L, "INQUILINO", "inquilino@duoc.cl")).thenReturn(reservaDTO);
        when(seguroClient.buscarPorReserva(1L)).thenReturn(List.of(new SeguroDTO(5L, 1L, "premium", 14000.0)));
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.of(pago));
        when(webpay.create(anyString(), anyString(), anyDouble(), anyString()))
                .thenReturn(new WebpayPlusTransactionCreateResponse("token-123", "https://webpay/init"));

        pagoService.iniciarPagoWebpay(1L, "INQUILINO", "inquilino@duoc.cl");

        // 100.000 de la estadía + 14.000 del seguro
        verify(webpay).create(startsWith("HRS-1-"), eq("reserva-1"), eq(114000.0), eq(URL_RETORNO));
        assertEquals(0, new BigDecimal("114000").compareTo(pago.getMontoTotal()));
        assertEquals(0, new BigDecimal("14000").compareTo(pago.getMontoSeguro()));
    }

    @Test
    void iniciarPagoWebpay_siMsSegurosNoResponde_noIniciaElPago() {
        when(reservaClient.buscarReservaDeUsuario(eq(1L), any(), any())).thenReturn(reservaDTO);
        when(seguroClient.buscarPorReserva(1L)).thenThrow(mock(FeignException.class));

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> pagoService.iniciarPagoWebpay(1L, "INQUILINO", "inquilino@duoc.cl"));

        assertEquals("No se pudo consultar el seguro de la reserva. Intenta nuevamente.", error.getMessage());
        verifyNoInteractions(webpay);
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @Test
    void iniciarPagoWebpay_reservaAjena_seRechaza() {
        when(reservaClient.buscarReservaDeUsuario(1L, "INQUILINO", "otro@duoc.cl"))
                .thenThrow(mock(FeignException.Forbidden.class));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> pagoService.iniciarPagoWebpay(1L, "INQUILINO", "otro@duoc.cl"));

        assertEquals("Solo puedes pagar tus propias reservas", error.getMessage());
        verifyNoInteractions(webpay);
    }

    @Test
    void iniciarPagoWebpay_reservaNoPendiente_seRechaza() {
        reservaDTO.setEstadoReserva("CONFIRMADA");
        when(reservaClient.buscarReservaDeUsuario(eq(1L), any(), any())).thenReturn(reservaDTO);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> pagoService.iniciarPagoWebpay(1L, "INQUILINO", "inquilino@duoc.cl"));

        assertEquals("Solo se pueden pagar reservas pendientes", error.getMessage());
        verifyNoInteractions(webpay);
    }

    @Test
    void iniciarPagoWebpay_plazoVencido_seRechaza() {
        reservaDTO.setFechaLimitesPago(LocalDateTime.now().minusHours(1));
        when(reservaClient.buscarReservaDeUsuario(eq(1L), any(), any())).thenReturn(reservaDTO);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> pagoService.iniciarPagoWebpay(1L, "INQUILINO", "inquilino@duoc.cl"));

        assertEquals("La reserva venció su plazo de pago", error.getMessage());
    }

    @Test
    void iniciarPagoWebpay_yaPagada_seRechaza() {
        pago.setEstadoPago(EstadoPago.PAGADO);
        when(reservaClient.buscarReservaDeUsuario(eq(1L), any(), any())).thenReturn(reservaDTO);
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.of(pago));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> pagoService.iniciarPagoWebpay(1L, "INQUILINO", "inquilino@duoc.cl"));

        assertEquals("Esta reserva ya está pagada", error.getMessage());
        verifyNoInteractions(webpay);
    }

    @Test
    void iniciarPagoWebpay_siWebpayNoResponde_lanzaWebpayException() throws Exception {
        when(reservaClient.buscarReservaDeUsuario(eq(1L), any(), any())).thenReturn(reservaDTO);
        when(pagoRepository.findByIdReserva(1L)).thenReturn(Optional.of(pago));
        when(webpay.create(anyString(), anyString(), anyDouble(), anyString()))
                .thenThrow(new TransactionCreateException(new IOException("sin conexión")));

        assertThrows(WebpayException.class,
                () -> pagoService.iniciarPagoWebpay(1L, "INQUILINO", "inquilino@duoc.cl"));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    // ─── Webpay: retorno ─────────────────────────────────────────────────────────

    private WebpayPlusTransactionCommitResponse respuestaCommit(String estado, int codigo) {
        WebpayPlusTransactionCommitResponse respuesta = new WebpayPlusTransactionCommitResponse();
        respuesta.setStatus(estado);
        respuesta.setResponseCode((byte) codigo);
        respuesta.setAmount(100000);
        respuesta.setAuthorizationCode("1213");
        CardDetail tarjeta = new CardDetail();
        tarjeta.setCardNumber("6623");
        respuesta.setCardDetail(tarjeta);
        return respuesta;
    }

    @Test
    void retornoWebpay_aprobado_marcaPagadoYConfirmaLaReserva() throws Exception {
        pago.setTokenPasarela("token-123");
        when(pagoRepository.findByTokenPasarela("token-123")).thenReturn(Optional.of(pago));
        when(webpay.commit("token-123")).thenReturn(respuestaCommit("AUTHORIZED", 0));

        String destino = pagoService.procesarRetornoWebpay("token-123", null, null);

        assertEquals(URL_FRONTEND + "/pago/resultado?estado=aprobado&reserva=1", destino);
        assertEquals(EstadoPago.PAGADO, pago.getEstadoPago());
        assertEquals(0, new BigDecimal("100000").compareTo(pago.getMontoPagado()));
        assertEquals("1213", pago.getCodigoAutorizacion());
        assertEquals("6623", pago.getUltimosDigitosTarjeta());
        verify(reservaClient).confirmarReserva(1L);
    }

    @Test
    void retornoWebpay_rechazado_quedaRechazadoYNoConfirmaLaReserva() throws Exception {
        when(pagoRepository.findByTokenPasarela("token-123")).thenReturn(Optional.of(pago));
        when(webpay.commit("token-123")).thenReturn(respuestaCommit("FAILED", -1));

        String destino = pagoService.procesarRetornoWebpay("token-123", null, null);

        assertEquals(URL_FRONTEND + "/pago/resultado?estado=rechazado&reserva=1", destino);
        assertEquals(EstadoPago.RECHAZADO, pago.getEstadoPago());
        verify(reservaClient, never()).confirmarReserva(any());
    }

    @Test
    void retornoWebpay_siYaEstabaPagado_noConfirmaDosVeces() {
        pago.setEstadoPago(EstadoPago.PAGADO);
        when(pagoRepository.findByTokenPasarela("token-123")).thenReturn(Optional.of(pago));

        String destino = pagoService.procesarRetornoWebpay("token-123", null, null);

        assertEquals(URL_FRONTEND + "/pago/resultado?estado=aprobado&reserva=1", destino);
        verifyNoInteractions(webpay, reservaClient);
    }

    @Test
    void retornoWebpay_siMSReservasFalla_elPagoQuedaAprobado() throws Exception {
        when(pagoRepository.findByTokenPasarela("token-123")).thenReturn(Optional.of(pago));
        when(webpay.commit("token-123")).thenReturn(respuestaCommit("AUTHORIZED", 0));
        doThrow(mock(FeignException.class)).when(reservaClient).confirmarReserva(1L);

        String destino = pagoService.procesarRetornoWebpay("token-123", null, null);

        assertTrue(destino.contains("estado=aprobado"));
        assertEquals(EstadoPago.PAGADO, pago.getEstadoPago());
    }

    @Test
    void retornoWebpay_errorAlConfirmar_redirigeConError() throws Exception {
        when(pagoRepository.findByTokenPasarela("token-123")).thenReturn(Optional.of(pago));
        when(webpay.commit("token-123")).thenThrow(new TransactionCommitException(new IOException("sin conexión")));

        String destino = pagoService.procesarRetornoWebpay("token-123", null, null);

        assertEquals(URL_FRONTEND + "/pago/resultado?estado=error&reserva=1", destino);
        assertEquals(EstadoPago.PENDIENTE, pago.getEstadoPago());
    }

    @Test
    void retornoWebpay_anulado_dejaElPagoPendiente() {
        when(pagoRepository.findByTokenPasarela("tbk-456")).thenReturn(Optional.of(pago));

        String destino = pagoService.procesarRetornoWebpay(null, "tbk-456", "HRS-1-99");

        assertEquals(URL_FRONTEND + "/pago/resultado?estado=anulado&reserva=1", destino);
        assertEquals(EstadoPago.PENDIENTE, pago.getEstadoPago());
        verifyNoInteractions(webpay);
    }

    @Test
    void retornoWebpay_tiempoAgotado_buscaPorOrdenDeCompra() {
        when(pagoRepository.findByOrdenCompra("HRS-1-99")).thenReturn(Optional.of(pago));

        String destino = pagoService.procesarRetornoWebpay(null, null, "HRS-1-99");

        assertEquals(URL_FRONTEND + "/pago/resultado?estado=anulado&reserva=1", destino);
    }

    @Test
    void retornoWebpay_tokenDesconocido_redirigeConError() {
        when(pagoRepository.findByTokenPasarela("otro")).thenReturn(Optional.empty());

        assertEquals(URL_FRONTEND + "/pago/resultado?estado=error",
                pagoService.procesarRetornoWebpay("otro", null, null));
    }

    // ─── Consultas y eliminar ────────────────────────────────────────────────────

    @Test
    void obtenerEntidadPorId_debeRetornarPago_cuandoExiste() {
        when(pagoRepository.findByIdPago(1L)).thenReturn(Optional.of(pago));

        assertEquals(1L, pagoService.obtenerEntidadPorId(1L).getIdPago());
    }

    @Test
    void obtenerEntidadPorId_debeLanzarExcepcion_cuandoNoExiste() {
        when(pagoRepository.findByIdPago(99L)).thenReturn(Optional.empty());

        assertThrows(PagoNoEncontradoException.class, () -> pagoService.obtenerEntidadPorId(99L));
    }

    @Test
    void obtenerTodos_debeRetornarListaDePagos() {
        when(pagoRepository.findAll()).thenReturn(List.of(pago));

        assertEquals(1, pagoService.obtenerTodos().size());
    }

    @Test
    void obtenerPorInquilino_debeRetornarSusPagos() {
        when(pagoRepository.findByIdInquilino(3L)).thenReturn(List.of(pago));

        assertEquals(1, pagoService.obtenerPorInquilino(3L).size());
    }

    @Test
    void eliminarPago_debeEliminarCorrectamente_cuandoExiste() {
        when(pagoRepository.findByIdPago(1L)).thenReturn(Optional.of(pago));

        pagoService.eliminarPago(1L);

        verify(pagoRepository, times(1)).delete(pago);
    }

    @Test
    void eliminarPago_debeLanzarExcepcion_cuandoNoExiste() {
        when(pagoRepository.findByIdPago(99L)).thenReturn(Optional.empty());

        assertThrows(PagoNoEncontradoException.class, () -> pagoService.eliminarPago(99L));
    }
}
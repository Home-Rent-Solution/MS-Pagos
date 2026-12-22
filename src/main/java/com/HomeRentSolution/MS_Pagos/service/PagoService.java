package com.HomeRentSolution.MS_Pagos.service;

import cl.transbank.webpay.exception.TransactionCommitException;
import cl.transbank.webpay.exception.TransactionCreateException;
import cl.transbank.webpay.webpayplus.WebpayPlus;
import cl.transbank.webpay.webpayplus.responses.WebpayPlusTransactionCommitResponse;
import cl.transbank.webpay.webpayplus.responses.WebpayPlusTransactionCreateResponse;
import com.HomeRentSolution.MS_Pagos.client.ReservaClient;
import com.HomeRentSolution.MS_Pagos.client.SeguroClient;
import com.HomeRentSolution.MS_Pagos.config.AppConfig;
import com.HomeRentSolution.MS_Pagos.dto.PagoCancelacionEvento;
import com.HomeRentSolution.MS_Pagos.dto.PagoCreacionEvento;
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
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
@Slf4j
public class PagoService {

    private final PagoRepository pagoRepository;
    private final RabbitTemplate rabbitTemplate;
    private final ReservaClient reservaClient;
    private final SeguroClient seguroClient;
    private final WebpayPlus.Transaction webpay;
    private final String urlRetorno;  // a dónde vuelve el navegador después del formulario de Webpay
    private final String urlFrontend; // página del frontend que muestra el resultado

    @Autowired
    public PagoService(PagoRepository pagoRepository, RabbitTemplate rabbitTemplate, ReservaClient reservaClient,
                       SeguroClient seguroClient, WebpayPlus.Transaction webpay,
                       @Value("${webpay.url-retorno}") String urlRetorno,
                       @Value("${webpay.url-frontend}") String urlFrontend) {
        this.pagoRepository = pagoRepository;
        this.rabbitTemplate = rabbitTemplate;
        this.reservaClient = reservaClient;
        this.seguroClient = seguroClient;
        this.webpay = webpay;
        this.urlRetorno = urlRetorno;
        this.urlFrontend = urlFrontend;
    }

    // ─── CREAR: al recibir reserva.creada (o por Feign, si RabbitMQ no está) ─────────────

    @Transactional
    public PagoResponseDTO crearPago(ReservaDTO request) {
        // Si el mismo aviso llega dos veces, se devuelve el pago que ya existe
        Optional<Pago> existente = pagoRepository.findByIdReserva(request.getIdReserva());
        if (existente.isPresent()) {
            log.info("La reserva {} ya tenía su pago (ID {}): no se crea otro",
                    request.getIdReserva(), existente.get().getIdPago());
            return toResponse(existente.get());
        }
        validarReservaRemota(request);

        Pago nuevoPago = new Pago();
        nuevoPago.setIdReserva(request.getIdReserva());
        nuevoPago.setIdPropiedad(request.getIdPropiedad());
        nuevoPago.setIdInquilino(request.getIdInquilino());
        nuevoPago.setMontoTotal(request.getMontoTotal() != null ? request.getMontoTotal() : BigDecimal.ZERO);
        nuevoPago.setMontoPagado(BigDecimal.ZERO);
        nuevoPago.setFechaVencimiento(request.getFechaVencimiento() != null
                ? request.getFechaVencimiento() : LocalDateTime.now().plusDays(3));
        nuevoPago.setEstadoPago(EstadoPago.PENDIENTE);
        pagoRepository.save(nuevoPago);

        publicar(AppConfig.ROUTING_CREADO, new PagoCreacionEvento(
                request.getIdReserva(), request.getIdPropiedad(), request.getIdInquilino(), nuevoPago.getMontoTotal()));
        return toResponse(nuevoPago);
    }

    private void validarReservaRemota(ReservaDTO request) {
        try {
            ReservaDTO reserva = reservaClient.obtenerPorIdReserva(request.getIdReserva());
            if (reserva == null || !request.getIdReserva().equals(reserva.getIdReserva())) {
                throw new IllegalStateException("La respuesta de MS-Reservas no corresponde a la reserva solicitada");
            }
        } catch (FeignException.NotFound ex) {
            throw new IllegalArgumentException("No existe la reserva ID: " + request.getIdReserva(), ex);
        } catch (FeignException ex) {
            log.error("Error remoto al validar la reserva {}: HTTP {}", request.getIdReserva(), ex.status());
            throw new IllegalStateException("MS-Reservas no esta disponible para validar el pago", ex);
        }
    }

    // ─── CANCELAR: al recibir reserva.cancelada (o por Feign, si RabbitMQ no está) ───────

    @Transactional
    public void cancelarPorReserva(Long idReserva, BigDecimal montoReembolso) {
        Optional<Pago> encontrado = pagoRepository.findByIdReserva(idReserva);
        if (encontrado.isEmpty()) {
            // No se lanza error: así RabbitMQ no reintenta el mensaje sin fin
            log.warn("La reserva {} se canceló, pero no tenía pago registrado", idReserva);
            return;
        }
        Pago pago = encontrado.get();
        if (pago.getEstadoPago() == EstadoPago.CANCELADO) {
            log.info("El pago de la reserva {} ya estaba cancelado", idReserva);
            return;
        }
        // Solo se devuelve dinero si el pago se había hecho, y nunca más de lo pagado
        BigDecimal reembolso = BigDecimal.ZERO;
        if (pago.getEstadoPago() == EstadoPago.PAGADO && montoReembolso != null) {
            reembolso = montoReembolso.min(pago.getMontoPagado());
        }
        pago.setEstadoPago(EstadoPago.CANCELADO);
        pago.setMontoReembolso(reembolso);
        pagoRepository.save(pago);
        log.info("Pago de la reserva {} cancelado; reembolso: {}", idReserva, reembolso);

        publicar(AppConfig.ROUTING_ELIMINADO, new PagoCancelacionEvento(
                idReserva, pago.getIdPropiedad(), pago.getIdInquilino(), reembolso));
    }

    // ─── CONFIRMAR A MANO: MS-Reservas lo llama cuando el administrador confirma la reserva ─

    @Transactional
    public void confirmarPago(Long idReserva) {
        Pago pago = pagoRepository.findByIdReserva(idReserva)
                .orElseThrow(() -> new PagoNoEncontradoException("No se encontró el pago para la reserva ID: " + idReserva));
        if (pago.getEstadoPago() == EstadoPago.PAGADO) {
            log.info("El pago de la reserva {} ya estaba pagado (Webpay)", idReserva);
            return;
        }
        pago.setEstadoPago(EstadoPago.PAGADO);
        pago.setMontoPagado(pago.getMontoTotal());
        pago.setFechaPago(LocalDateTime.now());
        pagoRepository.save(pago);
        log.info("Pago confirmado para la Reserva: {}", idReserva);
    }

    // ─── WEBPAY 1: el inquilino pide pagar una reserva ────────────────────────────────────

    @Transactional
    public PagoWebpayResponse iniciarPagoWebpay(Long idReserva, String rol, String correo) {
        if (idReserva == null) {
            throw new IllegalArgumentException("Indica la reserva que quieres pagar");
        }
        ReservaDTO reserva = buscarReservaDelInquilino(idReserva, rol, correo);
        if (!"PENDIENTE".equals(reserva.getEstadoReserva())) {
            throw new IllegalArgumentException("Solo se pueden pagar reservas pendientes");
        }
        if (reserva.getFechaLimitesPago() != null && LocalDateTime.now().isAfter(reserva.getFechaLimitesPago())) {
            throw new IllegalArgumentException("La reserva venció su plazo de pago");
        }
        // El monto lo fijan la reserva y su seguro, nunca el navegador. En pesos chilenos, sin decimales.
        BigDecimal estadia = reserva.getMontoTotal() == null ? BigDecimal.ZERO
                : reserva.getMontoTotal().setScale(0, RoundingMode.HALF_UP);
        if (estadia.signum() <= 0) {
            throw new IllegalArgumentException("La reserva no tiene un total para pagar");
        }
        BigDecimal seguro = precioDelSeguro(idReserva);
        BigDecimal monto = estadia.add(seguro);

        Pago pago = pagoRepository.findByIdReserva(idReserva).orElseGet(() -> pagoNuevo(reserva));
        if (pago.getEstadoPago() == EstadoPago.PAGADO) {
            throw new IllegalArgumentException("Esta reserva ya está pagada");
        }
        if (pago.getEstadoPago() == EstadoPago.CANCELADO) {
            throw new IllegalArgumentException("El pago de esta reserva fue cancelado");
        }

        // Una orden de compra nueva por intento (máximo 26 caracteres)
        String ordenCompra = "HRS-" + idReserva + "-" + (System.currentTimeMillis() % 1_000_000_000L);
        try {
            WebpayPlusTransactionCreateResponse respuesta =
                    webpay.create(ordenCompra, "reserva-" + idReserva, monto.doubleValue(), urlRetorno);
            pago.setMontoTotal(monto);
            pago.setMontoSeguro(seguro);
            pago.setOrdenCompra(ordenCompra);
            pago.setTokenPasarela(respuesta.getToken());
            pago.setEstadoPago(EstadoPago.PENDIENTE); // un intento rechazado vuelve a quedar pendiente
            pagoRepository.save(pago);
            log.info("[Webpay] Transacción creada para la reserva {} por {} (orden {})", idReserva, monto, ordenCompra);
            return new PagoWebpayResponse(respuesta.getUrl(), respuesta.getToken());
        } catch (IOException | TransactionCreateException e) {
            log.error("[Webpay] No se pudo crear la transacción de la reserva {}: {}", idReserva, e.getMessage());
            throw new WebpayException("No se pudo iniciar el pago en Webpay. Intenta nuevamente.", e);
        }
    }

    // MS-Reservas responde 403 si un inquilino pide una reserva que no es suya
    private ReservaDTO buscarReservaDelInquilino(Long idReserva, String rol, String correo) {
        try {
            return reservaClient.buscarReservaDeUsuario(idReserva, rol, correo);
        } catch (FeignException.Forbidden e) {
            throw new IllegalArgumentException("Solo puedes pagar tus propias reservas");
        } catch (FeignException.NotFound e) {
            throw new IllegalArgumentException("La reserva no existe");
        } catch (FeignException e) {
            throw new IllegalStateException("MS-Reservas no está disponible. Intenta nuevamente.", e);
        }
    }

    // Por si la reserva aún no tenía pago (por ejemplo, una creada antes de que existiera MS-Pagos)
    private Pago pagoNuevo(ReservaDTO reserva) {
        Pago pago = new Pago();
        pago.setIdReserva(reserva.getIdReserva());
        pago.setIdPropiedad(reserva.getIdPropiedad());
        pago.setIdInquilino(reserva.getIdInquilino());
        pago.setMontoTotal(reserva.getMontoTotal());
        pago.setMontoPagado(BigDecimal.ZERO);
        pago.setFechaVencimiento(reserva.getFechaLimitesPago() != null
                ? reserva.getFechaLimitesPago() : LocalDateTime.now().plusDays(3));
        pago.setEstadoPago(EstadoPago.PENDIENTE);
        return pago;
    }

    // ─── WEBPAY 2: Transbank devuelve al navegador ────────────────────────────────────────
    // Devuelve la dirección del frontend a la que se redirige al inquilino. Transbank envía:
    //  - token_ws: el inquilino completó el formulario → hay que confirmar (commit) la transacción
    //  - TBK_TOKEN (sin token_ws): anuló el pago en el formulario
    //  - solo TBK_ORDEN_COMPRA: se acabó el tiempo para pagar
    //  - token_ws y TBK_TOKEN: hubo un error en el formulario

    public String procesarRetornoWebpay(String tokenWs, String tbkToken, String tbkOrdenCompra) {
        if (tokenWs != null && tbkToken == null) {
            return confirmarConWebpay(tokenWs);
        }
        Optional<Pago> pago = tbkToken != null
                ? pagoRepository.findByTokenPasarela(tbkToken)
                : Optional.ofNullable(tbkOrdenCompra).flatMap(pagoRepository::findByOrdenCompra);
        Long idReserva = pago.map(Pago::getIdReserva).orElse(null);
        if (tokenWs != null) {
            log.warn("[Webpay] Error en el formulario de pago (reserva {})", idReserva);
            return urlResultado("error", idReserva);
        }
        // Anulado o sin tiempo: el pago sigue pendiente y se puede volver a intentar
        log.info("[Webpay] Pago anulado o sin terminar (reserva {})", idReserva);
        return urlResultado("anulado", idReserva);
    }

    // Sin @Transactional: el pago queda guardado antes de avisar a MS-Reservas, que a su vez
    // llama a confirmarPago(...) y lo encuentra ya pagado
    private String confirmarConWebpay(String tokenWs) {
        Pago pago = pagoRepository.findByTokenPasarela(tokenWs).orElse(null);
        if (pago == null) {
            log.warn("[Webpay] Volvió un token que no corresponde a ningún pago");
            return urlResultado("error", null);
        }
        if (pago.getEstadoPago() == EstadoPago.PAGADO) {
            return urlResultado("aprobado", pago.getIdReserva()); // recargó la página: no se confirma dos veces
        }
        try {
            WebpayPlusTransactionCommitResponse respuesta = webpay.commit(tokenWs);
            if ("AUTHORIZED".equals(respuesta.getStatus()) && respuesta.getResponseCode() == 0) {
                pago.setEstadoPago(EstadoPago.PAGADO);
                pago.setMontoPagado(BigDecimal.valueOf(respuesta.getAmount()));
                pago.setFechaPago(LocalDateTime.now());
                pago.setCodigoAutorizacion(respuesta.getAuthorizationCode());
                pago.setUltimosDigitosTarjeta(respuesta.getCardDetail() != null
                        ? respuesta.getCardDetail().getCardNumber() : null);
                pagoRepository.save(pago);
                log.info("[Webpay] Pago aprobado para la reserva {} (autorización {})",
                        pago.getIdReserva(), respuesta.getAuthorizationCode());
                confirmarReservaRemota(pago.getIdReserva());
                return urlResultado("aprobado", pago.getIdReserva());
            }
            pago.setEstadoPago(EstadoPago.RECHAZADO);
            pagoRepository.save(pago);
            log.info("[Webpay] Pago rechazado para la reserva {} (código {})", pago.getIdReserva(), respuesta.getResponseCode());
            return urlResultado("rechazado", pago.getIdReserva());
        } catch (IOException | TransactionCommitException e) {
            log.error("[Webpay] No se pudo confirmar el pago de la reserva {}: {}", pago.getIdReserva(), e.getMessage());
            return urlResultado("error", pago.getIdReserva());
        }
    }

    private void confirmarReservaRemota(Long idReserva) {
        try {
            reservaClient.confirmarReserva(idReserva);
        } catch (FeignException e) {
            // El dinero ya se cobró: el pago queda aprobado y el administrador puede confirmar la reserva
            log.error("El pago de la reserva {} quedó aprobado, pero MS-Reservas no la confirmó: HTTP {}",
                    idReserva, e.status());
        }
    }

    private String urlResultado(String estado, Long idReserva) {
        return urlFrontend + "/pago/resultado?estado=" + estado + (idReserva != null ? "&reserva=" + idReserva : "");
    }

    // ─── CONSULTAS ──────────────────────────────────────────────────────────────────────

    public Optional<Pago> obtenerPorReserva(Long idReserva) {
        return pagoRepository.findByIdReserva(idReserva);
    }

    public Pago obtenerEntidadPorId(Long idPago) {
        return pagoRepository.findByIdPago(idPago)
                .orElseThrow(() -> new PagoNoEncontradoException(idPago));
    }

    public List<Pago> obtenerTodos() {
        return pagoRepository.findAll();
    }

    public List<Pago> obtenerPorInquilino(Long idInquilino) {
        return pagoRepository.findByIdInquilino(idInquilino);
    }

    @Transactional
    public void eliminarPago(Long id) {
        Pago pago = pagoRepository.findByIdPago(id)
                .orElseThrow(() -> new PagoNoEncontradoException("No se pudo eliminar: Pago no encontrado con ID: " + id));
        pagoRepository.delete(pago);
        log.info("Pago eliminado físicamente de la base de datos: ID {}", id);
    }

    // ─── AUXILIARES ─────────────────────────────────────────────────────────────────────

    // Si RabbitMQ no está, el pago se guarda igual y solo se registra el aviso
    private void publicar(String routingKey, Object evento) {
        try {
            rabbitTemplate.convertAndSend(AppConfig.PAGOS_EXCHANGE, routingKey, evento);
            log.info("[RabbitMQ] Evento {} publicado", routingKey);
        } catch (Exception ex) {
            log.warn("[RabbitMQ] No se pudo publicar {}. Motivo: {}", routingKey, ex.getMessage());
        }
    }

    // Precio del seguro de estadía de la reserva (0 si no tiene). Si MS-Seguros no responde, no se
    // inicia el pago: cobrar sin el seguro dejaría la reserva con un seguro impago.
    private BigDecimal precioDelSeguro(Long idReserva) {
        List<SeguroDTO> seguros;
        try {
            seguros = seguroClient.buscarPorReserva(idReserva);
        } catch (FeignException e) {
            throw new IllegalStateException("No se pudo consultar el seguro de la reserva. Intenta nuevamente.");
        }
        if (seguros == null) {
            return BigDecimal.ZERO;
        }
        return seguros.stream()
                .map(SeguroDTO::getPrecio)
                .filter(Objects::nonNull)
                .map(BigDecimal::valueOf)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(0, RoundingMode.HALF_UP);
    }

    public PagoResponseDTO toResponse(Pago pago) {
        PagoResponseDTO dto = new PagoResponseDTO();
        dto.setIdPago(pago.getIdPago());
        dto.setIdReserva(pago.getIdReserva());
        dto.setIdPropiedad(pago.getIdPropiedad());
        dto.setIdInquilino(pago.getIdInquilino());
        dto.setMontoTotal(pago.getMontoTotal());
        dto.setMontoSeguro(pago.getMontoSeguro());
        dto.setMontoPagado(pago.getMontoPagado());
        dto.setMontoReembolso(pago.getMontoReembolso());
        dto.setFechaPago(pago.getFechaPago());
        dto.setFechaVencimiento(pago.getFechaVencimiento());
        dto.setEstadoPago(pago.getEstadoPago());
        dto.setCodigoAutorizacion(pago.getCodigoAutorizacion());
        dto.setUltimosDigitosTarjeta(pago.getUltimosDigitosTarjeta());
        return dto;
    }
}
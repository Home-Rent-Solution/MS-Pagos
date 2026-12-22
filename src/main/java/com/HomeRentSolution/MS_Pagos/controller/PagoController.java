package com.HomeRentSolution.MS_Pagos.controller;

import com.HomeRentSolution.MS_Pagos.assemblers.PagoAssembler;
import com.HomeRentSolution.MS_Pagos.dto.IniciarPagoRequest;
import com.HomeRentSolution.MS_Pagos.dto.PagoResponseDTO;
import com.HomeRentSolution.MS_Pagos.dto.PagoWebpayResponse;
import com.HomeRentSolution.MS_Pagos.dto.ReservaDTO;
import com.HomeRentSolution.MS_Pagos.service.PagoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;

@RestController
@RequestMapping("/api/v1/pagos")
@Tag(name = "Pagos V1", description = "API de consulta y gestión de pagos")
public class PagoController {

    private static final String CABECERA_ROL = "X-Usuario-Rol";
    private static final String CABECERA_CORREO = "X-Usuario-Correo";

    private final PagoService pagoServicios;
    private final PagoAssembler assembler;

    @Autowired
    public PagoController(PagoService pagoServicios, PagoAssembler assembler) {
        this.pagoServicios = pagoServicios;
        this.assembler = assembler;
    }

    @PostMapping
    @Operation(summary = "Crear pago", description = "Crea el pago pendiente de una reserva. Lo usa MS-Reservas cuando RabbitMQ no está disponible.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Pago creado (o el que ya existía para esa reserva)"),
            @ApiResponse(responseCode = "400", description = "Datos de reserva inválidos")
    })
    public ResponseEntity<Void> crearPago(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    description = "Datos económicos de la reserva",
                    content = @Content(schema = @Schema(implementation = ReservaDTO.class),
                            examples = @ExampleObject(value = "{\"idReserva\":25,\"idPropiedad\":10,\"idInquilino\":7,\"montoTotal\":250000}")))
            @RequestBody ReservaDTO reservaDTO) {
        pagoServicios.crearPago(reservaDTO);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @GetMapping("/recibo/{idPago}")
    @Operation(summary = "Obtener recibo por ID de pago")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pago encontrado"),
            @ApiResponse(responseCode = "404", description = "Pago no encontrado")
    })
    public ResponseEntity<PagoResponseDTO> obtenerPorId(
            @Parameter(description = "ID del pago", example = "1", required = true)
            @PathVariable Long idPago) {
        return ResponseEntity.ok(pagoServicios.toResponse(pagoServicios.obtenerEntidadPorId(idPago)));
    }

    @GetMapping("/reserva/{idReserva}")
    @Operation(summary = "Pago de una reserva", description = "Lista con el pago de la reserva, o vacía si no tiene")
    @ApiResponse(responseCode = "200", description = "Pago de la reserva (0 o 1 elemento)")
    public ResponseEntity<List<PagoResponseDTO>> obtenerPorReserva(
            @Parameter(description = "ID de la reserva", example = "1", required = true)
            @PathVariable Long idReserva) {
        return ResponseEntity.ok(pagoServicios.obtenerPorReserva(idReserva).stream()
                .map(pagoServicios::toResponse).toList());
    }

    @GetMapping("/cuenta/inquilino/{idInquilino}")
    @Operation(summary = "Pagos de un inquilino")
    @ApiResponse(responseCode = "200", description = "Pagos del inquilino")
    public ResponseEntity<List<PagoResponseDTO>> obtenerCuentaPorInquilino(
            @Parameter(description = "ID del inquilino", example = "1", required = true)
            @PathVariable Long idInquilino) {
        return ResponseEntity.ok(pagoServicios.obtenerPorInquilino(idInquilino).stream()
                .map(pagoServicios::toResponse).toList());
    }

    @GetMapping
    @Operation(summary = "Listar todos los pagos")
    @ApiResponse(responseCode = "200", description = "Pagos con enlace HATEOAS")
    public ResponseEntity<List<PagoResponseDTO>> buscarTodosLosPagos() {
        return ResponseEntity.ok(pagoServicios.obtenerTodos().stream()
                .map(assembler::toModel)
                .toList());
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Eliminar un pago por su ID")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Pago eliminado"),
            @ApiResponse(responseCode = "404", description = "Pago no encontrado")
    })
    public ResponseEntity<Void> eliminarPago(
            @Parameter(description = "ID del pago", example = "1", required = true)
            @PathVariable Long id) {
        pagoServicios.eliminarPago(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{idReserva}/confirmar")
    @Operation(summary = "Marcar como pagado", description = "Lo usa MS-Reservas cuando el administrador confirma una reserva")
    @ApiResponse(responseCode = "204", description = "Pago marcado como pagado")
    public ResponseEntity<Void> confirmarPago(
            @Parameter(description = "ID de la reserva", example = "1", required = true)
            @PathVariable Long idReserva) {
        pagoServicios.confirmarPago(idReserva);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/reserva/{idReserva}/cancelar")
    @Operation(summary = "Cancelar el pago de una reserva",
            description = "Lo usa MS-Reservas cuando RabbitMQ no está disponible. Si el pago se había hecho, guarda el reembolso.")
    @ApiResponse(responseCode = "204", description = "Pago cancelado (o la reserva no tenía pago)")
    public ResponseEntity<Void> cancelarPago(
            @Parameter(description = "ID de la reserva", example = "1", required = true)
            @PathVariable Long idReserva,
            @RequestBody ReservaDTO evento) {
        pagoServicios.cancelarPorReserva(idReserva, evento.getMontoReembolso());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/webpay")
    @Operation(summary = "Iniciar el pago de una reserva con Webpay",
            description = "Solo el inquilino dueño de una reserva pendiente. El monto lo fija la reserva. "
                    + "Devuelve la URL del formulario de Webpay y el token que el navegador le envía.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Transacción creada en Webpay",
                    content = @Content(examples = @ExampleObject(value = "{\"url\":\"https://webpay3gint.transbank.cl/webpayserver/initTransaction\",\"token\":\"01ab...\"}"))),
            @ApiResponse(responseCode = "400", description = "Reserva ajena, no pendiente, vencida o ya pagada"),
            @ApiResponse(responseCode = "502", description = "Webpay no respondió")
    })
    public ResponseEntity<PagoWebpayResponse> iniciarPagoWebpay(
            @RequestBody IniciarPagoRequest request,
            @RequestHeader(value = CABECERA_ROL, required = false) String rol,
            @RequestHeader(value = CABECERA_CORREO, required = false) String correo) {
        return ResponseEntity.ok(pagoServicios.iniciarPagoWebpay(request.getIdReserva(), rol, correo));
    }

    // Transbank devuelve al navegador aquí (por GET o POST, según el caso) y se lo redirige
    // a la página de resultado del frontend
    @RequestMapping(value = "/webpay/retorno", method = {RequestMethod.GET, RequestMethod.POST})
    @Operation(summary = "Retorno desde Webpay", description = "Confirma la transacción con Transbank y redirige al frontend")
    @ApiResponse(responseCode = "302", description = "Redirección a /pago/resultado del frontend")
    public ResponseEntity<Void> retornoWebpay(
            @RequestParam(value = "token_ws", required = false) String tokenWs,
            @RequestParam(value = "TBK_TOKEN", required = false) String tbkToken,
            @RequestParam(value = "TBK_ORDEN_COMPRA", required = false) String tbkOrdenCompra) {
        String destino = pagoServicios.procesarRetornoWebpay(tokenWs, tbkToken, tbkOrdenCompra);
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(destino)).build();
    }
}
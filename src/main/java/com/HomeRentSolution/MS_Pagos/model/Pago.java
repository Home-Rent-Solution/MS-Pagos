package com.HomeRentSolution.MS_Pagos.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.persistence.Id;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "pagos")
public class Pago {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long idPago;

    @Column(name = "id_reserva", nullable = false)
    private Long idReserva;

    @Column(name = "id_propiedad", nullable = false)
    private Long idPropiedad;

    @Column(name = "id_inquilino", nullable = false)
    private Long idInquilino;

    @Column(nullable = false)
    private BigDecimal montoTotal;

    @Column(unique = true)
    private String tokenPasarela;

    @Column(nullable = false)
    private BigDecimal montoPagado;

    @Column(nullable = false)
    private BigDecimal montoReembolso = BigDecimal.ZERO;

    // Parte de montoTotal que corresponde al seguro de estadía (0 si la reserva no tiene seguro)
    @Column(name = "monto_seguro")
    private BigDecimal montoSeguro = BigDecimal.ZERO;

    // Texto (VARCHAR) y no ENUM de MySQL: así se pueden agregar estados nuevos sin migrar la tabla
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "estado_pago", length = 20)
    private EstadoPago estadoPago;

    @Column(nullable = true)
    private LocalDateTime fechaPago;

    @Column(nullable = false)
    private LocalDateTime fechaVencimiento;

    // Orden de compra enviada a Webpay (una nueva por cada intento de pago)
    @Column(name = "orden_compra", length = 26)
    private String ordenCompra;

    // Código de autorización que entrega Transbank cuando aprueba el pago
    @Column(name = "codigo_autorizacion")
    private String codigoAutorizacion;

    // Últimos 4 dígitos de la tarjeta: Transbank nunca entrega el número completo
    @Column(name = "ultimos_digitos_tarjeta", length = 4)
    private String ultimosDigitosTarjeta;
}
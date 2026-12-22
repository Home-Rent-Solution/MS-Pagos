package com.HomeRentSolution.MS_Pagos.model;

public enum EstadoPago {
    PENDIENTE,
    PAGADO,
    RECHAZADO, // Webpay no aprobó el pago: la reserva sigue pendiente y se puede reintentar
    CANCELADO,
    VENCIDO
}
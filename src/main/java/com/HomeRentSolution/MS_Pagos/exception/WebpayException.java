package com.HomeRentSolution.MS_Pagos.exception;

// Transbank no respondió o rechazó la creación de la transacción
public class WebpayException extends RuntimeException {
    public WebpayException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
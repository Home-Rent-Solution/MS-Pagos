package com.HomeRentSolution.MS_Pagos.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

// Lo que necesita el navegador para ir al formulario de Webpay:
// enviar token_ws por POST a la url
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PagoWebpayResponse {
    private String url;
    private String token;
}

package com.HomeRentSolution.MS_Pagos.config;

import cl.transbank.common.IntegrationApiKeys;
import cl.transbank.common.IntegrationCommerceCodes;
import cl.transbank.common.IntegrationType;
import cl.transbank.webpay.common.WebpayOptions;
import cl.transbank.webpay.webpayplus.WebpayPlus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WebpayConfig {

    // Sin código de comercio ni llave configurados se usa el ambiente de INTEGRACIÓN de Transbank
    // con las credenciales públicas de prueba que trae el SDK: no se cobra dinero real.
    // En producción se configuran WEBPAY_CODIGO_COMERCIO y WEBPAY_API_KEY.
    @Bean
    public WebpayPlus.Transaction transaccionWebpay(
            @Value("${webpay.codigo-comercio:}") String codigoComercio,
            @Value("${webpay.api-key:}") String apiKey) {
        if (codigoComercio.isBlank() || apiKey.isBlank()) {
            return new WebpayPlus.Transaction(new WebpayOptions(
                    IntegrationCommerceCodes.WEBPAY_PLUS, IntegrationApiKeys.WEBPAY, IntegrationType.TEST));
        }
        return new WebpayPlus.Transaction(new WebpayOptions(codigoComercio, apiKey, IntegrationType.LIVE));
    }
}

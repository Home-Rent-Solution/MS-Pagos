package com.HomeRentSolution.MS_Pagos.config;

import com.HomeRentSolution.MS_Pagos.model.EstadoPago;
import com.HomeRentSolution.MS_Pagos.model.Pago;
import com.HomeRentSolution.MS_Pagos.repository.PagoRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Autowired;

// Un pago por cada reserva de ejemplo de MS-Reservas, en el estado que le corresponde:
// la 1 está pendiente, la 2 confirmada (pagada) y la 3 cancelada antes de pagar.
@Component
public class DataInitializar implements CommandLineRunner {

    private final PagoRepository pagoRepository;

    @Autowired
    public DataInitializar(PagoRepository pagoRepository) {
        this.pagoRepository = pagoRepository;
    }

    @Override
    public void run(String... args) {
        if (pagoRepository.count() > 0) {
            return;
        }
        LocalDateTime ahora = LocalDateTime.now();

        Pago pendiente = crear(1L, 1L, 1L, "500000", EstadoPago.PENDIENTE, ahora.plusDays(3));
        pagoRepository.save(pendiente);

        // Reserva 2: $750.000 de estadía + $287.000 del seguro Premium de ejemplo de MS-Seguros (41 noches × $7.000)
        Pago pagado = crear(2L, 2L, 1L, "1037000", EstadoPago.PAGADO, ahora.minusDays(2));
        pagado.setMontoSeguro(new BigDecimal("287000"));
        pagado.setMontoPagado(new BigDecimal("1037000"));
        pagado.setFechaPago(ahora.minusDays(4));
        pagado.setCodigoAutorizacion("1213");
        pagado.setUltimosDigitosTarjeta("6623");
        pagoRepository.save(pagado);

        Pago cancelado = crear(3L, 3L, 2L, "300000", EstadoPago.CANCELADO, ahora.minusDays(7));
        pagoRepository.save(cancelado);
    }

    private Pago crear(Long idReserva, Long idPropiedad, Long idInquilino, String monto,
                       EstadoPago estado, LocalDateTime vencimiento) {
        Pago pago = new Pago();
        pago.setIdReserva(idReserva);
        pago.setIdPropiedad(idPropiedad);
        pago.setIdInquilino(idInquilino);
        pago.setMontoTotal(new BigDecimal(monto));
        pago.setMontoPagado(BigDecimal.ZERO);
        pago.setMontoReembolso(BigDecimal.ZERO);
        pago.setEstadoPago(estado);
        pago.setFechaVencimiento(vencimiento);
        return pago;
    }
}
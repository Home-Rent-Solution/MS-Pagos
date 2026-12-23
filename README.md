# MS-Pagos

[![CI](https://github.com/Home-Rent-Solution/MS-Pagos/actions/workflows/ci.yml/badge.svg)](https://github.com/Home-Rent-Solution/MS-Pagos/actions/workflows/ci.yml)

Microservicio de **pagos** de [Home Rent Solution](https://github.com/Home-Rent-Solution). El inquilino paga su reserva, más el seguro de estadía si lo contrató, con **Webpay Plus** desde "Mis reservas" en el [frontend](https://github.com/HomeRentSolutionII/homerentsolution-web). Cuando Transbank aprueba el pago, la reserva se confirma sola.

Usa el **ambiente de integración de Transbank**, con las credenciales públicas de prueba del SDK: no se cobra dinero real.

## Cómo se paga una reserva

```mermaid
sequenceDiagram
    actor I as Inquilino
    participant F as Frontend
    participant P as MS-Pagos
    participant R as MS-Reservas
    participant S as MS-Seguros
    participant T as Webpay (Transbank)
    I->>F: Pagar
    F->>P: POST /webpay {idReserva}
    P->>R: GET /reservas/{id} (con la sesión del inquilino)
    R-->>P: Reserva pendiente, monto y plazo
    P->>S: GET /seguros/reserva/{id}
    S-->>P: Precio del seguro (si tiene)
    P->>T: create(orden, estadía + seguro, url de retorno)
    T-->>P: token y url
    P-->>F: token y url
    F->>T: Formulario de pago (POST token_ws)
    T->>P: Retorno con token_ws
    P->>T: commit(token)
    T-->>P: AUTHORIZED, código y últimos 4 dígitos
    P->>R: PUT /reservas/{id}/confirmar
    P-->>F: /pago/resultado?estado=aprobado
```

- **El monto lo fija MS-Pagos**: el total de la reserva más el precio de su seguro. El navegador solo dice qué reserva quiere pagar. Si MS-Seguros no responde, el pago no se inicia, para no cobrar sin el seguro.
- **Solo se paga una reserva propia**, Pendiente y dentro de su plazo de pago. MS-Reservas comprueba que la reserva sea del inquilino de la sesión.
- **El retorno es público** en el Gateway, porque Transbank devuelve el navegador sin la sesión. El pago se verifica siempre con `commit` contra Transbank, así que nadie puede aprobarlo llamando a esa ruta.
- Si el inquilino anula la compra, Webpay rechaza la tarjeta o se acaba el tiempo, el pago sigue Pendiente (o queda Rechazado) y se puede volver a intentar.

## Estados

```mermaid
stateDiagram-v2
    [*] --> PENDIENTE: reserva.creada
    PENDIENTE --> PAGADO: Webpay aprueba
    PENDIENTE --> RECHAZADO: Webpay rechaza
    RECHAZADO --> PENDIENTE: Nuevo intento
    PENDIENTE --> CANCELADO: reserva.cancelada
    PAGADO --> CANCELADO: reserva.cancelada (con reembolso)
```

Al cancelar una reserva pagada se guarda el **reembolso** que calcula MS-Reservas: 100 % si faltan más de 72 horas para el ingreso, 50 % si faltan más de 24 y nada si faltan menos. El reembolso queda registrado, pero no se devuelve por Webpay.

## Endpoints

Base: `/api/v1/pagos`, a través del API Gateway (`http://localhost:8090`).

| Método | Ruta | Quién | Qué hace |
|---|---|---|---|
| POST | `/webpay` | Inquilino | Inicia el pago de una reserva y devuelve el `token` y la `url` de Webpay |
| GET, POST | `/webpay/retorno` | Público | Retorno de Transbank: confirma el pago y redirige al frontend |
| GET | `/` | Administrador | Todos los pagos |
| GET | `/recibo/{idPago}` | Administrador | Un pago por su id |
| GET | `/reserva/{idReserva}` | Administrador | El pago de una reserva (lista vacía si no tiene) |
| GET | `/cuenta/inquilino/{idInquilino}` | Administrador | Pagos de un inquilino |
| POST | `/` | Administrador | Registra el pago de una reserva (lo usa MS-Reservas como respaldo) |
| PUT | `/{idReserva}/confirmar` | Administrador | Marca como pagado el pago de una reserva |
| PUT | `/reserva/{idReserva}/cancelar` | Administrador | Cancela el pago de una reserva, con su reembolso (respaldo de MS-Reservas) |
| DELETE | `/{id}` | Administrador | Elimina un pago |

También hay una versión con enlaces HATEOAS en `/api/v2/pagos` (listar y buscar por id). Swagger: `http://localhost:8085/doc/swagger-ui.html`.

## Modelo de datos

Base `db_pagos`, tabla `pagos`:

| Columna | Tipo | Notas |
|---|---|---|
| `id_pago` | BIGINT | Clave primaria, autoincremental |
| `id_reserva`, `id_propiedad`, `id_inquilino` | BIGINT | Ids en los otros servicios |
| `monto_total` | DECIMAL | Total a pagar: estadía más seguro |
| `monto_seguro` | DECIMAL | Parte del total que es el seguro (0 si no tiene) |
| `monto_pagado` | DECIMAL | Lo que aprobó Webpay |
| `monto_reembolso` | DECIMAL | Reembolso al cancelar |
| `estado_pago` | VARCHAR(20) | Uno de los estados de arriba |
| `fecha_vencimiento` | DATETIME | Plazo de pago de la reserva |
| `fecha_pago` | DATETIME | Cuándo se aprobó |
| `token_pasarela` | VARCHAR | Token de la transacción en Webpay |
| `orden_compra` | VARCHAR(26) | Orden enviada a Webpay (`HRS-{reserva}-{n}`) |
| `codigo_autorizacion` | VARCHAR | Código de autorización de Transbank |
| `ultimos_digitos_tarjeta` | VARCHAR(4) | Últimos 4 dígitos de la tarjeta |

## Comunicación con otros servicios

| Servicio | Cómo | Para qué |
|---|---|---|
| MS-Reservas | RabbitMQ (`reserva.creada`, `reserva.cancelada` en `reservas.exchange`) | Crear el pago pendiente y cancelarlo con su reembolso |
| MS-Reservas | OpenFeign | Validar la reserva, comprobar que es del inquilino y confirmarla al aprobarse el pago |
| MS-Reservas | RabbitMQ (`pago.creado`, `pago.eliminado` en `pagos.exchange`) | Avisar los cambios del pago |
| MS-Seguros | OpenFeign (`GET /api/v1/seguros/reserva/{id}`) | Sumar el precio del seguro al pago |
| Transbank | SDK de Webpay Plus | Crear y confirmar la transacción |

## Cómo levantarlo

Requisitos: **Java 25**, **MySQL** (usuario `root` sin contraseña, o la URL en `SPRING_DATASOURCE_URL`) e **internet** para llegar a Transbank. RabbitMQ es opcional: sin él, MS-Reservas avisa por Feign.

```powershell
.\mvnw.cmd spring-boot:run
```

- Puerto: **8085**.
- Crea la base `db_pagos` si no existe y la primera vez carga un pago por cada reserva de ejemplo de MS-Reservas.
- Para pagar en producción se configuran `WEBPAY_CODIGO_COMERCIO` y `WEBPAY_API_KEY`. Sin ellas se usa el ambiente de integración.
- Para el sistema completo, ver el repo [Infraestructura](https://github.com/Home-Rent-Solution/Infraestructura).

### Datos de prueba de Transbank

| Dato | Valor |
|---|---|
| Tarjeta aprobada | VISA `4051 8856 0044 6623`, CVV `123`, cualquier fecha futura |
| Tarjeta rechazada | Mastercard `5186 0595 5959 0568`, CVV `123`, cualquier fecha futura |
| Banco de prueba | RUT `11.111.111-1`, clave `123` |

## Pruebas

```powershell
.\mvnw.cmd test
```

53 pruebas con JUnit 5 y Mockito: servicio (validaciones, idempotencia, suma del seguro, retorno de Webpay aprobado, rechazado, anulado y con error, reembolso), controladores, listeners de RabbitMQ, manejo de errores y assembler HATEOAS. Webpay se simula, así que las pruebas no se conectan a Transbank. Se ejecutan solas en cada push con GitHub Actions.

## Tecnologías

Java 25 · Spring Boot 3.5 · Spring Data JPA · MySQL 8 · Transbank SDK (Webpay Plus) · Spring AMQP (RabbitMQ) · OpenFeign · Eureka Client · Spring HATEOAS · springdoc-openapi (Swagger) · Lombok · JUnit 5 · Mockito · JaCoCo
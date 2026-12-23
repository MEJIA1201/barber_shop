# Filo · Gestor de citas y fidelización para barberías

Aplicación web (pensada para móvil) para que los clientes de una barbería reserven turno eligiendo **servicio, barbero, fecha y hora**, y para que la barbería gestione su agenda y la **tarjeta de puntos** de cada cliente.

> Proyecto de portafolio: backend en Java con Javalin, base de datos SQLite y un front de una sola página sin frameworks.

## Funcionalidades

- **Reserva en 4 pasos**: servicio → barbero y fecha → datos del cliente → confirmación, con barra de progreso, transiciones entre pasos y validación en cada paso.
- **Disponibilidad real**: las horas se consultan al servidor; las ocupadas aparecen tachadas y no se pueden elegir.
- **Sin dobles reservas**: un índice único en la base de datos impide que un barbero tenga dos citas activas a la misma hora, incluso si dos personas confirman a la vez (el segundo recibe un aviso y vuelve a elegir hora).
- **Reglas de agenda**: no se reserva en fechas pasadas, en domingos ni en horas que ya pasaron hoy (zona horaria `America/Bogota`).
- **Validación en cliente y servidor**: nombre (2–60 caracteres), teléfono (mínimo 7 dígitos), fecha y hora válidas.
- **Fidelización**: cada cita completada suma 10 puntos al cliente, que puede consultarlos por su teléfono.
- **Panel de administración (API)**: listar citas por día, completarlas (suma puntos) o cancelarlas, protegido con token.
- **Accesibilidad y experiencia**: navegación con teclado, foco visible, estados de carga, mensajes de error claros y respeto a `prefers-reduced-motion`.

## Stack

| Capa | Tecnología |
|------|------------|
| Backend | Java 17, [Javalin 6](https://javalin.io/) |
| Base de datos | SQLite (`sqlite-jdbc`) |
| Front | HTML, CSS y JavaScript vanilla |
| Build | Maven |

## Estructura

```
barber_shop/
├── pom.xml
└── src/main/
    ├── java/com/barberia/
    │   ├── Main.java      # rutas, validaciones y reglas de negocio
    │   └── Db.java        # conexión, esquema y datos de ejemplo
    └── resources/public/
        └── index.html     # landing + asistente de reserva
```

## Requisitos

- JDK 17 o superior
- Maven 3.8 o superior

## Instalación y ejecución

```bash
git clone https://github.com/MEJIA1201/barber_shop.git
cd barber_shop
mvn compile exec:java
```

Abre <http://localhost:7070>. La primera vez se crea el archivo `barberia.db` con 3 barberos y 4 servicios de ejemplo.

### Variables de entorno

| Variable | Por defecto | Uso |
|----------|-------------|-----|
| `PORT` | `7070` | Puerto del servidor |
| `ADMIN_TOKEN` | `admin123` | Token de las rutas `/api/admin/*`. **Cámbialo fuera de desarrollo.** |

```bash
ADMIN_TOKEN=mi-clave-secreta PORT=8080 mvn compile exec:java
```

## API

### Pública

| Método | Ruta | Descripción |
|--------|------|-------------|
| GET | `/api/servicios` | Lista de servicios con precio |
| GET | `/api/barberos` | Lista de barberos |
| GET | `/api/disponibilidad?barberoId=1&fecha=2026-12-20` | Horas del día con `libre: true/false` |
| POST | `/api/citas` | Crea una cita (`nombre`, `telefono`, `barberoId`, `servicioId`, `fecha`, `hora`) |
| GET | `/api/puntos?telefono=3001234567` | Puntos acumulados del cliente |

### Administración (cabecera `X-Admin-Token`)

| Método | Ruta | Descripción |
|--------|------|-------------|
| GET | `/api/admin/citas?fecha=AAAA-MM-DD` | Agenda del día |
| POST | `/api/admin/citas/{id}/completar` | Marca la cita como completada y suma puntos |
| POST | `/api/admin/citas/{id}/cancelar` | Cancela la cita y libera el horario |

Ejemplo:

```bash
curl -H "X-Admin-Token: admin123" "http://localhost:7070/api/admin/citas?fecha=2026-12-20"
```

## Modelo de datos

`barberos`, `servicios`, `clientes` (teléfono único, puntos) y `citas` (cliente, barbero, servicio, fecha, hora, estado). El índice parcial `ux_slot` sobre `(barbero_id, fecha, hora)` donde `estado != 'cancelada'` garantiza que no haya solapamientos.

## Limitaciones conocidas y próximos pasos

- Los turnos son de una hora fija (09:00–17:00); la duración de cada servicio es informativa. Para turnos de duración variable habría que guardar hora de fin y validar solapamientos por rango.
- No hay interfaz gráfica para el administrador, solo API.
- La autenticación de administrador es un token único; para producción conviene un login real.
- Aún no hay pruebas automatizadas.

## Licencia

Proyecto personal con fines de portafolio.

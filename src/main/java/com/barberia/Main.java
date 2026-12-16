package com.barberia;

import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.ConflictResponse;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.HttpResponseException;
import io.javalin.http.NotFoundResponse;
import io.javalin.http.staticfiles.Location;

import java.sql.*;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.*;

public class Main {
    static final List<String> HORAS = List.of("09:00", "10:00", "11:00", "12:00", "13:00", "14:00", "15:00", "16:00", "17:00");
    static final int PUNTOS_POR_VISITA = 10;
    static final ZoneId ZONA = ZoneId.of("America/Bogota");
    // shortcut: token único en una variable de entorno, cambiar por login real de barbería antes de venderlo
    static final String ADMIN_TOKEN = System.getenv().getOrDefault("ADMIN_TOKEN", "admin123");

    record CitaReq(String nombre, String telefono, Integer barberoId, Integer servicioId, String fecha, String hora) {}

    public static void main(String[] args) throws Exception {
        Db.init();

        Javalin app = Javalin.create(cfg -> cfg.staticFiles.add("/public", Location.CLASSPATH));

        app.exception(HttpResponseException.class,
                (e, ctx) -> ctx.status(e.getStatus()).json(Map.of("error", e.getMessage())));
        app.exception(Exception.class, (e, ctx) -> {
            e.printStackTrace();
            ctx.status(500).json(Map.of("error", "Error interno"));
        });

        // ---- público ----
        app.get("/api/barberos", ctx -> ctx.json(Db.query("SELECT id, nombre FROM barberos")));
        app.get("/api/servicios", ctx -> ctx.json(Db.query("SELECT id, nombre, precio FROM servicios")));

        app.get("/api/disponibilidad", ctx -> {
            int barbero = intParam(ctx, "barberoId");
            String fecha = fechaValida(ctx.queryParam("fecha"));
            Set<Object> ocupadas = new HashSet<>();
            for (var r : Db.query("SELECT hora FROM citas WHERE barbero_id=? AND fecha=? AND estado != 'cancelada'", barbero, fecha))
                ocupadas.add(r.get("hora"));
            // todas las horas con su estado, para que el front pinte las ocupadas tachadas
            ctx.json(HORAS.stream().map(h -> Map.of("hora", h, "libre", !ocupadas.contains(h) && reservable(fecha, h))).toList());
        });

        app.post("/api/citas", Main::crearCita);

        app.get("/api/puntos", ctx -> {
            String tel = ctx.queryParam("telefono");
            if (tel == null || tel.isBlank()) throw new BadRequestResponse("Falta el teléfono");
            var r = Db.query("SELECT nombre, puntos FROM clientes WHERE telefono=?", tel.trim());
            if (r.isEmpty()) throw new NotFoundResponse("No hay cliente con ese teléfono");
            ctx.json(r.get(0));
        });

        // ---- admin (barbero/dueño) ----
        app.before("/api/admin/*", ctx -> {
            if (!ADMIN_TOKEN.equals(ctx.header("X-Admin-Token"))) throw new ForbiddenResponse("Token inválido");
        });

        app.get("/api/admin/citas", ctx -> {
            String fecha = fechaValida(ctx.queryParam("fecha"));
            ctx.json(Db.query("""
                SELECT ci.id, ci.hora, ci.estado, b.nombre AS barbero, s.nombre AS servicio, cl.nombre AS cliente, cl.telefono
                FROM citas ci
                JOIN barberos b ON b.id = ci.barbero_id
                JOIN servicios s ON s.id = ci.servicio_id
                JOIN clientes cl ON cl.id = ci.cliente_id
                WHERE ci.fecha = ? ORDER BY ci.hora""", fecha));
        });

        app.post("/api/admin/citas/{id}/completar", ctx -> {
            int id = pathId(ctx);
            try (Connection c = Db.conn()) {
                c.setAutoCommit(false);
                try (PreparedStatement up = c.prepareStatement("UPDATE citas SET estado='completada' WHERE id=? AND estado='agendada'")) {
                    up.setInt(1, id);
                    if (up.executeUpdate() == 0) throw new ConflictResponse("La cita no existe o ya fue cerrada");
                }
                try (PreparedStatement pts = c.prepareStatement(
                        "UPDATE clientes SET puntos = puntos + ? WHERE id = (SELECT cliente_id FROM citas WHERE id=?)")) {
                    pts.setInt(1, PUNTOS_POR_VISITA);
                    pts.setInt(2, id);
                    pts.executeUpdate();
                }
                c.commit();
            }
            ctx.json(Map.of("ok", true, "puntosSumados", PUNTOS_POR_VISITA));
        });

        app.post("/api/admin/citas/{id}/cancelar", ctx -> {
            int id = pathId(ctx);
            try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(
                    "UPDATE citas SET estado='cancelada' WHERE id=? AND estado='agendada'")) {
                ps.setInt(1, id);
                if (ps.executeUpdate() == 0) throw new ConflictResponse("La cita no existe o ya fue cerrada");
            }
            ctx.json(Map.of("ok", true));
        });

        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "7070"));
        app.start(port);
        System.out.println("Abre http://localhost:" + port);
    }

    static void crearCita(Context ctx) throws Exception {
        CitaReq r = ctx.bodyAsClass(CitaReq.class);
        if (r.nombre() == null || r.nombre().isBlank() || r.telefono() == null || r.telefono().isBlank()
                || r.barberoId() == null || r.servicioId() == null || r.hora() == null)
            throw new BadRequestResponse("Faltan datos");
        String fecha = fechaValida(r.fecha());
        if (!HORAS.contains(r.hora())) throw new BadRequestResponse("Hora inválida");
        if (!reservable(fecha, r.hora())) throw new BadRequestResponse("Ese horario ya no está disponible");
        if (r.nombre().trim().length() < 2 || r.nombre().trim().length() > 60)
            throw new BadRequestResponse("Nombre inválido (2 a 60 caracteres)");
        if (r.telefono().replaceAll("\\D", "").length() < 7 || r.telefono().length() > 20)
            throw new BadRequestResponse("Teléfono inválido (mínimo 7 dígitos)");

        try (Connection c = Db.conn()) {
            c.setAutoCommit(false);
            try (PreparedStatement up = c.prepareStatement(
                    "INSERT INTO clientes(telefono, nombre) VALUES(?, ?) ON CONFLICT(telefono) DO UPDATE SET nombre=excluded.nombre")) {
                up.setString(1, r.telefono().trim());
                up.setString(2, r.nombre().trim());
                up.executeUpdate();
            }
            int clienteId;
            try (PreparedStatement sel = c.prepareStatement("SELECT id FROM clientes WHERE telefono=?")) {
                sel.setString(1, r.telefono().trim());
                ResultSet rs = sel.executeQuery();
                rs.next();
                clienteId = rs.getInt(1);
            }
            try (PreparedStatement ins = c.prepareStatement(
                    "INSERT INTO citas(cliente_id, barbero_id, servicio_id, fecha, hora) VALUES(?,?,?,?,?)")) {
                ins.setInt(1, clienteId);
                ins.setInt(2, r.barberoId());
                ins.setInt(3, r.servicioId());
                ins.setString(4, fecha);
                ins.setString(5, r.hora());
                ins.executeUpdate();
            } catch (SQLException e) {
                c.rollback();
                String m = String.valueOf(e.getMessage());
                if (m.contains("UNIQUE")) throw new ConflictResponse("Ese horario ya fue tomado, elige otro");
                if (m.contains("FOREIGN KEY")) throw new BadRequestResponse("Barbero o servicio inválido");
                throw e;
            }
            c.commit();
        }
        ctx.status(201).json(Map.of("ok", true));
    }

    // no se atiende los domingos y no se puede reservar una hora que ya pasó hoy
    static boolean reservable(String fecha, String hora) {
        LocalDate d = LocalDate.parse(fecha);
        if (d.getDayOfWeek() == DayOfWeek.SUNDAY) return false;
        return !d.equals(LocalDate.now(ZONA)) || LocalTime.parse(hora).isAfter(LocalTime.now(ZONA));
    }

    static int pathId(Context ctx) {
        try {
            return Integer.parseInt(ctx.pathParam("id"));
        } catch (NumberFormatException e) {
            throw new BadRequestResponse("Id inválido");
        }
    }

    static int intParam(Context ctx, String name) {
        try {
            return Integer.parseInt(Objects.requireNonNull(ctx.queryParam(name)));
        } catch (RuntimeException e) {
            throw new BadRequestResponse("Parámetro inválido: " + name);
        }
    }

    // valida formato YYYY-MM-DD y que no sea una fecha pasada
    static String fechaValida(String f) {
        try {
            LocalDate d = LocalDate.parse(Objects.requireNonNull(f));
            if (d.isBefore(LocalDate.now(ZONA))) throw new BadRequestResponse("La fecha ya pasó");
            return d.toString();
        } catch (DateTimeException | NullPointerException e) {
            throw new BadRequestResponse("Fecha inválida (usa AAAA-MM-DD)");
        }
    }
}

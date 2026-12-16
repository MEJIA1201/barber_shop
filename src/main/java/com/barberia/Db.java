package com.barberia;

import java.sql.*;
import java.util.*;

public class Db {
    static final String URL = "jdbc:sqlite:barberia.db";

    static Connection conn() throws SQLException {
        Connection c = DriverManager.getConnection(URL);
        try (Statement s = c.createStatement()) {
            s.execute("PRAGMA foreign_keys=ON");
        }
        return c;
    }

    static void init() throws SQLException {
        try (Connection c = conn(); Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS barberos(id INTEGER PRIMARY KEY, nombre TEXT NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS servicios(id INTEGER PRIMARY KEY, nombre TEXT NOT NULL, precio INTEGER NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS clientes(id INTEGER PRIMARY KEY, telefono TEXT NOT NULL UNIQUE, nombre TEXT NOT NULL, puntos INTEGER NOT NULL DEFAULT 0)");
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS citas(
                  id INTEGER PRIMARY KEY,
                  cliente_id INTEGER NOT NULL REFERENCES clientes(id),
                  barbero_id INTEGER NOT NULL REFERENCES barberos(id),
                  servicio_id INTEGER NOT NULL REFERENCES servicios(id),
                  fecha TEXT NOT NULL,
                  hora TEXT NOT NULL,
                  estado TEXT NOT NULL DEFAULT 'agendada')""");
            // un barbero no puede tener dos citas activas a la misma hora
            s.executeUpdate("CREATE UNIQUE INDEX IF NOT EXISTS ux_slot ON citas(barbero_id, fecha, hora) WHERE estado != 'cancelada'");

            // datos de ejemplo solo la primera vez
            try (ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM barberos")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    s.executeUpdate("INSERT INTO barberos(nombre) VALUES ('Santi'), ('Camilo'), ('Yeison')");
                    s.executeUpdate("INSERT INTO servicios(nombre, precio) VALUES ('Corte', 25000), ('Corte + barba', 35000), ('Arreglo de barba', 20000), ('Corte + afeitado', 45000)");
                }
            }
        }
    }

    static List<Map<String, Object>> query(String sql, Object... params) throws SQLException {
        try (Connection c = conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) ps.setObject(i + 1, params[i]);
            try (ResultSet rs = ps.executeQuery()) {
                ResultSetMetaData md = rs.getMetaData();
                List<Map<String, Object>> out = new ArrayList<>();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= md.getColumnCount(); i++) row.put(md.getColumnLabel(i), rs.getObject(i));
                    out.add(row);
                }
                return out;
            }
        }
    }
}

package co.edu.icesi.smartgrid.comun;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

public final class PoolConexiones implements AutoCloseable {

    private final BlockingQueue<Connection> conexiones;

    public PoolConexiones(String url, String usuario, String clave, int tamano) throws SQLException, InterruptedException {
        conexiones = new ArrayBlockingQueue<>(tamano);
        long limite = System.currentTimeMillis() + 60_000;
        for (int i = 0; i < tamano; i++) {
            while (true) {
                try {
                    conexiones.add(DriverManager.getConnection(conLotes(url), usuario, clave));
                    break;
                } catch (SQLException e) {
                    if (System.currentTimeMillis() > limite) {
                        throw e;
                    }
                    System.out.println("Esperando la base de datos en " + url + " ...");
                    Thread.sleep(2000);
                }
            }
        }
    }

    public Connection tomar() throws SQLException {
        try {
            Connection c = conexiones.poll(10, TimeUnit.SECONDS);
            if (c == null) {
                throw new SQLException("No hay conexiones disponibles");
            }
            return c;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SQLException(e);
        }
    }

    public void devolver(Connection c) {
        conexiones.offer(c);
    }

    public void ejecutarScript(String recurso) throws SQLException, IOException {
        String sql;
        try (InputStream in = PoolConexiones.class.getResourceAsStream(recurso)) {
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Connection c = tomar();
        try (Statement s = c.createStatement()) {
            for (String sentencia : sql.split(";")) {
                if (!sentencia.isBlank()) {
                    s.execute(sentencia);
                }
            }
        } finally {
            devolver(c);
        }
    }

    @Override
    public void close() {
        for (Connection c : conexiones) {
            try {
                c.close();
            } catch (SQLException ignorada) {
                System.err.println(ignorada.getMessage());
            }
        }
    }

    private static String conLotes(String url) {
        if (url.contains("reWriteBatchedInserts")) {
            return url;
        }
        return url + (url.contains("?") ? "&" : "?") + "reWriteBatchedInserts=true";
    }
}

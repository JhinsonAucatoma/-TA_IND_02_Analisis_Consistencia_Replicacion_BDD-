package ec.edu.uteq.bancoaustro.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ConsultaDistribuidaService {

    private final JdbcTemplate jdbcCuenca;
    private final JdbcTemplate jdbcQuito;
    private final JdbcTemplate jdbcGuayaquil;

    public ConsultaDistribuidaService(
            @Qualifier("dsCuenca") DataSource dsCuenca,
            @Qualifier("dsQuito") DataSource dsQuito,
            @Qualifier("dsGuayaquil") DataSource dsGuayaquil) {
        this.jdbcCuenca = new JdbcTemplate(dsCuenca);
        this.jdbcQuito = new JdbcTemplate(dsQuito);
        this.jdbcGuayaquil = new JdbcTemplate(dsGuayaquil);
    }

    public Map<String, Object> consultarSaldo(String numero) {
        JdbcTemplate destino = enrutar(numero);
        String sql = "SELECT numero, saldo, oficina FROM cuentas WHERE numero = ?";
        List<Map<String, Object>> filas = destino.queryForList(sql, numero);
        if (filas.isEmpty()) {
            return Map.of("error", "Cuenta no encontrada", "numero", numero);
        }
        return filas.get(0);
    }

    public Map<String, Object> listarTodosLosClientes() {
        String sql = "SELECT cedula, nombre, ciudad FROM clientes";
        List<Map<String, Object>> union = new ArrayList<>();
        List<String> nodosCaidos = new ArrayList<>();

        try {
            union.addAll(jdbcCuenca.queryForList(sql));
        } catch (Exception e) {
            nodosCaidos.add("CUENCA");
        }

        try {
            union.addAll(jdbcQuito.queryForList(sql));
        } catch (Exception e) {
            nodosCaidos.add("QUITO");
        }

        try {
            union.addAll(jdbcGuayaquil.queryForList(sql));
        } catch (Exception e) {
            nodosCaidos.add("GUAYAQUIL");
        }

        Map<String, Object> resultado = new java.util.HashMap<>();
        resultado.put("clientes", union);
        resultado.put("totalDisponibles", union.size());

        if (!nodosCaidos.isEmpty()) {
            resultado.put("advertencia",
                    "Los siguientes nodos no respondieron y se excluyeron de la union: " + nodosCaidos);
            resultado.put("nodosCaidos", nodosCaidos);
        }

        return resultado;
    }

    public Map<String, Object> transferir(String cuentaOrigen, String cuentaDestino, double monto) {
        if (monto <= 0) {
            return Map.of("error", "El monto debe ser mayor a cero");
        }

        JdbcTemplate nodoOrigen = enrutar(cuentaOrigen);
        JdbcTemplate nodoDestino = enrutar(cuentaDestino);

        boolean mismoNodo = (nodoOrigen == nodoDestino);

        // Verificar que la cuenta origen tenga saldo suficiente
        List<Map<String, Object>> filasOrigen = nodoOrigen.queryForList(
                "SELECT saldo, oficina FROM cuentas WHERE numero = ?", cuentaOrigen);
        if (filasOrigen.isEmpty()) {
            return Map.of("error", "Cuenta origen no encontrada", "cuenta", cuentaOrigen);
        }
        double saldoOrigen = ((Number) filasOrigen.get(0).get("saldo")).doubleValue();
        if (saldoOrigen < monto) {
            return Map.of("error", "Saldo insuficiente", "saldoActual", saldoOrigen);
        }

        List<Map<String, Object>> filasDestino = nodoDestino.queryForList(
                "SELECT numero FROM cuentas WHERE numero = ?", cuentaDestino);
        if (filasDestino.isEmpty()) {
            return Map.of("error", "Cuenta destino no encontrada", "cuenta", cuentaDestino);
        }

        String oficinaOrigen = enrutarOficina(cuentaOrigen);
        String oficinaDestino = enrutarOficina(cuentaDestino);

        if (mismoNodo) {
            // Caso simple: origen y destino en la misma sede.
            // Al estar en el mismo motor, se puede envolver en una sola transaccion local.
            nodoOrigen.update("UPDATE cuentas SET saldo = saldo - ? WHERE numero = ?", monto, cuentaOrigen);
            nodoOrigen.update("UPDATE cuentas SET saldo = saldo + ? WHERE numero = ?", monto, cuentaDestino);
            nodoOrigen.update(
                    "INSERT INTO transacciones (cuenta_orig, cuenta_dest, monto, oficina) VALUES (?, ?, ?, ?)",
                    cuentaOrigen, cuentaDestino, monto, oficinaOrigen);

            return Map.of(
                    "estado", "COMPLETADA",
                    "tipo", "MISMA_SEDE",
                    "cuentaOrigen", cuentaOrigen,
                    "cuentaDestino", cuentaDestino,
                    "monto", monto);
        } else {
            // Caso cross-sede: no hay 2PC implementado todavia (pendiente para
            // una practica posterior, ver seccion 14.2 de la guia). Se hace de
            // forma secuencial con un intento manual de compensacion si la
            // segunda escritura falla, para dejar visible el riesgo de
            // inconsistencia sin coordinador de transacciones distribuidas.
            nodoOrigen.update("UPDATE cuentas SET saldo = saldo - ? WHERE numero = ?", monto, cuentaOrigen);
            nodoOrigen.update(
                    "INSERT INTO transacciones (cuenta_orig, cuenta_dest, monto, oficina) VALUES (?, ?, ?, ?)",
                    cuentaOrigen, cuentaDestino, monto, oficinaOrigen);

            try {
                nodoDestino.update("UPDATE cuentas SET saldo = saldo + ? WHERE numero = ?", monto, cuentaDestino);
                nodoDestino.update(
                        "INSERT INTO transacciones (cuenta_orig, cuenta_dest, monto, oficina) VALUES (?, ?, ?, ?)",
                        cuentaOrigen, cuentaDestino, monto, oficinaDestino);
            } catch (Exception e) {
                // Compensacion manual: revertir el debito ya aplicado en origen.
                nodoOrigen.update("UPDATE cuentas SET saldo = saldo + ? WHERE numero = ?", monto, cuentaOrigen);
                return Map.of(
                        "error", "Fallo la escritura en el nodo destino; se revirtio el debito en origen",
                        "detalle", e.getMessage());
            }

            return Map.of(
                    "estado", "COMPLETADA",
                    "tipo", "CROSS_SEDE",
                    "advertencia", "Sin 2PC: existe una ventana breve de inconsistencia entre nodos",
                    "cuentaOrigen", cuentaOrigen,
                    "cuentaDestino", cuentaDestino,
                    "monto", monto);
        }
    }

    private JdbcTemplate enrutar(String numero) {
        if (numero == null || numero.length() < 2) {
            throw new IllegalArgumentException("Numero de cuenta invalido: " + numero);
        }
        String prefijo = numero.substring(0, 2);
        return switch (prefijo) {
            case "22" -> jdbcCuenca;
            case "17" -> jdbcQuito;
            case "09" -> jdbcGuayaquil;
            default -> throw new IllegalArgumentException("Prefijo de oficina no reconocido: " + prefijo);
        };
    }

    private String enrutarOficina(String numero) {
        String prefijo = numero.substring(0, 2);
        return switch (prefijo) {
            case "22" -> "CUENCA";
            case "17" -> "QUITO";
            case "09" -> "GUAYAQUIL";
            default -> throw new IllegalArgumentException("Prefijo de oficina no reconocido: " + prefijo);
        };
    }
}
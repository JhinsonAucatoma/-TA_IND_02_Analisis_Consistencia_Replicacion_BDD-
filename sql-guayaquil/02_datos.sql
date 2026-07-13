-- Datos iniciales del nodo Guayaquil

INSERT INTO clientes (cedula, nombre, ciudad) VALUES
('0901234567', 'Ana Macias', 'Guayaquil'),
('0907654321', 'Jorge Zambrano', 'Guayaquil'),
('0903456789', 'Maria Alvarado', 'Guayaquil');

INSERT INTO cuentas (numero, cliente_id, saldo, oficina) VALUES
('0901000001', 1, 12000.00, 'GUAYAQUIL'),
('0901000002', 2, 3200.25, 'GUAYAQUIL'),
('0901000003', 3, 640.90, 'GUAYAQUIL');

INSERT INTO transacciones (cuenta_orig, cuenta_dest, monto, oficina) VALUES
('0901000001', '0901000002', 400.00, 'GUAYAQUIL'),
('0901000002', '0901000003', 90.50, 'GUAYAQUIL');
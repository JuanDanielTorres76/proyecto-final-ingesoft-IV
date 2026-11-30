CREATE TABLE IF NOT EXISTS circuitos (
    circuit_id TEXT PRIMARY KEY,
    nombre TEXT,
    subestacion TEXT,
    zona TEXT,
    latitud DOUBLE PRECISION,
    longitud DOUBLE PRECISION,
    estrato_predominante INT
);

CREATE TABLE IF NOT EXISTS transformadores (
    transformer_id TEXT PRIMARY KEY,
    circuit_id TEXT NOT NULL,
    capacidad_kva DOUBLE PRECISION,
    macromedidor_id TEXT NOT NULL,
    latitud DOUBLE PRECISION,
    longitud DOUBLE PRECISION,
    fecha_instalacion DATE
);

CREATE TABLE IF NOT EXISTS medidores (
    meter_id TEXT PRIMARY KEY,
    transformer_id TEXT NOT NULL,
    circuit_id TEXT NOT NULL,
    tipo_cliente TEXT,
    estrato INT,
    latitud DOUBLE PRECISION,
    longitud DOUBLE PRECISION
);

CREATE TABLE IF NOT EXISTS lecturas (
    meter_id TEXT NOT NULL,
    transformer_id TEXT NOT NULL,
    ts TIMESTAMP NOT NULL,
    voltage_rms DOUBLE PRECISION,
    active_power DOUBLE PRECISION,
    cumulative_kwh DOUBLE PRECISION,
    event_code INT,
    PRIMARY KEY (meter_id, ts)
);

CREATE INDEX IF NOT EXISTS ix_lecturas_trafo_cubre ON lecturas (transformer_id, ts) INCLUDE (meter_id, cumulative_kwh, event_code);

CREATE TABLE IF NOT EXISTS catalogo_eventos (
    event_code INT PRIMARY KEY,
    categoria TEXT NOT NULL,
    prioridad INT NOT NULL,
    genera_alarma BOOLEAN NOT NULL,
    estado_red TEXT NOT NULL
);

INSERT INTO catalogo_eventos VALUES
    (0, 'Normal', 5, FALSE, 'normal'),
    (1, 'Sobrecarga', 2, TRUE, 'advertencia'),
    (2, 'Caída de tensión', 3, TRUE, 'advertencia'),
    (3, 'Corte de energía (Last Gasp)', 1, TRUE, 'corte'),
    (4, 'Sospecha de fraude (tamper)', 2, TRUE, 'fraude'),
    (5, 'Restablecimiento', 4, FALSE, 'normal')
ON CONFLICT (event_code) DO NOTHING;

CREATE TABLE IF NOT EXISTS alarmas (
    id BIGSERIAL PRIMARY KEY,
    transformer_id TEXT NOT NULL,
    meter_id TEXT NOT NULL,
    event_code INT NOT NULL,
    categoria TEXT NOT NULL,
    prioridad INT NOT NULL,
    estado TEXT NOT NULL DEFAULT 'REGISTRADA',
    ts TIMESTAMP NOT NULL,
    recibida_en TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS reportes_campo (
    id BIGSERIAL PRIMARY KEY,
    terminal_id TEXT NOT NULL,
    transformer_id TEXT NOT NULL,
    ts TIMESTAMP NOT NULL,
    event_code INT NOT NULL,
    descripcion TEXT,
    recibido_en TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS perdidas_mensuales (
    anio INT NOT NULL,
    transformer_id TEXT NOT NULL,
    circuit_id TEXT NOT NULL,
    mes INT NOT NULL,
    energia_macro_kwh DOUBLE PRECISION,
    energia_medidores_kwh DOUBLE PRECISION,
    perdida_kwh DOUBLE PRECISION,
    perdida_pct DOUBLE PRECISION,
    critico BOOLEAN,
    calculado_por TEXT,
    PRIMARY KEY (anio, transformer_id, mes)
);

CREATE TABLE IF NOT EXISTS sospechosos (
    anio INT NOT NULL,
    meter_id TEXT NOT NULL,
    transformer_id TEXT NOT NULL,
    circuit_id TEXT NOT NULL,
    puntaje DOUBLE PRECISION,
    caida_pct DOUBLE PRECISION,
    fecha_cambio DATE,
    eventos_tamper INT,
    sospechoso BOOLEAN,
    calculado_por TEXT,
    PRIMARY KEY (anio, meter_id)
);

CREATE EXTENSION IF NOT EXISTS timescaledb;

SELECT create_hypertable('lecturas', 'ts', chunk_time_interval => INTERVAL '7 days', if_not_exists => TRUE);

CREATE UNIQUE INDEX IF NOT EXISTS ux_alarmas_evento ON alarmas (meter_id, ts, event_code);

CREATE TABLE IF NOT EXISTS asignaciones (
    operador_id TEXT NOT NULL,
    circuit_id TEXT NOT NULL,
    PRIMARY KEY (operador_id, circuit_id)
);

INSERT INTO asignaciones (operador_id, circuit_id)
SELECT 'op' || lpad(n::text, 2, '0'), 'C' || lpad((((n - 1) % 8) + 1)::text, 2, '0')
FROM generate_series(1, 30) AS n
ON CONFLICT DO NOTHING;

INSERT INTO asignaciones (operador_id, circuit_id)
SELECT 'op' || lpad(n::text, 2, '0'), 'C' || lpad(((n % 8) + 1)::text, 2, '0')
FROM generate_series(25, 30) AS n
ON CONFLICT DO NOTHING;

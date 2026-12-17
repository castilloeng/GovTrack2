-- 0008: intentos de registrar a un promovido que ya estaba registrado (misma CURP o clave de elector).
-- La app ya no le dice al líder quién lo capturó; el coordinador general lo consulta aquí (pestaña Duplicados de Promovidos).
CREATE TABLE intento_duplicado (
  id                INTEGER PRIMARY KEY,
  -- uuid del registro que intentó el celular: reenviarlo no crea otro intento.
  uuid              TEXT    NOT NULL UNIQUE CHECK (length(uuid) = 36),
  municipio_id      INTEGER NOT NULL REFERENCES municipio (id),
  -- Registro que ya existía y con el que chocó.
  ciudadano_id      INTEGER NOT NULL REFERENCES ciudadano (id),
  -- Quién lo intentó.
  intentado_por     INTEGER NOT NULL REFERENCES usuario (id),
  nombre            TEXT    NOT NULL,
  curp              TEXT,
  clave_elector     TEXT,
  telefono          TEXT,
  seccion_numero    INTEGER,
  capturado_at      TEXT,
  created_at        TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now'))
);
CREATE INDEX ix_intento_municipio ON intento_duplicado (municipio_id, id DESC);
CREATE INDEX ix_intento_ciudadano ON intento_duplicado (ciudadano_id);
CREATE INDEX ix_intento_usuario ON intento_duplicado (intentado_por);

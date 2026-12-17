-- 0003: rol LIDER (usuario.solo_movil) y padrón de ciudadanos capturados desde la app móvil.
--
-- LIDER solo usa la app: captura ciudadanos en sus municipios y ve cuántos lleva y a quién registró.
-- No consulta nada del sitio web (el Worker lo restringe a /api/movil/*).

-- ----------------------------------------------------------------------------
-- 1. Rol LIDER
--    SQLite no cambia el CHECK de `usuario.rol`, y reconstruir `usuario` (referenciada por varias
--    tablas, una con ON DELETE CASCADE) no es seguro en D1. En su lugar, un LIDER se guarda como
--    rol CAPTURISTA con `solo_movil = 1`; la API lo expone como rol 'LIDER'.
-- ----------------------------------------------------------------------------
ALTER TABLE usuario ADD COLUMN solo_movil INTEGER NOT NULL DEFAULT 0
  CHECK (solo_movil IN (0, 1) AND (solo_movil = 0 OR rol = 'CAPTURISTA'));

-- ----------------------------------------------------------------------------
-- 2. Padrón de ciudadanos (aparte de `persona`, que es la estructura operadores/enlaces)
-- ----------------------------------------------------------------------------
CREATE TABLE ciudadano (
  id                INTEGER PRIMARY KEY,
  -- Lo genera el celular al empezar la captura: reintentar la sincronización no duplica el registro.
  uuid              TEXT    NOT NULL UNIQUE CHECK (length(uuid) = 36),
  municipio_id      INTEGER NOT NULL REFERENCES municipio(id),

  -- Datos de la credencial para votar (INE)
  nombres           TEXT    NOT NULL COLLATE NOCASE,
  apellido_paterno  TEXT    NOT NULL COLLATE NOCASE,
  apellido_materno  TEXT    COLLATE NOCASE,
  curp              TEXT    CHECK (curp IS NULL OR length(curp) = 18),
  clave_elector     TEXT    CHECK (clave_elector IS NULL OR length(clave_elector) = 18),
  fecha_nacimiento  TEXT    CHECK (fecha_nacimiento IS NULL OR fecha_nacimiento GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
  sexo              TEXT    CHECK (sexo IS NULL OR sexo IN ('H', 'M')),
  domicilio         TEXT,
  -- Sección que dice la INE; seccion_id solo se llena si existe en el catálogo del municipio.
  seccion_numero    INTEGER CHECK (seccion_numero IS NULL OR seccion_numero > 0),
  seccion_id        INTEGER REFERENCES seccion(id),
  anio_registro     INTEGER,
  vigencia          INTEGER,

  -- Contacto
  telefono          TEXT    CHECK (telefono IS NULL OR (length(telefono) = 10 AND telefono NOT GLOB '*[^0-9]*')),
  correo            TEXT,
  ocupacion         TEXT,

  -- Información política
  colonia_id        INTEGER REFERENCES colonia(id),
  casilla_id        INTEGER REFERENCES casilla(id),
  zona              TEXT,
  ruta              TEXT,
  distrito_local    TEXT,
  distrito_federal  TEXT,
  estatus           TEXT    CHECK (estatus IS NULL OR estatus IN
                      ('SIMPATIZANTE', 'MILITANTE', 'LIDERAZGO', 'INDECISO', 'BENEFICIARIO', 'REP_CASILLA', 'PROMOTOR', 'VOLUNTARIO')),

  -- Ubicación donde se capturó
  latitud           REAL    CHECK (latitud IS NULL OR latitud BETWEEN -90 AND 90),
  longitud          REAL    CHECK (longitud IS NULL OR longitud BETWEEN -180 AND 180),
  precision_m       REAL    CHECK (precision_m IS NULL OR precision_m >= 0),

  notas             TEXT,

  -- Aviso de privacidad aceptado y momento de la captura (hora del celular, ISO-8601 UTC)
  consentimiento_at TEXT    NOT NULL,
  capturado_at      TEXT    NOT NULL,

  created_by        INTEGER NOT NULL REFERENCES usuario(id),
  created_at        TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
  updated_at        TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
  deleted_at        TEXT
);
-- Un ciudadano activo no se registra dos veces.
CREATE UNIQUE INDEX ux_ciudadano_curp ON ciudadano (curp) WHERE curp IS NOT NULL AND deleted_at IS NULL;
CREATE UNIQUE INDEX ux_ciudadano_clave ON ciudadano (clave_elector) WHERE clave_elector IS NOT NULL AND deleted_at IS NULL;
CREATE INDEX ix_ciudadano_municipio ON ciudadano (municipio_id, created_at);
CREATE INDEX ix_ciudadano_creador ON ciudadano (created_by, created_at);
CREATE INDEX ix_ciudadano_seccion ON ciudadano (seccion_id);

-- Fotos y firma: el binario vive en R2 (clave_r2); aquí solo se anota.
CREATE TABLE ciudadano_archivo (
  ciudadano_id  INTEGER NOT NULL REFERENCES ciudadano(id) ON DELETE CASCADE,
  tipo          TEXT    NOT NULL CHECK (tipo IN ('INE_FRENTE', 'INE_REVERSO', 'FOTO_CIUDADANO', 'FOTO_DOMICILIO', 'FOTO_FACHADA', 'FIRMA')),
  clave_r2      TEXT    NOT NULL,
  mime          TEXT    NOT NULL,
  bytes         INTEGER NOT NULL CHECK (bytes > 0),
  created_at    TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
  PRIMARY KEY (ciudadano_id, tipo)
) WITHOUT ROWID;

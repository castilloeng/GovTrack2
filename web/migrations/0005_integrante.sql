-- Equipo de promoción: coordinadores de sección, líderes territoriales y promotores (diseno/ESTRUCTURA_PROMOVIDOS.md).
-- Solo los da de alta el coordinador general (ADMIN) desde el sitio. El coordinador general no es una fila: es el
-- administrador del sitio, y un coordinador de sección con `superior_id` NULL depende directo de él.
-- `usuario_id` liga al integrante con su usuario de la app (rol LIDER) si tiene acceso al teléfono.
-- La jerarquía (qué nivel puede colgar de cuál) se valida en la API; D1 no la puede expresar con un CHECK.
CREATE TABLE integrante (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  municipio_id INTEGER NOT NULL REFERENCES municipio (id),
  nivel        TEXT    NOT NULL CHECK (nivel IN ('COORDINADOR_SECCION', 'LIDER_TERRITORIAL', 'PROMOTOR')),
  nombre       TEXT    NOT NULL CHECK (length(trim(nombre)) > 0),
  telefono     TEXT    NOT NULL CHECK (length(telefono) = 10 AND telefono NOT GLOB '*[^0-9]*'),
  superior_id  INTEGER REFERENCES integrante (id),
  usuario_id   INTEGER UNIQUE REFERENCES usuario (id),
  created_by   INTEGER NOT NULL REFERENCES usuario (id),
  created_at   TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
  updated_at   TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
  deleted_at   TEXT
);

CREATE UNIQUE INDEX uq_integrante_telefono ON integrante (municipio_id, telefono) WHERE deleted_at IS NULL;
CREATE INDEX idx_integrante_superior ON integrante (superior_id);

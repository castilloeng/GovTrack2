-- Teléfonos autorizados para la app móvil (login por código de invitación).
-- El ADMIN genera un código de un solo uso para un LIDER; al canjearlo en la app, el servidor entrega un token
-- ligado a este dispositivo (claim `did`). Revocar la fila corta el acceso de ese teléfono en la siguiente petición.
-- Del código solo se guarda su hash SHA-256: no se puede volver a ver.
CREATE TABLE dispositivo (
  id               INTEGER PRIMARY KEY AUTOINCREMENT,
  usuario_id       INTEGER NOT NULL REFERENCES usuario (id),
  codigo_hash      TEXT    NOT NULL UNIQUE,
  codigo_expira_at TEXT    NOT NULL,
  nombre           TEXT,               -- modelo del teléfono, lo reporta la app al activar
  activado_at      TEXT,
  ultimo_uso_at    TEXT,
  revocado_at      TEXT,
  created_by       INTEGER NOT NULL REFERENCES usuario (id),
  created_at       TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now'))
);

CREATE INDEX idx_dispositivo_usuario ON dispositivo (usuario_id);

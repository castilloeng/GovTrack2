-- Secciones de cada coordinador de sección: puede tener una o varias, y una sección tiene un solo coordinador.
-- Al dar de baja al coordinador se borran sus filas (así el índice único no bloquea reasignar la sección).
-- Los operadores, enlaces y asignaciones (persona, operador_enlace, operador_asignacion) ya no se usan en el sitio;
-- sus tablas se dejan como están (sin datos en producción) y no se borran aquí.
CREATE TABLE integrante_seccion (
  integrante_id INTEGER NOT NULL REFERENCES integrante (id),
  seccion_id    INTEGER NOT NULL REFERENCES seccion (id),
  PRIMARY KEY (integrante_id, seccion_id)
);
CREATE UNIQUE INDEX ux_integrante_seccion ON integrante_seccion (seccion_id);

-- 0009: una sección puede tener más de un coordinador de sección (antes el índice único lo impedía).
DROP INDEX ux_integrante_seccion;
CREATE INDEX ix_integrante_seccion_seccion ON integrante_seccion (seccion_id);

-- Permiso para capturar un ciudadano sin fotos de la INE ("Ingresar manualmente (sin OCR)" en la app).
-- Por omisión nadie lo tiene; el ADMIN lo habilita por usuario desde Usuarios. Lo lee la app en GET /api/me.
ALTER TABLE usuario ADD COLUMN captura_manual INTEGER NOT NULL DEFAULT 0 CHECK (captura_manual IN (0, 1));

package mx.govtrack.captura.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Base local. Los registros se guardan aquí primero y se suben cuando hay internet.
 *  · registro: un ciudadano capturado. `payload` es el JSON que se manda a POST /movil/ciudadanos.
 *  · archivo: fotos y firma pendientes de subir (el archivo vive en el almacenamiento privado de la app
 *    y se borra en cuanto se sube).
 *  · kv: usuario, municipios y catálogos descargados.
 */
class Bd(ctx: Context) : SQLiteOpenHelper(ctx, "captura.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE registro (
                 uuid         TEXT PRIMARY KEY,
                 municipio_id INTEGER NOT NULL,
                 payload      TEXT NOT NULL,
                 nombre       TEXT NOT NULL,
                 seccion      INTEGER,
                 estado       TEXT NOT NULL,
                 detalle      TEXT,
                 remote_id    INTEGER,
                 creado_ms    INTEGER NOT NULL
               )""",
        )
        db.execSQL("CREATE INDEX ix_registro_estado ON registro (estado, creado_ms)")
        db.execSQL(
            """CREATE TABLE archivo (
                 uuid TEXT NOT NULL,
                 tipo TEXT NOT NULL,
                 ruta TEXT NOT NULL,
                 PRIMARY KEY (uuid, tipo)
               )""",
        )
        db.execSQL("CREATE TABLE kv (clave TEXT PRIMARY KEY, valor TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, antes: Int, ahora: Int) = Unit
}

object Estado {
    const val PENDIENTE = "PENDIENTE"
    const val ENVIADO = "ENVIADO"
    const val DUPLICADO = "DUPLICADO"
    const val ERROR = "ERROR"
}

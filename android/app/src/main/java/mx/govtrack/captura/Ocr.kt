package mx.govtrack.captura

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** Convierte la captura en un Bitmap derecho y recortado al marco. Las fotos no se guardan en disco. */
object Imagen {
    private const val LADO_MAXIMO = 3000

    /**
     * @param marco zona de la imagen (fracción del área visible) que se conserva; null = toda.
     * Orden: recorte que pide CameraX → girar a la posición del teléfono → recortar al marco → reducir.
     * Se recorta antes de reducir para no perder resolución en la credencial.
     */
    fun aBitmap(image: ImageProxy, marco: Fraccion? = null): Bitmap {
        var bmp = image.toBitmap()
        // Con un ViewPort la imagen puede traer un recorte pendiente; si ya viene recortada, no se repite.
        val crop = image.cropRect
        if (bmp.width == image.width && bmp.height == image.height &&
            (crop.width() < image.width || crop.height() < image.height)
        ) {
            bmp = Bitmap.createBitmap(bmp, crop.left, crop.top, crop.width(), crop.height())
        }
        val grados = image.imageInfo.rotationDegrees
        if (grados != 0) {
            val m = Matrix().apply { postRotate(grados.toFloat()) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        if (marco != null) {
            val (x, y, w, h) = Marco.recorte(marco, bmp.width, bmp.height)
            bmp = Bitmap.createBitmap(bmp, x, y, w, h)
        }
        val mayor = maxOf(bmp.width, bmp.height)
        if (mayor > LADO_MAXIMO) {
            val e = LADO_MAXIMO.toFloat() / mayor
            bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * e).toInt(), (bmp.height * e).toInt(), true)
        }
        return bmp
    }

    /** JPEG reducido (lado mayor de 1600 px) de la foto de la INE: es lo que se sube al servidor. */
    fun aJpeg(bmp: Bitmap, ladoMax: Int = 1600, calidad: Int = 85): ByteArray {
        val mayor = maxOf(bmp.width, bmp.height)
        val chico = if (mayor > ladoMax) {
            val e = ladoMax.toFloat() / mayor
            Bitmap.createScaledBitmap(bmp, (bmp.width * e).toInt(), (bmp.height * e).toInt(), true)
        } else bmp
        val salida = ByteArrayOutputStream()
        chico.compress(Bitmap.CompressFormat.JPEG, calidad, salida)
        if (chico !== bmp) chico.recycle()
        return salida.toByteArray()
    }
}

/** Reconocimiento de texto en el propio celular (ML Kit, modelo latino incluido en la app). */
object Ocr {
    private val reconocedor by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    fun leer(bitmap: Bitmap, alTerminar: (Result<String>) -> Unit) {
        reconocedor.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { alTerminar(Result.success(it.text)) }
            .addOnFailureListener { alTerminar(Result.failure(it)) }
    }
}

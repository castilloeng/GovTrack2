package mx.govtrack.captura.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Sincroniza en segundo plano: solo corre con internet y se reintenta con espera creciente si falla. */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = if (Repositorio.sincronizar()) Result.success() else Result.retry()
}

object Sync {
    private val conInternet = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Pide una sincronización en cuanto haya internet (al guardar un registro, al abrir la app o al volver la conexión). */
    fun programar(ctx: Context) {
        val trabajo = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(conInternet)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("sync", ExistingWorkPolicy.APPEND_OR_REPLACE, trabajo)
    }

    /** Red de seguridad: una pasada cada hora aunque nadie abra la app. */
    fun programarPeriodico(ctx: Context) {
        val trabajo = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS).setConstraints(conInternet).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("sync-periodico", ExistingPeriodicWorkPolicy.KEEP, trabajo)
    }
}

package mx.govtrack.captura

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import mx.govtrack.captura.data.Repositorio
import mx.govtrack.captura.data.Sesion
import mx.govtrack.captura.data.Sync

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val cm = getSystemService(ConnectivityManager::class.java)
        Sesion.iniciar(this)
        Repositorio.iniciar(this, enLinea = cm.activeNetwork != null)
        Sync.programarPeriodico(this)
        cm.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    Repositorio.enLinea(true)
                    Sync.programar(this@App)
                    Repositorio.sincronizarAhora()
                }

                override fun onLost(network: Network) = Repositorio.enLinea(false)
            },
        )
    }
}

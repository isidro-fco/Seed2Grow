package mx.uabc.seed2grow

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import mx.uabc.seed2grow.ble.BleManager
import mx.uabc.seed2grow.data.Seed2GrowRepository
import mx.uabc.seed2grow.data.TemaStore

/** Crea una sola vez el BleManager y el repositorio (viven lo que vive la app). */
class Seed2GrowApp : Application() {

    lateinit var repositorio: Seed2GrowRepository
        private set

    lateinit var tema: TemaStore
        private set

    override fun onCreate() {
        super.onCreate()
        tema = TemaStore(this)
        val ble = BleManager(this)
        repositorio = Seed2GrowRepository(ble, CoroutineScope(SupervisorJob() + Dispatchers.Main))
    }
}

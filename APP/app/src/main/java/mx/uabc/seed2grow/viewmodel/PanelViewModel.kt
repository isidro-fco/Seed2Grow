package mx.uabc.seed2grow.viewmodel

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.StateFlow
import mx.uabc.seed2grow.data.Seed2GrowRepository
import mx.uabc.seed2grow.data.model.ConfigEsp
import mx.uabc.seed2grow.data.model.DatosInvernadero
import mx.uabc.seed2grow.data.model.EstadoConexion
import mx.uabc.seed2grow.data.model.EstadoEsp
import mx.uabc.seed2grow.data.model.Muestra

/** Panel principal y "Acerca de": solo lectura. */
class PanelViewModel(repo: Seed2GrowRepository) : ViewModel() {
    val datos: StateFlow<DatosInvernadero?> = repo.datos
    val estado: StateFlow<EstadoEsp?> = repo.estado
    val historial: StateFlow<List<Muestra>> = repo.historial
    val config: StateFlow<ConfigEsp?> = repo.config
    val estadoConexion: StateFlow<EstadoConexion> = repo.estadoConexion
}

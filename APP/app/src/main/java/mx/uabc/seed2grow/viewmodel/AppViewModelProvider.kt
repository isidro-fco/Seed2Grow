package mx.uabc.seed2grow.viewmodel

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import mx.uabc.seed2grow.Seed2GrowApp
import mx.uabc.seed2grow.data.Seed2GrowRepository

/** Fábrica de todos los ViewModels: les inyecta el repositorio de la app. */
object AppViewModelProvider {
    val Factory: ViewModelProvider.Factory = viewModelFactory {
        initializer { MainViewModel(repositorio()) }
        initializer { ConexionViewModel(repositorio()) }
        initializer { PanelViewModel(repositorio()) }
        initializer { ControlViewModel(repositorio()) }
        initializer { ConfigViewModel(repositorio()) }
    }
}

private fun CreationExtras.repositorio(): Seed2GrowRepository =
    (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Seed2GrowApp).repositorio

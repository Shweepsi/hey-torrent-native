package app.heywatchlist.admin

import uniffi.heywatchlist_core.ServiceHealth
import uniffi.heywatchlist_core.ServiceState

/** État d'un service sur sa ligne de Réglages. */
enum class ServiceLevel { Off, Unknown, Checking, Ok, Partial, Down }

/**
 * Un seul état par service : le test qui vient d'être fait, plus frais, passe
 * avant la surveillance horaire du serveur ([health]).
 */
fun serviceLevel(configured: Boolean, test: ConnectionTest?, health: ServiceHealth?): ServiceLevel = when {
    !configured -> ServiceLevel.Off
    test == ConnectionTest.Running -> ServiceLevel.Checking
    test is ConnectionTest.Passed -> ServiceLevel.Ok
    test != null -> ServiceLevel.Down
    else -> health.level()
}

/**
 * Sources actives : les tests partent du téléphone, la surveillance du serveur
 * (qu'une source peut refuser). Les deux comptent, le pire l'emporte.
 */
fun sourcesLevel(tests: List<ConnectionTest?>, health: ServiceHealth?): ServiceLevel {
    if (tests.isEmpty()) return ServiceLevel.Off
    val failed = tests.count { it is ConnectionTest.SourceFailed || it is ConnectionTest.Failed }
    val server = health.level()
    return when {
        ConnectionTest.Running in tests -> ServiceLevel.Checking
        failed == tests.size || server == ServiceLevel.Down -> ServiceLevel.Down
        failed > 0 || server == ServiceLevel.Partial -> ServiceLevel.Partial
        tests.all { it is ConnectionTest.Passed } -> ServiceLevel.Ok
        else -> server
    }
}

private fun ServiceHealth?.level(): ServiceLevel = when (this?.state) {
    ServiceState.OK -> ServiceLevel.Ok
    ServiceState.WARNING -> ServiceLevel.Partial
    ServiceState.DOWN -> ServiceLevel.Down
    ServiceState.OFF -> ServiceLevel.Off
    ServiceState.UNKNOWN, null -> ServiceLevel.Unknown
}

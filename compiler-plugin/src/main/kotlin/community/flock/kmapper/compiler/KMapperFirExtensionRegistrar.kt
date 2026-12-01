package community.flock.kmapper.compiler

import community.flock.kmapper.compiler.fir.KMapperFirMappingChecker
import community.flock.kmapper.compiler.fir.KMapperAssignAlterer
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrar

/**
 * FIR extension registrar for the KMapper plugin
 */
class KMapperFirExtensionRegistrar(val collector: MessageCollector) : FirExtensionRegistrar() {
    override fun ExtensionRegistrarContext.configurePlugin() {
        +{ session: FirSession -> KMapperFirMappingChecker.Extension(session) }
        +::KMapperAssignAlterer
    }
}
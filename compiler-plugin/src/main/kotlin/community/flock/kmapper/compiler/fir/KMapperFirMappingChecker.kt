package community.flock.kmapper.compiler.fir

import community.flock.kmapper.compiler.util.Diagnostics
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.diagnostics.DiagnosticReporter
import org.jetbrains.kotlin.diagnostics.reportOn
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.expression.ExpressionCheckers
import org.jetbrains.kotlin.fir.analysis.checkers.expression.FirCallChecker
import org.jetbrains.kotlin.fir.analysis.extensions.FirAdditionalCheckersExtension
import org.jetbrains.kotlin.fir.declarations.declaredProperties
import org.jetbrains.kotlin.fir.declarations.hasAnnotation
import org.jetbrains.kotlin.fir.declarations.utils.isEnumClass
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.expressions.toReference
import org.jetbrains.kotlin.fir.references.FirNamedReference
import org.jetbrains.kotlin.fir.references.toResolvedBaseSymbol
import org.jetbrains.kotlin.fir.references.toResolvedPropertySymbol
import org.jetbrains.kotlin.fir.resolve.toRegularClassSymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.FirTypeProjectionWithVariance
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

class KMapperFirMappingChecker(private val session: FirSession) : FirCallChecker(MppCheckerKind.Common) {

    companion object {
        val kMapperAnnotation = FqName("community.flock.kmapper.KMapper")
        private val kMapperAnnotationId = ClassId.topLevel(kMapperAnnotation)
    }

    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(expression: FirCall) = context(session) {
        checkAlteredAssignment(expression)

        if (!expression.isMapperCall()) return
        val function = expression as? FirFunctionCall ?: return

        val toType = function.typeArgument(0) ?: return
        val fromType = function.typeArgument(1) ?: return

        // Direct enum-to-enum mapping with matching entry names
        val fromClass = fromType.toRegularClassSymbol(session)
        val toClass = toType.toRegularClassSymbol(session) ?: return
        if (fromClass?.isEnumClass == true && toClass.isEnumClass) {
            if (toClass.enumEntryNames().toSet().containsAll(fromClass.enumEntryNames())) return
        }

        val parameters = toClass.mappingConstructor()?.valueParameterSymbols ?: return
        val sourceProperties = fromClass?.declaredProperties(session).orEmpty()
            .associate { it.name to it.resolvedReturnType }
        val mapping = function.mappingBlock()

        val missing = parameters.filterNot { parameter ->
            val type = parameter.resolvedReturnType
            when (val mapped = mapping[parameter.name]) {
                is Mapped.Assigned -> canConvert(mapped.type, type)
                is Mapped.Ignored, null -> {
                    val sourceType = sourceProperties[parameter.name]
                    (sourceType != null && canConvert(sourceType, type)) || parameter.hasDefaultValue
                }
            }
        }

        if (missing.isNotEmpty()) {
            reporter.reportOn(
                source = function.calleeReference.source,
                factory = Diagnostics.MissingConstructorParameters,
                a = missing.joinToString(", ") { it.name.asString() }
            )
        }
    }

    /**
     * [KMapperAssignAlterer] rewrites `field = value` into `field.to(value)` for every lambda with
     * a receiver, because it cannot tell yet which call the lambda is passed to. Outside the block
     * of a `mapper` call the assignment is an ordinary reassignment of a `val`, report it as such.
     */
    context(context: CheckerContext, reporter: DiagnosticReporter)
    private fun checkAlteredAssignment(expression: FirCall) {
        if (expression.source?.kind != KtFakeSourceElementKind.AssignmentPluginAltered) return
        val function = expression as? FirFunctionCall ?: return
        val enclosingLambda = context.containingDeclarations.lastOrNull()
        val insideMapperBlock = context.callsOrAssignments
            .filterIsInstance<FirFunctionCall>()
            .any { call ->
                call !== expression && call.isMapperCall() && call.arguments.any {
                    (it as? FirAnonymousFunctionExpression)?.anonymousFunction?.symbol == enclosingLambda
                }
            }
        if (insideMapperBlock) return
        val name = (function.explicitReceiver as? FirQualifiedAccessExpression)
            ?.calleeReference?.let { it as? FirNamedReference }?.name?.asString() ?: return
        reporter.reportOn(
            source = function.explicitReceiver?.source ?: function.source,
            factory = Diagnostics.ValReassignment,
            a = name
        )
    }

    private fun FirCall.isMapperCall(): Boolean =
        toReference(session)?.toResolvedBaseSymbol()?.hasAnnotation(kMapperAnnotationId, session) ?: false

    private fun FirFunctionCall.typeArgument(index: Int): ConeKotlinType? =
        typeArguments.getOrNull(index)?.let { it as? FirTypeProjectionWithVariance }?.typeRef?.coneTypeOrNull

    private sealed interface Mapped {
        data class Assigned(val type: ConeKotlinType) : Mapped
        data object Ignored : Mapped
    }

    /** The statements of the mapper block: `field = value` (rewritten to `field.to(value)`) and `field.ignore()`. */
    private fun FirFunctionCall.mappingBlock(): Map<Name, Mapped> =
        arguments.firstOrNull().let { it as? FirAnonymousFunctionExpression }
            ?.anonymousFunction?.body?.statements.orEmpty()
            .filterIsInstance<FirFunctionCall>()
            .mapNotNull { call ->
                when ((call.calleeReference as? FirNamedReference)?.name?.asString()) {
                    "to" -> {
                        val name = call.explicitReceiver?.propertyName()
                        val value = call.arguments.firstOrNull()
                        if (name != null && value != null) name to Mapped.Assigned(value.resolvedType) else null
                    }
                    "ignore" -> call.extensionReceiver?.propertyName()?.let { it to Mapped.Ignored }
                    else -> null
                }
            }
            .toMap()

    private fun FirExpression.propertyName(): Name? =
        toReference(session)?.toResolvedPropertySymbol()?.name
            ?: (this as? FirQualifiedAccessExpression)?.calleeReference?.let { it as? FirNamedReference }?.name

    internal class Extension(session: FirSession) : FirAdditionalCheckersExtension(session) {
        override val expressionCheckers: ExpressionCheckers =
            object : ExpressionCheckers() {
                override val callCheckers: Set<FirCallChecker> =
                    setOf(KMapperFirMappingChecker(session))
            }
    }
}

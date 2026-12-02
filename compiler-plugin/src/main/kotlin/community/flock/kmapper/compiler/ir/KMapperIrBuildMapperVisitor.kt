package community.flock.kmapper.compiler.ir

import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.ir.UNDEFINED_OFFSET
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.irBlock
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irCallConstructor
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irIfNull
import org.jetbrains.kotlin.ir.builders.irImplicitCast
import org.jetbrains.kotlin.ir.builders.irNull
import org.jetbrains.kotlin.ir.builders.irReturn
import org.jetbrains.kotlin.ir.builders.irTemporary
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrConstructor
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrProperty
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.expressions.IrBlockBody
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression
import org.jetbrains.kotlin.ir.expressions.IrGetValue
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.expressions.impl.IrFunctionExpressionImpl
import org.jetbrains.kotlin.ir.symbols.impl.IrSimpleFunctionSymbolImpl
import org.jetbrains.kotlin.ir.symbols.impl.IrValueParameterSymbolImpl
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.IrTypeProjection
import org.jetbrains.kotlin.ir.types.IrTypeSystemContextImpl
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.isNullable
import org.jetbrains.kotlin.ir.types.isSubtypeOf
import org.jetbrains.kotlin.ir.types.makeNotNull
import org.jetbrains.kotlin.ir.types.makeNullable
import org.jetbrains.kotlin.ir.types.typeWith
import org.jetbrains.kotlin.ir.util.classId
import org.jetbrains.kotlin.ir.util.constructors
import org.jetbrains.kotlin.ir.util.deepCopyWithSymbols
import org.jetbrains.kotlin.ir.util.hasAnnotation
import org.jetbrains.kotlin.ir.util.primaryConstructor
import org.jetbrains.kotlin.ir.visitors.IrElementTransformerVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Replaces every `mapper` call with a call to the constructor of the target type.
 *
 * Which mappings are possible is decided by `canConvert` in the FIR checker; [convert]
 * generates the code for them and has to accept the same conversions.
 */
class KMapperIrBuildMapperVisitor(
    private val context: IrPluginContext,
) : IrElementTransformerVoid() {

    companion object {
        val KMAPPER_ANNOTATION_FQN = FqName("community.flock.kmapper.KMapper")
    }

    private val typeSystem = IrTypeSystemContextImpl(context.irBuiltIns)

    override fun visitCall(expression: IrCall): IrExpression {
        val transformedCall = super.visitCall(expression)
        val function = expression.symbol.owner
        if (function.name.asString() == "mapper" && function.hasAnnotation(KMAPPER_ANNOTATION_FQN)) {
            return createMapperImplementationFromCall(expression)
        }

        return transformedCall
    }

    private fun createMapperImplementationFromCall(expression: IrCall): IrExpression {
        val builder = DeclarationIrBuilder(context, expression.symbol, expression.startOffset, expression.endOffset)

        val receiverArgument = expression.arguments.getOrNull(0) ?: error("No extension receiver found for mapper call")
        val block = expression.arguments.getOrNull(1) as? IrFunctionExpression

        val toType = expression.typeArguments[0] ?: error("Could not resolve target type for mapper")
        val fromType = expression.typeArguments[1] ?: error("Could not resolve source type for mapper")
        val toClass = toType.classOrNull?.owner ?: error("Could not resolve target class for mapper")
        val fromClass = fromType.classOrNull?.owner

        // Direct enum-to-enum mapping: use valueOf(name)
        if (toClass.kind == ClassKind.ENUM_CLASS && fromClass?.kind == ClassKind.ENUM_CLASS) {
            return builder.irEnumValueOf(receiverArgument, toClass)
        }

        val mapping = block.mapping()
        val constructor = toClass.mappingConstructor()
            ?: error("No primary constructor found for target type: ${toClass.name}")

        return builder.reusing(receiverArgument, toType) { source ->
            val remapper = BlockParameterRemapper(block, toType, source)
            irCallConstructor(constructor.symbol, emptyList()).apply {
                constructor.parameters.forEachIndexed { index, parameter ->
                    if (parameter.kind != IrParameterKind.Regular) return@forEachIndexed
                    val hasDefault = parameter.defaultValue != null
                    val assigned = mapping[parameter.name]
                    val ignored = mapping.containsKey(parameter.name) && assigned == null
                    val value = when {
                        assigned != null -> assigned.transform(remapper, null).let { convert(it, parameter.type) ?: it }
                        // `field.ignore()`: fall back on the default value
                        ignored && hasDefault -> null
                        else -> irGetProperty(source, parameter.name)?.let { convert(it, parameter.type) }
                    }
                    when {
                        value != null -> arguments[index] = value
                        // No argument: the constructor applies its own default value. The default
                        // expression itself is not copied, it may refer to other parameters and is
                        // only a stub for classes from compiled dependencies.
                        hasDefault -> Unit
                        else -> error("Missing mapping for ${parameter.name} of ${toClass.name}")
                    }
                }
            }
        }!!
    }

    /**
     * The statements of the mapper block: `field = value` (rewritten to `field.to(value)` by the
     * FIR assign alterer) maps to the value, `field.ignore()` maps to null.
     */
    private fun IrFunctionExpression?.mapping(): Map<Name, IrExpression?> =
        this?.function?.body.let { it as? IrBlockBody }
            ?.statements.orEmpty()
            // Unwrap IrTypeOperatorCall wrappers (e.g., coercion to Unit) to find the actual IrCall
            .map { statement ->
                when (statement) {
                    is IrTypeOperatorCall -> statement.argument as? IrCall ?: statement
                    else -> statement
                }
            }
            .filterIsInstance<IrCall>()
            .associate { call ->
                val function = call.symbol.owner
                val functionName = function.name.identifier
                if (functionName != "to" && functionName != "ignore") {
                    error("Unknown mapping type in mapper lambda: $functionName")
                }
                val receiverIndex = function.parameters
                    .indexOfFirst { it.kind == IrParameterKind.ExtensionReceiver }
                    .takeIf { it >= 0 } ?: error("$functionName must have an extension receiver parameter")
                val getterCall = call.arguments[receiverIndex] as? IrCall
                    ?: error("$functionName receiver must be a property getter call")
                val fieldName = getterCall.symbol.owner.correspondingPropertySymbol?.owner?.name
                    ?: error("Cannot extract property name from $functionName receiver")
                if (functionName == "to") {
                    val valueIndex = function.parameters
                        .indexOfFirst { it.kind == IrParameterKind.Regular }
                        .takeIf { it >= 0 } ?: error("to must have a value parameter")
                    fieldName to call.arguments[valueIndex]
                } else {
                    fieldName to null
                }
            }

    /**
     * The mapper lambda has two parameters: the extension receiver (`$this$mapper`, the TO type
     * being constructed) and a regular parameter (`it`, the FROM instance). The value expressions
     * are moved out of the lambda, so references to both have to be replaced, at any depth of
     * nested lambdas.
     */
    private inner class BlockParameterRemapper(
        block: IrFunctionExpression?,
        private val toType: IrType,
        private val source: () -> IrExpression,
    ) : IrElementTransformerVoid() {
        private val itParamSymbol = block?.function?.parameters
            ?.firstOrNull { it.kind == IrParameterKind.Regular || it.kind == IrParameterKind.Context }
            ?.symbol
        private val thisParamSymbol = block?.function?.parameters
            ?.firstOrNull { it.kind == IrParameterKind.ExtensionReceiver }
            ?.symbol

        override fun visitGetValue(expression: IrGetValue): IrExpression = when (expression.symbol) {
            itParamSymbol -> source()
            // The TO object does not exist yet, so there is nothing to refer to. The reference
            // still shows up when the block calls a function on the implicit receiver, most
            // commonly `runCatching { }`, which resolves to `T.runCatching` with the TO receiver.
            // Such a call only passes the receiver along; null is a value every such use accepts,
            // unlike the FROM instance, which fails the casts to TO that the callee performs.
            thisParamSymbol -> DeclarationIrBuilder(context, expression.symbol, expression.startOffset, expression.endOffset)
                .run { irImplicitCast(irNull(), toType.makeNullable()) }
            else -> super.visitGetValue(expression)
        }
    }

    /**
     * Converts [expression] to [to]. Returns null when there is no conversion; the FIR checker
     * reports those cases before this runs.
     */
    private fun IrBuilderWithScope.convert(
        expression: IrExpression,
        to: IrType,
        inProgress: Set<Pair<IrClass, IrClass>> = emptySet(),
    ): IrExpression? {
        val from = expression.type
        // Same type, a subtype (MutableSet for Set, Circle for Shape) or null for a nullable type
        if (from.isSubtypeOf(to, typeSystem)) return expression
        if (!from.isNullable()) return convertNotNull(expression, from, to, inProgress)
        if (!to.isNullable()) return null

        // A nullable value that needs converting: `value?.let { convert(it) }`
        return reusing(expression, to) { value ->
            val notNull = from.makeNotNull()
            val converted = convertNotNull(irImplicitCast(value(), notNull), notNull, to, inProgress)
                ?: return@reusing null
            irIfNull(to, value(), irNull(), converted)
        }
    }

    private fun IrBuilderWithScope.convertNotNull(
        expression: IrExpression,
        from: IrType,
        to: IrType,
        inProgress: Set<Pair<IrClass, IrClass>>,
    ): IrExpression? {
        val target = to.makeNotNull()
        val fromClass = from.classOrNull?.owner ?: return null
        val toClass = target.classOrNull?.owner ?: return null

        // Numeric widening: Int -> Long etc.
        if (isWideningAllowed(from, target)) return irWideningCall(expression, fromClass, toClass)

        // Value classes: unwrap, wrap, or re-wrap into another value class
        if (fromClass.isValue || toClass.isValue) {
            val fromInner = fromClass.valueClassProperty()
            val toInner = toClass.valueClassConstructor()
            return when {
                fromClass.isValue && toClass.isValue ->
                    if (fromInner != null && toInner != null &&
                        fromInner.getter!!.returnType.isSubtypeOf(toInner.parameters.single().type, typeSystem)
                    ) irValueClassWrap(irValueClassUnwrap(expression, fromInner), toInner) else null
                fromClass.isValue ->
                    if (fromInner != null && fromInner.getter!!.returnType.isSubtypeOf(target, typeSystem))
                        irValueClassUnwrap(expression, fromInner) else null
                else ->
                    if (toInner != null && from.isSubtypeOf(toInner.parameters.single().type, typeSystem))
                        irValueClassWrap(expression, toInner) else null
            }
        }

        // Enums: by entry name
        if (fromClass.kind == ClassKind.ENUM_CLASS || toClass.kind == ClassKind.ENUM_CLASS) {
            if (fromClass.kind != toClass.kind) return null
            return irEnumValueOf(expression, toClass)
        }

        // Lists: element by element
        if (fromClass.classId == StandardClassIds.List && toClass.classId == StandardClassIds.List) {
            val fromElement = from.firstTypeArgument() ?: return null
            val toElement = target.firstTypeArgument() ?: return null
            return irListMap(expression, fromElement, toElement, inProgress)
        }

        // Classes: every constructor parameter of the target is read from the same-named property
        val constructor = toClass.mappingConstructor() ?: return null
        if (toClass.kind != ClassKind.CLASS || toClass.modality == Modality.ABSTRACT || toClass.modality == Modality.SEALED) return null
        if (constructor.parameters.isEmpty()) return null
        val pair = fromClass to toClass
        if (pair in inProgress) return null
        return reusing(expression, target) { source ->
            irCallConstructor(constructor.symbol, emptyList()).apply {
                constructor.parameters.forEachIndexed { index, parameter ->
                    if (parameter.kind != IrParameterKind.Regular) return@forEachIndexed
                    val value = irGetProperty(source, parameter.name)
                        ?.let { convert(it, parameter.type, inProgress + pair) }
                    when {
                        value != null -> arguments[index] = value
                        parameter.defaultValue != null -> Unit
                        else -> return@reusing null
                    }
                }
            }
        }
    }

    /**
     * Makes [expression] available to [body] as often as needed while evaluating it only once:
     * anything but a plain variable read is stored in a temporary first.
     */
    private fun IrBuilderWithScope.reusing(
        expression: IrExpression,
        resultType: IrType,
        body: IrBuilderWithScope.(() -> IrExpression) -> IrExpression?,
    ): IrExpression? {
        if (expression is IrGetValue) return body { expression.deepCopyWithSymbols() }
        var result: IrExpression? = null
        val block = irBlock(resultType = resultType) {
            val temporary = irTemporary(expression)
            result = body { irGet(temporary) }
            result?.let { +it }
        }
        return block.takeIf { result != null }
    }

    /** The constructor a mapper calls: the primary one, or else the first declared. */
    private fun IrClass.mappingConstructor(): IrConstructor? = primaryConstructor ?: constructors.firstOrNull()

    /**
     * The property [name] of this class, declared or inherited. An inherited property shows up as
     * a fake override, which carries the type as seen from this class. Like `sourceProperties` in
     * the FIR checker, inherited properties count only when they are public or internal.
     */
    private fun IrClass.property(name: Name): IrProperty? =
        declarations.filterIsInstance<IrProperty>().firstOrNull {
            it.name == name && it.getter != null &&
                (!it.isFakeOverride || it.visibility == DescriptorVisibilities.PUBLIC || it.visibility == DescriptorVisibilities.INTERNAL)
        }

    private fun IrBuilderWithScope.irGetProperty(receiver: () -> IrExpression, name: Name): IrExpression? {
        val instance = receiver()
        val getter = instance.type.classOrNull?.owner?.property(name)?.getter ?: return null
        return irCall(getter.symbol).apply { dispatchReceiver = instance }
    }

    private fun IrType.firstTypeArgument(): IrType? =
        (this as? IrSimpleType)?.arguments?.firstOrNull()?.let { (it as? IrTypeProjection)?.type }

    private fun IrBuilderWithScope.irListMap(
        listExpr: IrExpression,
        fromElemType: IrType,
        toElemType: IrType,
        inProgress: Set<Pair<IrClass, IrClass>>,
    ): IrExpression? {
        val pluginContext = this@KMapperIrBuildMapperVisitor.context

        // Find kotlin.collections.Iterable.map extension function
        val mapFunSymbol = pluginContext.referenceFunctions(
            CallableId(FqName("kotlin.collections"), Name.identifier("map"))
        ).first { symbol ->
            val fn = symbol.owner
            fn.parameters.any { p ->
                p.kind == IrParameterKind.ExtensionReceiver
                    && p.type.classOrNull?.owner?.classId == StandardClassIds.Iterable
            } && fn.typeParameters.size == 2
        }

        // Create lambda function: { it: FromElem -> convert(it) }
        val lambdaFun = pluginContext.irFactory.createSimpleFunction(
            startOffset = UNDEFINED_OFFSET,
            endOffset = UNDEFINED_OFFSET,
            origin = IrDeclarationOrigin.LOCAL_FUNCTION_FOR_LAMBDA,
            name = Name.special("<anonymous>"),
            visibility = DescriptorVisibilities.LOCAL,
            isInline = false,
            isExpect = false,
            returnType = toElemType,
            modality = Modality.FINAL,
            symbol = IrSimpleFunctionSymbolImpl(),
            isTailrec = false,
            isSuspend = false,
            isOperator = false,
            isInfix = false,
        )

        val lambdaParam = pluginContext.irFactory.createValueParameter(
            startOffset = UNDEFINED_OFFSET,
            endOffset = UNDEFINED_OFFSET,
            origin = IrDeclarationOrigin.DEFINED,
            kind = IrParameterKind.Regular,
            name = Name.identifier("it"),
            type = fromElemType,
            isAssignable = false,
            symbol = IrValueParameterSymbolImpl(),
            varargElementType = null,
            isCrossinline = false,
            isNoinline = false,
            isHidden = false,
        )
        lambdaParam.parent = lambdaFun
        lambdaFun.parameters = listOf(lambdaParam)

        // Build body: return convert(get(lambdaParam))
        val lambdaBuilder = DeclarationIrBuilder(pluginContext, lambdaFun.symbol)
        val converted = lambdaBuilder.convert(lambdaBuilder.irGet(lambdaParam), toElemType, inProgress) ?: return null

        val body = pluginContext.irFactory.createBlockBody(UNDEFINED_OFFSET, UNDEFINED_OFFSET)
        body.statements.add(lambdaBuilder.irReturn(converted))
        lambdaFun.body = body

        // Create Function1<FromElem, ToElem> type for the lambda
        val function1Symbol = pluginContext.referenceClass(
            ClassId(FqName("kotlin"), Name.identifier("Function1"))
        ) ?: error("Cannot find kotlin.Function1")
        val lambdaType = function1Symbol.typeWith(fromElemType, toElemType)

        val lambdaExpr = IrFunctionExpressionImpl(
            startOffset = UNDEFINED_OFFSET,
            endOffset = UNDEFINED_OFFSET,
            type = lambdaType,
            function = lambdaFun,
            origin = IrStatementOrigin.LAMBDA,
        )

        // Build call: listExpr.map(lambda)
        val mapOwner = mapFunSymbol.owner
        return irCall(mapFunSymbol).apply {
            typeArguments[0] = fromElemType
            typeArguments[1] = toElemType

            // Set extension receiver (the list)
            val extReceiverIndex = mapOwner.parameters.indexOfFirst { p -> p.kind == IrParameterKind.ExtensionReceiver }
            arguments[extReceiverIndex] = listExpr

            // Set the lambda argument
            val regularParamIndex = mapOwner.parameters.indexOfFirst { p -> p.kind == IrParameterKind.Regular }
            arguments[regularParamIndex] = lambdaExpr
        }
    }

    private fun IrBuilderWithScope.irWideningCall(receiver: IrExpression, fromClass: IrClass, toClass: IrClass): IrExpression {
        val conversionName = "to${toClass.name.asString()}"
        val conversionFunction = fromClass.declarations
            .filterIsInstance<IrSimpleFunction>()
            .firstOrNull { it.name.asString() == conversionName }
            ?: error("No $conversionName function found on ${fromClass.name}")
        return irCall(conversionFunction.symbol).apply {
            dispatchReceiver = receiver
        }
    }

    private fun IrClass.valueClassProperty(): IrProperty? =
        valueClassConstructor()?.parameters?.single()?.let { property(it.name) }

    // A single parameter only: multi-field value classes are not supported.
    private fun IrClass.valueClassConstructor(): IrConstructor? =
        mappingConstructor()?.takeIf { isValue && it.parameters.size == 1 }

    private fun IrBuilderWithScope.irValueClassUnwrap(receiver: IrExpression, property: IrProperty): IrExpression =
        irCall(property.getter!!.symbol).apply {
            dispatchReceiver = receiver
        }

    private fun IrBuilderWithScope.irValueClassWrap(value: IrExpression, constructor: IrConstructor): IrExpression =
        irCallConstructor(constructor.symbol, emptyList()).apply {
            arguments[0] = value
        }

    private fun IrBuilderWithScope.irEnumValueOf(expression: IrExpression, toClass: IrClass): IrExpression {
        val valueOfFun = toClass.declarations
            .filterIsInstance<IrSimpleFunction>()
            .firstOrNull { it.name.asString() == "valueOf" }
            ?: error("No valueOf function found for enum")
        val nameValue = irGetProperty({ expression }, Name.identifier("name"))
            ?: error("No name property found for enum")
        return irCall(valueOfFun.symbol).apply { arguments[0] = nameValue }
    }
}

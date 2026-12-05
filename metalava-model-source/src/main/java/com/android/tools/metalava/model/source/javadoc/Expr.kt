/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.tools.metalava.model.source.javadoc

import com.android.tools.metalava.model.ExternalReferencableItem
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.InvalidReferencableItem
import com.android.tools.metalava.model.ReferencableItem
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.parser.SharedTokenType
import com.android.tools.metalava.model.parser.Token
import com.android.tools.metalava.model.parser.TokenStream
import com.android.tools.metalava.model.parser.parseStringLiteralValue
import com.android.tools.metalava.model.scope.NameClassification
import com.android.tools.metalava.model.source.SourceModelIssues
import com.android.tools.metalava.model.source.doc.DOUBLE_AMPERSAND_TOKEN
import com.android.tools.metalava.model.value.StringValue
import com.android.tools.metalava.model.value.Value

/** Context that is made available when evaluating [Expr]. */
internal interface ExprContext {
    /**
     * Check to see whether the flag called [flagName] is enabled.
     *
     * @param flagName is the name of the flag.
     */
    fun isFlagEnabled(flagName: String): Boolean

    /**
     * Check to see whether [surfaceName] is the current API surface being generated or one of the
     * API surfaces that it extends.
     *
     * @param surfaceName is the name of the API surface.
     */
    fun includesSurface(surfaceName: String): Boolean

    /** Obtain the [FlagState] established by `flag(flagName)` in its `true` branch. */
    fun additionFlagState(flagName: String): FlagState
}

/** An expression that can be used with a Javadoc conditional expression. */
internal interface Expr {
    /**
     * Evaluated this within [context] to produce a [Boolean] result.
     *
     * Note: This returns a [Boolean] as that is all that is needed at the moment for the very
     * expressions that are supported. If a more complex set of expressions is required then this
     * can be changed to return other types, e.g. maybe [Value].
     */
    fun evaluate(context: ExprContext): Boolean

    /**
     * Obtain the [FlagState] established within the branch selected when [evaluate] returned
     * [branchResult] in [context], or [FlagState.NONE] if no flag guard applies.
     */
    fun branchFlagState(context: ExprContext, branchResult: Boolean): FlagState = FlagState.NONE
}

/**
 * The `flag(...)` function call.
 *
 * @param flagName the resolved flag name.
 */
internal class FlagFunctionCall(private val flagName: String) : Expr {
    override fun evaluate(context: ExprContext) = context.isFlagEnabled(flagName)

    override fun branchFlagState(context: ExprContext, branchResult: Boolean): FlagState =
        if (branchResult) context.additionFlagState(flagName) else FlagState.NONE
}

/**
 * The `surface(...)` function call.
 *
 * @param surfaceName the validated API surface name.
 */
internal class SurfaceFunctionCall(private val surfaceName: String) : Expr {
    override fun evaluate(context: ExprContext) = context.includesSurface(surfaceName)
}

/** Logical conjunction (`left and right`) of two conditional [Expr]s. */
internal class AndExpr(
    private val left: Expr,
    private val right: Expr,
) : Expr {
    override fun evaluate(context: ExprContext) = left.evaluate(context) && right.evaluate(context)

    override fun branchFlagState(context: ExprContext, branchResult: Boolean): FlagState =
        if (branchResult) {
            left.branchFlagState(context, true) combineWith right.branchFlagState(context, true)
        } else {
            FlagState.NONE
        }
}

/** Logical negation (`not operand`) of a conditional [Expr]. */
internal class NotExpr(
    private val operand: Expr,
) : Expr {
    override fun evaluate(context: ExprContext) = !operand.evaluate(context)

    override fun branchFlagState(context: ExprContext, branchResult: Boolean): FlagState =
        operand.branchFlagState(context, !branchResult)
}

/** Context that is made available when building [Expr]. */
internal interface ExprBuilderContext {
    /**
     * Resolve [sourceReference] as if it was a possibly qualified reference in the source, e.g.
     * `System.out` to a [ReferencableItem].
     *
     * Returns an [InvalidReferencableItem] if it could not be resolved.
     */
    fun resolveItemReference(
        sourceReference: String,
        nameClassification: NameClassification
    ): ReferencableItem
}

/** Parses and builds [Expr] instances for conditional `@if` documentation tags. */
internal class ExprBuilder(
    /** Full source text containing the documentation comment. */
    private val text: String,

    /** Context used to resolve field references inside conditional expressions. */
    private val context: ExprBuilderContext,

    /** Reporter for syntax and expression validation issues on tokens. */
    private val reporter: TokenIssueReporter,
) {
    /**
     * Parse a conditional expression from [tokens], supporting `and`, `not`, parenthesized
     * grouping, and `flag(...)` / `surface(...)` function calls.
     *
     * Precedence (lowest to highest): left-associative `and`, right-associative prefix `not`,
     * parenthesized expressions and function calls.
     *
     * @return the parsed [Expr], or `null` if expression parsing failed.
     */
    fun parseExpr(tokens: TokenStream): Expr? = parseAnd(tokens)

    /**
     * Parse a left-associative sequence of `and` expressions (`unary ('and' unary)*`), reporting a
     * targeted error and recovering when `&&` is used instead of `and`.
     */
    private fun parseAnd(tokens: TokenStream): Expr? {
        var left = parseUnary(tokens)
        while (isAndOperator(tokens)) {
            val opToken = tokens.consume()
            if (opToken.type == DOUBLE_AMPERSAND_TOKEN) {
                reporter.report(
                    opToken,
                    SourceModelIssues.INVALID_JAVADOC,
                    "unexpected '&&' in expression, use 'and' instead",
                )
            }

            // Always parse the right-hand side so its errors are reported and its tokens are
            // consumed, but fail closed to `null` if either operand was invalid.
            val right = parseUnary(tokens)
            left = if (left != null && right != null) AndExpr(left, right) else null
        }
        return left
    }

    /**
     * Parse a right-associative prefix `not` expression (`'not' unary | primary`), reporting a
     * targeted error and recovering when `!` is used instead of `not`.
     */
    private fun parseUnary(tokens: TokenStream): Expr? {
        if (isNotOperator(tokens)) {
            val opToken = tokens.consume()
            if (opToken.type == SharedTokenType.EXCLAMATION) {
                reporter.report(
                    opToken,
                    SourceModelIssues.INVALID_JAVADOC,
                    "unexpected '!' in expression, use 'not' instead",
                )
            }
            return parseUnary(tokens)?.let { NotExpr(it) }
        }
        return parsePrimary(tokens)
    }

    /** Parse a parenthesized expression (`'(' expr ')'`) or a function call expression. */
    private fun parsePrimary(tokens: TokenStream): Expr? {
        val token = tokens.peek()
        return when {
            token.type == SharedTokenType.PAREN_OPEN -> {
                tokens.consume()
                val inner = parseExpr(tokens)
                if (tokens.peekType() == SharedTokenType.PAREN_CLOSE) {
                    tokens.consume()
                    inner
                } else {
                    val unexpected = tokens.peek()
                    reporter.report(
                        unexpected,
                        SourceModelIssues.INVALID_JAVADOC,
                        "expected ')', found '${unexpected.text(text)}'",
                    )
                    skipBeforeParenClose(tokens)
                    tokens.match(SharedTokenType.PAREN_CLOSE)
                    null
                }
            }
            token.type == SharedTokenType.IDENTIFIER && !token.hasText("and") -> {
                tokens.consume()
                parseFunctionCall(tokens, token)
            }
            else -> {
                reporter.report(
                    token,
                    SourceModelIssues.INVALID_JAVADOC,
                    "expected expression, found '${token.text(text)}'",
                )
                skipBeforeExprDelimiter(tokens)
                null
            }
        }
    }

    /** Returns `true` if the next token in [tokens] is `and` or the rejected `&&` operator. */
    private fun isAndOperator(tokens: TokenStream): Boolean =
        when (tokens.peekType()) {
            DOUBLE_AMPERSAND_TOKEN -> true
            SharedTokenType.IDENTIFIER -> tokens.peek().hasText("and")
            else -> false
        }

    /** Returns `true` if the next token in [tokens] is `not` or the rejected `!` operator. */
    private fun isNotOperator(tokens: TokenStream): Boolean =
        when (tokens.peekType()) {
            SharedTokenType.EXCLAMATION -> true
            SharedTokenType.IDENTIFIER -> tokens.peek().hasText("not")
            else -> false
        }

    /** Returns `true` if this [Token]'s slice in [text] equals [expected] without allocating. */
    private fun Token.hasText(expected: String): Boolean =
        endOffset - startOffset == expected.length &&
            text.regionMatches(startOffset, expected, 0, expected.length)

    /**
     * Error recovery helper: skips tokens in [tokens] until an enclosing `)` at depth 0, an `and` /
     * `&&` operator at depth 0, `{`, `}`, or EOF is reached without consuming that delimiter.
     */
    private fun skipBeforeExprDelimiter(tokens: TokenStream) {
        var parenDepth = 0
        while (true) {
            when (tokens.peekType()) {
                SharedTokenType.PAREN_OPEN -> parenDepth++
                SharedTokenType.PAREN_CLOSE -> {
                    if (parenDepth == 0) break
                    parenDepth--
                }
                SharedTokenType.BRACE_OPEN,
                SharedTokenType.BRACE_CLOSE,
                SharedTokenType.EOF -> break
                else -> if (parenDepth == 0 && isAndOperator(tokens)) break
            }
            tokens.consume()
        }
    }

    /**
     * Parse a function call expression, e.g. `flag(pkg.Flags.FLAG)` or `surface("public")`.
     *
     * @param tokens the [TokenStream] to read arguments from.
     * @param functionNameToken the token for the function name (`flag` or `surface`).
     * @return the [Expr] representing the function call, or `null` if invalid.
     */
    private fun parseFunctionCall(tokens: TokenStream, functionNameToken: Token): Expr? {
        val parenOpen =
            reporter.expect(tokens, SharedTokenType.PAREN_OPEN, "expected '(' after function name")
        if (parenOpen == Token.NONE) {
            return null
        }

        return when (val name = functionNameToken.text(text)) {
            "flag" -> parseFlagFunctionCall(tokens)
            "surface" -> parseSurfaceFunctionCall(tokens)
            else -> {
                reporter.report(
                    functionNameToken,
                    SourceModelIssues.INVALID_JAVADOC_EXPR,
                    "unknown function '$name', expected 'flag' or 'surface'",
                )
                skipUntilParenClose(tokens)
                null
            }
        }
    }

    /**
     * Parse the arguments and closing `)` of a `flag(<field-ref>)` function call.
     *
     * @return a [FlagFunctionCall] expression, or `null` if invalid.
     */
    private fun parseFlagFunctionCall(tokens: TokenStream): Expr? {
        // Parse the qualified field reference argument: (IDENTIFIER DOT)* IDENTIFIER
        val fieldReferenceTokens = mutableListOf<Token>()
        if (tokens.peekType() == SharedTokenType.IDENTIFIER) {
            fieldReferenceTokens.add(tokens.consume())

            while (tokens.peekType() == SharedTokenType.DOT) {
                fieldReferenceTokens.add(tokens.consume())
                val nextIdent =
                    reporter.expect(
                        tokens,
                        SharedTokenType.IDENTIFIER,
                        "expected identifier after '.'",
                    )
                if (nextIdent != Token.NONE) {
                    fieldReferenceTokens.add(nextIdent)
                }
            }
        } else {
            val token = tokens.peek()
            reporter.report(
                token,
                SourceModelIssues.INVALID_JAVADOC,
                "expected field reference, found '${token.text(text)}'",
            )
            skipBeforeParenClose(tokens)
        }

        if (
            reporter.expect(
                tokens,
                SharedTokenType.PAREN_CLOSE,
                "expected ')' after field reference",
            ) == Token.NONE
        ) {
            skipUntilParenClose(tokens)
        }

        return buildFlagFunctionCall(fieldReferenceTokens)
    }

    /**
     * Parse the arguments and closing `)` of a `surface("<surface-name>")` function call.
     *
     * @return a [SurfaceFunctionCall] expression, or `null` if invalid.
     */
    private fun parseSurfaceFunctionCall(tokens: TokenStream): Expr? {
        val surfaceNameToken =
            if (tokens.peekType() == SharedTokenType.STRING_LITERAL) {
                tokens.consume()
            } else {
                val token = tokens.peek()
                reporter.report(
                    token,
                    SourceModelIssues.INVALID_JAVADOC,
                    "expected string literal, found '${token.text(text)}'",
                )
                skipBeforeParenClose(tokens)
                Token.NONE
            }

        if (
            reporter.expect(
                tokens,
                SharedTokenType.PAREN_CLOSE,
                "expected ')' after surface name",
            ) == Token.NONE
        ) {
            skipUntilParenClose(tokens)
        }

        if (surfaceNameToken == Token.NONE) {
            return null
        }

        return buildSurfaceFunctionCall(surfaceNameToken)
    }

    /**
     * Error recovery helper: skips argument tokens in [tokens] until a closing parenthesis `)` at
     * depth 0 is reached (without consuming it), or `{`, `}`, or EOF is reached.
     */
    private fun skipBeforeParenClose(tokens: TokenStream) {
        var parenDepth = 0
        while (true) {
            when (tokens.peekType()) {
                SharedTokenType.PAREN_OPEN -> parenDepth++
                SharedTokenType.PAREN_CLOSE -> {
                    if (parenDepth == 0) break
                    parenDepth--
                }
                SharedTokenType.BRACE_OPEN,
                SharedTokenType.BRACE_CLOSE,
                SharedTokenType.EOF -> break
            }
            tokens.consume()
        }
    }

    /**
     * Error recovery helper: skips tokens in [tokens] until a matching closing parenthesis `)` is
     * found or `{`, `}`, or EOF is reached.
     */
    private fun skipUntilParenClose(tokens: TokenStream) {
        var parenDepth = 1
        while (parenDepth > 0) {
            when (tokens.peekType()) {
                SharedTokenType.PAREN_OPEN -> parenDepth++
                SharedTokenType.PAREN_CLOSE -> parenDepth--
                SharedTokenType.BRACE_OPEN,
                SharedTokenType.BRACE_CLOSE,
                SharedTokenType.EOF -> {
                    // Stop before consuming `{`, `}`, or EOF so the enclosing `@if` parser can
                    // still parse or recover the branch body when `(` was unclosed.
                    break
                }
            }
            tokens.consume()
        }
    }

    /**
     * Build a [FlagFunctionCall] from [fieldReferenceTokens].
     *
     * Resolves the field reference to a [FieldItem] and extracts its constant string value to use
     * as the flag name, reporting [SourceModelIssues.INVALID_JAVADOC_EXPR] if the field reference
     * cannot be resolved to a constant string value.
     *
     * @param fieldReferenceTokens the list of tokens representing the qualified field reference.
     * @return a [FlagFunctionCall] expression with the resolved flag name, or `null` if invalid.
     */
    private fun buildFlagFunctionCall(
        fieldReferenceTokens: List<Token>,
    ): Expr? {
        if (fieldReferenceTokens.isEmpty()) {
            return null
        }

        // Get the field reference, removing any white space.
        val fieldReference = fieldReferenceTokens.joinToString("") { it.text(text) }

        // Resolve the field reference.
        val resolved = context.resolveItemReference(fieldReference, NameClassification.FIELD)

        // Get the Token to use for reporting errors in the flag reference.
        val fieldSymbol = fieldReferenceTokens.first()

        // Determine the flag name, use `null` if no name could be determined.
        val flagName =
            when (resolved) {
                is FieldItem -> {
                    // Check the constant value.
                    val value = resolved.constantValue
                    when (value) {
                        is StringValue -> value.underlyingValue
                        else -> {
                            when (value) {
                                null -> {
                                    reporter.report(
                                        fieldSymbol,
                                        SourceModelIssues.INVALID_JAVADOC_EXPR,
                                        "invalid flag field '$fieldReference', it does not have a constant value"
                                    )
                                }
                                else -> {
                                    reporter.report(
                                        fieldSymbol,
                                        SourceModelIssues.INVALID_JAVADOC_EXPR,
                                        "invalid flag field '$fieldReference', expected a string value, found ${value.toValueString()} of type ${value.kind}"
                                    )
                                }
                            }
                            null
                        }
                    }
                }
                is ExternalReferencableItem -> {
                    reporter.report(
                        fieldSymbol,
                        SourceModelIssues.INVALID_JAVADOC_EXPR,
                        "invalid flag field '$fieldReference', cannot reference field in external package"
                    )
                    null
                }
                // Did not find any item.
                is InvalidReferencableItem -> {
                    reporter.report(
                        fieldSymbol,
                        SourceModelIssues.INVALID_JAVADOC_EXPR,
                        resolved.message
                    )
                    null
                }
                // This should never happen as passing in NameClassification.FIELD above should
                // limit the returned types to FieldItem, ExternalReferencableItem, or
                // InvalidReferencableItem
                else -> error("type '$fieldReference' was resolved to an unknown type $resolved")
            } ?: return null

        return FlagFunctionCall(flagName)
    }

    /**
     * Build a [SurfaceFunctionCall] from [surfaceNameToken].
     *
     * Extracts and unescapes the string value (reporting [SourceModelIssues.INVALID_JAVADOC] if
     * malformed) and validates that it matches `[a-z-]+`, reporting
     * [SourceModelIssues.INVALID_JAVADOC_EXPR] if invalid.
     */
    private fun buildSurfaceFunctionCall(surfaceNameToken: Token): Expr? {
        val surfaceName =
            parseStringLiteralValue(surfaceNameToken.text(text)) { message ->
                reporter.report(surfaceNameToken, SourceModelIssues.INVALID_JAVADOC, message)
            } ?: return null
        if (!isValidSurfaceName(surfaceName)) {
            reporter.report(
                surfaceNameToken,
                SourceModelIssues.INVALID_JAVADOC_EXPR,
                "invalid surface name '$surfaceName', must match '[a-z-]+'",
            )
            return null
        }
        return SurfaceFunctionCall(surfaceName)
    }

    /**
     * Returns `true` if [surfaceName] matches `[a-z-]+` (the `ApiSurfaceNameType` pattern in
     * `config.xsd`).
     */
    private fun isValidSurfaceName(surfaceName: String): Boolean =
        surfaceName.isNotEmpty() && surfaceName.all { it in 'a'..'z' || it == '-' }
}

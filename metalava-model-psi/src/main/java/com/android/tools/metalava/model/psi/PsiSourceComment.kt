/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.tools.metalava.model.psi

import com.android.tools.metalava.model.source.LazySourceComment
import com.android.tools.metalava.model.source.doc.DocCommentFormat
import com.android.tools.metalava.reporter.FileLocation
import com.intellij.lang.ASTNode
import com.intellij.lang.java.JavaLanguage
import com.intellij.psi.JavaTokenType
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiDocCommentOwner
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaToken
import com.intellij.psi.PsiPackageStatement
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.TokenType
import com.intellij.psi.impl.source.SourceTreeToPsiMap
import com.intellij.psi.impl.source.tree.CompositeElement
import com.intellij.psi.impl.source.tree.JavaDocElementType
import com.intellij.psi.impl.source.tree.java.FieldElement
import com.intellij.psi.javadoc.PsiDocComment
import com.intellij.psi.util.PsiTreeUtil
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.uast.UElement

/**
 * A Psi implementation of [LazySourceComment] that retrieves the comment details from [psiElement].
 */
internal class PsiSourceComment(
    private val psiElement: PsiElement,

    /**
     * Whether Java 23+ JEP 467 `///` Markdown doc comments are recognized; when `false`, they
     * shadow earlier traditional Javadoc comments without producing a comment (Java < 23).
     */
    private val allowMarkdownComments: Boolean,
) : LazySourceComment() {
    /** Whether [psiComment] and [docCommentFormat] have been resolved from [psiElement]. */
    private var commentResolved: Boolean = false

    /**
     * Lazily initialized reference to the [PsiComment], if any, associated with [psiElement].
     *
     * Initialized in [resolveComment] without materializing the comment text.
     */
    private var psiComment: PsiComment? = null

    /**
     * Lazily initialized [DocCommentFormat] corresponding to [psiComment], initialized in
     * [resolveComment] from AST node element types without materializing [PsiComment.getText].
     */
    private var docCommentFormat: DocCommentFormat = DocCommentFormat.JAVADOC

    override fun obtainFormat(): DocCommentFormat {
        resolveComment()
        return docCommentFormat
    }

    override fun obtainFileLocation(): FileLocation {
        resolveComment()
        return PsiFileLocation.fromPsiElement(psiComment)
    }

    override fun obtainStartOffset(): Int {
        resolveComment()
        return psiComment?.textRange?.startOffset ?: -1
    }

    override fun obtainText(): String {
        resolveComment()
        return psiComment?.text ?: ""
    }

    /**
     * Resolve [psiComment] and [docCommentFormat] from [psiElement] without reading
     * [PsiComment.getText] for Java doc comments.
     */
    private fun resolveComment() {
        if (commentResolved) return
        commentResolved = true
        resolveElement(psiElement)
    }

    /**
     * Resolve [psiComment] and [docCommentFormat] from [element], unwrapping Java [UElement]s to
     * reuse leading-comment AST traversal without materializing [PsiComment.getText].
     */
    private fun resolveElement(element: PsiElement) {
        when (element) {
            is PsiCompiledElement -> {
                // Drop through.
            }
            is KtDeclaration -> {
                element.docComment?.let { comment ->
                    psiComment = comment
                    docCommentFormat = DocCommentFormat.JAVADOC
                }
            }
            is UElement -> {
                val uastSourcePsi = element.sourcePsi
                if (
                    uastSourcePsi != null &&
                        uastSourcePsi !is UElement &&
                        uastSourcePsi.language === JavaLanguage.INSTANCE
                ) {
                    if (
                        uastSourcePsi is PsiDocCommentOwner || uastSourcePsi is PsiPackageStatement
                    ) {
                        resolveElement(uastSourcePsi)
                    } else {
                        // Reuse leading-comment AST traversal so comments later inside the
                        // declaration do not overwrite or shadow the leading Javadoc comment.
                        acceptJavaDocComment(
                            closestDocComment(uastSourcePsi.node as? CompositeElement)
                        )
                    }
                } else {
                    val comments = element.comments
                    if (comments.isNotEmpty()) {
                        for (comment in comments) {
                            val sourcePsi = comment.sourcePsi
                            val elementType = sourcePsi.node?.elementType
                            if (
                                elementType == JavaDocElementType.DOC_COMMENT ||
                                    (elementType != JavaDocElementType.DOC_MARKDOWN_COMMENT &&
                                        comment.text.startsWith("/**"))
                            ) {
                                psiComment = sourcePsi
                                docCommentFormat = DocCommentFormat.JAVADOC
                                return
                            }
                        }
                    }
                }
            }
            is PsiDocCommentOwner -> {
                // If this element is a field then it may be a field in a multi-field declaration in
                // which case the doc comment is only associated with the first field, so look to
                // see if that is the case. Do this before checking the owner so that it does not
                // accidentally take a doc comment from within the middle of the declaration.
                if (element is PsiField) {
                    // Get the syntax tree for this field.
                    SourceTreeToPsiMap.psiElementToTree(element)?.let { sourceTree ->
                        // Search backwards through the syntax tree to find the first field in a
                        // multiple field declaration. Start with the tree node before this field.
                        var tree = sourceTree.treePrev

                        // Track whether a comma has been seen as a preceding field is only part of
                        // a multi-field declaration if it is separated with a comma.
                        var precedingFieldIsPartOfMultiFieldDeclaration = false

                        // Record the first field in the multi-field declaration, if any.
                        var firstField: FieldElement? = null

                        // Iterate through the previous siblings of the field.
                        while (tree != null) {
                            when {
                                tree is PsiWhiteSpace -> {
                                    // Ignore white spaces.
                                }
                                tree is PsiJavaToken && tree.tokenType == JavaTokenType.COMMA -> {
                                    // A comma indicates that the preceding field is part of the
                                    // same multi-field declaration as this one.
                                    precedingFieldIsPartOfMultiFieldDeclaration = true
                                }
                                tree is FieldElement -> {
                                    // If this is part of the same multi-field declaration then
                                    // treat it as the first unless a preceding one can be found.
                                    if (precedingFieldIsPartOfMultiFieldDeclaration) {
                                        // This is the earliest field that is part of a multi-field
                                        // declaration found so far.
                                        firstField = tree

                                        // Make sure to require a comma in order to treat a
                                        // preceding field as part of the multi-field declaration.
                                        precedingFieldIsPartOfMultiFieldDeclaration = false
                                    } else {
                                        // Otherwise, this field is separate so stop.
                                        break
                                    }
                                }
                                else -> {
                                    // Stop at anything that is not whitespace, comma or a field as
                                    // it has reached the beginning of the field declaration,
                                    // whether for a multi-field or not.
                                    break
                                }
                            }

                            // Move to the previous tree node.
                            tree = tree.treePrev
                        }

                        // If a preceding first field was found in a multi-field declaration, look
                        // up its closest doc comment (handling both traditional `/** ... */` and
                        // JEP 467 `///` comments consistently with the first field itself).
                        if (firstField != null) {
                            acceptJavaDocComment(closestDocComment(firstField))
                            return
                        }
                    }
                }

                // Get the PsiDocComment closest to the declaration, if any (either traditional
                // `/** ... */` or JEP 467 `///` Markdown comment).
                acceptJavaDocComment(closestDocComment(element.node as? CompositeElement))
            }
            is PsiPackageStatement -> {
                val docComment =
                    PsiTreeUtil.getPrevSiblingOfType(element, PsiDocComment::class.java)
                acceptJavaDocComment(docComment)
            }
        }
    }

    /**
     * Accept [docComment] as either a traditional `/** ... */` Javadoc comment or (when
     * [allowMarkdownComments] is `true`) a JEP 467 `///` Markdown documentation comment, using AST
     * element types to avoid materializing [PsiDocComment.getText].
     */
    private fun acceptJavaDocComment(docComment: PsiDocComment?) {
        if (docComment == null) return
        when (docComment.node?.elementType) {
            JavaDocElementType.DOC_MARKDOWN_COMMENT -> {
                if (allowMarkdownComments) {
                    psiComment = docComment
                    docCommentFormat = DocCommentFormat.MARKDOWN
                }
            }
            JavaDocElementType.DOC_COMMENT -> {
                psiComment = docComment
                docCommentFormat = DocCommentFormat.JAVADOC
            }
            else -> {
                val text = docComment.text
                if (text.startsWith("/**")) {
                    psiComment = docComment
                    docCommentFormat = DocCommentFormat.JAVADOC
                } else if (allowMarkdownComments && text.startsWith("///")) {
                    psiComment = docComment
                    docCommentFormat = DocCommentFormat.MARKDOWN
                }
            }
        }
    }

    /**
     * Find the closest [PsiDocComment], if any, to a declaration [parent].
     *
     * The [PsiDocComment] could be either a traditional doc comment, or a Markdown comment.
     */
    private fun closestDocComment(parent: CompositeElement?): PsiDocComment? {
        parent ?: return null

        // The last PsiDocComment that has been found
        var docComment: PsiDocComment? = null

        // Iterate over the parent's ASTNodes from first to last. It will stop at the first node
        // that is not a comment or whitespace. That will limit the work done when the doc comment
        // does not exist.
        var child: ASTNode? = parent.firstChildNode
        while (child != null) {
            // Get the node type.
            val childType = child.elementType
            when (childType) {
                JavaDocElementType.DOC_COMMENT,
                JavaDocElementType.DOC_MARKDOWN_COMMENT -> {
                    // Remember the doc comment but continue just in case there is one closer.
                    docComment = child as? PsiDocComment
                }
                TokenType.WHITE_SPACE,
                JavaTokenType.END_OF_LINE_COMMENT,
                JavaTokenType.C_STYLE_COMMENT -> {
                    // Ignore white space or non-doc comments as they can appear between doc
                    // comments. Drop out to move onto the next child.
                }
                else -> {
                    // Otherwise, exit early as while syntactically documentation comments can
                    // appear anywhere, by convention doc comments have to appear before any part of
                    // the API declaration.
                    break
                }
            }
            child = child.treeNext
        }
        return docComment
    }
}

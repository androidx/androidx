/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.a2ui.model.catalog.functions

import androidx.a2ui.model.catalog.A2uiFunction
import androidx.a2ui.model.catalog.A2uiFunctionDefinition
import androidx.a2ui.model.catalog.A2uiFunctionReturnType
import androidx.a2ui.model.protocol.A2uiException
import androidx.a2ui.model.protocol.A2uiExecutionContext
import androidx.a2ui.model.schema.A2uiObjectSchema
import androidx.a2ui.model.schema.A2uiSchema
import androidx.a2ui.model.schema.A2uiStringSchema
import androidx.annotation.RestrictTo

/**
 * Interface to open a URL.
 *
 * The implementation of this interface should be provided by the platform (e.g., using Android's
 * [android.content.Intent.ACTION_VIEW]).
 */
public fun interface A2uiUrlOpener {
    /**
     * Opens the specified URL.
     *
     * @param url the URL string to open
     */
    public fun openUrl(url: String)
}

/**
 * Opens a URL in a browser or handler.
 *
 * Use this [A2uiFunction] to direct the user to an external link.
 */
public class A2uiOpenUrlFunction(private val urlOpener: A2uiUrlOpener) : A2uiFunction {

    override val definition: A2uiFunctionDefinition
        get() = DEFINITION

    /**
     * Hands over the URL to open in [args] to the platform-specific URL opener.
     *
     * @param args arguments containing the "url" string to open
     * @param executionContext context allowing to execute other functions, evaluate dynamic
     *   payloads and resolving data bindings
     * @return null as this operation does not produce a return value
     */
    override fun execute(args: Map<String, Any>, executionContext: A2uiExecutionContext): Any? {
        typedExecute(url = A2uiFunctionArgParser.getStringArg(args, ARG_URL_KEY))
        return Unit
    }

    /**
     * Hands over [url] to the platform-specific URL opener.
     *
     * @param url the URL to open
     * @throws A2uiException.A2uiRuntimeException if [url] is empty, contains control characters,
     *   has no scheme, or has a scheme other than http, https, mailto or tel
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
    public fun typedExecute(url: String) {
        if (url.isEmpty()) {
            throw A2uiException.A2uiRuntimeException(
                "Function ${definition.name} was invoked with an empty URL"
            )
        }
        if (url.any { it.isISOControl() }) {
            throw A2uiException.A2uiRuntimeException(
                "Function ${definition.name} was invoked with a URL with control characters"
            )
        }
        // The scheme is the text before the first ':'. A value with no scheme (a relative path or
        // a bare host) is rejected: there is no base URL to resolve it against.
        val scheme = url.substringBefore(':', missingDelimiterValue = "")
        if (scheme.isEmpty()) {
            throw A2uiException.A2uiRuntimeException(
                "Function ${definition.name} was invoked with a URL that has no scheme"
            )
        }
        if (scheme.lowercase() !in ALLOWED_SCHEMES) {
            throw A2uiException.A2uiRuntimeException(
                "Function ${definition.name} was invoked with the unsupported URL scheme " +
                    "'$scheme'. Allowed schemes: ${ALLOWED_SCHEMES.joinToString()}"
            )
        }
        urlOpener.openUrl(url)
    }

    public companion object {
        /** The definition of the `openUrl` function in the A2UI basic catalog. */
        @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
        public val DEFINITION: A2uiFunctionDefinition =
            object : A2uiFunctionDefinition {
                override val name: String = "openUrl"

                override val description: String =
                    """Opens the specified URL in a browser or handler. This function has no return value."""

                override val returnType: A2uiFunctionReturnType = A2uiFunctionReturnType.VOID

                override val argumentSchema: A2uiSchema =
                    A2uiObjectSchema(
                        properties =
                            mapOf(
                                ARG_URL_KEY to
                                    A2uiStringSchema(description = """The URL to open.""")
                            ),
                        required = setOf(ARG_URL_KEY),
                        isAdditionalPropertiesAllowed = false,
                    )
            }

        private const val ARG_URL_KEY: String = "url"

        /** Schemes the A2UI basic catalog implementation guide allows `openUrl` to open. */
        private val ALLOWED_SCHEMES: Set<String> = setOf("https", "http", "mailto", "tel")
    }
}

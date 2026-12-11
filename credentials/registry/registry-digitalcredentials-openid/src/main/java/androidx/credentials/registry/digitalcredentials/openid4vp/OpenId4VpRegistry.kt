/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.credentials.registry.digitalcredentials.openid4vp

import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.RestrictTo
import androidx.annotation.StringDef
import androidx.annotation.WorkerThread
import androidx.credentials.registry.digitalcredentials.mdoc.MdocEntry
import androidx.credentials.registry.digitalcredentials.mdoc.MdocInlineIssuanceEntry
import androidx.credentials.registry.digitalcredentials.sdjwt.SdJwtEntry
import androidx.credentials.registry.digitalcredentials.sdjwt.SdJwtInlineIssuanceEntry
import androidx.credentials.registry.provider.DelegationType
import androidx.credentials.registry.provider.DelegationTypeAnnotation
import androidx.credentials.registry.provider.RegistryManager
import androidx.credentials.registry.provider.digitalcredentials.DeduplicationInfo
import androidx.credentials.registry.provider.digitalcredentials.DigitalCredentialEntry
import androidx.credentials.registry.provider.digitalcredentials.DigitalCredentialRegistry
import androidx.credentials.registry.provider.digitalcredentials.DisplayType
import androidx.credentials.registry.provider.digitalcredentials.EntryDisplayProperties
import androidx.credentials.registry.provider.digitalcredentials.FieldDisplayProperties
import androidx.credentials.registry.provider.digitalcredentials.InlineIssuanceEntry
import androidx.credentials.registry.provider.digitalcredentials.VerificationEntryDisplayProperties
import androidx.credentials.registry.provider.digitalcredentials.VerificationFieldDisplayProperties
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/**
 * A registration request containing data that can serve the
 * [OpenID for Verifiable Presentations protocol](https://openid.net/specs/openid-4-verifiable-presentations-1_0.html)
 * based request.
 *
 * Use [create] to build an instance.
 *
 * The ([type], [id]) properties together act as a primary key for this registry record stored with
 * the Registry Manager. You later can use the same values of [type] + [id] to overwrite or delete a
 * previously registered registry. Therefore, you should track the ids you use for various registry
 * use cases (most often you only need one) so that you can later use them to update the same
 * registry record.
 */
public class OpenId4VpRegistry
internal constructor(
    credentialEntries: List<DigitalCredentialEntry>,
    id: String,
    matcher: ByteArray,
    intentAction: String = RegistryManager.ACTION_GET_CREDENTIAL,
    inlineIssuanceEntries: List<InlineIssuanceEntry> = emptyList(),
    supportedProtocols: List<@OpenId4VpProtocol String> =
        listOf(
            PROTOCOL_OPENID4VP_1_0_SIGNED,
            PROTOCOL_OPENID4VP_1_0_UNSIGNED,
            PROTOCOL_OPENID4VP_1_0_MULTISIGNED,
        ),
    serviceAction: String = RegistryManager.ACTION_GET_CREDENTIAL_SERVICE,
    density: Float = 1f,
) :
    DigitalCredentialRegistry(
        id = id,
        credentials =
            toCredentialBytes(
                credentialEntries,
                inlineIssuanceEntries,
                supportedProtocols,
                density,
            ),
        matcher = matcher,
        intentAction = intentAction,
        serviceAction = serviceAction,
    ) {

    /** Protocol type for OpenID4VP registration. */
    @Target(AnnotationTarget.PROPERTY, AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.TYPE)
    @Retention(AnnotationRetention.SOURCE)
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @StringDef(
        value =
            [
                PROTOCOL_OPENID4VP_1_0_UNSIGNED,
                PROTOCOL_OPENID4VP_1_0_SIGNED,
                PROTOCOL_OPENID4VP_1_0_MULTISIGNED,
            ]
    )
    public annotation class OpenId4VpProtocol

    public companion object {
        /** OpenID4VP 1.0 unsigned protocol identifier. */
        public const val PROTOCOL_OPENID4VP_1_0_UNSIGNED: String = "openid4vp-v1-unsigned"
        /** OpenID4VP 1.0 signed protocol identifier. */
        public const val PROTOCOL_OPENID4VP_1_0_SIGNED: String = "openid4vp-v1-signed"
        /** OpenID4VP 1.0 multi-signed protocol identifier. */
        public const val PROTOCOL_OPENID4VP_1_0_MULTISIGNED: String = "openid4vp-v1-multisigned"

        private const val MATCHER_BINARY = "presentation.wasm"

        /**
         * Creates an [OpenId4VpRegistry]. The registry will be created with a default matcher for
         * OpenID4VP presentation requests.
         *
         * If both [credentialEntries] and [inlineIssuanceEntries] are empty, the registry will
         * never be used to answer a request.
         *
         * @param context the context of the calling app
         * @param credentialEntries the list of entries to register
         * @param id the unique id for this registry
         * @param intentAction the intent action that will be used to launch your fulfillment
         *   activity when one of your credentials was chosen by the user, default to
         *   [RegistryManager.ACTION_GET_CREDENTIAL] when unspecified; when Credential Manager
         *   launches your fulfillment activity, it will build an intent with the given
         *   `intentAction` targeting your package, so this is useful when you need to define
         *   different fulfillment activities for different registries
         * @param inlineIssuanceEntries the list of inline issuance entries to add the user
         *   credentials on the fly, if applicable
         * @param supportedProtocols an ordered list of [OpenId4VpProtocol] identifiers that your
         *   registry supports, in descending order of preference (highest priority first). When an
         *   incoming OpenID4VP request is received, the system evaluates it against each protocol
         *   in this list sequentially, stopping immediately on the first successful match. Any
         *   protocol not included in this list is strictly ignored. Defaults to
         *   [PROTOCOL_OPENID4VP_1_0_SIGNED], [PROTOCOL_OPENID4VP_1_0_UNSIGNED], and
         *   [PROTOCOL_OPENID4VP_1_0_MULTISIGNED]
         * @param serviceAction the intent action that will be used to bind to your background
         *   fulfillment service (silent / FULL delegation), defaults to
         *   [RegistryManager.ACTION_GET_CREDENTIAL_SERVICE]
         * @return a new [OpenId4VpRegistry] instance
         * @throws IllegalArgumentException if [id] or [intentAction] length is greater than 64
         *   characters
         */
        @WorkerThread
        @JvmStatic
        @JvmOverloads
        public fun create(
            context: Context,
            credentialEntries: List<DigitalCredentialEntry>,
            id: String,
            intentAction: String = RegistryManager.ACTION_GET_CREDENTIAL,
            inlineIssuanceEntries: List<InlineIssuanceEntry> = emptyList(),
            supportedProtocols: List<@OpenId4VpProtocol String> =
                listOf(
                    PROTOCOL_OPENID4VP_1_0_SIGNED,
                    PROTOCOL_OPENID4VP_1_0_UNSIGNED,
                    PROTOCOL_OPENID4VP_1_0_MULTISIGNED,
                ),
            serviceAction: String = RegistryManager.ACTION_GET_CREDENTIAL_SERVICE,
        ): OpenId4VpRegistry {
            val matcher = context.assets.open(MATCHER_BINARY).use { it.readBytes() }
            return OpenId4VpRegistry(
                credentialEntries = credentialEntries,
                id = id,
                matcher = matcher,
                intentAction = intentAction,
                inlineIssuanceEntries = inlineIssuanceEntries,
                supportedProtocols = supportedProtocols,
                serviceAction = serviceAction,
                density = context.resources.displayMetrics.density,
            )
        }

        private const val CREDENTIALS = "credentials"
        private const val SUPPORTED_PROTOCOLS = "supported_protocols"
        private const val ID = "id"
        private const val TITLE = "title"
        private const val SUBTITLE = "subtitle"
        private const val EXPLAINER = "explainer"
        private const val WARNING = "warning"
        private const val ICON = "icon"
        private const val START = "start"
        private const val LENGTH = "length"
        private const val PATHS = "paths"
        private const val VALUE = "value"
        private const val DISPLAY = "display"
        private const val DISPLAY_VALUE = "display_value"
        private const val MAX_HEIGHT_DP = 40
        private const val MAX_WIDTH_DP = 52
        private const val VERIFICATION = "verification"
        private const val MSO_MDOC = "mso_mdoc"
        private const val DC_SD_JWT = "dc+sd-jwt"
        private const val ISSUANCE = "issuance"
        private const val SUPPORTED = "supported"
        private const val METADATA_DISPLAY_TEXT = "metadata_display_text"
        private const val DELEGATION_TYPE = "delegation_type"
        private const val DEDUP_ID = "dedupId"
        private const val RANK = "rank"

        private fun getIconBytes(icon: Bitmap, density: Float): ByteArray {
            val maxWidthPx = (MAX_WIDTH_DP * density).roundToInt().coerceAtLeast(MAX_WIDTH_DP)
            val maxHeightPx = (MAX_HEIGHT_DP * density).roundToInt().coerceAtLeast(MAX_HEIGHT_DP)
            val currWidth = icon.width
            val currHeight = icon.height
            val scaledIcon =
                if (currHeight <= maxHeightPx && currWidth <= maxWidthPx) {
                    icon
                } else {
                    val scaleRatio =
                        minOf(1.0 * maxWidthPx / currWidth, 1.0 * maxHeightPx / currHeight)
                    val newHeight = (currHeight * scaleRatio).roundToInt().coerceAtLeast(1)
                    val newWidth = (currWidth * scaleRatio).roundToInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(icon, newWidth, newHeight, true)
                }

            val stream = ByteArrayOutputStream()
            scaledIcon.compress(Bitmap.CompressFormat.PNG, 100, stream)
            return stream.toByteArray()
        }

        private class RegistryIcon(val iconValue: ByteArray, var iconOffset: Int = 0)

        private fun JSONObject.putDisplayAndIdForEntry(
            itemId: String,
            displays: Set<EntryDisplayProperties>,
            iconMap: Map<String, Map<@DisplayType Int, RegistryIcon>>,
            @DelegationTypeAnnotation delegationType: Int = DelegationType.NONE,
            deduplicationInfo: DeduplicationInfo? = null,
        ) {
            put(ID, itemId)
            put(DELEGATION_TYPE, delegationType)
            deduplicationInfo?.let {
                put(DEDUP_ID, it.id)
                put(RANK, it.rank)
            }

            val displayJson = JSONObject()
            for (display in displays) {
                when (display) {
                    is VerificationEntryDisplayProperties -> {
                        val verificationDisplay = JSONObject()
                        verificationDisplay.put(TITLE, display.title)
                        verificationDisplay.putOpt(SUBTITLE, display.subtitle)
                        verificationDisplay.putOpt(EXPLAINER, display.explainer)
                        verificationDisplay.putOpt(WARNING, display.warning)
                        verificationDisplay.putOpt(
                            METADATA_DISPLAY_TEXT,
                            display.metadataDisplayText,
                        )
                        val icon =
                            iconMap.get(itemId)?.get(display.displayType)
                                ?: throw IllegalArgumentException(
                                    "Unexpected error during icon conversion"
                                )
                        val iconJson = JSONObject()
                        iconJson.put(LENGTH, icon.iconValue.size)
                        iconJson.put(START, icon.iconOffset)
                        verificationDisplay.put(ICON, iconJson)

                        displayJson.put(VERIFICATION, verificationDisplay)
                    }

                    else -> {} // Not supported
                }
            }

            put(DISPLAY, displayJson)
        }

        private fun JSONObject.putDisplayForField(displays: Set<FieldDisplayProperties>) {
            val displayJson = JSONObject()
            for (display in displays) {
                when (display) {
                    is VerificationFieldDisplayProperties -> {
                        val verificationDisplay = JSONObject()
                        verificationDisplay.put(DISPLAY, display.displayName)
                        verificationDisplay.putOpt(DISPLAY_VALUE, display.displayValue)
                        displayJson.put(VERIFICATION, verificationDisplay)
                    }

                    else -> {} // Not supported
                }
            }
            put(DISPLAY, displayJson)
        }

        private fun addClaimToPathJson(
            pathJson: JSONObject,
            targetPath: List<String>,
            claim: JSONObject,
        ) {
            var currPathJson = pathJson
            targetPath.forEachIndexed { idx, currPath ->
                if (idx == targetPath.size - 1) {
                    currPathJson.put(currPath, claim)
                } else {
                    val nextPathJson = currPathJson.optJSONObject(currPath)
                    if (nextPathJson == null) {
                        val newPathJson = JSONObject()
                        currPathJson.put(currPath, newPathJson)
                        currPathJson = newPathJson
                    } else {
                        currPathJson = nextPathJson
                    }
                }
            }
        }

        /**
         * Turn the credential entries into a structure understood by the default matcher.
         *
         * The OpenID4VP credential registry has the following format:
         * <pre>
         * |---------------------------------------|
         * |--- (Int) offset of credential json ---|
         * |--------- (Byte Array) Icon 1 ---------|
         * |--------- (Byte Array) Icon 2 ---------|
         * |------------- More Icons... -----------|
         * |----------- Credential Json -----------|
         * |---------------------------------------|
         * </pre>
         */
        private fun toCredentialBytes(
            credentialEntries: List<DigitalCredentialEntry>,
            inlineIssuanceEntries: List<InlineIssuanceEntry>,
            supportedProtocols: List<String>,
            density: Float,
        ): ByteArray {
            val out = ByteArrayOutputStream()

            // TODO: optimize for duplicates
            val iconMap: Map<String, Map<@DisplayType Int, RegistryIcon>> =
                credentialEntries.associate { entry ->
                    Pair(
                        entry.id,
                        entry.entryDisplayPropertySet
                            .mapNotNull { display ->
                                Pair(
                                    display.displayType,
                                    when (display) {
                                        is VerificationEntryDisplayProperties ->
                                            RegistryIcon(getIconBytes(display.icon, density))
                                        else -> {
                                            // Not supported
                                            return@mapNotNull null
                                        }
                                    },
                                )
                            }
                            .associate { it },
                    )
                }
            val inlineIssuanceIconMap: Map<String, RegistryIcon> =
                inlineIssuanceEntries
                    .mapNotNull { entry ->
                        entry.display.iconHint?.let {
                            Pair(entry.id, RegistryIcon(getIconBytes(it, density)))
                        }
                    }
                    .associate { it }

            // Write the offset to the json
            val jsonOffset =
                4 +
                    iconMap.values.sumOf {
                        it.values.sumOf { registryIcon -> registryIcon.iconValue.size }
                    } +
                    inlineIssuanceIconMap.values.sumOf { registryIcon ->
                        registryIcon.iconValue.size
                    }
            val buffer = ByteBuffer.allocate(4)
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(jsonOffset)
            out.write(buffer.array())

            // Write the icons
            var currIconOffset = 4
            iconMap.values.forEach {
                it.values.forEach { registryIcon ->
                    registryIcon.iconOffset = currIconOffset
                    out.write(registryIcon.iconValue)
                    currIconOffset += registryIcon.iconValue.size
                }
            }
            inlineIssuanceIconMap.values.forEach { registryIcon ->
                registryIcon.iconOffset = currIconOffset
                out.write(registryIcon.iconValue)
                currIconOffset += registryIcon.iconValue.size
            }

            val mdocCredentials = JSONObject()
            val sdJwtCredentials = JSONObject()
            credentialEntries.forEach { item ->
                when (item) {
                    is SdJwtEntry -> {
                        val credJson = JSONObject()
                        credJson.putDisplayAndIdForEntry(
                            item.id,
                            item.entryDisplayPropertySet,
                            iconMap,
                            item.delegationType,
                            item.deduplicationInfo,
                        )
                        val pathJson = JSONObject()
                        for (claim in item.claims) {
                            val claimJson = JSONObject()
                            claimJson.putDisplayForField(claim.fieldDisplayPropertySet)
                            claimJson.putOpt(VALUE, claim.value)
                            addClaimToPathJson(pathJson, claim.path, claimJson)
                        }
                        credJson.put(PATHS, pathJson)
                        addCredentialJson(sdJwtCredentials, credJson, item.verifiableCredentialType)
                    }
                    is MdocEntry -> {
                        val credJson = JSONObject()
                        credJson.putDisplayAndIdForEntry(
                            item.id,
                            item.entryDisplayPropertySet,
                            iconMap,
                            item.delegationType,
                            item.deduplicationInfo,
                        )
                        val pathJson = JSONObject()
                        for (field in item.fields) {
                            val namespaceJson =
                                pathJson.optJSONObject(field.namespace) ?: JSONObject()
                            val fieldJson = JSONObject()

                            fieldJson.putDisplayForField(field.fieldDisplayPropertySet)
                            fieldJson.putOpt(VALUE, field.fieldValue)
                            namespaceJson.put(field.identifier, fieldJson)
                            pathJson.put(field.namespace, namespaceJson)
                        }
                        credJson.put(PATHS, pathJson)
                        addCredentialJson(mdocCredentials, credJson, item.docType)
                    }

                    else -> {} // Not supported
                }
            }
            val inlineIssuanceCredentials = JSONObject()
            for (inlineIssuanceEntry in inlineIssuanceEntries) {
                when (inlineIssuanceEntry) {
                    is MdocInlineIssuanceEntry -> {
                        val entryJson = JSONObject()
                        entryJson.put(ID, inlineIssuanceEntry.id)
                        entryJson.putOpt(SUBTITLE, inlineIssuanceEntry.display.subtitle)
                        entryJson.putOpt(TITLE, inlineIssuanceEntry.display.titleHint)
                        val icon = inlineIssuanceIconMap[inlineIssuanceEntry.id]
                        icon?.let {
                            val iconJson = JSONObject()
                            iconJson.put(LENGTH, it.iconValue.size)
                            iconJson.put(START, it.iconOffset)
                            entryJson.put(ICON, iconJson)
                        }
                        val supportedDocTypes =
                            JSONArray(inlineIssuanceEntry.supportedMdocs.map { it.docType })
                        entryJson.putOpt(SUPPORTED, supportedDocTypes)
                        addCredentialJson(inlineIssuanceCredentials, entryJson, MSO_MDOC)
                    }
                    is SdJwtInlineIssuanceEntry -> {
                        val entryJson = JSONObject()
                        entryJson.put(ID, inlineIssuanceEntry.id)
                        entryJson.putOpt(SUBTITLE, inlineIssuanceEntry.display.subtitle)
                        entryJson.putOpt(TITLE, inlineIssuanceEntry.display.titleHint)
                        val icon = inlineIssuanceIconMap[inlineIssuanceEntry.id]
                        icon?.let {
                            val iconJson = JSONObject()
                            iconJson.put(LENGTH, it.iconValue.size)
                            iconJson.put(START, it.iconOffset)
                            entryJson.put(ICON, iconJson)
                        }
                        val supportedDocTypes =
                            JSONArray(
                                inlineIssuanceEntry.supportedSdJwts.map {
                                    it.verifiableCredentialType
                                }
                            )
                        entryJson.putOpt(SUPPORTED, supportedDocTypes)
                        addCredentialJson(inlineIssuanceCredentials, entryJson, DC_SD_JWT)
                    }
                    else -> {} // Not supported
                }
            }
            val registryCredentials = JSONObject()
            registryCredentials.put(MSO_MDOC, mdocCredentials)
            registryCredentials.put(DC_SD_JWT, sdJwtCredentials)
            registryCredentials.put(ISSUANCE, inlineIssuanceCredentials)
            val registryJson = JSONObject()
            registryJson.put(CREDENTIALS, registryCredentials)
            registryJson.put(SUPPORTED_PROTOCOLS, JSONArray(supportedProtocols))
            out.write(registryJson.toString().toByteArray())
            return out.toByteArray()
        }

        private fun addCredentialJson(
            collection: JSONObject,
            newCredJson: JSONObject,
            key: String,
        ) {
            when (val current = collection.opt(key) ?: JSONArray()) {
                is JSONArray -> {
                    collection.put(key, current.put(newCredJson))
                }
                else -> {} // Not expected
            }
        }
    }
}

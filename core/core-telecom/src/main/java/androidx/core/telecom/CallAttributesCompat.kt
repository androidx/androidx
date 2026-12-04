/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.core.telecom

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Build
import android.telecom.PhoneAccountHandle
import androidx.annotation.IntDef
import androidx.annotation.RequiresApi
import androidx.annotation.RestrictTo
import androidx.core.telecom.internal.utils.CallAttributesUtils
import androidx.core.telecom.internal.utils.Utils
import java.util.Objects
import kotlin.jvm.JvmOverloads

/**
 * CallAttributes represents a set of properties that define a new Call. Applications should build
 * an instance of this class and use [CallsManager.addCall] to start a new call with Telecom.
 *
 * @param displayName Display name of the person on the other end of the call
 * @param address Address of the call. Note, this can be extended to a meeting link or a custom
 *   scheme. On sdks 26 & 27, the address should start with the "sip:" prefix (e.g
 *   Uri.parse("sip:")), otherwise the address will be replaced with "sip:" + packageName.
 * @param direction The direction (Outgoing/Incoming) of the new Call
 * @param callType Information related to data being transmitted (voice, video, etc. )
 * @param callCapabilities Allows a package to opt into capabilities on the telecom side, on a
 *   per-call basis
 * @param preferredStartingCallEndpoint allows clients to specify a [CallEndpointCompat] to start a
 *   new call on. The [preferredStartingCallEndpoint] should be a value returned from
 *   [CallsManager.getAvailableStartingCallEndpoints]. Once the call is started, Core-Telecom will
 *   switch to the [preferredStartingCallEndpoint] before running the [CallControlScope].
 * @param isLogExcluded Whether this call should be excluded from the call log. This is only
 *   applicable on sdks 36.1+. Pass null if the default platform behavior is desired or when running
 *   on older versions.
 * @param contactUri Contacts provider
 *   ([android.provider.ContactsContract.Contacts.CONTENT_LOOKUP_URI]) or VoIP contact directory URI
 *   used by the system dialer to look up enriched contact information. This is only applicable on
 *   SDKs 37+ ([Build.VERSION_CODES.CINNAMON_BUN]). When non-null, the URI must use the `content://`
 *   scheme ([android.content.ContentResolver.SCHEME_CONTENT]) with authority `com.android.contacts`
 *   ([android.provider.ContactsContract.AUTHORITY]) for the calling user; otherwise
 *   [CallsManager.addCall] throws an [IllegalArgumentException] on SDKs 37+. Pass null if no
 *   contact URI is associated with the call or when running on older versions.
 * @param isGroupCall Whether this call is a group call. This is only applicable on SDKs 37+
 *   ([Build.VERSION_CODES.CINNAMON_BUN]). Defaults to `false` and is ignored on older versions.
 */
public class CallAttributesCompat(
    public val displayName: CharSequence,
    public val address: Uri,
    @Direction public val direction: Int,
    @CallType public val callType: Int = CALL_TYPE_AUDIO_CALL,
    @CallCapability public val callCapabilities: Int = SUPPORTS_SET_INACTIVE,
    public val preferredStartingCallEndpoint: CallEndpointCompat? = null,
    @get:SuppressLint("AutoBoxing") public val isLogExcluded: Boolean? = null,
    public val contactUri: Uri? = null,
    public val isGroupCall: Boolean = false,
) {
    internal var mHandle: PhoneAccountHandle? = null

    /**
     * Constructs a [CallAttributesCompat] instance with [contactUri] set to `null` and
     * [isGroupCall] set to `false`.
     *
     * @param displayName Display name of the person on the other end of the call
     * @param address Address of the call. Note, this can be extended to a meeting link or a custom
     *   scheme. On sdks 26 & 27, the address should start with the "sip:" prefix (e.g
     *   Uri.parse("sip:")), otherwise the address will be replaced with "sip:" + packageName.
     * @param direction The direction (Outgoing/Incoming) of the new Call
     * @param callType Information related to data being transmitted (voice, video, etc. )
     * @param callCapabilities Allows a package to opt into capabilities on the telecom side, on a
     *   per-call basis
     * @param preferredStartingCallEndpoint allows clients to specify a [CallEndpointCompat] to
     *   start a new call on. The [preferredStartingCallEndpoint] should be a value returned from
     *   [CallsManager.getAvailableStartingCallEndpoints]. Once the call is started, Core-Telecom
     *   will switch to the [preferredStartingCallEndpoint] before running the [CallControlScope].
     * @param isLogExcluded Whether this call should be excluded from the call log. This is only
     *   applicable on sdks 36.1+. Pass null if the default platform behavior is desired or when
     *   running on older versions.
     * @see CallAttributesCompat
     */
    @JvmOverloads
    public constructor(
        displayName: CharSequence,
        address: Uri,
        @Direction direction: Int,
        @CallType callType: Int = CALL_TYPE_AUDIO_CALL,
        @CallCapability callCapabilities: Int = SUPPORTS_SET_INACTIVE,
        preferredStartingCallEndpoint: CallEndpointCompat? = null,
        isLogExcluded: Boolean? = null,
    ) : this(
        displayName = displayName,
        address = address,
        direction = direction,
        callType = callType,
        callCapabilities = callCapabilities,
        preferredStartingCallEndpoint = preferredStartingCallEndpoint,
        isLogExcluded = isLogExcluded,
        contactUri = null,
        isGroupCall = false,
    )

    /**
     * Constructs a [CallAttributesCompat] instance with [isGroupCall] set to `false`.
     *
     * @param displayName Display name of the person on the other end of the call
     * @param address Address of the call. Note, this can be extended to a meeting link or a custom
     *   scheme. On sdks 26 & 27, the address should start with the "sip:" prefix (e.g
     *   Uri.parse("sip:")), otherwise the address will be replaced with "sip:" + packageName.
     * @param direction The direction (Outgoing/Incoming) of the new Call
     * @param callType Information related to data being transmitted (voice, video, etc. )
     * @param callCapabilities Allows a package to opt into capabilities on the telecom side, on a
     *   per-call basis
     * @param preferredStartingCallEndpoint allows clients to specify a [CallEndpointCompat] to
     *   start a new call on. The [preferredStartingCallEndpoint] should be a value returned from
     *   [CallsManager.getAvailableStartingCallEndpoints]. Once the call is started, Core-Telecom
     *   will switch to the [preferredStartingCallEndpoint] before running the [CallControlScope].
     * @param isLogExcluded Whether this call should be excluded from the call log. This is only
     *   applicable on sdks 36.1+. Pass null if the default platform behavior is desired or when
     *   running on older versions.
     * @param contactUri Contacts provider
     *   ([android.provider.ContactsContract.Contacts.CONTENT_LOOKUP_URI]) or VoIP contact directory
     *   URI used by the system dialer to look up enriched contact information. This is only
     *   applicable on SDKs 37+ ([Build.VERSION_CODES.CINNAMON_BUN]). When non-null, the URI must
     *   use the `content://` scheme ([android.content.ContentResolver.SCHEME_CONTENT]) with
     *   authority `com.android.contacts` ([android.provider.ContactsContract.AUTHORITY]) for the
     *   calling user; otherwise [CallsManager.addCall] throws an [IllegalArgumentException] on SDKs
     *   37+. Pass null if no contact URI is associated with the call or when running on older
     *   versions.
     * @see CallAttributesCompat
     */
    public constructor(
        displayName: CharSequence,
        address: Uri,
        @Direction direction: Int,
        @CallType callType: Int,
        @CallCapability callCapabilities: Int,
        preferredStartingCallEndpoint: CallEndpointCompat?,
        isLogExcluded: Boolean?,
        contactUri: Uri?,
    ) : this(
        displayName = displayName,
        address = address,
        direction = direction,
        callType = callType,
        callCapabilities = callCapabilities,
        preferredStartingCallEndpoint = preferredStartingCallEndpoint,
        isLogExcluded = isLogExcluded,
        contactUri = contactUri,
        isGroupCall = false,
    )

    override fun toString(): String {
        return "CallAttributes(" +
            "displayName=[$displayName], " +
            "address=[$address], " +
            "direction=[${directionToString()}], " +
            "callType=[${callTypeToString()}], " +
            "capabilities=[${capabilitiesToString()}], " +
            "isLogExcluded=[$isLogExcluded], " +
            "contactUri=[$contactUri], " +
            "isGroupCall=[$isGroupCall]" +
            ")"
    }

    override fun equals(other: Any?): Boolean {
        return other is CallAttributesCompat &&
            displayName == other.displayName &&
            address == other.address &&
            direction == other.direction &&
            callType == other.callType &&
            callCapabilities == other.callCapabilities &&
            isLogExcluded == other.isLogExcluded &&
            contactUri == other.contactUri &&
            isGroupCall == other.isGroupCall
    }

    override fun hashCode(): Int {
        return Objects.hash(
            displayName,
            address,
            direction,
            callType,
            callCapabilities,
            isLogExcluded,
            contactUri,
            isGroupCall,
        )
    }

    public companion object {
        @RestrictTo(RestrictTo.Scope.LIBRARY)
        @Retention(AnnotationRetention.SOURCE)
        @IntDef(DIRECTION_INCOMING, DIRECTION_OUTGOING)
        @Target(AnnotationTarget.TYPE, AnnotationTarget.PROPERTY, AnnotationTarget.VALUE_PARAMETER)
        public annotation class Direction

        /** Indicates that the call is an incoming call. */
        public const val DIRECTION_INCOMING: Int = 1

        /** Indicates that the call is an outgoing call. */
        public const val DIRECTION_OUTGOING: Int = 2

        @RestrictTo(RestrictTo.Scope.LIBRARY)
        @Retention(AnnotationRetention.SOURCE)
        @IntDef(CALL_TYPE_AUDIO_CALL, CALL_TYPE_VIDEO_CALL)
        @Target(AnnotationTarget.TYPE, AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.PROPERTY)
        public annotation class CallType

        /**
         * Used when answering or dialing a call to indicate that the call does not have a video
         * component
         */
        public const val CALL_TYPE_AUDIO_CALL: Int = 1

        /** Indicates video transmission is supported */
        public const val CALL_TYPE_VIDEO_CALL: Int = 2

        @RestrictTo(RestrictTo.Scope.LIBRARY)
        @Retention(AnnotationRetention.SOURCE)
        @IntDef(SUPPORTS_SET_INACTIVE, SUPPORTS_STREAM, SUPPORTS_TRANSFER, flag = true)
        @Target(AnnotationTarget.TYPE, AnnotationTarget.PROPERTY, AnnotationTarget.VALUE_PARAMETER)
        public annotation class CallCapability

        /**
         * This call being created can be set to inactive (traditionally referred to as hold). This
         * means that once a new call goes active, if the active call needs to be held in order to
         * place or receive an incoming call, the active call will be placed on hold. otherwise, the
         * active call may be disconnected.
         */
        public const val SUPPORTS_SET_INACTIVE: Int = 1 shl 1

        /**
         * This call can be streamed from a root device to another device to continue the call
         * without completely transferring it. The call continues to take place on the source
         * device, however media and control are streamed to another device.
         */
        public const val SUPPORTS_STREAM: Int = 1 shl 2

        /** This call can be completely transferred from one endpoint to another. */
        public const val SUPPORTS_TRANSFER: Int = 1 shl 3
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    internal fun toCallAttributes(
        phoneAccountHandle: PhoneAccountHandle
    ): android.telecom.CallAttributes {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            CallAttributesUtils.Api37PlusImpl.toTelecomCallAttributes(
                phoneAccountHandle,
                direction,
                displayName,
                address,
                callType,
                callCapabilities,
                isLogExcluded,
                contactUri,
                isGroupCall,
            )
        } else if (
            isLogExcluded != null &&
                Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
        ) {
            CallAttributesUtils.Api36Point1PlusImpl.toTelecomCallAttributes(
                phoneAccountHandle,
                direction,
                displayName,
                address,
                callType,
                callCapabilities,
                isLogExcluded,
            )
        } else {
            CallAttributesUtils.Api34PlusImpl.toTelecomCallAttributes(
                phoneAccountHandle,
                direction,
                displayName,
                address,
                callType,
                callCapabilities,
            )
        }
    }

    private fun directionToString(): String {
        return if (direction == DIRECTION_OUTGOING) {
            "Outgoing"
        } else {
            "Incoming"
        }
    }

    private fun callTypeToString(): String {
        return if (callType == CALL_TYPE_AUDIO_CALL) {
            "Audio"
        } else {
            "Video"
        }
    }

    internal fun hasSupportsSetInactiveCapability(): Boolean {
        return Utils.hasCapability(SUPPORTS_SET_INACTIVE, callCapabilities)
    }

    private fun hasStreamCapability(): Boolean {
        return Utils.hasCapability(SUPPORTS_STREAM, callCapabilities)
    }

    private fun hasTransferCapability(): Boolean {
        return Utils.hasCapability(SUPPORTS_TRANSFER, callCapabilities)
    }

    private fun capabilitiesToString(): String {
        return buildList {
                if (hasSupportsSetInactiveCapability()) {
                    add("SetInactive")
                }
                if (hasStreamCapability()) {
                    add("Stream")
                }
                if (hasTransferCapability()) {
                    add("Transfer")
                }
            }
            .joinToString(", ")
    }

    internal fun isOutgoingCall(): Boolean {
        return direction == DIRECTION_OUTGOING
    }

    internal fun isVideoCall(): Boolean {
        return callType == CALL_TYPE_VIDEO_CALL
    }
}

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

package androidx.compose.remote.creation.compose.layout

import androidx.compose.remote.core.operations.layout.managers.TextInputLayout
import androidx.compose.runtime.Immutable

/**
 * The keyboard shown by a text field editor: the remote equivalent of Compose's `KeyboardType`,
 * with the same values.
 */
@Immutable
@JvmInline
internal value class RemoteKeyboardType internal constructor(internal val value: Int) {
    override fun toString(): String =
        when (this) {
            Unspecified -> "RemoteKeyboardType.Unspecified"
            Text -> "RemoteKeyboardType.Text"
            Ascii -> "RemoteKeyboardType.Ascii"
            Number -> "RemoteKeyboardType.Number"
            Phone -> "RemoteKeyboardType.Phone"
            Uri -> "RemoteKeyboardType.Uri"
            Email -> "RemoteKeyboardType.Email"
            Password -> "RemoteKeyboardType.Password"
            NumberPassword -> "RemoteKeyboardType.NumberPassword"
            Decimal -> "RemoteKeyboardType.Decimal"
            else -> "Invalid($value)"
        }

    internal companion object {
        /** The player's default keyboard. */
        internal val Unspecified: RemoteKeyboardType =
            RemoteKeyboardType(TextInputLayout.KEYBOARD_UNSPECIFIED)

        /** A keyboard optimized for text. */
        internal val Text: RemoteKeyboardType = RemoteKeyboardType(TextInputLayout.KEYBOARD_TEXT)

        /** A keyboard optimized for ASCII characters. */
        internal val Ascii: RemoteKeyboardType = RemoteKeyboardType(TextInputLayout.KEYBOARD_ASCII)

        /** A numeric keyboard. */
        internal val Number: RemoteKeyboardType =
            RemoteKeyboardType(TextInputLayout.KEYBOARD_NUMBER)

        /** A keyboard for phone numbers. */
        internal val Phone: RemoteKeyboardType = RemoteKeyboardType(TextInputLayout.KEYBOARD_PHONE)

        /** A keyboard for URIs. */
        internal val Uri: RemoteKeyboardType = RemoteKeyboardType(TextInputLayout.KEYBOARD_URI)

        /** A keyboard for email addresses. */
        internal val Email: RemoteKeyboardType = RemoteKeyboardType(TextInputLayout.KEYBOARD_EMAIL)

        /** A text keyboard for passwords. */
        internal val Password: RemoteKeyboardType =
            RemoteKeyboardType(TextInputLayout.KEYBOARD_PASSWORD)

        /** A numeric keyboard for passwords. */
        internal val NumberPassword: RemoteKeyboardType =
            RemoteKeyboardType(TextInputLayout.KEYBOARD_NUMBER_PASSWORD)

        /** A numeric keyboard with a decimal separator. */
        internal val Decimal: RemoteKeyboardType =
            RemoteKeyboardType(TextInputLayout.KEYBOARD_DECIMAL)
    }
}

/**
 * The action key of a text field editor: the remote equivalent of Compose's `ImeAction`, with the
 * same values.
 */
@Immutable
@JvmInline
internal value class RemoteImeAction internal constructor(internal val value: Int) {
    override fun toString(): String =
        when (this) {
            Default -> "RemoteImeAction.Default"
            None -> "RemoteImeAction.None"
            Go -> "RemoteImeAction.Go"
            Search -> "RemoteImeAction.Search"
            Send -> "RemoteImeAction.Send"
            Previous -> "RemoteImeAction.Previous"
            Next -> "RemoteImeAction.Next"
            Done -> "RemoteImeAction.Done"
            else -> "Invalid($value)"
        }

    internal companion object {
        /** The keyboard's default action: Done for a single line field, newline otherwise. */
        internal val Default: RemoteImeAction = RemoteImeAction(TextInputLayout.IME_ACTION_DEFAULT)

        /** No action key. */
        internal val None: RemoteImeAction = RemoteImeAction(TextInputLayout.IME_ACTION_NONE)

        internal val Go: RemoteImeAction = RemoteImeAction(TextInputLayout.IME_ACTION_GO)
        internal val Search: RemoteImeAction = RemoteImeAction(TextInputLayout.IME_ACTION_SEARCH)
        internal val Send: RemoteImeAction = RemoteImeAction(TextInputLayout.IME_ACTION_SEND)
        internal val Previous: RemoteImeAction =
            RemoteImeAction(TextInputLayout.IME_ACTION_PREVIOUS)
        internal val Next: RemoteImeAction = RemoteImeAction(TextInputLayout.IME_ACTION_NEXT)
        internal val Done: RemoteImeAction = RemoteImeAction(TextInputLayout.IME_ACTION_DONE)
    }
}

/**
 * Automatic capitalization applied by a text field editor: the remote equivalent of Compose's
 * `KeyboardCapitalization`.
 */
@Immutable
@JvmInline
internal value class RemoteKeyboardCapitalization internal constructor(internal val flag: Int) {
    override fun toString(): String =
        when (this) {
            None -> "RemoteKeyboardCapitalization.None"
            Characters -> "RemoteKeyboardCapitalization.Characters"
            Words -> "RemoteKeyboardCapitalization.Words"
            Sentences -> "RemoteKeyboardCapitalization.Sentences"
            else -> "Invalid($flag)"
        }

    internal companion object {
        /** No automatic capitalization. */
        internal val None: RemoteKeyboardCapitalization = RemoteKeyboardCapitalization(0)

        /** Capitalize every character. */
        internal val Characters: RemoteKeyboardCapitalization =
            RemoteKeyboardCapitalization(TextInputLayout.FLAG_CAPITALIZE_CHARACTERS)

        /** Capitalize the first character of every word. */
        internal val Words: RemoteKeyboardCapitalization =
            RemoteKeyboardCapitalization(TextInputLayout.FLAG_CAPITALIZE_WORDS)

        /** Capitalize the first character of every sentence. */
        internal val Sentences: RemoteKeyboardCapitalization =
            RemoteKeyboardCapitalization(TextInputLayout.FLAG_CAPITALIZE_SENTENCES)
    }
}

/**
 * Keyboard configuration of a text field: the remote equivalent of Compose's `KeyboardOptions`,
 * with the same fields and defaults.
 *
 * @param capitalization automatic capitalization applied by the keyboard
 * @param isAutoCorrectEnabled whether the keyboard auto-correction is enabled
 * @param keyboardType the keyboard shown, which also restricts the characters it offers
 * @param imeAction the action key of the keyboard
 */
@Immutable
internal class RemoteKeyboardOptions(
    internal val capitalization: RemoteKeyboardCapitalization = RemoteKeyboardCapitalization.None,
    internal val isAutoCorrectEnabled: Boolean = false,
    internal val keyboardType: RemoteKeyboardType = RemoteKeyboardType.Unspecified,
    internal val imeAction: RemoteImeAction = RemoteImeAction.Default,
) {
    internal companion object {
        /** Default keyboard options: default keyboard and action key, no capitalization. */
        internal val Default: RemoteKeyboardOptions = RemoteKeyboardOptions()
    }

    override fun equals(other: Any?): Boolean =
        other is RemoteKeyboardOptions &&
            capitalization == other.capitalization &&
            isAutoCorrectEnabled == other.isAutoCorrectEnabled &&
            keyboardType == other.keyboardType &&
            imeAction == other.imeAction

    override fun hashCode(): Int {
        var result = capitalization.hashCode()
        result = 31 * result + isAutoCorrectEnabled.hashCode()
        result = 31 * result + keyboardType.hashCode()
        result = 31 * result + imeAction.hashCode()
        return result
    }

    override fun toString(): String =
        "RemoteKeyboardOptions(capitalization=$capitalization, " +
            "isAutoCorrectEnabled=$isAutoCorrectEnabled, keyboardType=$keyboardType, " +
            "imeAction=$imeAction)"
}

/**
 * Restricts the characters a text field accepts while the user types, before they reach the bound
 * string. Characters outside the filter are dropped by the editor.
 */
@Immutable
@JvmInline
internal value class RemoteInputFilter internal constructor(internal val value: Int) {
    override fun toString(): String =
        when (this) {
            None -> "RemoteInputFilter.None"
            Digits -> "RemoteInputFilter.Digits"
            Decimal -> "RemoteInputFilter.Decimal"
            Alphanumeric -> "RemoteInputFilter.Alphanumeric"
            Hexadecimal -> "RemoteInputFilter.Hexadecimal"
            else -> "Invalid($value)"
        }

    internal companion object {
        /** Accepts every character. */
        internal val None: RemoteInputFilter = RemoteInputFilter(TextInputLayout.FILTER_NONE)

        /** Accepts `0-9` only. */
        internal val Digits: RemoteInputFilter = RemoteInputFilter(TextInputLayout.FILTER_DIGITS)

        /** Accepts `0-9`, `.`, `,` and `-`. */
        internal val Decimal: RemoteInputFilter = RemoteInputFilter(TextInputLayout.FILTER_DECIMAL)

        /** Accepts letters and digits. */
        internal val Alphanumeric: RemoteInputFilter =
            RemoteInputFilter(TextInputLayout.FILTER_ALPHANUMERIC)

        /** Accepts `0-9`, `a-f` and `A-F`. */
        internal val Hexadecimal: RemoteInputFilter =
            RemoteInputFilter(TextInputLayout.FILTER_HEXADECIMAL)
    }
}

/**
 * What the string of a text field holds, driving autofill and keyboard suggestions: the remote
 * equivalent of [androidx.compose.ui.autofill.ContentType] (and of iOS text content types / web
 * autocomplete on other players).
 */
@Immutable
@JvmInline
internal value class RemoteContentType internal constructor(internal val value: Int) {
    override fun toString(): String =
        when (this) {
            None -> "RemoteContentType.None"
            PersonFullName -> "RemoteContentType.PersonFullName"
            PersonFirstName -> "RemoteContentType.PersonFirstName"
            PersonLastName -> "RemoteContentType.PersonLastName"
            EmailAddress -> "RemoteContentType.EmailAddress"
            PhoneNumber -> "RemoteContentType.PhoneNumber"
            Username -> "RemoteContentType.Username"
            Password -> "RemoteContentType.Password"
            NewPassword -> "RemoteContentType.NewPassword"
            OneTimeCode -> "RemoteContentType.OneTimeCode"
            PostalAddress -> "RemoteContentType.PostalAddress"
            PostalCode -> "RemoteContentType.PostalCode"
            CreditCardNumber -> "RemoteContentType.CreditCardNumber"
            CreditCardExpirationDate -> "RemoteContentType.CreditCardExpirationDate"
            CreditCardSecurityCode -> "RemoteContentType.CreditCardSecurityCode"
            else -> "Invalid($value)"
        }

    internal companion object {
        /** No hint: the field is not autofilled. */
        internal val None: RemoteContentType = RemoteContentType(TextInputLayout.CONTENT_TYPE_NONE)
        internal val PersonFullName: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_PERSON_NAME)
        internal val PersonFirstName: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_PERSON_FIRST_NAME)
        internal val PersonLastName: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_PERSON_LAST_NAME)
        internal val EmailAddress: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_EMAIL_ADDRESS)
        internal val PhoneNumber: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_PHONE_NUMBER)
        internal val Username: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_USERNAME)
        internal val Password: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_PASSWORD)
        internal val NewPassword: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_NEW_PASSWORD)
        internal val OneTimeCode: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_ONE_TIME_CODE)
        internal val PostalAddress: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_POSTAL_ADDRESS)
        internal val PostalCode: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_POSTAL_CODE)
        internal val CreditCardNumber: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_CREDIT_CARD_NUMBER)
        internal val CreditCardExpirationDate: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_CREDIT_CARD_EXPIRATION_DATE)
        internal val CreditCardSecurityCode: RemoteContentType =
            RemoteContentType(TextInputLayout.CONTENT_TYPE_CREDIT_CARD_SECURITY_CODE)
    }
}

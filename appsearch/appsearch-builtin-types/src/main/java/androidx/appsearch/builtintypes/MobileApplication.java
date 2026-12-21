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

package androidx.appsearch.builtintypes;

import android.net.Uri;

import androidx.appsearch.annotation.CanIgnoreReturnValue;
import androidx.appsearch.annotation.CurrentTimeMillisLong;
import androidx.appsearch.annotation.Document;
import androidx.appsearch.app.AppSearchSchema.LongPropertyConfig;
import androidx.appsearch.app.AppSearchSchema.StringPropertyConfig;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.app.StringSerializer;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** Represents an installed app to enable searching using names, nicknames, and package names. */
@ExperimentalAppSearchApi
@Document(name = "builtin:MobileApplication")
public class MobileApplication extends Thing {

    @Document.StringProperty(
            indexingType = StringPropertyConfig.INDEXING_TYPE_PREFIXES,
            tokenizerType = StringPropertyConfig.TOKENIZER_TYPE_VERBATIM)
    private final String mPackageName;

    @Document.StringProperty(
            indexingType = StringPropertyConfig.INDEXING_TYPE_PREFIXES
    )
    private final String mDisplayName;

    // Thing does have mAlternateNames, however they are not indexed, so we need to add it here
    @Document.StringProperty(
            indexingType = StringPropertyConfig.INDEXING_TYPE_PREFIXES
    )
    private final List<String> mAlternateNames;

    @Document.StringProperty(serializer = IconUriAsUri.class) private final Uri mIconUri;

    @Document.BytesProperty private final byte[] mSha256Certificate;

    // Property name set to update to match framework
    @Document.LongProperty(name = "updatedTimestamp",
            indexingType = LongPropertyConfig.INDEXING_TYPE_RANGE)
    private final long mUpdatedTimestampMillis;

    @Document.StringProperty private final String mClassName;

    /**
     * Constructor for {@link MobileApplication}.
     *
     * @param builder The builder to construct the {@link MobileApplication} from.
     */
    MobileApplication(@NonNull Builder builder) {
        super(builder.mThingBuilder);
        mPackageName = Preconditions.checkNotNull(builder.mPackageName);
        mDisplayName = builder.mDisplayName;
        mAlternateNames = super.getAlternateNames();
        mIconUri = builder.mIconUri;
        mSha256Certificate = Preconditions.checkNotNull(builder.mSha256Certificate);
        mUpdatedTimestampMillis = builder.mUpdatedTimestampMillis;
        mClassName = builder.mClassName;
    }

    /**
     * Copy constructor for {@link MobileApplication}.
     *
     * @param mobileApplication The existing {@link MobileApplication} to copy values from.
     */
    @ExperimentalAppSearchApi
    public MobileApplication(@NonNull MobileApplication mobileApplication) {
        super(Preconditions.checkNotNull(mobileApplication));
        mPackageName = mobileApplication.mPackageName;
        mDisplayName = mobileApplication.mDisplayName;
        mAlternateNames = super.getAlternateNames();
        mIconUri = mobileApplication.mIconUri;
        mSha256Certificate = mobileApplication.mSha256Certificate;
        mUpdatedTimestampMillis = mobileApplication.mUpdatedTimestampMillis;
        mClassName = mobileApplication.mClassName;
    }

    /**
     * Returns the package name this {@link MobileApplication} represents. For example,
     * "com.android.vending".
     */
    public @NonNull String getPackageName() {
        return mPackageName;
    }

    /**
     * Returns the display name of the app. This is indexed. This is what is displayed in the
     * launcher. This might look like "Play Store".
     */
    public @Nullable String getDisplayName() {
        return mDisplayName;
    }

    /**
     * Returns alternative names of the application. These are indexed. For example, you might have
     * the alternative name "pay" for a wallet app.
     */
    @Override
    public @NonNull List<String> getAlternateNames() {
        return mAlternateNames;
    }

    /**
     * Returns the full name of the resource identifier of the app icon, which can be used for
     * displaying results. The Uri could be
     * "android.resource://com.example.vending/drawable/2131230871", for example.
     */
    public @Nullable Uri getIconUri() {
        return mIconUri;
    }

    /** Returns the SHA-256 certificate of the application. */
    public byte @NonNull [] getSha256Certificate() {
        return mSha256Certificate;
    }

    /** Returns the last time the app was installed or updated on the device. */
    @CurrentTimeMillisLong
    public long getUpdatedTimestampMillis() {
        return mUpdatedTimestampMillis;
    }

    /**
     * Returns the fully qualified name of the Application class for this mobile app. This would
     * look something like {@code "com.android.vending.SearchActivity"}. Combined with the package
     * name, a launch intent can be created with <code>
     *     Intent launcher = new Intent(Intent.ACTION_MAIN);
     *     launcher.setComponent(new ComponentName(app.getPackageName(), app.getClassName()));
     *     launcher.setPackage(app.getPackageName());
     *     launcher.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
     *     launcher.addCategory(Intent.CATEGORY_LAUNCHER);
     *     appListFragment.getActivity().startActivity(launcher);
     *  </code>
     */
    public @Nullable String getClassName() {
        return mClassName;
    }

    /** Builder class for {@link MobileApplication}. */
    @Document.BuilderProducer
    public static final class Builder {
        private final Thing.Builder mThingBuilder;
        private final String mPackageName;
        private String mDisplayName;
        private Uri mIconUri;
        private final byte[] mSha256Certificate;
        private long mUpdatedTimestampMillis;
        private String mClassName;

        /**
         * Constructor for {@link Builder}.
         *
         * @param namespace The namespace of the document.
         * @param id The id of the document.
         * @param packageName The package name of the application.
         * @param sha256Certificate The SHA-256 certificate of the application.
         */
        public Builder(@NonNull String namespace, @NonNull String id,
                @NonNull String packageName, byte @NonNull [] sha256Certificate) {
            mThingBuilder = new Thing.Builder(
                    Preconditions.checkNotNull(namespace), Preconditions.checkNotNull(id));
            mPackageName = Preconditions.checkNotNull(packageName);
            mSha256Certificate = Preconditions.checkNotNull(sha256Certificate);
        }

        /**
         * Constructor for {@link Builder} with all the existing values of a
         * {@link MobileApplication}.
         *
         * @param mobileApplication The existing {@link MobileApplication} to copy values from.
         */
        public Builder(@NonNull MobileApplication mobileApplication) {
            mThingBuilder = new Thing.Builder(Preconditions.checkNotNull(mobileApplication));
            mPackageName = mobileApplication.mPackageName;
            mDisplayName = mobileApplication.mDisplayName;
            mIconUri = mobileApplication.mIconUri;
            mSha256Certificate = mobileApplication.mSha256Certificate;
            mUpdatedTimestampMillis = mobileApplication.mUpdatedTimestampMillis;
            mClassName = mobileApplication.mClassName;
        }

        /**
         * Sets the user-provided opaque document score of the current AppSearch document, which can
         * be used for ranking using
         * {@link androidx.appsearch.app.SearchSpec.RankingStrategy#RANKING_STRATEGY_DOCUMENT_SCORE}.
         *
         * <p>See {@link androidx.appsearch.annotation.Document.Score} for more information on
         * score.
         */
        public @NonNull Builder setDocumentScore(int documentScore) {
            mThingBuilder.setDocumentScore(documentScore);
            return this;
        }

        /**
         * Sets the creation timestamp for the current AppSearch entity, in milliseconds using the
         * {@link System#currentTimeMillis()} time base.
         *
         * <p>This timestamp refers to the creation time of the AppSearch entity, not when the
         * document is written into AppSearch.
         *
         * <p>If not set, then the current timestamp will be used.
         *
         * <p>See {@link androidx.appsearch.annotation.Document.CreationTimestampMillis} for more
         * information on creation timestamp.
         */
        public @NonNull Builder setCreationTimestampMillis(long creationTimestampMillis) {
            mThingBuilder.setCreationTimestampMillis(creationTimestampMillis);
            return this;
        }

        /**
         * Sets the time-to-live (TTL) for the current AppSearch document as a duration in
         * milliseconds.
         *
         * <p>The document will be automatically deleted when the TTL expires.
         *
         * <p>If not set, then the document will never expire.
         *
         * <p>See {@link androidx.appsearch.annotation.Document.TtlMillis} for more information on
         * TTL.
         */
        public @NonNull Builder setDocumentTtlMillis(long documentTtlMillis) {
            mThingBuilder.setDocumentTtlMillis(documentTtlMillis);
            return this;
        }

        /** Sets the name of the item. */
        public @NonNull Builder setName(@Nullable String name) {
            mThingBuilder.setName(name);
            return this;
        }

        /** Adds an alias for the item. */
        public @NonNull Builder addAlternateName(@NonNull String alternateName) {
            mThingBuilder.addAlternateName(alternateName);
            return this;
        }

        /** Sets a list of aliases for the item. */
        public @NonNull Builder setAlternateNames(@Nullable List<String> alternateNames) {
            mThingBuilder.setAlternateNames(alternateNames);
            return this;
        }

        /** Clears the aliases, if any, for the item. */
        public @NonNull Builder clearAlternateNames() {
            mThingBuilder.clearAlternateNames();
            return this;
        }

        /** Sets the description for the item. */
        public @NonNull Builder setDescription(@Nullable String description) {
            mThingBuilder.setDescription(description);
            return this;
        }

        /** Sets the URL for an image of the item. */
        @ExperimentalAppSearchApi
        public @NonNull Builder setImage(@Nullable String image) {
            mThingBuilder.setImage(image);
            return this;
        }

        /**
         * Sets the deeplink URL of the item.
         *
         * <p>If this item can be displayed by any system UI surface, or can be read by another
         * Android package, through one of the
         * {@link androidx.appsearch.app.SetSchemaRequest.Builder} methods, this {@code url}
         * should act as a deeplink into the activity that can open it. Callers should be able to
         * construct an {@link android.content.Intent#ACTION_VIEW} intent with the {@code url} as
         * the {@link android.content.Intent#setData(Uri)} to view the item inside your application.
         *
         * <p>See <a href="//training/basics/intents/filters">Allowing Other Apps to Start Your
         * Activity</a> for more details on how to make activities in your app open for use by other
         * apps by defining intent filters.
         */
        public @NonNull Builder setUrl(@Nullable String url) {
            mThingBuilder.setUrl(url);
            return this;
        }

        /**
         * Add a new action to the list of potential actions for this document.
         */
        @ExperimentalAppSearchApi
        public @NonNull Builder addPotentialAction(@NonNull PotentialAction newPotentialAction) {
            mThingBuilder.addPotentialAction(newPotentialAction);
            return this;
        }

        /** Sets a list of potential actions for this document. */
        @ExperimentalAppSearchApi
        public @NonNull Builder setPotentialActions(
                @Nullable List<PotentialAction> newPotentialActions) {
            mThingBuilder.setPotentialActions(newPotentialActions);
            return this;
        }

        /**
         * Clear all the potential actions for this document.
         */
        @ExperimentalAppSearchApi
        public @NonNull Builder clearPotentialActions() {
            mThingBuilder.clearPotentialActions();
            return this;
        }

        /** Sets the display name. */
        @CanIgnoreReturnValue
        public @NonNull Builder setDisplayName(@NonNull String displayName) {
            mDisplayName = Preconditions.checkNotNull(displayName);
            return this;
        }

        /** Sets the icon uri. */
        @CanIgnoreReturnValue
        public @NonNull Builder setIconUri(@NonNull Uri iconUri) {
            mIconUri = Preconditions.checkNotNull(iconUri);
            return this;
        }

        /** Sets the last time the app was installed or updated on the device. */
        @CanIgnoreReturnValue
        public @NonNull Builder setUpdatedTimestampMillis(
                @CurrentTimeMillisLong long updatedTimestampMillis) {
            mUpdatedTimestampMillis = updatedTimestampMillis;
            return this;
        }

        /** Sets the class name. */
        @CanIgnoreReturnValue
        public @NonNull Builder setClassName(@NonNull String className) {
            mClassName = Preconditions.checkNotNull(className);
            return this;
        }

        /** Builds the {@link MobileApplication}. */
        public @NonNull MobileApplication build() {
            return new MobileApplication(this);
        }
    }

    /** Allows MobileApplication to store iconUri as a Uri instead of a String. */
    static class IconUriAsUri implements StringSerializer<Uri> {
        @Override
        public @NonNull String serialize(@NonNull Uri iconUri) {
            return iconUri.toString();
        }

        @Override
        public @Nullable Uri deserialize(@Nullable String value) {
            if (value == null) {
                return null;
            }
            try {
                return Uri.parse(value);
            } catch (RuntimeException e) {
                return null;
            }
        }
    }
}

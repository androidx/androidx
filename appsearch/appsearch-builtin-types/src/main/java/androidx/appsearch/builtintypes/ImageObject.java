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

package androidx.appsearch.builtintypes;

import static androidx.core.util.Preconditions.checkNotNull;

import androidx.annotation.OptIn;
import androidx.appsearch.annotation.Document;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.builtintypes.properties.Keyword;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Represents an image file.
 *
 * <p>See <a href="http://schema.org/ImageObject">http://schema.org/ImageObject</a> for more
 * context.
 */
@Document(name = "builtin:ImageObject")
public class ImageObject extends Thing {

    @Document.DocumentProperty(name = "keywords", indexNestedProperties = true)
    private final @NonNull List<Keyword> mKeywords;

    @Document.StringProperty
    private final @Nullable String mSha256;

    @Document.StringProperty
    private final @Nullable String mThumbnailSha256;

    @Document.BytesProperty
    private final byte @Nullable [] mBytes;

    /**
     * Constructor for {@link ImageObject}.
     *
     * @param builder The builder to construct the {@link ImageObject} from.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    ImageObject(@NonNull Builder builder) {
        super(builder.mThingBuilder);
        mKeywords = new ArrayList<>(builder.mKeywords);
        mSha256 = builder.mSha256;
        mThumbnailSha256 = builder.mThumbnailSha256;
        mBytes = builder.mBytes;
    }

    /**
     * Copy constructor for {@link ImageObject}.
     *
     * @param imageObject The existing {@link ImageObject} to copy values from.
     */
    @ExperimentalAppSearchApi
    public ImageObject(@NonNull ImageObject imageObject) {
        super(checkNotNull(imageObject));
        mKeywords = imageObject.mKeywords;
        mSha256 = imageObject.mSha256;
        mThumbnailSha256 = imageObject.mThumbnailSha256;
        mBytes = imageObject.mBytes;
    }

    /**
     * Keywords or tags used to describe some item.
     *
     * <p>See <a href="http://schema.org/keywords">http://schema.org/keywords</a> for more context.
     */
    public @NonNull List<Keyword> getKeywords() {
        return mKeywords;
    }

    /**
     * The SHA-2 SHA256 hash of the content of the item.
     * For example, a zero-length input has value
     * 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855'.
     *
     * <p>See <a href="http://schema.org/sha256">http://schema.org/sha256</a> for more context.
     */
    public @Nullable String getSha256() {
        return mSha256;
    }

    /**
     * Returns the {@code sha256} for the thumbnail of this image or video.
     */
    public @Nullable String getThumbnailSha256() {
        return mThumbnailSha256;
    }

    /**
     * Returns the byte representation of this image or video.
     * Can be a compressed bitmap (e.g. JPEG or PNG).
     */
    public byte @Nullable [] getBytes() {
        return mBytes;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ImageObject)) return false;
        ImageObject that = (ImageObject) o;
        return mKeywords.equals(that.mKeywords) && Objects.equals(mSha256, that.mSha256)
                && Objects.equals(mThumbnailSha256, that.mThumbnailSha256)
                && Arrays.equals(mBytes, that.mBytes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mKeywords, mSha256, mThumbnailSha256, Arrays.hashCode(mBytes));
    }

    /**
     * Builder for {@link ImageObject}.
     */
    @Document.BuilderProducer
    public static final class Builder {
        private final Thing.Builder mThingBuilder;
        private final @NonNull List<Keyword> mKeywords;
        private @Nullable String mSha256;
        private @Nullable String mThumbnailSha256;
        private byte @Nullable [] mBytes;

        /**
         * Constructor for an empty {@link Builder}.
         *
         * @param namespace Namespace for the Document. See
         *                  {@link Document.Namespace}.
         * @param id        Unique identifier for the Document. See {@link Document.Id}.
         */
        public Builder(@NonNull String namespace, @NonNull String id) {
            mThingBuilder = new Thing.Builder(namespace, id);
            mKeywords = new ArrayList<>();
            mSha256 = null;
            mThumbnailSha256 = null;
            mBytes = null;
        }

        /**
         * Copy constructor.
         *
         * @param copyFrom The existing {@link ImageObject} to copy values from.
         */
        public Builder(@NonNull ImageObject copyFrom) {
            mThingBuilder = new Thing.Builder(checkNotNull(copyFrom));
            mKeywords = new ArrayList<>(copyFrom.getKeywords());
            mSha256 = copyFrom.getSha256();
            mThumbnailSha256 = copyFrom.getThumbnailSha256();
            mBytes = copyFrom.getBytes();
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
         * the {@link android.content.Intent#setData(android.net.Uri)} to view the item inside your
         * application.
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

        /** Builds the {@link ImageObject}. */
        public @NonNull ImageObject build() {
            return new ImageObject(this);
        }

        /**
         * Appends the {@link Keyword} as a Text i.e. {@link String}.
         */
        // Atypical overloads in the Builder to model union types.
        @SuppressWarnings("MissingGetterMatchingBuilder")
        public @NonNull Builder addKeyword(@NonNull String text) {
            mKeywords.add(new Keyword(checkNotNull(text)));
            return this;
        }

        /**
         * Appends the {@link Keyword}.
         */
        public @NonNull Builder addKeyword(@NonNull Keyword keyword) {
            mKeywords.add(checkNotNull(keyword));
            return this;
        }

        /**
         * Appends all the {@code values}.
         */
        public @NonNull Builder addKeywords(@NonNull Iterable<Keyword> values) {
            for (Keyword value : checkNotNull(values)) {
                mKeywords.add(checkNotNull(value));
            }
            return this;
        }

        /**
         * Sets the {@code sha256}.
         */
        public @NonNull Builder setSha256(@Nullable String text) {
            mSha256 = text;
            return this;
        }

        /**
         * Sets the {@code sha256} of the thumbnail of this image of video.
         */
        public @NonNull Builder setThumbnailSha256(@Nullable String text) {
            mThumbnailSha256 = text;
            return this;
        }

        /**
         * Sets the byte representation of this image or video.
         */
        public @NonNull Builder setBytes(byte @Nullable [] bytes) {
            mBytes = bytes;
            return this;
        }
    }
}

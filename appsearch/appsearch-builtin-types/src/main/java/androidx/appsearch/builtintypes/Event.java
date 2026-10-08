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

package androidx.appsearch.builtintypes;

import android.os.Build;

import androidx.annotation.OptIn;
import androidx.annotation.RequiresApi;
import androidx.appsearch.annotation.Document;
import androidx.appsearch.app.ExperimentalAppSearchApi;
import androidx.appsearch.serializers.DurationAsLongSerializer;
import androidx.appsearch.serializers.InstantAsLongSerializer;
import androidx.core.util.Preconditions;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * AppSearch document representing an {@link Event} entity.
 */
@RequiresApi(api = Build.VERSION_CODES.O)
@Document(name = "builtin:Event")
public class Event extends Thing {

    @Document.LongProperty(serializer = InstantAsLongSerializer.class)
    private @NonNull Instant mStartDate;

    @Document.LongProperty(serializer = InstantAsLongSerializer.class)
    private @Nullable Instant mEndDate;

    @Document.LongProperty(serializer = DurationAsLongSerializer.class)
    private @Nullable Duration mDuration;

    @Document.StringProperty
    private @Nullable String mLocation;

    @Document.DocumentProperty
    private @Nullable ImageObject mLogo;

    /**
     * Constructor for {@link Event}.
     *
     * @param builder The builder to construct the {@link Event} from.
     */
    @OptIn(markerClass = ExperimentalAppSearchApi.class)
    Event(@NonNull Builder builder) {
        super(builder.mThingBuilder);
        mStartDate = builder.mStartDate;
        mEndDate = builder.mEndDate;
        mDuration = builder.mDuration;
        mLocation = builder.mLocation;
        mLogo = builder.mLogo;
    }

    /**
     * Copy constructor for {@link Event}.
     *
     * @param event The existing {@link Event} to copy values from.
     */
    @ExperimentalAppSearchApi
    public Event(@NonNull Event event) {
        super(Preconditions.checkNotNull(event));
        mStartDate = event.mStartDate;
        mEndDate = event.mEndDate;
        mDuration = event.mDuration;
        mLocation = event.mLocation;
        mLogo = event.mLogo;
    }

    /**
     * Returns the start date of the event as a {@link Instant}.
     */
    @NonNull
    public Instant getStartDate() {
        return mStartDate;
    }

    /**
     * Returns the end date of the event as a {@link Instant}, if set.
     */
    @Nullable
    public Instant getEndDate() {
        return mEndDate;
    }

    /**
     * Returns the duration of the event as a {@link Duration}, if set.
     */
    @Nullable
    public Duration getDuration() {
        return mDuration;
    }

    /**
     * Returns the location of the event, if set.
     *
     * The location can be a venue name, a street address, or a string
     * representation of a latitude/longitude pair.
     *
     * For example, "Some Place" or "123 Main Street, Anytown, CA" or
     * "37.7749,-122.4194".
     */
    @Nullable
    public String getLocation() {
        return mLocation;
    }

    /**
     * Returns the logo of the event, if set.
     */
    public @Nullable ImageObject getLogo() {
        return mLogo;
    }

    /**
     * Builder for {@link Event}.
     */
    @Document.BuilderProducer
    public static final class Builder {
        private final Thing.Builder mThingBuilder;
        private Instant mStartDate;
        private Instant mEndDate;
        private Duration mDuration;
        private String mLocation;
        private ImageObject mLogo;

        /**
         * Constructor for {@link Event.Builder}.
         *
         * @param namespace Namespace for the Document. See
         * {@link Document.Namespace}.
         * @param id The unique identifier for the Document.
         * @param startDate The start date of the event.
         */
        public Builder(@NonNull String namespace, @NonNull String id,
                @NonNull Instant startDate) {
            mThingBuilder = new Thing.Builder(namespace, id);
            this.mStartDate = Preconditions.checkNotNull(startDate);
        }

        /**
         * Constructor for {@link Event.Builder} with all the existing values.
         *
         * @param event The existing {@link Event} to copy values from.
         */
        public Builder(@NonNull Event event) {
            mThingBuilder = new Thing.Builder(event);
            mStartDate = event.getStartDate();
            mEndDate = event.getEndDate();
            mDuration = event.getDuration();
            mLocation = event.getLocation();
            mLogo = event.getLogo();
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

        /**
         * Sets the end date of the event as a {@link Instant}.
         *
         * @param endDate The end date of the event.
         */
        public @NonNull Builder setEndDate(@Nullable Instant endDate) {
            mEndDate = endDate;
            return this;
        }

        /**
         * Sets the duration of the event as a {@link Duration}.
         *
         * @param duration The duration of the event.
         */
        public @NonNull Builder setDuration(@Nullable Duration duration) {
            mDuration = duration;
            return this;
        }

        /**
         * Sets the location of the event.
         *
         * A freeform string describing the Event location. This could be a
         * venue name, a string representation of a street address,
         * or a string representation of a latitude/longitude pair.
         *
         * For example, "Some Place" or "123 Main Street, Anytown, CA" or
         * "37.7749,-122.4194".
         */
        public @NonNull Builder setLocation(@Nullable String location) {
            mLocation = location;
            return this;
        }

        /**
         * Sets the logo of the event.
         */
        public @NonNull Builder setLogo(@Nullable ImageObject logo) {
            mLogo = logo;
            return this;
        }

        /** Builds the {@link Event}. */
        public @NonNull Event build() {
            return new Event(this);
        }
    }
}
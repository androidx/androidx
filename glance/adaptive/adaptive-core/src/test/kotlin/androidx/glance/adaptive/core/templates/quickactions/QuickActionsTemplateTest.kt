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

package androidx.glance.adaptive.core.templates.quickactions

import android.net.Uri
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.ActionTile
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.AdaptiveTile
import androidx.glance.adaptive.core.templates.AppHeader
import androidx.glance.adaptive.core.templates.AppHeaderButton
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.SearchBar
import androidx.glance.adaptive.core.templates.track.TrackTemplate
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [Config.TARGET_SDK])
@RunWith(RobolectricTestRunner::class)
class QuickActionsTemplateTest {

    @Test
    fun constructor_actionsOnly_hasNoHeader() {
        val template = QuickActionsTemplate(actions = listOf(RUN))

        assertThat(template.actions).containsExactly(RUN)
        assertThat(template.leading).isNull()
        assertThat(template.primary).isNull()
        assertThat(template.secondary).isNull()
        assertThat(template.trailing).isNull()
        assertThat(template.hasHeader).isFalse()
    }

    @Test
    fun quickActionsTemplate_isGlanceAdaptiveTemplate() {
        val template = QuickActionsTemplate(actions = listOf(RUN))

        assertThat(template).isInstanceOf(GlanceAdaptiveTemplate::class.java)
        assertThat(template.templateId).isEqualTo(QuickActionsTemplate.TEMPLATE_ID)
        assertThat(QuickActionsTemplate.TEMPLATE_ID).isEqualTo(2)
        assertThat(QuickActionsTemplate.TEMPLATE_ID).isNotEqualTo(TrackTemplate.TEMPLATE_ID)
    }

    @Test
    fun constructor_fullHeader_hasHeader() {
        val template = fullTemplate()

        assertThat(template.leading).isEqualTo(Icon(GLYPH))
        assertThat(template.primary).isEqualTo(TemplateText("Start a workout"))
        assertThat(template.secondary).isEqualTo(TemplateText("Last: Run, 5.2 km"))
        assertThat(template.trailing).isEqualTo(IconButton(GLYPH, "Log activity", LOG))
        assertThat(template.hasHeader).isTrue()
    }

    @Test
    fun constructor_actionCountWithinBounds_succeeds() {
        assertThat(QuickActionsTemplate(actions = actions(1)).actions).hasSize(1)
        assertThat(
                QuickActionsTemplate(actions = actions(QuickActionsTemplate.MAX_ACTIONS)).actions
            )
            .hasSize(QuickActionsTemplate.MAX_ACTIONS)
    }

    @Test
    fun constructor_noActions_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                QuickActionsTemplate(actions = emptyList())
            }

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("QuickActionsTemplate needs 1 to 8 actions (call actions { action(...) }).")
    }

    @Test
    fun constructor_tooManyActions_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            QuickActionsTemplate(actions = actions(QuickActionsTemplate.MAX_ACTIONS + 1))
        }
    }

    @Test
    fun constructor_headerIsAllOrNothing() {
        val withoutIcon =
            assertThrows(IllegalArgumentException::class.java) {
                QuickActionsTemplate(primary = TemplateText("Workouts"), actions = listOf(RUN))
            }
        assertThat(withoutIcon)
            .hasMessageThat()
            .isEqualTo(
                "QuickActionsTemplate needs a header icon with its header (call leading { icon(...) })."
            )

        val withoutTitle =
            assertThrows(IllegalArgumentException::class.java) {
                QuickActionsTemplate(leading = Icon(GLYPH), actions = listOf(RUN))
            }
        assertThat(withoutTitle)
            .hasMessageThat()
            .isEqualTo(
                "QuickActionsTemplate needs a header title with its header (call primary { text(...) })."
            )

        // A subtitle or a trailing button alone is a header too, so it needs both.
        val partialHeaders =
            listOf(
                { QuickActionsTemplate(secondary = TemplateText("Fitbit"), actions = listOf(RUN)) },
                {
                    QuickActionsTemplate(
                        trailing = IconButton(GLYPH, "Log activity"),
                        actions = listOf(RUN),
                    )
                },
            )
        for (build in partialHeaders) {
            val error =
                assertThrows(IllegalArgumentException::class.java) {
                    val _ = build()
                }
            assertThat(error).hasMessageThat().contains("a header icon")
            assertThat(error).hasMessageThat().contains("a header title")
        }
    }

    @Test
    fun constructor_reportsEveryUnmetRequirement() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                QuickActionsTemplate(actions = emptyList(), secondary = TemplateText("Fitbit"))
            }

        assertThat(error)
            .hasMessageThat()
            .isEqualTo(
                "QuickActionsTemplate needs 1 to 8 actions (call actions { action(...) }); " +
                    "a header icon with its header (call leading { icon(...) }); " +
                    "a header title with its header (call primary { text(...) })."
            )
    }

    @Test
    fun constructor_copiesActions() {
        val actions = mutableListOf(RUN)
        val template = QuickActionsTemplate(actions = actions)

        actions += WALK

        assertThat(template.actions).containsExactly(RUN)
    }

    @Test
    fun equals_sameValues_areEqual() {
        assertThat(fullTemplate()).isEqualTo(fullTemplate())
        assertThat(fullTemplate().hashCode()).isEqualTo(fullTemplate().hashCode())
    }

    @Test
    fun equals_differingValues_areNotEqual() {
        val template = fullTemplate()

        assertThat(template).isNotEqualTo(fullTemplate(leading = Icon(OTHER_GLYPH)))
        assertThat(template).isNotEqualTo(fullTemplate(primary = TemplateText("Workouts")))
        assertThat(template).isNotEqualTo(fullTemplate(secondary = null))
        assertThat(template).isNotEqualTo(fullTemplate(trailing = null))
        assertThat(template).isNotEqualTo(fullTemplate(actions = listOf(RUN)))
        assertThat(template).isNotEqualTo(QuickActionsTemplate(actions = listOf(RUN, WALK)))
    }

    @Test
    fun toString_containsAllFields() {
        val text = fullTemplate().toString()

        assertThat(text).contains("Start a workout")
        assertThat(text).contains("Last: Run, 5.2 km")
        assertThat(text).contains("Log activity")
        assertThat(text).contains("Run")
        assertThat(text).contains("Walk")
    }

    @Test
    fun constructor_tilesOnly_defaultsOptionalBlockSlots() {
        val template = QuickActionsTemplate(tiles = listOf(GARAGE))

        assertThat(template.tiles).containsExactly(GARAGE)
        assertThat(template.header).isNull()
        assertThat(template.search).isNull()
        assertThat(template.hasHeroTile).isFalse()
        assertThat(template.actions).isEmpty()
        assertThat(template.hasHeader).isFalse()
    }

    @Test
    fun constructor_fullBlockSlots_populatesAllFields() {
        val template = fullBlockTemplate()

        assertThat(template.header).isEqualTo(HEADER)
        assertThat(template.search).isEqualTo(SEARCH)
        assertThat(template.hasHeroTile).isTrue()
        assertThat(template.tiles).containsExactly(GARAGE, LIGHTS).inOrder()
        assertThat(template.actions).isEmpty()
        assertThat(template.hasHeader).isFalse()
    }

    @Test
    fun constructor_tileCountWithinBounds_succeeds() {
        assertThat(QuickActionsTemplate(tiles = tiles(1)).tiles).hasSize(1)
        assertThat(QuickActionsTemplate(tiles = tiles(QuickActionsTemplate.MAX_TILES)).tiles)
            .hasSize(QuickActionsTemplate.MAX_TILES)
    }

    @Test
    fun constructor_blockSlotsWithoutTiles_throws() {
        val cases =
            listOf<() -> Unit>(
                { QuickActionsTemplate(header = AppHeader.Default) },
                { QuickActionsTemplate(search = SEARCH) },
                { QuickActionsTemplate(hasHeroTile = true) },
            )
        for (build in cases) {
            val error = assertThrows(IllegalArgumentException::class.java) { build() }
            assertThat(error)
                .hasMessageThat()
                .isEqualTo("QuickActionsTemplate needs 1 to 8 tiles (call tiles { add(...) }).")
        }
    }

    @Test
    fun constructor_tooManyTiles_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                QuickActionsTemplate(tiles = tiles(QuickActionsTemplate.MAX_TILES + 1))
            }

        assertThat(error)
            .hasMessageThat()
            .isEqualTo("QuickActionsTemplate needs 1 to 8 tiles (call tiles { add(...) }).")
    }

    @Test
    fun constructor_combiningBlockAndLegacySlots_throws() {
        val cases =
            listOf<() -> Unit>(
                { QuickActionsTemplate(actions = listOf(RUN), tiles = listOf(GARAGE)) },
                { QuickActionsTemplate(actions = listOf(RUN), header = HEADER) },
                { QuickActionsTemplate(actions = listOf(RUN), search = SEARCH) },
                { QuickActionsTemplate(actions = listOf(RUN), hasHeroTile = true) },
                {
                    QuickActionsTemplate(
                        leading = Icon(GLYPH),
                        primary = TemplateText("Home"),
                        tiles = listOf(GARAGE),
                    )
                },
            )
        for (build in cases) {
            val error = assertThrows(IllegalArgumentException::class.java) { build() }
            assertThat(error)
                .hasMessageThat()
                .isEqualTo(
                    "QuickActionsTemplate needs either tiles/header/search/heroTile or " +
                        "actions/leading/primary/secondary/trailing, not both."
                )
        }
    }

    @Test
    fun constructor_copiesTiles() {
        val tiles = mutableListOf<AdaptiveTile>(GARAGE)
        val template = QuickActionsTemplate(tiles = tiles)

        tiles += LIGHTS

        assertThat(template.tiles).containsExactly(GARAGE)
    }

    @Test
    fun equalsHashCodeAndToString_compareBlockSlots() {
        val template = fullBlockTemplate()

        assertThat(template).isEqualTo(fullBlockTemplate())
        assertThat(template.hashCode()).isEqualTo(fullBlockTemplate().hashCode())
        assertThat(template).isNotEqualTo(fullBlockTemplate(header = null))
        assertThat(template).isNotEqualTo(fullBlockTemplate(search = null))
        assertThat(template).isNotEqualTo(fullBlockTemplate(hasHeroTile = false))
        assertThat(template).isNotEqualTo(fullBlockTemplate(tiles = listOf(GARAGE)))
        assertThat(template.toString()).contains("header=$HEADER")
        assertThat(template.toString()).contains("search=$SEARCH")
        assertThat(template.toString()).contains("hasHeroTile=true")
        assertThat(template.toString()).contains("Garage Door")
        assertThat(template.toString()).contains("Lights")
    }

    private fun actions(count: Int): List<IconTile> = List(count) { IconTile(GLYPH, "Action $it") }

    private fun tiles(count: Int): List<AdaptiveTile> =
        List(count) { ActionTile(AdaptiveIcon.fromResource(GLYPH), AdaptiveText("Tile $it")) }

    private fun fullBlockTemplate(
        header: AppHeader? = HEADER,
        search: SearchBar? = SEARCH,
        hasHeroTile: Boolean = true,
        tiles: List<AdaptiveTile> = listOf(GARAGE, LIGHTS),
    ) =
        QuickActionsTemplate(
            header = header,
            search = search,
            hasHeroTile = hasHeroTile,
            tiles = tiles,
        )

    private fun fullTemplate(
        leading: Icon? = Icon(GLYPH),
        primary: TemplateText? = TemplateText("Start a workout"),
        secondary: TemplateText? = TemplateText("Last: Run, 5.2 km"),
        trailing: IconButton? = IconButton(GLYPH, "Log activity", LOG),
        actions: List<IconTile> = listOf(RUN, WALK),
    ) =
        QuickActionsTemplate(
            actions = actions,
            leading = leading,
            primary = primary,
            secondary = secondary,
            trailing = trailing,
        )

    private companion object {
        const val GLYPH = 1
        const val OTHER_GLYPH = 2
        val LOG = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://log"))
        val RUN_ACTION = GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://run"))
        val RUN = IconTile(GLYPH, "Run", RUN_ACTION)
        val WALK =
            IconTile(
                GLYPH,
                "Walk",
                GlanceAdaptiveAction.DeeplinkAction(Uri.parse("app://walk")),
                subtitle = TemplateText("Yesterday"),
            )
        val HEADER =
            AppHeader(
                title = AdaptiveText("Home"),
                actions =
                    listOf(
                        AppHeaderButton(
                            AdaptiveIcon.fromResource(GLYPH),
                            AdaptiveText("Refresh"),
                            LOG,
                        )
                    ),
            )
        val SEARCH = SearchBar(AdaptiveText("Search devices"), LOG)
        val GARAGE =
            ActionTile(
                icon = AdaptiveIcon.fromResource(GLYPH),
                label = AdaptiveText("Garage Door"),
                caption = AdaptiveText("Open"),
                isActive = true,
                action = RUN_ACTION,
            )
        val LIGHTS =
            ActionTile(
                icon = AdaptiveIcon.fromResource(OTHER_GLYPH),
                label = AdaptiveText("Lights"),
                caption = AdaptiveText("Off"),
            )
    }
}

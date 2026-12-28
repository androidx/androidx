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

import android.app.Activity
import androidx.glance.adaptive.core.action.GlanceAdaptiveAction
import androidx.glance.adaptive.core.action.GlanceAdaptiveActionCallback
import androidx.glance.adaptive.core.slots.Icon
import androidx.glance.adaptive.core.slots.IconButton
import androidx.glance.adaptive.core.slots.IconTile
import androidx.glance.adaptive.core.slots.TemplateText
import androidx.glance.adaptive.core.templates.ActionTile
import androidx.glance.adaptive.core.templates.AdaptiveIcon
import androidx.glance.adaptive.core.templates.AdaptiveText
import androidx.glance.adaptive.core.templates.AppHeader
import androidx.glance.adaptive.core.templates.AppHeaderButton
import androidx.glance.adaptive.core.templates.GlanceAdaptiveTemplate
import androidx.glance.adaptive.core.templates.SearchBar
import androidx.glance.adaptive.core.templates.TemplateIcon
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test

class QuickActionsTemplateScopeTest {

    @Test
    fun quickActionsTemplate_fullDsl_populatesAllSlotsAndComponents() {
        val template = quickActionsTemplate {
            leading { icon(APP_ICON) }
            primary { text("Start a workout") }
            secondary { text("Fitbit") }
            trailing { iconButton(ADD_ICON, "Log activity") { onClick(LOG) } }
            actions {
                action(RUN_ICON, "Run") { onClick(RUN) }
                action(RUN_ICON, "Mom") {
                    sensitive("Contact")
                    onClick(RUN)
                }
                action(RUN_ICON, "Lights")
            }
        }

        assertThat(template).isInstanceOf(GlanceAdaptiveTemplate::class.java)
        assertThat(template.templateId).isEqualTo(QuickActionsTemplate.TEMPLATE_ID)
        assertThat(QuickActionsTemplate.TEMPLATE_ID).isEqualTo(2)

        assertThat(template.hasHeader).isTrue()
        assertThat(template.leading).isEqualTo(Icon(icon = 100))
        assertThat(template.primary).isEqualTo(TemplateText("Start a workout"))
        assertThat(template.secondary).isEqualTo(TemplateText("Fitbit"))
        assertThat(template.trailing)
            .isEqualTo(IconButton(icon = 101, contentDescription = "Log activity", action = LOG))
        assertThat(template.actions)
            .containsExactly(
                IconTile(icon = 102, label = "Run", action = RUN),
                IconTile(icon = 102, label = "Mom", action = RUN, sensitiveReplacement = "Contact"),
                IconTile(icon = 102, label = "Lights"),
            )
            .inOrder()
    }

    @Test
    fun quickActionsTemplate_actionsOnly_hasNoHeader() {
        val template = quickActionsTemplate { actions { action(RUN_ICON, "Run") { onClick(RUN) } } }

        assertThat(template.hasHeader).isFalse()
        assertThat(template.leading).isNull()
        assertThat(template.primary).isNull()
        assertThat(template.secondary).isNull()
        assertThat(template.trailing).isNull()
        assertThat(template.actions).hasSize(1)
    }

    @Test
    fun quickActionsTemplate_withoutActions_reportsTheMissingActions() {
        val error = assertFailsWith<IllegalArgumentException> { quickActionsTemplate {} }

        assertThat(error.message).contains("QuickActionsTemplate needs")
        assertThat(error.message).contains("1 to 8 actions")
        assertThat(error.message).doesNotContain("header")
    }

    @Test
    fun quickActionsTemplate_moreThanEightActions_throwsIllegalArgumentException() {
        val error =
            assertFailsWith<IllegalArgumentException> {
                quickActionsTemplate { actions { repeat(9) { action(RUN_ICON, "Workout $it") } } }
            }

        assertThat(error.message).contains("1 to 8 actions")
    }

    @Test
    fun quickActionsTemplate_eightActions_succeeds() {
        val template = quickActionsTemplate {
            actions { repeat(QuickActionsTemplate.MAX_ACTIONS) { action(RUN_ICON, "Workout $it") } }
        }

        assertThat(template.actions).hasSize(8)
    }

    @Test
    fun header_isAllOrNothing() {
        // Any header slot needs both the icon and the title.
        val subtitleOnly =
            assertFailsWith<IllegalArgumentException> {
                quickActionsTemplate {
                    secondary { text("Fitbit") }
                    actions { action(RUN_ICON, "Run") }
                }
            }
        assertThat(subtitleOnly.message).contains("a header icon")
        assertThat(subtitleOnly.message).contains("a header title")

        val trailingOnly =
            assertFailsWith<IllegalArgumentException> {
                quickActionsTemplate {
                    trailing { iconButton(ADD_ICON, "Log activity") }
                    actions { action(RUN_ICON, "Run") }
                }
            }
        assertThat(trailingOnly.message).contains("a header icon")

        val titleOnly =
            assertFailsWith<IllegalArgumentException> {
                quickActionsTemplate {
                    primary { text("Quick notes") }
                    actions { action(RUN_ICON, "New note") }
                }
            }
        assertThat(titleOnly.message).contains("a header icon")
        assertThat(titleOnly.message).doesNotContain("a header title")

        val iconOnly =
            assertFailsWith<IllegalArgumentException> {
                quickActionsTemplate {
                    leading { icon(APP_ICON) }
                    actions { action(RUN_ICON, "New note") }
                }
            }
        assertThat(iconOnly.message).contains("a header title")
        assertThat(iconOnly.message).doesNotContain("a header icon")

        val minimal = quickActionsTemplate {
            leading { icon(APP_ICON) }
            primary { text("Quick notes") }
            actions { action(RUN_ICON, "New note") }
        }
        assertThat(minimal.hasHeader).isTrue()
        assertThat(minimal.secondary).isNull()
        assertThat(minimal.trailing).isNull()
    }

    @Test
    fun action_subtitle_isCarriedWithItsOwnSensitiveReplacement() {
        val template = quickActionsTemplate {
            actions {
                action(RUN_ICON, "Garage Door") {
                    subtitle("Open")
                    onClick(RUN)
                }
                action(RUN_ICON, "Mom") {
                    sensitive("Contact")
                    subtitle("Calling") { sensitive("Call") }
                }
                action(RUN_ICON, "Lights")
            }
        }

        assertThat(template.actions.map { it.subtitle })
            .containsExactly(
                TemplateText("Open"),
                TemplateText("Calling", sensitiveReplacement = "Call"),
                null,
            )
            .inOrder()
        assertThat(template.actions[0].action).isEqualTo(RUN)
        assertThat(template.actions[1].sensitiveReplacement).isEqualTo("Contact")
    }

    @Test
    fun action_subtitle_rejectsBlankOrDuplicate() {
        assertFailsWith<IllegalArgumentException> {
            quickActionsTemplate { actions { action(RUN_ICON, "Garage Door") { subtitle(" ") } } }
        }
        assertFailsWith<IllegalStateException> {
            quickActionsTemplate {
                actions {
                    action(RUN_ICON, "Garage Door") {
                        subtitle("Open")
                        subtitle("Closed")
                    }
                }
            }
        }
    }

    @Test
    fun labels_areRequired() {
        assertFailsWith<IllegalArgumentException> {
            quickActionsTemplate { actions { action(RUN_ICON, " ") } }
        }
        assertFailsWith<IllegalArgumentException> {
            quickActionsTemplate {
                leading { icon(APP_ICON) }
                primary { text("Start a workout") }
                trailing { iconButton(ADD_ICON, "") }
                actions { action(RUN_ICON, "Run") }
            }
        }
    }

    @Test
    fun slotBlocks_emptyBlocks_throwExpectedExceptions() {
        assertFailsWith<IllegalStateException> { quickActionsTemplate { leading {} } }
        assertFailsWith<IllegalStateException> { quickActionsTemplate { primary {} } }
        assertFailsWith<IllegalStateException> { quickActionsTemplate { secondary {} } }
        assertFailsWith<IllegalStateException> { quickActionsTemplate { trailing {} } }
        assertFailsWith<IllegalArgumentException> { quickActionsTemplate { actions {} } }
    }

    @Test
    fun slotBlocks_duplicateSlotOrComponentCalls_throwIllegalStateException() {
        assertFailsWith<IllegalStateException> {
            quickActionsTemplate {
                actions { action(RUN_ICON, "Run") }
                actions { action(RUN_ICON, "Walk") }
            }
        }
        assertFailsWith<IllegalStateException> {
            quickActionsTemplate {
                leading {
                    icon(APP_ICON)
                    icon(APP_ICON)
                }
            }
        }
        assertFailsWith<IllegalStateException> {
            quickActionsTemplate {
                trailing {
                    iconButton(ADD_ICON, "Log activity")
                    iconButton(ADD_ICON, "Log activity")
                }
            }
        }
        assertFailsWith<IllegalStateException> {
            quickActionsTemplate {
                actions {
                    action(RUN_ICON, "Run") {
                        onClick(RUN)
                        onClick(LOG)
                    }
                }
            }
        }
    }

    @Test
    fun equalsAndHashCode_compareAllSlots() {
        fun sample(title: String) = quickActionsTemplate {
            leading { icon(APP_ICON) }
            primary { text(title) }
            actions { action(RUN_ICON, "Run") { onClick(RUN) } }
        }

        assertThat(sample("Start a workout")).isEqualTo(sample("Start a workout"))
        assertThat(sample("Start a workout").hashCode())
            .isEqualTo(sample("Start a workout").hashCode())
        assertThat(sample("Start a workout")).isNotEqualTo(sample("Workouts"))
        assertThat(sample("Start a workout").toString()).contains("Start a workout")
    }

    @Test
    fun quickActionsTemplate_blockDsl_populatesAllSlotsAndBlocks() {
        val template = quickActionsTemplate {
            header(HEADER)
            search(SEARCH)
            heroTile()
            tiles {
                add(GARAGE)
                add(LIGHTS)
            }
        }

        assertThat(template).isInstanceOf(GlanceAdaptiveTemplate::class.java)
        assertThat(template.templateId).isEqualTo(QuickActionsTemplate.TEMPLATE_ID)
        assertThat(template.header).isEqualTo(HEADER)
        assertThat(template.search).isEqualTo(SEARCH)
        assertThat(template.hasHeroTile).isTrue()
        assertThat(template.tiles).containsExactly(GARAGE, LIGHTS).inOrder()
        assertThat(template.actions).isEmpty()
        assertThat(template.hasHeader).isFalse()
    }

    @Test
    fun quickActionsTemplate_tilesOnly_defaultsOptionalBlockSlots() {
        val template = quickActionsTemplate { tiles { add(GARAGE) } }

        assertThat(template.header).isNull()
        assertThat(template.search).isNull()
        assertThat(template.hasHeroTile).isFalse()
        assertThat(template.tiles).containsExactly(GARAGE)
        assertThat(template.actions).isEmpty()
    }

    @Test
    fun quickActionsTemplate_eightTiles_succeedsAndNineTiles_throws() {
        val maxTemplate = quickActionsTemplate {
            tiles {
                repeat(QuickActionsTemplate.MAX_TILES) {
                    add(ActionTile(TILE_ICON, AdaptiveText("Device $it")))
                }
            }
        }
        assertThat(maxTemplate.tiles).hasSize(8)

        val error =
            assertFailsWith<IllegalArgumentException> {
                quickActionsTemplate {
                    tiles { repeat(9) { add(ActionTile(TILE_ICON, AdaptiveText("Device $it"))) } }
                }
            }
        assertThat(error.message)
            .isEqualTo("QuickActionsTemplate needs 1 to 8 tiles (call tiles { add(...) }).")
    }

    @Test
    fun quickActionsTemplate_blockSlotsWithoutTiles_throwsIllegalArgumentException() {
        val emptyTilesError =
            assertFailsWith<IllegalArgumentException> { quickActionsTemplate { tiles {} } }
        assertThat(emptyTilesError.message)
            .isEqualTo(
                "The tiles block must contain at least one tile (for example, add(ActionTile(...)))."
            )

        for (configure in
            listOf<QuickActionsTemplateScope.() -> Unit>(
                { header(AppHeader.Default) },
                { search(SEARCH) },
                { heroTile() },
            )) {
            val error =
                assertFailsWith<IllegalArgumentException> { quickActionsTemplate(configure) }
            assertThat(error.message)
                .isEqualTo("QuickActionsTemplate needs 1 to 8 tiles (call tiles { add(...) }).")
        }
    }

    @Test
    fun quickActionsTemplate_combiningBlockAndLegacySlots_throwsExpectedExceptions() {
        val actionsThenTiles =
            assertFailsWith<IllegalStateException> {
                quickActionsTemplate {
                    actions { action(RUN_ICON, "Run") }
                    tiles { add(GARAGE) }
                }
            }
        assertThat(actionsThenTiles.message).isEqualTo("Cannot configure both actions and tiles.")

        val tilesThenActions =
            assertFailsWith<IllegalStateException> {
                quickActionsTemplate {
                    tiles { add(GARAGE) }
                    actions { action(RUN_ICON, "Run") }
                }
            }
        assertThat(tilesThenActions.message).isEqualTo("Cannot configure both actions and tiles.")

        val legacyHeaderWithTiles =
            assertFailsWith<IllegalArgumentException> {
                quickActionsTemplate {
                    leading { icon(APP_ICON) }
                    primary { text("Home") }
                    tiles { add(GARAGE) }
                }
            }
        assertThat(legacyHeaderWithTiles.message).contains("not both")

        val actionsWithHeader =
            assertFailsWith<IllegalArgumentException> {
                quickActionsTemplate {
                    header(HEADER)
                    actions { action(RUN_ICON, "Run") }
                }
            }
        assertThat(actionsWithHeader.message).contains("not both")
    }

    @Test
    fun blockSlots_duplicateAndReentrantCalls_throwIllegalStateException() {
        val duplicateHeader =
            assertFailsWith<IllegalStateException> {
                quickActionsTemplate {
                    header(HEADER)
                    header(AppHeader.Default)
                    tiles { add(GARAGE) }
                }
            }
        assertThat(duplicateHeader.message).isEqualTo("The header slot was already configured.")

        val duplicateSearch =
            assertFailsWith<IllegalStateException> {
                quickActionsTemplate {
                    search(SEARCH)
                    search(SEARCH)
                    tiles { add(GARAGE) }
                }
            }
        assertThat(duplicateSearch.message).isEqualTo("The search slot was already configured.")

        val duplicateHero =
            assertFailsWith<IllegalStateException> {
                quickActionsTemplate {
                    heroTile()
                    heroTile()
                    tiles { add(GARAGE) }
                }
            }
        assertThat(duplicateHero.message).isEqualTo("The heroTile slot was already configured.")

        var secondRan = false
        val duplicateAfterEmptyTiles =
            assertFailsWith<IllegalStateException> {
                quickActionsTemplate {
                    tiles {}
                    tiles {
                        secondRan = true
                        add(GARAGE)
                    }
                }
            }
        assertThat(duplicateAfterEmptyTiles.message)
            .isEqualTo("The tiles slot was already configured.")
        assertThat(secondRan).isFalse()

        var reentrantRan = false
        val reentrantCaught = quickActionsTemplate {
            tiles {
                add(GARAGE)
                val reentrantTiles =
                    assertFailsWith<IllegalStateException> {
                        this@quickActionsTemplate.tiles {
                            reentrantRan = true
                            add(LIGHTS)
                        }
                    }
                assertThat(reentrantTiles.message)
                    .isEqualTo("The tiles slot was already configured.")
                val reentrantActions =
                    assertFailsWith<IllegalStateException> {
                        this@quickActionsTemplate.actions { action(RUN_ICON, "Run") }
                    }
                assertThat(reentrantActions.message)
                    .isEqualTo("Cannot configure both actions and tiles.")
            }
        }
        assertThat(reentrantRan).isFalse()
        assertThat(reentrantCaught.tiles).containsExactly(GARAGE)
    }

    @Test
    fun tiles_whenBlockThrows_closesScopeWithoutHalfCommitting() {
        lateinit var leaked: TilesScope
        val template = quickActionsTemplate {
            assertFailsWith<IllegalArgumentException> {
                tiles {
                    leaked = this
                    add(GARAGE)
                    throw IllegalArgumentException("boom")
                }
            }
            val leakedError = assertFailsWith<IllegalStateException> { leaked.add(LIGHTS) }
            assertThat(leakedError.message).contains("after")
            tiles { add(LIGHTS) }
        }

        assertThat(template.tiles).containsExactly(LIGHTS)
    }

    @Test
    fun leakedScopes_throwIllegalStateExceptionAfterBlockCompletes() {
        lateinit var leakedTemplateScope: QuickActionsTemplateScope
        lateinit var leakedTilesScope: TilesScope

        val template = quickActionsTemplate {
            leakedTemplateScope = this
            tiles {
                leakedTilesScope = this
                add(GARAGE)
            }
            assertThat(
                    assertFailsWith<IllegalStateException> { leakedTilesScope.add(LIGHTS) }.message
                )
                .contains("after")
        }

        assertThat(template.tiles).containsExactly(GARAGE)
        assertThat(
                assertFailsWith<IllegalStateException> { leakedTemplateScope.header(HEADER) }
                    .message
            )
            .contains("after")
        assertThat(
                assertFailsWith<IllegalStateException> { leakedTemplateScope.search(SEARCH) }
                    .message
            )
            .contains("after")
        assertThat(
                assertFailsWith<IllegalStateException> { leakedTemplateScope.heroTile() }.message
            )
            .contains("after")
        assertThat(assertFailsWith<IllegalStateException> { leakedTemplateScope.tiles {} }.message)
            .contains("after")
        assertThat(
                assertFailsWith<IllegalStateException> {
                        leakedTemplateScope.actions { action(RUN_ICON, "Run") }
                    }
                    .message
            )
            .contains("after")

        lateinit var leakedOnFailure: QuickActionsTemplateScope
        assertFailsWith<IllegalArgumentException> {
            quickActionsTemplate { leakedOnFailure = this }
        }
        assertThat(
                assertFailsWith<IllegalStateException> { leakedOnFailure.header(HEADER) }.message
            )
            .contains("after")
    }

    private companion object {
        val APP_ICON = TemplateIcon.fromResource(100)
        val ADD_ICON = TemplateIcon.fromResource(101)
        val RUN_ICON = TemplateIcon.fromResource(102)
        val TILE_ICON = AdaptiveIcon.fromResource(103)
        val RUN = GlanceAdaptiveAction.LaunchAction<Activity>()
        val LOG = GlanceAdaptiveAction.CallbackAction<GlanceAdaptiveActionCallback>()
        val HEADER =
            AppHeader(
                title = AdaptiveText("Home", redactedText = "App"),
                actions = listOf(AppHeaderButton(TILE_ICON, AdaptiveText("Refresh"), LOG)),
            )
        val SEARCH = SearchBar(AdaptiveText("Search devices"), RUN)
        val GARAGE =
            ActionTile(
                icon = TILE_ICON,
                label = AdaptiveText("Garage Door", redactedText = "Device"),
                caption = AdaptiveText("Open", redactedText = "--"),
                isActive = true,
                action = RUN,
            )
        val LIGHTS = ActionTile(icon = TILE_ICON, label = AdaptiveText("Lights"))
    }
}

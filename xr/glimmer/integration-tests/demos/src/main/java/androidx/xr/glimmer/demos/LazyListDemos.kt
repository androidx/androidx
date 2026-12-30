/**
 * Copyright 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */
package androidx.xr.glimmer.demos

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.xr.glimmer.ActionCard
import androidx.xr.glimmer.Button
import androidx.xr.glimmer.GlimmerTheme
import androidx.xr.glimmer.Icon
import androidx.xr.glimmer.ImageCard
import androidx.xr.glimmer.ListItem
import androidx.xr.glimmer.Text
import androidx.xr.glimmer.list.GlimmerLazyColumn
import androidx.xr.glimmer.list.items
import androidx.xr.glimmer.samples.GlimmerLazyColumnWithTitleChipSample

internal val LazyListDemos =
    listOf(
        ComposableDemo("List with one-line items") { GlimmerLazyColumnOneLineItems() },
        ComposableDemo("List with two-line items") { GlimmerLazyColumnTwoLineItems() },
        ComposableDemo("List with a title chip") { GlimmerLazyColumnWithTitleChipSample() },
        ComposableDemo("List with items of different sizes") {
            GlimmerLazyColumnWithItemsOfDifferentSizes()
        },
        ComposableDemo("List with a controllable number of items") {
            GlimmerLazyColumnWithControllableNumberOfItems()
        },
        ComposableDemo("Reversed list") { GlimmerLazyColumnReversed() },
    )

@Composable
private fun GlimmerLazyColumnReversed() {
    GlimmerLazyColumn(reverseLayout = true) {
        items(20) { index ->
            ListItemWithLeadingIcon(icon = Icons.SendIcon, text = "Item $index")
        }
    }
}

@Composable
private fun GlimmerLazyColumnOneLineItems() {
    val quickReplies =
        listOf("Got it!", "Thanks!", "Sounds good.", "On my way.", "No problem.", "Will do.")
    GlimmerLazyColumn {
        items(quickReplies) { message ->
            ListItemWithLeadingIcon(icon = Icons.SendIcon, text = message)
        }
    }
}

@Composable
private fun GlimmerLazyColumnTwoLineItems() {
    GlimmerLazyColumn {
        items(10) { index ->
            ListItemWithLeadingIcon(
                icon = Icons.CalendarIcon,
                text = "Calendar event $index",
                label = "$index:15-$index:30 PM",
            )
        }
    }
}

@Composable
private fun GlimmerLazyColumnWithItemsOfDifferentSizes() {
    GlimmerLazyColumn(horizontalAlignment = Alignment.CenterHorizontally) {
        items(100) {
            when (it % 5) {
                0 -> ListItemWithLeadingIcon(icon = Icons.SendIcon, text = "See you soon")
                1 ->
                    ListItemWithLeadingIcon(
                        icon = Icons.CalendarIcon,
                        text = "Design Review",
                        label = "9:15-9:30 AM",
                    )
                2 -> Button(onClick = {}) { Text("Button") }
                3 -> ImageCard(title = "Card with image $it")
                4 -> ActionCard(title = "Card with button $it")
                else -> error("Index=$it")
            }
        }
    }
}

@Composable
private fun ListItemWithLeadingIcon(icon: ImageVector, text: String, label: String? = null) {
    ListItem(
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = "Localized description",
                modifier = Modifier.size(GlimmerTheme.iconSizes.medium),
            )
        },
        supportingLabel = label?.let { { Text(label) } },
    ) {
        Text(text)
    }
}

@Composable
private fun ImageCard(title: String) {
    ImageCard(
        image = {
            Image(
                painter = SampleImage,
                contentDescription = "Localized description",
                contentScale = ContentScale.FillWidth,
            )
        },
        title = { Text(title) },
    ) {
        Text("This is an image card with a title")
    }
}

@Composable
private fun ActionCard(title: String) {
    ActionCard(
        title = { Text(title) },
        action = {
            Button(
                onClick = {},
                leadingIcon = {
                    Icon(
                        imageVector = Icons.SendIcon,
                        contentDescription = "Localized description",
                        modifier = Modifier.size(GlimmerTheme.iconSizes.medium),
                    )
                },
            ) {
                Text("Send")
            }
        },
    ) {
        Text("This is a card with the title and the action button")
    }
}

@Composable
private fun GlimmerLazyColumnWithControllableNumberOfItems() {
    var itemsCount by remember { mutableIntStateOf(5) }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        ItemCounter(
            itemsCount = itemsCount,
            onClick = { newValue -> itemsCount = maxOf(0, newValue) },
        )

        GlimmerLazyColumn(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize(),
        ) {
            items(itemsCount) { index -> ListItem { Text("Item-$index") } }
        }
    }
}

@Composable
private fun ItemCounter(itemsCount: Int, onClick: (Int) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Button({ onClick(itemsCount - 50) }) { Text(text = "-50", fontSize = 16.sp) }
        Button({ onClick(itemsCount - 1) }) { Text(text = "-1", fontSize = 16.sp) }
        Text(
            text = itemsCount.toString(),
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(12.dp),
        )
        Button({ onClick(itemsCount + 1) }) { Text(text = "+1", fontSize = 16.sp) }
        Button({ onClick(itemsCount + 50) }) { Text(text = "+50", fontSize = 16.sp) }
    }
}

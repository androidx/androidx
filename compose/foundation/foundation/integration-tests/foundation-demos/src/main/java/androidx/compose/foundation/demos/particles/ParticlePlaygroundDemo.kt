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

package androidx.compose.foundation.demos.particles

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.particles.Particle
import androidx.compose.foundation.particles.ParticleEmitter
import androidx.compose.foundation.particles.ParticleSpawnScope
import androidx.compose.foundation.particles.ParticleUpdateScope
import androidx.compose.foundation.particles.ParticlesState
import androidx.compose.foundation.particles.particles
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Divider
import androidx.compose.material.OutlinedButton
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.rememberTextureAtlas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.addText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.lerp
import java.io.IOException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Interactive playground for configuring sprites, emission modes, and particle properties. */
@Composable
fun ParticlePlaygroundDemo() {
    val playgroundState = remember { PlaygroundState() }
    var editingCellIndex by remember { mutableStateOf<Int?>(null) }
    var showColorPicker by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        ParticleStage(playgroundState)

        Spacer(Modifier.height(8.dp))
        ModeControls(playgroundState)

        Spacer(Modifier.height(8.dp))
        Divider()

        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            AtlasSection(
                cells = playgroundState.cells,
                onCellClick = { editingCellIndex = it },
            )

            Divider()
            PropertiesSection(
                playgroundState = playgroundState,
                onOpenColorPicker = { showColorPicker = true },
            )
        }
    }

    editingCellIndex?.let { index ->
        EditAtlasCellDialog(
            currentCell = playgroundState.cells[index],
            onDismiss = { editingCellIndex = null },
            onConfirm = { newCell ->
                playgroundState.cells[index] = newCell
                editingCellIndex = null
            },
        )
    }

    if (showColorPicker) {
        ColorPickerDialog(
            currentColor = playgroundState.particleColor,
            onColorChange = { playgroundState.particleColor = it },
            onDismiss = { showColorPicker = false },
        )
    }
}

@Composable
private fun ParticleStage(playgroundState: PlaygroundState) {
    val nonEmptyCells = playgroundState.nonEmptyCells
    val textMeasurer = rememberTextMeasurer()
    val textureAtlas =
        rememberTextureAtlas(nonEmptyCells, textMeasurer) {
            if (nonEmptyCells.isEmpty()) {
                // rememberTextureAtlas requires at least one sprite; use a blank sprite while all
                // cells are empty.
                addSprite(size = DpSize(1.dp, 1.dp)) {}
            } else {
                nonEmptyCells.fastForEach { cell ->
                    when (cell) {
                        is AtlasCell.TextSprite ->
                            addText(textMeasurer, cell.text, size = DpSize(48.dp, 48.dp))
                        is AtlasCell.ImageSprite ->
                            addImage(cell.bitmap, size = DpSize(64.dp, 64.dp))
                    }
                }
            }
        }

    val mode = playgroundState.mode
    val spriteCount = nonEmptyCells.size
    val hasSprites = spriteCount > 0

    // Keyed on mode/spriteCount inside ParticleStage so clear() runs after Modifier.particles
    // commits emitter = null on mode switches or empty-atlas updates.
    LaunchedEffect(playgroundState, mode) {
        snapshotFlow { playgroundState.particlesState.containerSize }
            .collect {
                playgroundState.clear()
                if (mode == PlaygroundMode.Prewarmed) {
                    playgroundState.populateBox()
                }
            }
    }
    LaunchedEffect(playgroundState, spriteCount) {
        if (mode == PlaygroundMode.Prewarmed && spriteCount > 0) {
            playgroundState.populateBox()
        } else {
            playgroundState.clear()
        }
    }

    // Captured by onUpdate as plain values so per-particle updates skip snapshot state reads.
    val widthDp = playgroundState.particleWidthDp
    val heightDp = playgroundState.particleHeightDp
    val rotation = playgroundState.particleRotation
    val color = playgroundState.particleColor
    val alpha = playgroundState.particleAlpha
    val speedDpPerSecond = playgroundState.speedDpPerSecond

    Box(
        modifier =
            Modifier.fillMaxWidth()
                .height(StageHeight)
                .border(1.dp, Color.Gray)
                .clipToBounds()
                .playgroundStageInput(playgroundState, mode, hasSprites)
                .particles(
                    state = playgroundState.particlesState,
                    textureAtlas = textureAtlas,
                    emitter =
                        if (
                            mode == PlaygroundMode.Continuous &&
                                playgroundState.isContinuousRunning &&
                                hasSprites
                        ) {
                            ParticleEmitter(
                                particlesPerSecond = playgroundState.particleCount,
                                onSpawn = playgroundState.onContinuousSpawn,
                            )
                        } else {
                            null
                        },
                    onUpdate = { particle, customData ->
                        updatePlaygroundParticle(
                            particle = particle,
                            customData = customData,
                            mode = mode,
                            widthDp = widthDp,
                            heightDp = heightDp,
                            rotationDegrees = rotation,
                            color = color,
                            alpha = alpha,
                            speedDpPerSecond = speedDpPerSecond,
                        )
                    },
                )
    )
}

private fun Modifier.playgroundStageInput(
    playgroundState: PlaygroundState,
    mode: PlaygroundMode,
    hasSprites: Boolean,
): Modifier {
    if (!hasSprites) return this
    return when (mode) {
        PlaygroundMode.Burst ->
            pointerInput(playgroundState, mode) {
                detectTapGestures { tapOffset -> playgroundState.spawnBurst(tapOffset) }
            }
        PlaygroundMode.Touch ->
            pointerInput(playgroundState, mode) {
                detectDragGestures(onDragStart = { playgroundState.resetDragTrail() }) {
                    change,
                    dragAmount ->
                    val currentPosition = change.position
                    change.consume()
                    playgroundState.spawnDragTrail(
                        previousPosition = currentPosition - dragAmount,
                        currentPosition = currentPosition,
                        dragDistanceDp = dragAmount.getDistance().toDp().value,
                    )
                }
            }
        PlaygroundMode.Continuous,
        PlaygroundMode.Prewarmed -> this
    }
}

private fun ParticleUpdateScope.updatePlaygroundParticle(
    particle: Particle,
    customData: PlaygroundParticleData,
    mode: PlaygroundMode,
    widthDp: Float,
    heightDp: Float,
    rotationDegrees: Float,
    color: Color,
    alpha: Float,
    speedDpPerSecond: Float,
) {
    particle.width = widthDp.dp.toPx()
    particle.height = heightDp.dp.toPx()
    particle.rotationDegrees = rotationDegrees
    particle.color = color
    val dt = deltaTimeNanos / 1_000_000_000f
    val distance = speedDpPerSecond.dp.toPx() * dt

    if (mode == PlaygroundMode.Prewarmed) {
        particle.alpha = alpha
        particle.centerX += customData.directionX * distance
        particle.centerY += customData.directionY * distance
        if (containerSize.width > 0f && containerSize.height > 0f) {
            if (particle.centerX < 0f) particle.centerX += containerSize.width
            if (particle.centerX > containerSize.width) particle.centerX -= containerSize.width
            if (particle.centerY < 0f) particle.centerY += containerSize.height
            if (particle.centerY > containerSize.height) particle.centerY -= containerSize.height
        }
    } else {
        val remainingLifetime = customData.lifetime - dt
        if (remainingLifetime <= 0f) {
            deactivate()
        } else {
            customData.lifetime = remainingLifetime
            particle.centerX += customData.directionX * distance
            particle.centerY += customData.directionY * distance
            particle.alpha =
                (alpha * (remainingLifetime / customData.initialLifetime)).coerceIn(0f, 1f)
        }
    }
}

@Composable
private fun ModeControls(playgroundState: PlaygroundState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PlaygroundMode.entries.fastForEach { entry ->
                SelectableButton(
                    selected = playgroundState.mode == entry,
                    onClick = { playgroundState.mode = entry },
                    modifier = Modifier.weight(1f),
                    contentPadding = ModeButtonPadding,
                ) {
                    Text(entry.name, fontSize = 12.sp, maxLines = 1)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (playgroundState.mode) {
                PlaygroundMode.Continuous -> {
                    Button(
                        onClick = {
                            playgroundState.isContinuousRunning =
                                !playgroundState.isContinuousRunning
                        }
                    ) {
                        Text(
                            if (playgroundState.isContinuousRunning) {
                                "Stop Emitting"
                            } else {
                                "Start Emitting"
                            }
                        )
                    }
                }
                PlaygroundMode.Burst -> {
                    Text("Tap inside the box above", modifier = Modifier.weight(1f))
                }
                PlaygroundMode.Prewarmed -> {
                    Button(
                        enabled = playgroundState.hasSprites,
                        onClick = { playgroundState.populateBox() },
                    ) {
                        Text("Populate")
                    }
                }
                PlaygroundMode.Touch -> {
                    Text("Drag inside the box above", modifier = Modifier.weight(1f))
                }
            }
            OutlinedButton(onClick = { playgroundState.clear() }) { Text("Clear") }
        }
    }
}

@Composable
private fun AtlasSection(cells: List<AtlasCell>, onCellClick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Texture Atlas - Tap cell to edit", fontWeight = FontWeight.Bold)

        for (row in 0 until AtlasGridRows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (column in 0 until AtlasGridColumns) {
                    val index = row * AtlasGridColumns + column
                    val cell = cells[index]
                    Box(
                        modifier =
                            Modifier.weight(1f).height(48.dp).border(1.dp, Color.Gray).clickable {
                                onCellClick(index)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        when (cell) {
                            AtlasCell.Empty -> Text("+", color = Color.Gray)
                            is AtlasCell.TextSprite -> Text(cell.text)
                            is AtlasCell.ImageSprite -> {
                                Image(
                                    bitmap = cell.bitmap,
                                    contentDescription = null,
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PropertiesSection(playgroundState: PlaygroundState, onOpenColorPicker: () -> Unit) {
    val locale = LocalLocale.current.platformLocale

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Built-in Properties", fontWeight = FontWeight.Bold)

        val countLabel =
            when (playgroundState.mode) {
                PlaygroundMode.Continuous ->
                    "Particles per second: ${playgroundState.particleCount.roundToInt()}"
                PlaygroundMode.Touch ->
                    "Particles per 100 dp: ${playgroundState.particleCount.roundToInt()}"
                PlaygroundMode.Burst,
                PlaygroundMode.Prewarmed -> "Count: ${playgroundState.particleCount.roundToInt()}"
            }
        LabeledSlider(countLabel, playgroundState.particleCount, 1f..200f) {
            playgroundState.particleCount = it
        }
        LabeledSlider(
            "Width: ${playgroundState.particleWidthDp.roundToInt()} dp",
            playgroundState.particleWidthDp,
            4f..48f,
        ) {
            playgroundState.particleWidthDp = it
        }
        LabeledSlider(
            "Height: ${playgroundState.particleHeightDp.roundToInt()} dp",
            playgroundState.particleHeightDp,
            4f..48f,
        ) {
            playgroundState.particleHeightDp = it
        }
        LabeledSlider(
            "Alpha: ${"%.2f".format(locale, playgroundState.particleAlpha)}",
            playgroundState.particleAlpha,
            0f..1f,
        ) {
            playgroundState.particleAlpha = it
        }
        LabeledSlider(
            "Rotation: ${playgroundState.particleRotation.roundToInt()}°",
            playgroundState.particleRotation,
            0f..360f,
        ) {
            playgroundState.particleRotation = it
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Color")
            Box(
                modifier =
                    Modifier.size(width = 64.dp, height = 32.dp)
                        .background(playgroundState.particleColor)
                        .border(1.dp, Color.Gray)
                        .clickable(onClick = onOpenColorPicker)
            )
        }

        Divider()
        Text("Custom Properties", fontWeight = FontWeight.Bold)

        LabeledSlider(
            "Lifetime: ${"%.1f".format(locale, playgroundState.lifetime)}s",
            playgroundState.lifetime,
            0.5f..5f,
        ) {
            playgroundState.lifetime = it
        }
        LabeledSlider(
            "Speed: ${playgroundState.speedDpPerSecond.roundToInt()} dp/s",
            playgroundState.speedDpPerSecond,
            10f..200f,
        ) {
            playgroundState.speedDpPerSecond = it
        }
    }
}

private enum class PlaygroundMode {
    Continuous,
    Burst,
    Prewarmed,
    Touch,
}

private sealed interface AtlasCell {
    data object Empty : AtlasCell

    sealed interface Sprite : AtlasCell

    data class TextSprite(val text: String) : Sprite

    data class ImageSprite(val bitmap: ImageBitmap) : Sprite
}

private enum class AtlasCellType(val label: String) {
    Text("Text"),
    Image("Image"),
    Empty("Empty"),
}

private class PlaygroundParticleData {
    var directionX = 0f
    var directionY = 0f
    var lifetime = 0f
    var initialLifetime = 0f
}

@Stable
private class PlaygroundState {
    val particlesState = ParticlesState(maxParticles = 1000, ::PlaygroundParticleData)

    val cells =
        mutableStateListOf<AtlasCell>().apply {
            add(AtlasCell.TextSprite(DefaultEmoji))
            repeat(AtlasGridRows * AtlasGridColumns - 1) { add(AtlasCell.Empty) }
        }
    val nonEmptyCells by derivedStateOf { cells.filterIsInstance<AtlasCell.Sprite>() }
    private val spriteCount: Int
        get() = nonEmptyCells.size

    val hasSprites: Boolean
        get() = spriteCount > 0

    // Built-in properties
    var particleCount by mutableFloatStateOf(20f)
    var particleWidthDp by mutableFloatStateOf(20f)
    var particleHeightDp by mutableFloatStateOf(20f)
    var particleAlpha by mutableFloatStateOf(1f)
    var particleRotation by mutableFloatStateOf(0f)
    var particleColor by mutableStateOf(Color.Red)

    // Custom properties
    var lifetime by mutableFloatStateOf(2f)
    var speedDpPerSecond by mutableFloatStateOf(60f)

    // Mode state
    var mode by mutableStateOf(PlaygroundMode.Continuous)
    var isContinuousRunning by mutableStateOf(true)

    private var pendingTouchSpawns = 0f

    private val particlesPerSpawn: Int
        get() = particleCount.roundToInt().coerceAtLeast(1)

    val onContinuousSpawn: ParticleSpawnScope.(Particle, PlaygroundParticleData) -> Unit =
        { particle, customData ->
            applyCommonProperties(particle, customData)
            particle.centerX = Random.nextFloat() * containerSize.width
            particle.centerY = 0f
            customData.directionX = (Random.nextFloat() - 0.5f) * 0.4f
            customData.directionY = 1f
        }

    fun clear() {
        pendingTouchSpawns = 0f
        particlesState.clear()
    }

    fun resetDragTrail() {
        pendingTouchSpawns = 0f
    }

    fun populateBox() {
        if (particlesState.containerSize == Size.Zero || !hasSprites) return
        particlesState.clear()
        particlesState.spawn(particlesPerSpawn) { particle, customData ->
            applyCommonProperties(particle, customData)
            particle.centerX = Random.nextFloat() * containerSize.width
            particle.centerY = Random.nextFloat() * containerSize.height
            val angle = Random.nextFloat() * 2f * PI.toFloat()
            customData.directionX = cos(angle)
            customData.directionY = sin(angle)
        }
    }

    fun spawnBurst(origin: Offset) {
        if (!hasSprites) return
        particlesState.spawn(particlesPerSpawn) { particle, customData ->
            applyCommonProperties(particle, customData)
            particle.centerX = origin.x
            particle.centerY = origin.y
            val angle = Random.nextFloat() * 2f * PI.toFloat()
            val factor = 0.4f + Random.nextFloat() * 0.8f
            customData.directionX = cos(angle) * factor
            customData.directionY = sin(angle) * factor
        }
    }

    fun spawnDragTrail(previousPosition: Offset, currentPosition: Offset, dragDistanceDp: Float) {
        if (!hasSprites) return
        pendingTouchSpawns =
            (pendingTouchSpawns + dragDistanceDp * (particleCount / 100f)).coerceAtMost(
                particlesState.maxParticles.toFloat()
            )
        val requestedCount = pendingTouchSpawns.toInt()
        if (requestedCount == 0) return
        pendingTouchSpawns -= requestedCount
        particlesState.spawn(requestedCount) { particle, customData ->
            applyCommonProperties(particle, customData)
            val fraction = (spawnIndex + 1).toFloat() / spawnCount
            particle.centerX = lerp(previousPosition.x, currentPosition.x, fraction)
            particle.centerY = lerp(previousPosition.y, currentPosition.y, fraction)
            customData.directionX = (Random.nextFloat() - 0.5f) * 0.25f
            customData.directionY = (Random.nextFloat() - 0.5f) * 0.25f
        }
    }

    private fun ParticleSpawnScope.applyCommonProperties(
        particle: Particle,
        customData: PlaygroundParticleData,
    ) {
        particle.width = particleWidthDp.dp.toPx()
        particle.height = particleHeightDp.dp.toPx()
        particle.alpha = particleAlpha
        particle.rotationDegrees = particleRotation
        particle.color = particleColor
        val count = spriteCount
        particle.spriteIndex = if (count > 0) Random.nextInt(count) else 0
        val initialLifetime = lifetime
        customData.lifetime = initialLifetime
        customData.initialLifetime = initialLifetime
    }
}

@Composable
private fun SelectableButton(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = modifier,
            contentPadding = contentPadding,
            content = content,
        )
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            contentPadding = contentPadding,
            content = content,
        )
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Text(label)
        Slider(value = value, onValueChange = onValueChange, valueRange = valueRange)
    }
}

@Composable
private fun ColorPickerDialog(
    currentColor: Color,
    onColorChange: (Color) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Color") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(50.dp).background(currentColor))
                Slider(
                    value = currentColor.red,
                    valueRange = 0f..1f,
                    onValueChange = { onColorChange(currentColor.copy(red = it)) },
                    colors = SliderDefaults.colors(thumbColor = Color.Red),
                )
                Slider(
                    value = currentColor.green,
                    valueRange = 0f..1f,
                    onValueChange = { onColorChange(currentColor.copy(green = it)) },
                    colors = SliderDefaults.colors(thumbColor = Color.Green),
                )
                Slider(
                    value = currentColor.blue,
                    valueRange = 0f..1f,
                    onValueChange = { onColorChange(currentColor.copy(blue = it)) },
                    colors = SliderDefaults.colors(thumbColor = Color.Blue),
                )
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun EditAtlasCellDialog(
    currentCell: AtlasCell,
    onDismiss: () -> Unit,
    onConfirm: (AtlasCell) -> Unit,
) {
    val context = LocalContext.current
    val targetSizePx = with(LocalDensity.current) { 64.dp.roundToPx() }
    val coroutineScope = rememberCoroutineScope()
    var selectedType by
        remember(currentCell) {
            mutableStateOf(
                when (currentCell) {
                    is AtlasCell.TextSprite -> AtlasCellType.Text
                    is AtlasCell.ImageSprite -> AtlasCellType.Image
                    AtlasCell.Empty -> AtlasCellType.Empty
                }
            )
        }
    val textFieldState =
        remember(currentCell) {
            TextFieldState((currentCell as? AtlasCell.TextSprite)?.text ?: DefaultEmoji)
        }
    var pickedBitmap by
        remember(currentCell) {
            mutableStateOf((currentCell as? AtlasCell.ImageSprite)?.bitmap)
        }
    val imagePickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                coroutineScope.launch {
                    val decoded =
                        withContext(Dispatchers.IO) {
                            decodeDownsampledBitmap(context, uri, targetSizePx)
                        }
                    if (decoded != null) {
                        pickedBitmap = decoded
                    }
                }
            }
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Atlas Cell") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AtlasCellType.entries.fastForEach { type ->
                        SelectableButton(
                            selected = selectedType == type,
                            onClick = { selectedType = type },
                        ) {
                            Text(type.label)
                        }
                    }
                }
                when (selectedType) {
                    AtlasCellType.Text -> {
                        OutlinedTextField(
                            state = textFieldState,
                            label = { Text("Text or Emoji") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                        )
                    }
                    AtlasCellType.Image -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            pickedBitmap?.let { bitmap ->
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = null,
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.size(48.dp).border(1.dp, Color.Gray),
                                )
                            }
                            Button(onClick = { imagePickerLauncher.launch("image/*") }) {
                                Text("Upload Image")
                            }
                        }
                    }
                    AtlasCellType.Empty -> Text("Cell will be empty.")
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selectedType != AtlasCellType.Image || pickedBitmap != null,
                onClick = {
                    when (selectedType) {
                        AtlasCellType.Text ->
                            onConfirm(
                                AtlasCell.TextSprite(
                                    textFieldState.text.toString().ifEmpty { DefaultEmoji }
                                )
                            )
                        AtlasCellType.Image ->
                            pickedBitmap?.let { onConfirm(AtlasCell.ImageSprite(it)) }
                        AtlasCellType.Empty -> onConfirm(AtlasCell.Empty)
                    }
                },
            ) {
                Text("Save")
            }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun decodeDownsampledBitmap(
    context: Context,
    uri: Uri,
    targetSizePx: Int,
): ImageBitmap? {
    return try {
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        }
        val width = boundsOptions.outWidth
        val height = boundsOptions.outHeight
        if (width <= 0 || height <= 0) return null

        var sampleSize = 1
        while (
            width / (sampleSize * 2) >= targetSizePx && height / (sampleSize * 2) >= targetSizePx
        ) {
            sampleSize *= 2
        }
        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)?.asImageBitmap()
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

// White emoji so particleColor tinting multiplies cleanly across all RGB channels.
private const val DefaultEmoji = "🤍"
private const val AtlasGridRows = 2
private const val AtlasGridColumns = 3
private val StageHeight = 320.dp
private val ModeButtonPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)

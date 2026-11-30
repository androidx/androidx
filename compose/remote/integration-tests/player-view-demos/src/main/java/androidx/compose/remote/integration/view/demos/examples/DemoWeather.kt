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

package androidx.compose.remote.integration.view.demos.examples

import android.graphics.BitmapFactory
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteCollapsibleColumn
import androidx.compose.remote.creation.compose.layout.RemoteCollapsibleRow
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteFitBox
import androidx.compose.remote.creation.compose.layout.RemoteImage
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.heightIn
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.modifier.width
import androidx.compose.remote.creation.compose.modifier.widthIn
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteImageBitmap
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.integration.view.demos.R
import androidx.compose.remote.tooling.preview.RemoteContentPreview
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.tooling.preview.Preview

@RemoteComposable
@Composable
fun WeatherDemo() {
    RemoteBox(contentAlignment = RemoteAlignment.Center) {
        RemoteColumn(
            modifier = RemoteModifier.fillMaxWidth(),
            // .background(Color(219, 247, 239).rc)
            horizontalAlignment = RemoteAlignment.CenterHorizontally,
        ) {
            RemoteFitBox(
                RemoteModifier.fillMaxSize(),
                contentAlignment = RemoteAlignment.TopCenter,
            ) {
                val res = LocalResources.current
                val image = remember {
                    BitmapFactory.decodeResource(
                            res,
                            R.drawable.mostly_cloudy,
                            BitmapFactory.Options(),
                        )
                        .asImageBitmap()
                }
                RemoteCollapsibleColumn(
                    modifier =
                        RemoteModifier.fillMaxWidth()
                            .widthIn(min = 50.rdp)
                            .clip(RemoteRoundedCornerShape(24.rdp))
                            .background(Color(219, 247, 239).rc)
                ) {
                    WeatherHeader()
                    WeatherRow()
                    WeatherDays()
                }
                RemoteBox(
                    modifier = RemoteModifier.fillMaxSize(),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    RemoteColumn(
                        modifier =
                            RemoteModifier.height(120.rdp)
                                .clip(RemoteRoundedCornerShape(8.rdp))
                                .background(Color(219, 247, 239).rc)
                                //                            .background(Color.Blue.rc)
                                .padding(8.rdp),
                        verticalArrangement = RemoteArrangement.Center,
                        horizontalAlignment = RemoteAlignment.CenterHorizontally,
                    ) {
                        RemoteText("Rio de Janeiro".rs)
                        RemoteText(
                            "100º".rs,
                            fontSize = 26.rsp,
                            fontWeight = RemoteFontWeight.Medium,
                        )
                        RemoteImage(
                            RemoteImageBitmap(image),
                            "".rs,
                            modifier = RemoteModifier.size(48.rdp),
                        )
                        RemoteText("H: 62º - L: 54º".rs, fontSize = 10.rsp)
                    }
                }
            }
        }
    }
}

@Preview @Composable private fun WeatherDemoPreview() = RemoteContentPreview { WeatherDemo() }

@RemoteComposable
@Composable
fun WeatherHeader() {
    val res = LocalResources.current
    val image = remember {
        BitmapFactory.decodeResource(res, R.drawable.mostly_cloudy, BitmapFactory.Options())
            .asImageBitmap()
    }
    RemoteRow(
        modifier =
            RemoteModifier.widthIn(min = 100.rdp)
                .heightIn(min = rowHeight)
                .padding(8.rdp), // .background(Color.Red.rc),
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        WeatherBox()
        RemoteBox(RemoteModifier.weight(1.rf).widthIn(min = 0.rdp))
        WeatherBox2()
    }
}

@Preview @Composable private fun WeatherHeaderPreview() = RemoteContentPreview { WeatherHeader() }

val rowHeight = 90.rdp
val rowHeight2 = 122.rdp

@RemoteComposable
@Composable
fun WeatherBox() {
    RemoteColumn(
        modifier = RemoteModifier.padding(8.rdp),
        verticalArrangement = RemoteArrangement.Center,
    ) {
        RemoteText("Rio de Janeiro".rs)
        RemoteText("100º".rs, fontSize = 38.rsp, fontWeight = RemoteFontWeight.Medium)
        RemoteText("High: 62º - Low: 54º".rs, fontSize = 10.rsp)
    }
}

@Preview @Composable private fun WeatherBoxPreview() = RemoteContentPreview { WeatherBox() }

@RemoteComposable
@Composable
fun WeatherBox2() {
    val res = LocalResources.current
    val image = remember {
        BitmapFactory.decodeResource(res, R.drawable.mostly_cloudy, BitmapFactory.Options())
            .asImageBitmap()
    }
    val refresh = remember {
        BitmapFactory.decodeResource(res, R.drawable.refresh, BitmapFactory.Options())
            .asImageBitmap()
    }
    RemoteColumn(
        modifier = RemoteModifier.height(rowHeight).padding(8.rdp),
        verticalArrangement = RemoteArrangement.Center,
        horizontalAlignment = RemoteAlignment.End,
    ) {
        RemoteImage(RemoteImageBitmap(refresh), "".rs, modifier = RemoteModifier.size(20.rdp))
        RemoteImage(RemoteImageBitmap(image), "".rs, modifier = RemoteModifier.size(48.rdp))
        RemoteText("Mostly cloudy".rs, fontSize = 10.rsp)
    }
}

@Preview @Composable private fun WeatherBox2Preview() = RemoteContentPreview { WeatherBox2() }

@RemoteComposable
@Composable
fun WeatherRow() {
    RemoteCollapsibleRow(
        modifier = RemoteModifier.fillMaxWidth().heightIn(min = rowHeight2),
        horizontalArrangement = RemoteArrangement.SpaceBetween,
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        Weather("62º", "1 AM", R.drawable.mostly_cloudy)
        Weather("68º", "12 PM", R.drawable.partly_cloudy)
        Weather("82º", "1 PM", R.drawable.mostly_sunny)
        Weather("76º", "2 PM", R.drawable.partly_cloudy)
        Weather("56º", "3 PM", R.drawable.showers_rain)
        Weather("62º", "4 PM", R.drawable.windy_breezy)
    }
}

@Preview @Composable private fun WeatherRowPreview() = RemoteContentPreview { WeatherRow() }

@RemoteComposable
@Composable
fun Weather(temperature: String, hour: String, resource: Int) {
    val res = LocalResources.current
    val image = remember {
        BitmapFactory.decodeResource(res, resource, BitmapFactory.Options()).asImageBitmap()
    }
    RemoteColumn(RemoteModifier.padding(16.rdp)) {
        RemoteText(
            temperature.rs,
            fontWeight = RemoteFontWeight.SemiBold,
            modifier = RemoteModifier.padding(bottom = 4.rdp),
        )
        RemoteImage(RemoteImageBitmap(image), "".rs, RemoteModifier.size(24.rdp))
        RemoteText(hour.rs, modifier = RemoteModifier.padding(top = 4.rdp))
    }
}

@RemoteComposable
@Composable
fun WeatherDays() {
    RemoteCollapsibleColumn(
        modifier =
            RemoteModifier.fillMaxWidth()
                .padding(16.rdp)
                .clip(RemoteRoundedCornerShape(8.rdp))
                .background(Color(205, 232, 225).rc)
                .padding(8.rdp),
        verticalArrangement = RemoteArrangement.SpaceEvenly,
    ) {
        WeatherDay("Saturday", "70%", R.drawable.showers_rain, "62º/55ª")
        WeatherDay("Sunday", "", R.drawable.mostly_cloudy, "62º/55ª")
        WeatherDay("Monday", "", R.drawable.partly_cloudy, "62º/55ª")
        WeatherDay("Wednesday", "", R.drawable.windy_breezy, "62º/55ª")
        WeatherDay("Thursday", "70%", R.drawable.showers_rain, "62º/55ª")
        WeatherDay("Friday", "", R.drawable.mostly_cloudy, "62º/55ª")
        WeatherDay("Saturday", "", R.drawable.partly_cloudy, "62º/55ª")
        WeatherDay("Sunday", "", R.drawable.windy_breezy, "62º/55ª")
    }
}

@Preview @Composable private fun WeatherDaysPreview() = RemoteContentPreview { WeatherDays() }

@RemoteComposable
@Composable
fun WeatherDay(day: String, precipitation: String, image: Int, temperature: String) {
    val res = LocalResources.current
    val image = remember {
        BitmapFactory.decodeResource(res, image, BitmapFactory.Options()).asImageBitmap()
    }
    RemoteFitBox(modifier = RemoteModifier.fillMaxWidth()) {
        RemoteRow(
            modifier = RemoteModifier.fillMaxWidth().widthIn(min = 200.rdp),
            verticalAlignment = RemoteAlignment.CenterVertically,
        ) {
            RemoteBox(
                RemoteModifier.width(70.rdp),
                contentAlignment = RemoteAlignment.CenterStart,
            ) {
                RemoteText(day.rs, RemoteModifier.width(70.rdp))
            }
            val modWeight = RemoteModifier.weight(1.rf)
            Temp(modWeight, precipitation, image, temperature)
        }
        RemoteRow(
            modifier = RemoteModifier.fillMaxWidth(),
            verticalAlignment = RemoteAlignment.CenterVertically,
        ) {
            RemoteBox(
                RemoteModifier.width(26.rdp),
                contentAlignment = RemoteAlignment.CenterStart,
            ) {
                RemoteText(day.substring(IntRange(0, 2)).rs, RemoteModifier.width(100.rdp))
            }
            val modWeight = RemoteModifier.weight(1.rf)
            Temp(modWeight, precipitation, image, temperature)
        }
    }
}

@Composable
private fun Temp(
    modWeight: RemoteModifier,
    precipitation: String,
    image: ImageBitmap,
    temperature: String,
) {
    RemoteBox(modWeight.widthIn(min = 0.rdp))
    RemoteRow(
        modifier = RemoteModifier.width(70.rdp),
        horizontalArrangement = RemoteArrangement.End,
        verticalAlignment = RemoteAlignment.CenterVertically,
    ) {
        RemoteBox(modifier = RemoteModifier.width(30.rdp)) {
            RemoteText(precipitation.rs, RemoteModifier.padding(end = 4.rdp))
        }
        RemoteImage(RemoteImageBitmap(image), "".rs, RemoteModifier.size(24.rdp))
    }
    RemoteBox(modWeight.widthIn(min = 0.rdp))
    RemoteBox(modifier = RemoteModifier.width(60.rdp), contentAlignment = RemoteAlignment.Center) {
        RemoteText(temperature.rs)
    }
}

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

#include <cassert>
#include <memory>

#include "RemoteComposeOps.h"

int main() {
    using androidx::compose::remote::DrawCircle;
    using androidx::compose::remote::RemoteDocument;
    using androidx::compose::remote::WireBuffer;

    auto doc = std::make_shared<RemoteDocument>();
    doc->width = 320;
    doc->height = 240;
    doc->operations.push_back(std::make_shared<DrawCircle>(100.0f, 200.0f, 50.0f));

    WireBuffer writeBuffer;
    doc->save(writeBuffer);
    const auto& bytes = writeBuffer.getBytes();
    assert(!bytes.empty());

    WireBuffer readBuffer(bytes.data(), bytes.size(), /* copy = */ false);
    auto loaded = RemoteDocument::load(readBuffer);
    assert(loaded->width == 320);
    assert(loaded->height == 240);
    assert(loaded->operations.size() == 1);

    auto circle = std::dynamic_pointer_cast<DrawCircle>(loaded->operations[0]);
    assert(circle != nullptr);
    assert(circle->centerX == 100.0f);
    assert(circle->centerY == 200.0f);
    assert(circle->radius == 50.0f);
    return 0;
}

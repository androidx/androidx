// Copyright 2026 The Android Open Source Project
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

import {
  DrawCircle,
  RemoteDocument,
} from "./remote_compose_ts_codegen/remoteComposeOperations";

export function verifyRoundTrip(): RemoteDocument {
  const doc = new RemoteDocument();
  doc.width = 320;
  doc.height = 240;
  doc.operations.push(new DrawCircle(100, 200, 50));

  const bytes = doc.save();
  const loaded = RemoteDocument.load(bytes);
  if (
    loaded.width !== 320 ||
    loaded.height !== 240 ||
    loaded.operations.length !== 1
  ) {
    throw new Error("RemoteDocument round-trip mismatch");
  }
  return loaded;
}

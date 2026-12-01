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

use remote_compose_rust::{DrawCircle, Operation, RemoteDocument, WireBuffer};

#[test]
fn roundtrip_draw_circle() {
    let mut doc = RemoteDocument::new();
    doc.width = 320;
    doc.height = 240;
    doc.operations.push(Operation::DrawCircle(DrawCircle {
        center_x: 100.0,
        center_y: 200.0,
        radius: 50.0,
    }));

    let mut write_buffer = WireBuffer::new();
    doc.save(&mut write_buffer).expect("save should succeed");

    let mut read_buffer = WireBuffer::from_bytes(write_buffer.as_bytes());
    let loaded = RemoteDocument::load(&mut read_buffer).expect("load should succeed");

    assert_eq!(loaded.width, 320);
    assert_eq!(loaded.height, 240);
    assert_eq!(loaded.operations.len(), 1);
    match &loaded.operations[0] {
        Operation::DrawCircle(circle) => {
            assert_eq!(circle.center_x, 100.0);
            assert_eq!(circle.center_y, 200.0);
            assert_eq!(circle.radius, 50.0);
        }
        other => panic!("Expected DrawCircle, got {:?}", other),
    }
}

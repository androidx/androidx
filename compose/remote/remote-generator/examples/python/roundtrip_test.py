# Copyright 2026 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""Example Python round-trip test using generated RemoteCompose bindings."""

import unittest

import remote_compose


class RemoteComposeRoundTripTest(unittest.TestCase):

    def test_draw_circle_roundtrip(self):
        doc = remote_compose.RemoteDocument(
            width=320,
            height=240,
            operations=[
                remote_compose.DrawCircle(
                    center_x=100.0,
                    center_y=200.0,
                    radius=50.0,
                )
            ],
        )

        raw = doc.save()
        loaded = remote_compose.RemoteDocument.load(raw)

        self.assertEqual(loaded.width, 320)
        self.assertEqual(loaded.height, 240)
        self.assertEqual(len(loaded.operations), 1)
        circle = loaded.operations[0]
        self.assertIsInstance(circle, remote_compose.DrawCircle)
        self.assertEqual(circle.center_x, 100.0)
        self.assertEqual(circle.center_y, 200.0)
        self.assertEqual(circle.radius, 50.0)


if __name__ == "__main__":
    unittest.main()

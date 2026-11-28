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

package androidx.compose.ui.semantics

import androidx.annotation.VisibleForTesting

/**
 * Pure-Kotlin canonical Y-X banded integer rectangle implementation of [SemanticsRegion].
 *
 * Eliminates JNI crossings, native `SkRegion` heap allocations, and `finalize()` cleanup churn from
 * `android.graphics.Region` during uncovered semantics tree traversals for ContentCapture and
 * Accessibility, while preserving integer-rectangle set semantics.
 *
 * ### Canonical Y-X Invariants
 * Every operation preserves the following representation invariants (relied upon by fast paths such
 * as prefix/suffix bulk copies and O(1) bounding-box reads):
 * 1. **Non-empty bands sorted in Y:** Each band has strictly positive height (`top < bottom`), and
 *    consecutive bands never overlap (`prevBandBottom <= curBandTop`).
 * 2. **Disjoint, sorted X-spans per band:** Within a band, all rectangles share `(top, bottom)` and
 *    have strictly separated X intervals (`prevRight < curLeft`); touching X-spans are merged.
 * 3. **Maximal vertical coalescing:** Touching bands (`prevBandBottom == curBandTop`) never have
 *    identical X-span lists (`finishBand` merges them into a single band).
 * 4. **Tight bounding box:** Whenever `count > 0`, `[rLeft, rTop, rRight, rBottom]` equals the
 *    exact tight bounding box of all stored rectangles.
 *
 * ### Rects at the `Int` limits
 * [isEmptyRect] follows `SkRegion::setRect` as of API 29: a rect is empty if its `right` or
 * `bottom` is `Int.MAX_VALUE`, or if its width or height does not fit in an `Int`. On API 28 and
 * lower, `android.graphics.Region` keeps some of these rects (API 28 drops only the overflowing
 * ones; API 24–27 drop neither), so the two implementations differ there. This is intended: such
 * bounds only come from coordinates at the `Int` limits, which layouts do not produce in practice.
 */
internal class BandedSemanticsRegion : SemanticsRegion {
    /**
     * Number of disjoint canonical rectangles in this region:
     * - `0`: empty region.
     * - `1`: single rectangle stored inline in [rLeft], [rTop], [rRight], [rBottom] (zero array
     *   allocations).
     * - `> 1`: canonical Y-X banded rectangles packed as `[l, t, r, b]` in `rects[0 until count *
     *   4]`, with [rLeft], [rTop], [rRight], [rBottom] holding the exact tight bounding box.
     */
    private var count: Int = 0

    private var rLeft: Int = 0
    private var rTop: Int = 0
    private var rRight: Int = 0
    private var rBottom: Int = 0

    private var rects: IntArray = EmptyRegionRects
    private var scratch: IntArray = EmptyRegionRects

    private var writeSize: Int = 0
    private var prevBandStart: Int = -1
    private var writeMinLeft: Int = Int.MAX_VALUE
    private var writeMaxRight: Int = Int.MIN_VALUE

    override var boundsLeft: Int = 0
        private set

    override var boundsTop: Int = 0
        private set

    override var boundsRight: Int = 0
        private set

    override var boundsBottom: Int = 0
        private set

    override val isEmpty: Boolean
        get() = count == 0

    @VisibleForTesting
    internal val rectCount: Int
        get() = count

    @VisibleForTesting
    internal fun forEachRect(action: (left: Int, top: Int, right: Int, bottom: Int) -> Unit) {
        val c = count
        if (c == 0) return
        if (c == 1) {
            action(rLeft, rTop, rRight, rBottom)
            return
        }
        val buf = rects
        var i = 0
        val end = c shl 2
        while (i < end) {
            action(buf[i], buf[i + 1], buf[i + 2], buf[i + 3])
            i += 4
        }
    }

    override fun set(left: Int, top: Int, right: Int, bottom: Int) {
        if (isEmptyRect(left, top, right, bottom)) {
            count = 0
        } else {
            count = 1
            rLeft = left
            rTop = top
            rRight = right
            rBottom = bottom
        }
    }

    override fun updateBounds() {
        if (count == 0) {
            boundsLeft = 0
            boundsTop = 0
            boundsRight = 0
            boundsBottom = 0
        } else {
            boundsLeft = rLeft
            boundsTop = rTop
            boundsRight = rRight
            boundsBottom = rBottom
        }
    }

    override fun intersect(region: SemanticsRegion): Boolean {
        val other = region as BandedSemanticsRegion
        if (this === other) {
            return count != 0
        }
        val aCount = count
        val bCount = other.count
        if (aCount == 0 || bCount == 0) {
            count = 0
            return false
        }
        if (
            rRight <= other.rLeft ||
                rLeft >= other.rRight ||
                rBottom <= other.rTop ||
                rTop >= other.rBottom
        ) {
            count = 0
            return false
        }
        if (aCount == 1 && bCount == 1) {
            rLeft = maxOf(rLeft, other.rLeft)
            rTop = maxOf(rTop, other.rTop)
            rRight = minOf(rRight, other.rRight)
            rBottom = minOf(rBottom, other.rBottom)
            return true
        }
        if (aCount == 1) {
            if (
                rLeft <= other.rLeft &&
                    rTop <= other.rTop &&
                    rRight >= other.rRight &&
                    rBottom >= other.rBottom
            ) {
                val len = bCount shl 2
                var dst = rects
                if (dst.size < len) {
                    dst = IntArray(maxOf(len, if (dst.isEmpty()) 32 else dst.size shl 1))
                    rects = dst
                }
                other.rects.copyInto(dst, 0, 0, len)
                count = bCount
                rLeft = other.rLeft
                rTop = other.rTop
                rRight = other.rRight
                rBottom = other.rBottom
                return true
            }
            return intersectBandedWithSingleRect(
                src = other.rects,
                srcEnd = bCount shl 2,
                cl = rLeft,
                ct = rTop,
                cr = rRight,
                cb = rBottom,
            )
        }
        if (bCount == 1) {
            if (
                other.rLeft <= rLeft &&
                    other.rTop <= rTop &&
                    other.rRight >= rRight &&
                    other.rBottom >= rBottom
            ) {
                return true
            }
            return intersectBandedWithSingleRect(
                src = rects,
                srcEnd = aCount shl 2,
                cl = other.rLeft,
                ct = other.rTop,
                cr = other.rRight,
                cb = other.rBottom,
            )
        }
        return intersectBandedWithBanded(other)
    }

    override fun difference(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        val curCount = count
        if (curCount == 0) {
            return false
        }
        if (isEmptyRect(left, top, right, bottom)) {
            return true
        }
        if (right <= rLeft || left >= rRight || bottom <= rTop || top >= rBottom) {
            return true
        }
        if (left <= rLeft && top <= rTop && right >= rRight && bottom >= rBottom) {
            count = 0
            return false
        }
        if (curCount == 1) {
            if (left <= rLeft && right >= rRight) {
                if (top <= rTop) {
                    rTop = bottom
                    return true
                }
                if (bottom >= rBottom) {
                    rBottom = top
                    return true
                }
            } else if (top <= rTop && bottom >= rBottom) {
                if (left <= rLeft) {
                    rLeft = right
                    return true
                }
                if (right >= rRight) {
                    rRight = left
                    return true
                }
            }
            beginWrite()
            val rl = rLeft
            val rt = rTop
            val rr = rRight
            val rb = rBottom
            if (rt < top) {
                val bandStart = writeSize
                appendRect(rl, rt, rr, top)
                finishBand(bandStart)
            }
            val midTop = maxOf(rt, top)
            val midBottom = minOf(rb, bottom)
            val midBandStart = writeSize
            if (rl < left) {
                appendRect(rl, midTop, left, midBottom)
            }
            if (rr > right) {
                appendRect(right, midTop, rr, midBottom)
            }
            finishBand(midBandStart)
            if (bottom < rb) {
                val bandStart = writeSize
                appendRect(rl, bottom, rr, rb)
                finishBand(bandStart)
            }
            return commitWrite()
        }

        val src = rects
        val srcEnd = curCount shl 2
        // Scan for the first band that actually overlaps [left, right) x [top, bottom).
        // Avoids any writes or buffer swaps when subtracting inside an existing hole or gap.
        var prefixMinLeft = Int.MAX_VALUE
        var prefixMaxRight = Int.MIN_VALUE
        var lastPrefixBandStart = -1
        var firstAffected = 0
        var firstBandEnd = 0
        while (firstAffected < srcEnd) {
            val bandTop = src[firstAffected + 1]
            if (bandTop >= bottom) {
                return true
            }
            val bandBottom = src[firstAffected + 3]
            var bandEnd = firstAffected + 4
            while (bandEnd < srcEnd && src[bandEnd + 1] == bandTop) {
                bandEnd += 4
            }
            if (bandBottom > top && src[bandEnd - 2] > left && src[firstAffected] < right) {
                var j = firstAffected
                while (j < bandEnd && src[j] < right) {
                    if (src[j + 2] > left) {
                        firstBandEnd = bandEnd
                        break
                    }
                    j += 4
                }
                if (firstBandEnd != 0) {
                    break
                }
            }
            val bl = src[firstAffected]
            val br = src[bandEnd - 2]
            if (bl < prefixMinLeft) prefixMinLeft = bl
            if (br > prefixMaxRight) prefixMaxRight = br
            lastPrefixBandStart = firstAffected
            firstAffected = bandEnd
        }
        if (firstBandEnd == 0) {
            return true
        }

        beginWrite()
        if (firstAffected > 0) {
            copyRange(src, 0, firstAffected)
            writeMinLeft = prefixMinLeft
            writeMaxRight = prefixMaxRight
            prevBandStart = lastPrefixBandStart
        }

        var i = firstAffected
        while (i < srcEnd) {
            val bandStart = i
            val bandTop = src[i + 1]
            val bandBottom = src[i + 3]
            val bandEnd =
                if (i == firstAffected) {
                    firstBandEnd
                } else {
                    var end = i + 4
                    while (end < srcEnd && src[end + 1] == bandTop) {
                        end += 4
                    }
                    end
                }
            i = bandEnd
            if (bandTop >= bottom) {
                // Only the first untouched band below `bottom` can coalesce with the last modified
                // band; all subsequent canonical bands can be copied verbatim.
                val outBandStart = writeSize
                copyRange(src, bandStart, bandEnd)
                finishBand(outBandStart)
                if (bandEnd < srcEnd) {
                    var k = bandEnd
                    while (k < srcEnd) {
                        val rl = src[k]
                        val rr = src[k + 2]
                        if (rl < writeMinLeft) writeMinLeft = rl
                        if (rr > writeMaxRight) writeMaxRight = rr
                        k += 4
                    }
                    copyRange(src, bandEnd, srcEnd)
                }
                break
            }
            if (bandBottom <= top || src[bandEnd - 2] <= left || src[bandStart] >= right) {
                val outBandStart = writeSize
                copyRange(src, bandStart, bandEnd)
                finishBand(outBandStart)
            } else {
                if (bandTop < top) {
                    val outBandStart = writeSize
                    var j = bandStart
                    while (j < bandEnd) {
                        appendRect(src[j], bandTop, src[j + 2], top)
                        j += 4
                    }
                    finishBand(outBandStart)
                }
                val midTop = maxOf(bandTop, top)
                val midBottom = minOf(bandBottom, bottom)
                val midBandStart = writeSize
                var j = bandStart
                while (j < bandEnd) {
                    val rl = src[j]
                    val rr = src[j + 2]
                    if (rr <= left || rl >= right) {
                        appendRect(rl, midTop, rr, midBottom)
                    } else {
                        if (rl < left) {
                            appendRect(rl, midTop, left, midBottom)
                        }
                        if (rr > right) {
                            appendRect(right, midTop, rr, midBottom)
                        }
                    }
                    j += 4
                }
                finishBand(midBandStart)
                if (bottom < bandBottom) {
                    val outBandStart = writeSize
                    var j = bandStart
                    while (j < bandEnd) {
                        appendRect(src[j], bottom, src[j + 2], bandBottom)
                        j += 4
                    }
                    finishBand(outBandStart)
                }
            }
        }
        return commitWrite()
    }

    private fun intersectBandedWithSingleRect(
        src: IntArray,
        srcEnd: Int,
        cl: Int,
        ct: Int,
        cr: Int,
        cb: Int,
    ): Boolean {
        beginWrite()
        var i = 0
        while (i < srcEnd) {
            val bandTop = src[i + 1]
            if (bandTop >= cb) {
                break
            }
            val bandBottom = src[i + 3]
            val bandStart = i
            i += 4
            while (i < srcEnd && src[i + 1] == bandTop) {
                i += 4
            }
            if (bandBottom <= ct || src[i - 2] <= cl || src[bandStart] >= cr) {
                continue
            }
            val iyTop = maxOf(bandTop, ct)
            val iyBottom = minOf(bandBottom, cb)
            val outBandStart = writeSize
            var j = bandStart
            while (j < i) {
                val rl = src[j]
                if (rl >= cr) {
                    break
                }
                val rr = src[j + 2]
                if (rr > cl) {
                    appendRect(maxOf(rl, cl), iyTop, minOf(rr, cr), iyBottom)
                }
                j += 4
            }
            finishBand(outBandStart)
        }
        return commitWrite()
    }

    private fun intersectBandedWithBanded(other: BandedSemanticsRegion): Boolean {
        beginWrite()
        val a = rects
        val aEnd = count shl 2
        val b = other.rects
        val bEnd = other.count shl 2
        var ai = 0
        var bi = 0
        while (ai < aEnd && bi < bEnd) {
            val aTop = a[ai + 1]
            val aBot = a[ai + 3]
            val bTop = b[bi + 1]
            if (aBot <= bTop) {
                ai += 4
                while (ai < aEnd && a[ai + 1] == aTop) {
                    ai += 4
                }
                continue
            }
            val bBot = b[bi + 3]
            if (bBot <= aTop) {
                bi += 4
                while (bi < bEnd && b[bi + 1] == bTop) {
                    bi += 4
                }
                continue
            }
            var aBandEnd = ai + 4
            while (aBandEnd < aEnd && a[aBandEnd + 1] == aTop) {
                aBandEnd += 4
            }
            var bBandEnd = bi + 4
            while (bBandEnd < bEnd && b[bBandEnd + 1] == bTop) {
                bBandEnd += 4
            }
            if (a[aBandEnd - 2] > b[bi] && b[bBandEnd - 2] > a[ai]) {
                val iyTop = maxOf(aTop, bTop)
                val iyBot = minOf(aBot, bBot)
                val outBandStart = writeSize
                var aj = ai
                var bj = bi
                while (aj < aBandEnd && bj < bBandEnd) {
                    val al = a[aj]
                    val ar = a[aj + 2]
                    val bl = b[bj]
                    val br = b[bj + 2]
                    if (ar <= bl) {
                        aj += 4
                    } else if (br <= al) {
                        bj += 4
                    } else {
                        appendRect(maxOf(al, bl), iyTop, minOf(ar, br), iyBot)
                        if (ar <= br) aj += 4
                        if (br <= ar) bj += 4
                    }
                }
                finishBand(outBandStart)
            }
            if (aBot <= bBot) ai = aBandEnd
            if (bBot <= aBot) bi = bBandEnd
        }
        return commitWrite()
    }

    private fun beginWrite() {
        writeSize = 0
        prevBandStart = -1
        writeMinLeft = Int.MAX_VALUE
        writeMaxRight = Int.MIN_VALUE
    }

    private fun appendRect(l: Int, t: Int, r: Int, b: Int) {
        val pos = writeSize
        val needed = pos + 4
        var buf = scratch
        if (buf.size < needed) {
            val newCap = maxOf(needed, if (buf.isEmpty()) 32 else buf.size shl 1)
            buf = buf.copyOf(newCap)
            scratch = buf
        }
        buf[pos] = l
        buf[pos + 1] = t
        buf[pos + 2] = r
        buf[pos + 3] = b
        writeSize = needed
    }

    private fun copyRange(src: IntArray, start: Int, end: Int) {
        val len = end - start
        val pos = writeSize
        val needed = pos + len
        var buf = scratch
        if (buf.size < needed) {
            val newCap = maxOf(needed, if (buf.isEmpty()) 32 else buf.size shl 1)
            buf = buf.copyOf(newCap)
            scratch = buf
        }
        src.copyInto(buf, pos, start, end)
        writeSize = needed
    }

    private fun finishBand(bandStart: Int) {
        val curSize = writeSize
        val bandLen = curSize - bandStart
        if (bandLen == 0) {
            return
        }
        val buf = scratch
        val prevStart = prevBandStart
        if (prevStart >= 0 && (bandStart - prevStart) == bandLen) {
            if (buf[prevStart + 3] == buf[bandStart + 1]) {
                var same = true
                var p = prevStart
                var c = bandStart
                while (c < curSize) {
                    if (buf[p] != buf[c] || buf[p + 2] != buf[c + 2]) {
                        same = false
                        break
                    }
                    p += 4
                    c += 4
                }
                if (same) {
                    val newBottom = buf[bandStart + 3]
                    var i = prevStart + 3
                    while (i < bandStart) {
                        buf[i] = newBottom
                        i += 4
                    }
                    writeSize = bandStart
                    return
                }
            }
        }
        val bandLeft = buf[bandStart]
        val bandRight = buf[curSize - 2]
        if (bandLeft < writeMinLeft) writeMinLeft = bandLeft
        if (bandRight > writeMaxRight) writeMaxRight = bandRight
        prevBandStart = bandStart
    }

    /**
     * Matches API 29+ `SkRegion::setRect` (`SkIRect::isEmpty()` + `SkRegion_kRunTypeSentinel`
     * check): a rectangle is treated as empty if non-positive, if `right` or `bottom` equals
     * `Int.MAX_VALUE`, or if its signed 64-bit width or height exceeds `Int.MAX_VALUE`.
     */
    private fun isEmptyRect(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        if (right == Int.MAX_VALUE || bottom == Int.MAX_VALUE) {
            return true
        }
        val width = right.toLong() - left.toLong()
        val height = bottom.toLong() - top.toLong()
        return width <= 0L || height <= 0L || ((width or height) > Int.MAX_VALUE.toLong())
    }

    private fun commitWrite(): Boolean {
        val size = writeSize
        val newCount = size ushr 2
        count = newCount
        if (newCount == 0) {
            return false
        }
        val buf = scratch
        rLeft = writeMinLeft
        rTop = buf[1]
        rRight = writeMaxRight
        rBottom = buf[size - 1]
        if (newCount > 1) {
            val tmp = rects
            rects = buf
            scratch = tmp
        }
        return true
    }
}

/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.room3.integration.multiplatformtestapp.test

import androidx.kruth.assertThat
import androidx.kruth.assertThrows
import androidx.room3.RoomRawQuery
import androidx.room3.executeSQL
import androidx.room3.immediateTransaction
import androidx.room3.integration.multiplatformtestapp.library.LibraryEntity
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.room3.withWriteTransaction
import androidx.sqlite.async.step
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.test.runTest

abstract class BaseQueryTest {

    private lateinit var db: SampleDatabase

    abstract fun getRoomDatabase(): SampleDatabase

    @BeforeTest
    fun before() {
        db = getRoomDatabase()
    }

    @AfterTest
    fun after() {
        db.close()
    }

    @Test
    fun preparedInsertAndDelete() = runTest {
        val dao = db.dao()
        assertThat(dao.insertItem(1)).isEqualTo(1)
        assertThat(dao.getSingleItem().pk).isEqualTo(1)
        assertThat(dao.getSingleItemSkipVerification().pk).isEqualTo(1)
        assertThat(dao.getSingleItemRaw(RoomRawQuery("SELECT * FROM SampleEntity")).pk).isEqualTo(1)
        assertThat(
                dao.getSingleItemRaw(
                        RoomRawQuery(
                            sql = "SELECT * FROM SampleEntity WHERE pk = ?",
                            onBindStatement = { it.bindLong(1, 1) },
                        )
                    )
                    .pk
            )
            .isEqualTo(1)
        assertThat(dao.deleteItem(1)).isEqualTo(1)
        assertThat(dao.deleteItem(1)).isEqualTo(0) // Nothing deleted
        assertThrows<IllegalStateException> { dao.getSingleItem() }
            .hasMessageThat()
            .contains("The query result was empty")
    }

    @Test
    fun emptyResult() = runTest {
        val db = db
        assertThrows<IllegalStateException> { db.dao().getSingleItem() }
            .hasMessageThat()
            .contains("The query result was empty")
    }

    @Test
    fun queryList() = runTest {
        val dao = db.dao()
        dao.insertItem(1)
        dao.insertItem(2)
        dao.insertItem(3)
        val result = dao.getItemList()
        assertThat(result.map { it.pk }).containsExactly(1L, 2L, 3L)
    }

    @Test
    fun transactionDelegate() = runTest {
        val dao = db.dao()
        dao.insertItem(1)
        dao.insertItem(2)
        dao.insertItem(3)

        // Perform multiple delete transaction with error so delete is not committed
        assertThrows<IllegalArgumentException> {
            dao.deleteList(pks = listOf(1L, 2L, 3L), withError = true)
        }
        assertThat(dao.getItemList().map { it.pk }).containsExactly(1L, 2L, 3L)

        // Perform multiple delete in transaction successfully
        dao.deleteList(pks = listOf(1L, 3L))
        assertThat(dao.getItemList().map { it.pk }).containsExactly(2L)

        // Perform multiple insert but cancel them using transaction wrapper
        assertThrows<IllegalStateException> {
            dao.runInTransaction {
                dao.insertItem(1)
                dao.insertItem(3)
                error("Cancel transaction")
            }
        }
        assertThat(dao.getItemList().map { it.pk }).containsExactly(2L)
    }

    @Test
    fun queryFlow() = runTest {
        val dao = db.dao()
        dao.insertItem(1)

        val channel = dao.getItemListFlow().produceIn(this)

        assertThat(channel.receive()).containsExactly(SampleEntity(1))

        dao.insertItem(2)
        assertThat(channel.receive()).containsExactly(SampleEntity(1), SampleEntity(2))

        dao.insertItem(3)
        assertThat(channel.receive())
            .containsExactly(SampleEntity(1), SampleEntity(2), SampleEntity(3))

        dao.deleteList(listOf(1, 2, 3))
        assertThat(channel.receive()).isEmpty()

        channel.cancel()
    }

    @Test
    fun insertAndDelete() = runTest {
        val sampleEntity = SampleEntity(1, 1)
        val dao = db.dao()

        dao.insert(sampleEntity)
        assertThat(dao.getSingleItemWithColumn().pk).isEqualTo(1)

        dao.delete(sampleEntity)
        assertThrows<IllegalStateException> { dao.getSingleItemWithColumn() }
            .hasMessageThat()
            .contains("The query result was empty")
    }

    @Test
    fun insertAndUpdateAndDelete() = runTest {
        val sampleEntity1 = SampleEntity(1, 1)
        val sampleEntity2 = SampleEntity(1, 2)
        val dao = db.dao()

        dao.insert(sampleEntity1)
        assertThat(dao.getSingleItemWithColumn().data).isEqualTo(1)

        dao.update(sampleEntity2)
        assertThat(dao.getSingleItemWithColumn().data).isEqualTo(2)

        dao.delete(sampleEntity2)
        assertThrows<IllegalStateException> { dao.getSingleItem() }
            .hasMessageThat()
            .contains("The query result was empty")
    }

    @Test
    fun insertAndUpsertAndDelete() = runTest {
        val sampleEntity1 = SampleEntity(1, 1)
        val sampleEntity2 = SampleEntity(1, 2)
        val dao = db.dao()

        dao.insert(sampleEntity1)
        assertThat(dao.getSingleItemWithColumn().data).isEqualTo(1)

        dao.upsert(sampleEntity2)
        assertThat(dao.getSingleItemWithColumn().data).isEqualTo(2)

        dao.delete(sampleEntity2)
        assertThrows<IllegalStateException> { dao.getSingleItem() }
            .hasMessageThat()
            .contains("The query result was empty")
    }

    @Test
    fun insertMap() = runTest {
        val sampleEntity1 = SampleEntity(1, 1)
        val sampleEntity2 = SampleEntity2(1, 2)
        val dao = db.dao()

        dao.insert(sampleEntity1)
        dao.insert(sampleEntity2)
        assertThat(dao.getSingleItemWithColumn().data).isEqualTo(1)

        val map = dao.getSimpleMapReturnType()
        assertThat(map[sampleEntity1]).isEqualTo(sampleEntity2)
    }

    @Test
    fun insertListMap() = runTest {
        val sampleEntity1 = SampleEntity(1, 1)
        val sampleEntity2 = SampleEntity2(1, 2)
        val dao = db.dao()

        dao.insert(sampleEntity1)
        dao.insert(sampleEntity2)
        assertThat(dao.getSingleItemWithColumn().data).isEqualTo(1)

        val map = dao.getMapReturnTypeWithList()
        assertThat(map[sampleEntity1]).isEqualTo(listOf(sampleEntity2))
    }

    @Test
    fun insertSetMap() = runTest {
        val sampleEntity1 = SampleEntity(1, 1)
        val sampleEntity2 = SampleEntity2(1, 2)
        val dao = db.dao()

        dao.insert(sampleEntity1)
        dao.insert(sampleEntity2)
        assertThat(dao.getSingleItemWithColumn().data).isEqualTo(1)

        val map = dao.getMapReturnTypeWithSet()
        assertThat(map[sampleEntity1]).isEqualTo(setOf(sampleEntity2))
    }

    @Test
    fun mapWithDupeColumns() = runTest {
        val sampleEntity1 = SampleEntity(1, 1)
        val sampleEntity2 = SampleEntityCopy(1, 2)
        val dao = db.dao()

        dao.insert(sampleEntity1)
        dao.insert(sampleEntity2)
        assertThat(dao.getSingleItemWithColumn().data).isEqualTo(1)

        val map = dao.getMapWithDupeColumns()
        assertThat(map[sampleEntity1]).isEqualTo(sampleEntity2)

        val map2 = dao.getMapWithDupeColumnsSkipVerification()
        assertThat(map2[sampleEntity1]).isEqualTo(sampleEntity2)
    }

    @Test
    fun insertNestedMap() = runTest {
        val sampleEntity1 = SampleEntity(1, 1)
        val sampleEntity2 = SampleEntity2(1, 2)
        val sampleEntity3 = SampleEntity3(1, 2)
        val dao = db.dao()

        dao.insert(sampleEntity1)
        dao.insert(sampleEntity2)
        dao.insert(sampleEntity3)
        assertThat(dao.getSingleItemWithColumn().data).isEqualTo(1)

        val map = dao.getSimpleNestedMapReturnType()
        assertThat(map[sampleEntity1]).isEqualTo(mapOf(Pair(sampleEntity2, sampleEntity3)))
    }

    @Test
    fun insertNestedMapColumnMap() = runTest {
        val sampleEntity1 = SampleEntity(1, 1)
        val sampleEntity2 = SampleEntity2(1, 2)
        val sampleEntity3 = SampleEntity3(1, 2)
        val dao = db.dao()

        dao.insert(sampleEntity1)
        dao.insert(sampleEntity2)
        dao.insert(sampleEntity3)
        assertThat(dao.getSingleItemWithColumn().data).isEqualTo(1)

        val map = dao.getSimpleNestedMapColumnMap()
        assertThat(map[sampleEntity1]).isEqualTo(mapOf(Pair(sampleEntity2, sampleEntity3.data3)))
    }

    @Test
    fun combineInsertAndManualWrite() = runTest {
        db.useWriterConnection { connection ->
            db.dao().insertItem(1)
            connection.executeSQL("INSERT INTO SampleEntity (pk) VALUES (2)")
        }
        db.useReaderConnection { connection ->
            val count =
                connection.usePrepared("SELECT count(*) FROM SampleEntity") {
                    it.step()
                    it.getLong(0)
                }
            assertThat(count).isEqualTo(2)
        }
    }

    @Test
    fun combineQueryAndManualRead() = runTest {
        val entity = SampleEntity(1, 10)
        db.dao().insert(entity)
        db.useReaderConnection { connection ->
            assertThat(db.dao().getItemList()).containsExactly(entity)
            assertThat(
                    connection.usePrepared("SELECT * FROM SampleEntity") {
                        buildList {
                            while (it.step()) {
                                add(SampleEntity(it.getLong(0), it.getLong(1)))
                            }
                        }
                    }
                )
                .containsExactly(entity)
        }
    }

    @Test
    fun queryFlowFromManualWrite() = runTest {
        val channel = db.dao().getItemListFlow().produceIn(this)

        assertThat(channel.receive()).isEmpty()

        // Validates that a write using the connection directly will cause invalidation without
        // the need to do a manual refresh.
        db.useWriterConnection { connection ->
            connection.executeSQL("INSERT INTO SampleEntity (pk) VALUES (13)")
        }
        assertThat(channel.receive()).containsExactly(SampleEntity(13))

        channel.cancel()
    }

    @Test
    fun rollbackDaoQuery() = runTest {
        db.dao().insertItem(1)
        db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                db.dao().insertItem(2)
                rollback(Unit)
            }
            val count =
                transactor.usePrepared("SELECT count(*) FROM SampleEntity") {
                    it.step()
                    it.getLong(0)
                }
            assertThat(count).isEqualTo(1)
        }
        assertThat(db.dao().getItemList()).containsExactly(SampleEntity(1))
    }

    @Test
    fun insertAndDeleteArray() = runTest {
        val entityArray = arrayOf(SampleEntity(1, 1), SampleEntity(2, 2))
        val dao = db.dao()

        dao.insertArray(entityArray)

        val result = dao.getItemArray()
        assertThat(result[0].pk).isEqualTo(1)
        assertThat(result[1].pk).isEqualTo(2)

        dao.deleteArray(entityArray)
        assertThrows<IllegalStateException> { dao.getSingleItemWithColumn() }
            .hasMessageThat()
            .contains("The query result was empty")
    }

    @Test
    fun insertAndReadArrays() = runTest {
        val expected = arrayOf(SampleEntity(1, 1), SampleEntity(2, 2))
        val dao = db.dao()
        dao.insertArray(expected)

        val resultArray = dao.queryOfArray()
        val resultArrayWithLong = dao.queryOfArrayWithLong()
        val resultLongArray = dao.queryOfLongArray()

        assertContentEquals(expected, resultArray)
        assertContentEquals(arrayOf(1, 2), resultArrayWithLong)
        assertContentEquals(longArrayOf(1, 2), resultLongArray)
    }

    @Test
    fun relation1to1() = runTest {
        val sampleEntity1 = SampleEntity(1, 1)
        val sampleEntity2 = SampleEntity2(1, 2)
        db.dao().insert(sampleEntity1)
        db.dao().insert(sampleEntity2)
        assertThat(db.dao().getSample1To2())
            .isEqualTo(SampleDao.Sample1And2(sample1 = sampleEntity1, sample2 = sampleEntity2))
    }

    @Test
    fun relation1to1_moreThanMaxBindParameters() = runTest {
        val sample1s = List(1_000) { i -> StringSampleEntity1("pk_$i", "data1_$i") }
        val sample2s =
            (0 until 1_000)
                .filter { it % 2 == 0 || it == 999 }
                .map { i -> StringSampleEntity2("pk_$i", "data2_$i") }
        db.dao().insertSampleEntity1WithString(sample1s)
        db.dao().insertSampleEntity2WithString(sample2s)

        val result = db.dao().getStringSample1To2List()
        assertThat(result).hasSize(1_000)
        val expectedByKey = sample2s.associateBy { it.stringPk2 }
        for (item in result) {
            assertThat(item.sample2).isEqualTo(expectedByKey[item.sample1.stringPk1])
        }
    }

    @Test
    fun relationByteKey() = runTest {
        val sampleEntity1 = SampleEntity1Byte(ByteArray(1))
        val sampleEntity2 = SampleEntity2Byte(ByteArray(1))
        db.dao().insert(sampleEntity1)
        db.dao().insert(sampleEntity2)
        assertThat(db.dao().getSample1To2Byte())
            .isEqualTo(SampleDao.Sample1And2Byte(sample1 = sampleEntity1, sample2 = sampleEntity2))
    }

    @Test
    fun relation1toMany() = runTest {
        val sampleEntity1 = SampleEntity(1, 1)
        val sampleEntity2 = SampleEntity2(1, 2)
        val sampleEntity2s = listOf(sampleEntity2, SampleEntity2(2, 3))

        db.dao().insert(sampleEntity1)
        db.dao().insertSampleEntity2List(sampleEntity2s)

        assertThat(db.dao().getSample1ToMany())
            .isEqualTo(
                SampleDao.Sample1AndMany(sample1 = sampleEntity1, sample2s = listOf(sampleEntity2))
            )
    }

    @Test
    fun relationManyToMany() = runTest {
        val sampleEntity1 = StringSampleEntity1("1", "1")
        val sampleEntity1s = listOf(sampleEntity1, StringSampleEntity1("2", "2"))

        val sampleEntity2 = StringSampleEntity2("1", "1")
        val sampleEntity2s = listOf(sampleEntity2, StringSampleEntity2("2", "2"))

        db.dao().insertSampleEntity1WithString(sampleEntity1s)
        db.dao().insertSampleEntity2WithString(sampleEntity2s)

        assertThat(db.dao().getSampleManyToMany())
            .isEqualTo(SampleDao.SampleManyAndMany(sample1 = sampleEntity1, sample2s = listOf()))
    }

    @Test
    fun relationNoCaseKey() = runTest {
        val asciiParent = NoCaseParent("same_lowercase_ascii")
        val exactMatchChild = NoCaseChild("b1", "same_lowercase_ascii")
        val sameLowercaseAsciiChild = NoCaseChild("b2", "SAME_LOWERCASE_ASCII")
        val istanbulParent = NoCaseParent("İSTANBUL")
        val istanbulSameLowercaseAsciiChild = NoCaseChild("b4", "İstanbul")
        val istanbulDifferentLowercaseAsciiChild = NoCaseChild("b5", "istanbul")
        db.dao().insert(asciiParent)
        db.dao().insert(istanbulParent)
        db.dao().insert(exactMatchChild)
        db.dao().insert(sameLowercaseAsciiChild)
        db.dao().insert(NoCaseChild("b3", null))
        db.dao().insert(istanbulSameLowercaseAsciiChild)
        db.dao().insert(istanbulDifferentLowercaseAsciiChild)
        assertThat(db.dao().getNoCaseParentsWithChildren())
            .containsExactly(
                SampleDao.NoCaseParentWithChildren(
                    asciiParent,
                    listOf(exactMatchChild, sameLowercaseAsciiChild),
                ),
                SampleDao.NoCaseParentWithChildren(
                    istanbulParent,
                    listOf(istanbulSameLowercaseAsciiChild),
                ),
            )
    }

    @Test
    fun relationManyToManyNoCaseKey() = runTest {
        val s1 = StringSampleEntity1("same_lowercase_ascii", "1")
        val s2 = StringSampleEntity2("1", "1")
        db.dao().insertSampleEntity1WithString(listOf(s1))
        db.dao().insertSampleEntity2WithString(listOf(s2))
        db.dao().insert(Sample1Sample2XRef("SAME_LOWERCASE_ASCII", "1"))
        assertThat(db.dao().getSampleManyToMany())
            .isEqualTo(SampleDao.SampleManyAndMany(s1, listOf(s2)))
    }

    @Test
    fun relationWithRandomAndLimit() = runTest {
        for (i in 1..10) {
            val s1 = SampleEntity(i.toLong(), i.toLong())
            val s2 = SampleEntity2(i.toLong(), i.toLong() * 10)
            db.dao().insert(s1)
            db.dao().insert(s2)
        }
        val result = db.dao().getRandomSample1To2(limit = 3)
        assertThat(result).hasSize(3)
        for (item in result) {
            assertThat(item.sample2).isNotNull()
            assertThat(item.sample2.pk2).isEqualTo(item.sample1.pk)
            assertThat(item.sample2.data2).isEqualTo(item.sample1.pk * 10)
        }
    }

    @Test
    fun invalidRawQueryOnBindStatement() = runTest {
        val query =
            RoomRawQuery(
                sql = "SELECT * FROM SampleEntity",
                onBindStatement = { it.getColumnCount() },
            )
        assertThrows<IllegalStateException> { db.dao().getSingleItemRaw(query) }
            .hasMessageThat()
            .contains("Only bind*() calls are allowed")
    }

    @Test
    fun libraryEntityAndDao() = runTest {
        val items = List(10) { LibraryEntity(it.toLong(), "test$it") }
        db.withWriteTransaction { items.forEach { db.libraryDao().insert(it) } }
        val result = db.libraryDao().getAll()
        assertThat(result).containsExactlyElementsIn(items)
    }

    @Test
    fun clearTables() = runTest {
        val dao = db.dao()
        repeat(10) { dao.insertItem(it.toLong()) }
        assertThat(dao.getItemList().size).isEqualTo(10)
        db.clearAllTables()
        assertThat(dao.getItemList()).isEmpty()
    }
}

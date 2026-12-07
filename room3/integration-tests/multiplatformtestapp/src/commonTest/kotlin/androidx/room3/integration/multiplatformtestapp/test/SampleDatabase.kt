/*
 * Copyright 2023 The Android Open Source Project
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

import androidx.room3.ColumnInfo
import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Delete
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.Junction
import androidx.room3.MapColumn
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RawQuery
import androidx.room3.Relation
import androidx.room3.RewriteQueriesToDropUnusedColumns
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.RoomRawQuery
import androidx.room3.SkipQueryVerification
import androidx.room3.Transaction
import androidx.room3.Update
import androidx.room3.Upsert
import androidx.room3.integration.multiplatformtestapp.library.LibraryDao
import androidx.room3.integration.multiplatformtestapp.library.LibraryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Entity
@Serializable
data class SampleEntity(
    @PrimaryKey @SerialName("key") val pk: Long,
    @ColumnInfo(defaultValue = "0") val data: Long = 0,
)

@Entity
data class SampleEntity1Byte(@PrimaryKey val pk: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || this::class != other::class) return false

        other as SampleEntity1Byte

        return pk.contentEquals(other.pk)
    }

    override fun hashCode(): Int {
        return pk.contentHashCode()
    }
}

@Entity
data class SampleEntity2Byte(@PrimaryKey val pk2: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || this::class != other::class) return false

        other as SampleEntity2Byte

        return pk2.contentEquals(other.pk2)
    }

    override fun hashCode(): Int {
        return pk2.contentHashCode()
    }
}

@Entity
data class SampleEntity2(@PrimaryKey val pk2: Long, @ColumnInfo(defaultValue = "0") val data2: Long)

@Entity(
    foreignKeys =
        [ForeignKey(entity = SampleEntity2::class, parentColumns = ["pk2"], childColumns = ["pk3"])]
)
data class SampleEntity3(@PrimaryKey val pk3: Long, @ColumnInfo(defaultValue = "0") val data3: Long)

@Entity
data class SampleEntityCopy(
    @PrimaryKey val pk: Long,
    @ColumnInfo(defaultValue = "0") val dataCopy: Long,
)

@Entity
data class StringSampleEntity1(
    @PrimaryKey val stringPk1: String,
    @ColumnInfo(defaultValue = "0") val data1: String,
)

@Entity
data class StringSampleEntity2(
    @PrimaryKey val stringPk2: String,
    @ColumnInfo(defaultValue = "0") val data2: String,
)

@Entity(
    primaryKeys = ["sample1Key", "sample2Key"],
    indices = [Index("sample1Key"), Index("sample2Key")],
)
data class Sample1Sample2XRef(
    @ColumnInfo(collate = ColumnInfo.NOCASE) val sample1Key: String,
    val sample2Key: String,
)

@Entity data class NoCaseParent(@PrimaryKey @ColumnInfo(collate = ColumnInfo.NOCASE) val id: String)

@Entity
data class NoCaseChild(
    @PrimaryKey val id: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val parentId: String?,
)

@Dao
interface SampleDao {

    @Query("INSERT INTO SampleEntity (pk) VALUES (:pk)") suspend fun insertItem(pk: Long): Long

    @Query("DELETE FROM SampleEntity WHERE pk = :pk") suspend fun deleteItem(pk: Long): Int

    @Query("SELECT * FROM SampleEntity") suspend fun getSingleItem(): SampleEntity

    @SkipQueryVerification
    @Query("SELECT * FROM SampleEntity")
    suspend fun getSingleItemSkipVerification(): SampleEntity

    @RawQuery suspend fun getSingleItemRaw(query: RoomRawQuery): SampleEntity

    @Query("SELECT * FROM SampleEntity") suspend fun getItemList(): List<SampleEntity>

    @Query("SELECT * FROM SampleEntity") suspend fun getItemArray(): Array<SampleEntity>

    @Query("SELECT * FROM SampleEntity") fun getItemListFlow(): Flow<List<SampleEntity>>

    @Transaction
    suspend fun deleteList(pks: List<Long>, withError: Boolean = false) {
        require(!withError)
        pks.forEach { deleteItem(it) }
    }

    @Transaction
    suspend fun deleteArray(entities: Array<SampleEntity>, withError: Boolean = false) {
        require(!withError)
        entities.forEach { delete(it) }
    }

    @Query("SELECT * FROM SampleEntity") suspend fun getSingleItemWithColumn(): SampleEntity

    @Query("SELECT * FROM SampleEntity JOIN SampleEntity2 ON SampleEntity.pk = SampleEntity2.pk2")
    suspend fun getSimpleMapReturnType(): Map<SampleEntity, SampleEntity2>

    @Query(
        "SELECT * FROM SampleEntity JOIN SampleEntityCopy ON SampleEntity.pk = SampleEntityCopy.pk"
    )
    suspend fun getMapWithDupeColumns(): Map<SampleEntity, SampleEntityCopy>

    @SkipQueryVerification
    @Query(
        "SELECT * FROM SampleEntity JOIN SampleEntityCopy ON SampleEntity.pk = SampleEntityCopy.pk"
    )
    suspend fun getMapWithDupeColumnsSkipVerification(): Map<SampleEntity, SampleEntityCopy>

    @Query("SELECT * FROM SampleEntity JOIN SampleEntity2 ON SampleEntity.pk = SampleEntity2.pk2")
    suspend fun getMapReturnTypeWithList(): Map<SampleEntity, List<SampleEntity2>>

    @Query("SELECT * FROM SampleEntity JOIN SampleEntity2 ON SampleEntity.pk = SampleEntity2.pk2")
    suspend fun getMapReturnTypeWithSet(): Map<SampleEntity, Set<SampleEntity2>>

    @Query(
        """
        SELECT * FROM SampleEntity
        JOIN SampleEntity2 ON (SampleEntity.pk = SampleEntity2.pk2)
        JOIN SampleEntity3 ON (SampleEntity2.pk2 = SampleEntity3.pk3)
        """
    )
    suspend fun getSimpleNestedMapReturnType(): Map<SampleEntity, Map<SampleEntity2, SampleEntity3>>

    @Query(
        """
        SELECT * FROM SampleEntity
        JOIN SampleEntity2 ON (SampleEntity.pk = SampleEntity2.pk2)
        JOIN SampleEntity3 ON (SampleEntity2.pk2 = SampleEntity3.pk3)
        """
    )
    @RewriteQueriesToDropUnusedColumns
    suspend fun getSimpleNestedMapColumnMap():
        Map<SampleEntity, Map<SampleEntity2, @MapColumn(columnName = "data3") Long>>

    @Insert suspend fun insert(entity: SampleEntity)

    @Insert suspend fun insert(entity: SampleEntity1Byte)

    @Insert suspend fun insert(entity: SampleEntity2Byte)

    @Insert suspend fun insertArray(entities: Array<SampleEntity>)

    @Insert suspend fun insertSampleEntityList(entities: List<SampleEntity>)

    @Insert suspend fun insertSampleEntity1WithString(entities: List<StringSampleEntity1>)

    @Insert suspend fun insertSampleEntity2WithString(entities: List<StringSampleEntity2>)

    @Insert suspend fun insertSampleEntity2List(entities: List<SampleEntity2>)

    @Insert suspend fun insert(entity: SampleEntity2)

    @Insert suspend fun insert(entity: SampleEntity3)

    @Insert suspend fun insert(entity: SampleEntityCopy)

    @Insert suspend fun insert(entity: Sample1Sample2XRef)

    @Insert suspend fun insert(entity: NoCaseParent)

    @Insert suspend fun insert(entity: NoCaseChild)

    @Upsert suspend fun upsert(entity: SampleEntity)

    @Delete suspend fun delete(entity: SampleEntity)

    @Update suspend fun update(entity: SampleEntity)

    @Query("SELECT * FROM SampleEntity") suspend fun queryOfArray(): Array<SampleEntity>

    @Query("SELECT pk FROM SampleEntity") suspend fun queryOfArrayWithLong(): Array<Long>

    @Query("SELECT pk FROM SampleEntity") suspend fun queryOfLongArray(): LongArray

    @Transaction @Query("SELECT * FROM SampleEntity") suspend fun getSample1To2(): Sample1And2

    @Transaction
    @Query("SELECT * FROM SampleEntity ORDER BY RANDOM() ASC LIMIT :limit")
    suspend fun getRandomSample1To2(limit: Int): List<Sample1And2>

    @Transaction
    @Query("SELECT * FROM SampleEntity1Byte")
    suspend fun getSample1To2Byte(): Sample1And2Byte

    @Transaction @Query("SELECT * FROM SampleEntity") suspend fun getSample1ToMany(): Sample1AndMany

    @Transaction
    @Query("SELECT * FROM StringSampleEntity1")
    suspend fun getSampleManyToMany(): SampleManyAndMany

    @Transaction
    @Query("SELECT * FROM StringSampleEntity1")
    suspend fun getStringSample1To2List(): List<StringSample1And2>

    @Transaction
    @Query("SELECT * FROM NoCaseParent")
    suspend fun getNoCaseParentsWithChildren(): List<NoCaseParentWithChildren>

    data class Sample1And2(
        @Embedded val sample1: SampleEntity,
        @Relation(parentColumns = ["pk"], entityColumns = ["pk2"]) val sample2: SampleEntity2,
    )

    data class StringSample1And2(
        @Embedded val sample1: StringSampleEntity1,
        @Relation(parentColumns = ["stringPk1"], entityColumns = ["stringPk2"])
        val sample2: StringSampleEntity2?,
    )

    data class Sample1And2Byte(
        @Embedded val sample1: SampleEntity1Byte,
        @Relation(parentColumns = ["pk"], entityColumns = ["pk2"]) val sample2: SampleEntity2Byte,
    )

    data class Sample1AndMany(
        @Embedded val sample1: SampleEntity,
        @Relation(parentColumns = ["pk"], entityColumns = ["pk2"])
        val sample2s: List<SampleEntity2>,
    )

    data class SampleManyAndMany(
        @Embedded val sample1: StringSampleEntity1,
        @Relation(
            parentColumns = ["stringPk1"],
            entityColumns = ["stringPk2"],
            associateBy =
                Junction(
                    value = Sample1Sample2XRef::class,
                    parentColumns = ["sample1Key"],
                    entityColumns = ["sample2Key"],
                ),
        )
        val sample2s: List<StringSampleEntity2>,
    )

    data class NoCaseParentWithChildren(
        @Embedded val parent: NoCaseParent,
        @Relation(parentColumns = ["id"], entityColumns = ["parentId"])
        val children: List<NoCaseChild>,
    )

    @Transaction suspend fun runInTransaction(tx: suspend () -> Unit) = tx()
}

@Database(
    entities =
        [
            SampleEntity::class,
            SampleEntity2::class,
            SampleEntity3::class,
            SampleEntity1Byte::class,
            SampleEntity2Byte::class,
            SampleEntityCopy::class,
            StringSampleEntity1::class,
            StringSampleEntity2::class,
            Sample1Sample2XRef::class,
            NoCaseParent::class,
            NoCaseChild::class,
            LibraryEntity::class,
        ],
    version = 1,
    exportSchema = false,
)
@ConstructedBy(SampleDatabaseConstructor::class)
abstract class SampleDatabase : RoomDatabase() {
    abstract fun dao(): SampleDao

    abstract fun libraryDao(): LibraryDao
}

expect object SampleDatabaseConstructor : RoomDatabaseConstructor<SampleDatabase>

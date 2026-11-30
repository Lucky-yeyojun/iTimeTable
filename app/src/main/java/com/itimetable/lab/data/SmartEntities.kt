package com.itimetable.lab.data

import androidx.room.*

@Entity(
    tableName = "import_batches",
    foreignKeys =
        [
            ForeignKey(
                entity = Table::class,
                parentColumns = ["id"],
                childColumns = ["tableId"],
                onDelete = ForeignKey.CASCADE,
            )
        ],
    indices = [Index("tableId")],
)
data class ImportBatch(
    @PrimaryKey val id: String,
    val tableId: Long,
    val previousTableId: Long,
    val mondayConfirmed: Boolean,
    val fingerprint: String,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "''") val sourceJson: String = "",
)

@Entity(
    tableName = "import_notes",
    foreignKeys =
        [
            ForeignKey(
                entity = Course::class,
                parentColumns = ["id"],
                childColumns = ["courseId"],
                onDelete = ForeignKey.CASCADE,
            ),
            ForeignKey(
                entity = ImportBatch::class,
                parentColumns = ["id"],
                childColumns = ["batchId"],
                onDelete = ForeignKey.CASCADE,
            ),
        ],
    indices = [Index("batchId")],
)
data class ImportNote(@PrimaryKey val courseId: Long, val batchId: String, val payload: String)

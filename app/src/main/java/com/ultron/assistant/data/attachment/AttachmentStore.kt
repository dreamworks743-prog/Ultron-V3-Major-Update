package com.ultron.assistant.data.attachment

import android.content.Context
import android.net.Uri
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import com.ultron.assistant.core.common.Ids
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.common.UltronError
import com.ultron.assistant.core.common.UltronResult
import com.ultron.assistant.core.media.AttachmentReader
import com.ultron.assistant.core.media.ImageDownscaler
import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.domain.attachment.AttachmentGateway
import com.ultron.assistant.domain.model.Attachment
import com.ultron.assistant.domain.model.AttachmentKind
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Entity(
    tableName = "attachments",
    indices = [Index("conversation_id"), Index("message_id")],
    foreignKeys = [
        ForeignKey(
            entity = com.ultron.assistant.core.database.entity.ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversation_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class AttachmentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "message_id") val messageId: String?,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    val kind: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    val width: Int,
    val height: Int,
    @ColumnInfo(name = "stored_path") val storedPath: String,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Dao
interface AttachmentDao {
    @Insert suspend fun insert(entity: AttachmentEntity)

    @Query("UPDATE attachments SET message_id = :messageId WHERE id IN (:ids)")
    suspend fun attachTo(messageId: String, ids: List<String>)

    @Query("SELECT * FROM attachments WHERE id IN (:ids)")
    suspend fun byIds(ids: List<String>): List<AttachmentEntity>

    @Query("SELECT * FROM attachments WHERE message_id = :messageId ORDER BY created_at")
    suspend fun forMessage(messageId: String): List<AttachmentEntity>

    @Query("SELECT * FROM attachments WHERE conversation_id = :conversationId AND message_id IS NULL")
    suspend fun unattached(conversationId: String): List<AttachmentEntity>

    @Query("SELECT stored_path FROM attachments WHERE conversation_id = :conversationId")
    suspend fun pathsFor(conversationId: String): List<String>

    @Query("DELETE FROM attachments WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM attachments ORDER BY created_at ASC")
    suspend fun allForExport(): List<AttachmentEntity>
}

/**
 * Imports a picked image into private storage and records it. Nothing is
 * written until the probe passes, so an oversized or unsupported file never
 * reaches the disk.
 */
@Singleton
class AttachmentStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: AttachmentDao,
    private val reader: AttachmentReader,
    private val downscaler: ImageDownscaler,
    private val clock: UltronClock,
    @IoDispatcher private val io: CoroutineDispatcher
) : AttachmentGateway {
    suspend fun importImage(conversationId: String, uri: Uri): UltronResult<Attachment> =
        withContext(io) {
            val probe = when (val probed = reader.probe(uri)) {
                is UltronResult.Ok -> probed.value
                is UltronResult.Err -> return@withContext probed
            }

            val bounds = reader.openStream(uri)?.use { downscaler.decodeBounds(it) }
                ?: return@withContext UltronResult.Err(
                    UltronError.Validation("That image could not be opened.")
                )

            if (bounds.first <= 0 || bounds.second <= 0) {
                return@withContext UltronResult.Err(
                    UltronError.Validation("That file is not a readable image.")
                )
            }

            val id = Ids.prefixed("att")
            val target = File(imageDirectory(), "$id.jpg")

            val scaled = runCatching {
                reader.openStream(uri)!!.use { stream ->
                    downscaler.scaleToFile(stream, bounds.first, bounds.second, target)
                }
            }.getOrElse { error ->
                target.delete()
                return@withContext UltronResult.Err(
                    UltronError.Validation(error.message ?: "The image could not be processed.")
                )
            }

            val attachment = Attachment(
                id = id,
                messageId = null,
                conversationId = conversationId,
                kind = AttachmentKind.IMAGE,
                displayName = probe.displayName,
                mimeType = "image/jpeg",
                sizeBytes = scaled.bytes,
                width = scaled.width,
                height = scaled.height,
                storedPath = target.absolutePath,
                createdAt = clock.nowMillis()
            )

            dao.insert(attachment.toEntity())
            UltronResult.Ok(attachment)
        }

    override suspend fun attachToMessage(messageId: String, ids: List<String>) =
        withContext(io) { if (ids.isNotEmpty()) dao.attachTo(messageId, ids) }

    override suspend fun base64For(ids: List<String>): List<String> = withContext(io) {
        val byId = dao.byIds(ids).associateBy { it.id }
        ids.map { id ->
            val entity = byId[id]
                ?: throw UltronError.Validation("Attachment $id no longer exists. Remove it and attach the image again.")
            val file = File(entity.storedPath)
            if (!file.exists()) {
                throw UltronError.Validation("The image ${entity.displayName} is no longer on this device. Attach it again.")
            }
            downscaler.toBase64(file)
        }
    }

    suspend fun forMessage(messageId: String): List<Attachment> =
        withContext(io) { dao.forMessage(messageId).map { it.toDomain() } }

    suspend fun base64For(attachment: Attachment): String? =
        withContext(io) {
            val file = File(attachment.storedPath)
            if (file.exists()) downscaler.toBase64(file) else null
        }

    suspend fun discard(attachment: Attachment) = withContext(io) {
        File(attachment.storedPath).delete()
        dao.delete(attachment.id)
    }

    /** Called when a conversation is deleted so no orphan files remain. */
    suspend fun deleteFilesFor(conversationId: String) = withContext(io) {
        dao.pathsFor(conversationId).forEach { File(it).delete() }
    }

    private fun imageDirectory(): File =
        File(context.filesDir, "attachments").apply { mkdirs() }

    private fun Attachment.toEntity() = AttachmentEntity(
        id, messageId, conversationId, kind.name, displayName,
        mimeType, sizeBytes, width, height, storedPath, createdAt
    )

    private fun AttachmentEntity.toDomain() = Attachment(
        id, messageId, conversationId, AttachmentKind.valueOf(kind), displayName,
        mimeType, sizeBytes, width, height, storedPath, createdAt
    )
}

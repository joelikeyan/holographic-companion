package dev.offlineagent.memory

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dev.offlineagent.core.actions.FileOperation
import dev.offlineagent.core.actions.Proof
import dev.offlineagent.core.policy.Policy
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ProjectFiles(private val context: Context, private val audit: AuditDao) {
    val projectRoot = context.filesDir.resolve("projects").apply { mkdirs() }
    val tempRoot = context.cacheDir.resolve("agent").apply { mkdirs() }
    private val archiveRoot = context.filesDir.resolve("archive").apply { mkdirs() }
    private val resolver get() = context.contentResolver

    suspend fun execute(operation: FileOperation, name: String, provider: Uri?): Boolean = withContext(Dispatchers.IO) {
        require(Policy.validName(name))
        if (operation == FileOperation.CREATE_FOLDER) {
            if (provider != null) {
                val root = DocumentsContract.buildDocumentUriUsingTree(provider, DocumentsContract.getTreeDocumentId(provider))
                if (!providerFolder(provider, name)) {
                    DocumentsContract.createDocument(resolver, root, DocumentsContract.Document.MIME_TYPE_DIR, name)
                }
                return@withContext providerFolder(provider, name)
            }
            val folder = projectRoot.resolve(name)
            return@withContext (folder.mkdir() || Files.isDirectory(folder.toPath(), LinkOption.NOFOLLOW_LINKS))
        }
        // Archive is restricted to app-private projects. Provider operations can have different guarantees.
        if (provider != null) return@withContext false
        val original = projectRoot.resolve(name)
        if (!Files.exists(original.toPath(), LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(original.toPath())) {
            return@withContext false
        }
        val id = UUID.randomUUID().toString()
        val archived = archiveRoot.resolve(id)
        audit.rollback(Rollback(id, name, id, "pending"))
        Files.move(original.toPath(), archived.toPath(), StandardCopyOption.ATOMIC_MOVE)
        audit.rollback(Rollback(id, name, id, "available"))
        true
    }

    suspend fun restore(record: Rollback) = withContext(Dispatchers.IO) {
        require(Policy.validName(record.original) && UUID.fromString(record.archived).toString() == record.archived)
        val destination = projectRoot.resolve(record.original)
        val source = archiveRoot.resolve(record.archived)
        check(!Files.exists(destination.toPath(), LinkOption.NOFOLLOW_LINKS)) { "Original name is already in use" }
        Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
        audit.rollback(record.copy(state = "restored"))
    }

    suspend fun verify(proof: Proof, name: String, provider: Uri?, archived: String?): Boolean =
        withContext(Dispatchers.IO) {
            if (!Policy.validName(name)) return@withContext false
            when (proof) {
                Proof.FOLDER_EXISTS -> if (provider != null) providerFolder(provider, name)
                    else Files.isDirectory(projectRoot.resolve(name).toPath(), LinkOption.NOFOLLOW_LINKS)
                Proof.ARCHIVE_EXISTS -> archived == name && !projectRoot.resolve(name).exists()
                else -> false
            }
        }

    private fun providerFolder(tree: Uri, name: String): Boolean {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        return resolver.query(children, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(0) == name && cursor.getString(1) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    return@use true
                }
            }
            false
        } ?: false
    }
}

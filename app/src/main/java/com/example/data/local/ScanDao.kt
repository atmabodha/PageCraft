package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ScanDao {
    @Transaction
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeAllDocumentsWithPages(): Flow<List<DocumentWithPages>>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :documentId")
    fun observeDocumentWithPages(documentId: Long): Flow<DocumentWithPages?>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :documentId")
    suspend fun getDocumentWithPages(documentId: Long): DocumentWithPages?

    @Query("SELECT * FROM scan_pages WHERE documentId = :documentId ORDER BY orderIndex ASC, id ASC")
    suspend fun getPagesForDocument(documentId: Long): List<ScanPageEntity>

    @Query("SELECT * FROM scan_pages WHERE id = :pageId")
    suspend fun getPageById(pageId: Long): ScanPageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: DocumentEntity): Long

    @Update
    suspend fun updateDocument(document: DocumentEntity)

    @Query("UPDATE documents SET title = :title, updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun renameDocument(documentId: Long, title: String, updatedAt: Long)

    @Query("UPDATE documents SET folderTag = :folderTag, updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun updateFolderTag(documentId: Long, folderTag: String, updatedAt: Long)

    @Query(
        "UPDATE documents SET pageSize = :pageSize, quality = :quality, watermarkText = :watermarkText, showPageNumbers = :showPageNumbers, updatedAt = :updatedAt WHERE id = :documentId"
    )
    suspend fun updateExportSettings(
        documentId: Long,
        pageSize: String,
        quality: String,
        watermarkText: String,
        showPageNumbers: Boolean,
        updatedAt: Long
    )

    @Query("UPDATE documents SET lastPdfPath = :pdfPath, updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun updateLastPdfPath(documentId: Long, pdfPath: String, updatedAt: Long)

    @Query("UPDATE documents SET updatedAt = :updatedAt WHERE id = :documentId")
    suspend fun touchDocument(documentId: Long, updatedAt: Long)

    @Query("DELETE FROM documents WHERE id = :documentId")
    suspend fun deleteDocumentById(documentId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPage(page: ScanPageEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPages(pages: List<ScanPageEntity>)

    @Update
    suspend fun updatePage(page: ScanPageEntity)

    @Update
    suspend fun updatePages(pages: List<ScanPageEntity>)

    @Query("DELETE FROM scan_pages WHERE id = :pageId")
    suspend fun deletePageById(pageId: Long)

    @Query("SELECT * FROM saved_signatures ORDER BY createdAt DESC")
    fun observeSavedSignatures(): Flow<List<SavedSignatureEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSignature(signature: SavedSignatureEntity): Long

    @Query("DELETE FROM saved_signatures WHERE id = :signatureId")
    suspend fun deleteSignatureById(signatureId: Long)
}

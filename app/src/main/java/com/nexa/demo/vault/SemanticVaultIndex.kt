package com.nexa.demo.vault

import android.util.Log
import com.nexa.sdk.EmbedderWrapper
import com.nexa.sdk.bean.EmbeddingConfig
import java.io.File
import kotlin.math.sqrt

/**
 * On-device semantic retrieval over the Health Vault powered by EmbedGemma (EmbedderWrapper).
 * Indexes markdown chunks in `health_vault/` and retrieves top-k relevant context by cosine similarity.
 */
class SemanticVaultIndex {

    private data class IndexedChunk(
        val relativePath: String,
        val chunkIndex: Int,
        val text: String,
        val embedding: FloatArray
    )

    private var lastSignature: String = ""
    private var indexedChunks: List<IndexedChunk> = emptyList()

    companion object {
        private const val TAG = "SemanticVaultIndex"

        fun cosineSimilarity(a: FloatArray, b: FloatArray): Double {
            if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0.0
            var dot = 0.0
            var normA = 0.0
            var normB = 0.0
            for (i in a.indices) {
                val av = a[i].toDouble()
                val bv = b[i].toDouble()
                dot += av * bv
                normA += av * av
                normB += bv * bv
            }
            val denom = sqrt(normA) * sqrt(normB)
            return if (denom > 0.0) dot / denom else 0.0
        }
    }

    fun invalidate() {
        lastSignature = ""
        indexedChunks = emptyList()
    }

    /**
     * Ensures all current Health Vault markdown chunks are embedded using [embedder].
     * Re-indexes only when vault files change (added, modified, or removed).
     */
    suspend fun ensureIndexed(
        healthVaultDir: File,
        embedder: EmbedderWrapper
    ): Int {
        val files = VaultPipeline.listQueryableVaultFiles(healthVaultDir)
        val signature = files.joinToString("|") { "${it.name}:${it.lastModified()}:${it.length()}" }
        if (signature == lastSignature && indexedChunks.isNotEmpty()) {
            return indexedChunks.size
        }

        val chunks = VaultPipeline.chunkVaultFiles(healthVaultDir)
        if (chunks.isEmpty()) {
            indexedChunks = emptyList()
            lastSignature = signature
            return 0
        }

        val newIndexed = mutableListOf<IndexedChunk>()
        val batchSize = 8
        for (batchStart in chunks.indices step batchSize) {
            val batch = chunks.subList(batchStart, minOf(batchStart + batchSize, chunks.size))
            val texts = batch.map { "File: ${it.relativePath}\n${it.text}" }.toTypedArray()

            val result = embedder.embed(texts, EmbeddingConfig())
            result.onSuccess { embedResult ->
                val allEmbeddings = embedResult.embeddings
                if (batch.isNotEmpty() && allEmbeddings.size >= batch.size) {
                    val dim = allEmbeddings.size / batch.size
                    batch.forEachIndexed { idx, chunk ->
                        val start = idx * dim
                        val end = start + dim
                        if (end <= allEmbeddings.size) {
                            val vec = allEmbeddings.sliceArray(start until end)
                            newIndexed.add(
                                IndexedChunk(
                                    relativePath = chunk.relativePath,
                                    chunkIndex = chunk.chunkIndex,
                                    text = chunk.text,
                                    embedding = vec
                                )
                            )
                        }
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "Batch embedding failed: ${err.message}")
            }
        }

        if (newIndexed.isNotEmpty()) {
            indexedChunks = newIndexed
            lastSignature = signature
            Log.i(TAG, "Indexed ${newIndexed.size} vault chunks across ${files.size} files")
        }
        return indexedChunks.size
    }

    /**
     * Queries [embedder] for [query], scores all indexed vault chunks via cosine similarity,
     * and formats the top [topK] chunks into a grounded RAG context block.
     * Returns null if embedding fails or index is empty so caller can fall back cleanly.
     */
    suspend fun retrieveContext(
        query: String,
        healthVaultDir: File,
        embedder: EmbedderWrapper,
        topK: Int = 4,
        maxChars: Int = 3600
    ): String? {
        if (query.isBlank()) return null
        val count = ensureIndexed(healthVaultDir, embedder)
        if (count == 0) return null

        var queryEmbedding: FloatArray? = null
        embedder.embed(arrayOf(query), EmbeddingConfig()).onSuccess { res ->
            if (res.embeddings.isNotEmpty()) {
                queryEmbedding = res.embeddings
            }
        }.onFailure { err ->
            Log.w(TAG, "Query embedding failed: ${err.message}")
        }

        val qVec = queryEmbedding ?: return null

        val ranked = indexedChunks
            .map { chunk -> chunk to cosineSimilarity(qVec, chunk.embedding) }
            .sortedByDescending { it.second }
            .take(topK)

        if (ranked.isEmpty()) return null

        val sb = StringBuilder()
        sb.append("--- HEALTH VAULT (SEMANTIC RETRIEVAL) ---\n")
        var totalChars = 0
        for ((chunk, score) in ranked) {
            if (totalChars >= maxChars) break
            val header = "\n## FILE: ${chunk.relativePath} (relevance=${"%.2f".format(score)})\n"
            val remaining = maxChars - totalChars - header.length
            if (remaining <= 0) break
            val body = if (chunk.text.length > remaining) {
                chunk.text.substring(0, remaining) + "\n[...truncated]"
            } else {
                chunk.text
            }
            sb.append(header).append(body).append("\n")
            totalChars += header.length + body.length + 1
        }
        sb.append("--- END HEALTH VAULT ---\n")
        Log.d(TAG, "Semantic retrieval returned ${ranked.size} chunks ($totalChars chars)")
        return sb.toString()
    }
}

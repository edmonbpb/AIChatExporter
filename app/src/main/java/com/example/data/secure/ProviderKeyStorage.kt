package com.example.data.secure

/**
 * Wraps [KeyStorage] using opaque record names (`llm_key_<keyRecordId>`) so no provider name,
 * key prefix, suffix, or hash is ever stored alongside the secret.
 */
class ProviderKeyStorage(private val storage: KeyStorage) {

    val isEncrypted: Boolean
        get() = storage.isEncrypted

    /**
     * Writes [secret] (trimmed) under the opaque name for [keyRecordId], reads it back, and
     * returns true iff the read-back value equals the trimmed secret.
     */
    fun write(keyRecordId: String, secret: String): Boolean {
        val trimmed = secret.trim()
        if (trimmed.isBlank()) return false
        val name = opaqueName(keyRecordId)
        storage.write(name, trimmed)
        return storage.read(name) == trimmed
    }

    fun read(keyRecordId: String): String = storage.read(opaqueName(keyRecordId))

    fun delete(keyRecordId: String) {
        storage.write(opaqueName(keyRecordId), "")
    }

    companion object {
        fun opaqueName(keyRecordId: String): String = "llm_key_$keyRecordId"
    }
}

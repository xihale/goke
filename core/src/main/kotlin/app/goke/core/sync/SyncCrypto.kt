package app.goke.core.sync

import app.goke.core.export.ExportBundle
import app.goke.core.model.MAX_ATTACHMENT_BYTES
import app.goke.core.util.MintJson
import kotlinx.serialization.Serializable
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class SyncCryptoErrorCode {
    PASSPHRASE_REQUIRED,
    ENCRYPTION_REQUIRED,
    WRONG_PASSPHRASE_OR_CORRUPTED,
    UNSUPPORTED_FORMAT,
    INVALID_PAYLOAD,
}

class SyncCryptoException(
    val code: SyncCryptoErrorCode,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Pre-derived AES-256 key and salt metadata for encrypting a batch of attachment blobs
 * within a single sync pass without repeating PBKDF2 key derivation per file.
 */
class SyncDerivedKey internal constructor(
    internal val secretKey: SecretKeySpec,
    val saltBase64: String,
    val iterations: Int,
)

/**
 * Versioned client-side encryption envelope stored on WebDAV hosts.
 * Only opaque ciphertext and minimal non-sensitive KDF/cipher metadata leave the device.
 */
@Serializable
data class SyncEnvelope(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val encrypted: Boolean = true,
    val kdf: String = KDF_PBKDF2_SHA256,
    val iterations: Int = DEFAULT_ITERATIONS,
    val salt: String,
    val cipher: String = CIPHER_AES_256_GCM,
    val nonce: String,
    val ciphertext: String,
) {
    companion object {
        const val FORMAT = "goke-webdav-sync"
        const val VERSION = 1
        const val KDF_PBKDF2_SHA256 = "PBKDF2-HMAC-SHA256"
        const val CIPHER_AES_256_GCM = "AES-256-GCM"
        const val DEFAULT_ITERATIONS = 100_000
        const val MIN_ITERATIONS = 10_000
        const val MAX_ITERATIONS = 1_000_000
        const val SALT_BYTES = 16
        const val NONCE_BYTES = 12
        const val KEY_BITS = 256
        const val TAG_BITS = 128
        internal val AAD_BYTES: ByteArray = "goke-webdav-sync:v1".toByteArray(Charsets.UTF_8)
    }
}

private class NonClosingOutputStream(
    out: OutputStream,
) : FilterOutputStream(out) {
    override fun write(
        b: ByteArray,
        off: Int,
        len: Int,
    ) {
        out.write(b, off, len)
    }

    override fun close() {
        out.flush()
    }
}

/**
 * Cross-platform AES-256-GCM + PBKDF2-HMAC-SHA256 codec for `ExportBundle` WebDAV snapshots.
 * Wire-compatible with iOS `SyncCrypto.swift`.
 */
object SyncCrypto {
    private val random = SecureRandom()
    private const val GCM_TAG_BYTES = SyncEnvelope.TAG_BITS / 8
    private const val STREAM_CHUNK_BYTES = 64 * 1024
    private const val MAX_METADATA_STRING_CHARS = 1024
    private const val MAX_SKIP_DEPTH = 32
    internal const val MAX_CACHED_DERIVED_KEYS = 32
    private const val SALT_B64_LENGTH = ((SyncEnvelope.SALT_BYTES + 2) / 3) * 4
    private const val NONCE_B64_LENGTH = ((SyncEnvelope.NONCE_BYTES + 2) / 3) * 4
    private val MAX_ATTACHMENT_BASE64_CHARS: Long = ((MAX_ATTACHMENT_BYTES + GCM_TAG_BYTES + 2L) / 3L) * 4L
    private val MAX_ATTACHMENT_CIPHER_BYTES: Long = MAX_ATTACHMENT_BYTES + GCM_TAG_BYTES

    private data class DerivedKeyCacheKey(
        val passphraseSha256: String,
        val saltBase64: String,
        val iterations: Int,
    )

    private val keyCacheLock = Any()
    private var keyCacheGeneration = 0L
    private val derivedKeyCache =
        object : LinkedHashMap<DerivedKeyCacheKey, SecretKeySpec>(MAX_CACHED_DERIVED_KEYS + 1, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<DerivedKeyCacheKey, SecretKeySpec>): Boolean = size > MAX_CACHED_DERIVED_KEYS
        }

    @Volatile
    var onPbkdf2DerivedForTest: (() -> Unit)? = null

    fun clearKeyCache() {
        synchronized(keyCacheLock) {
            keyCacheGeneration++
            derivedKeyCache.clear()
        }
    }

    fun keyCacheSizeForTest(): Int = synchronized(keyCacheLock) { derivedKeyCache.size }

    fun encodeBundle(
        bundle: ExportBundle,
        passphrase: String?,
        iterations: Int = SyncEnvelope.DEFAULT_ITERATIONS,
    ): ByteArray {
        val plainJson = bundle.toJson(pretty = false)
        val trimmedPassphrase =
            passphrase?.takeIf { it.isNotEmpty() }
                ?: return plainJson.toByteArray(Charsets.UTF_8)
        val salt = ByteArray(SyncEnvelope.SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(SyncEnvelope.NONCE_BYTES).also(random::nextBytes)
        val envelope = encryptBytes(plainJson.toByteArray(Charsets.UTF_8), trimmedPassphrase, salt, nonce, iterations)
        return MintJson.encodeToString(SyncEnvelope.serializer(), envelope).toByteArray(Charsets.UTF_8)
    }

    /**
     * Encrypts [bundle] into a `SyncEnvelope` v1 JSON payload using a pre-derived [derivedKey]
     * (reusing its salt and PBKDF2 key while generating a fresh random 12-byte AES-GCM nonce).
     */
    fun encodeBundle(
        bundle: ExportBundle,
        derivedKey: SyncDerivedKey,
    ): ByteArray {
        val plainJson = bundle.toJson(pretty = false)
        val nonce = ByteArray(SyncEnvelope.NONCE_BYTES).also(random::nextBytes)
        val envelope = encryptBytes(plainJson.toByteArray(Charsets.UTF_8), derivedKey, nonce)
        return MintJson.encodeToString(SyncEnvelope.serializer(), envelope).toByteArray(Charsets.UTF_8)
    }

    private data class EnvelopeHeaderProbe(
        val format: String?,
        val encrypted: Boolean,
    ) {
        val isEncryptedEnvelope: Boolean
            get() = format == SyncEnvelope.FORMAT && encrypted
    }

    fun decodeBundle(
        payload: ByteArray,
        passphrase: String?,
    ): ExportBundle {
        val header = probeEnvelopeHeader(payload)
        if (header.isEncryptedEnvelope) {
            val text = payload.toString(Charsets.UTF_8)
            val envelope =
                runCatching { MintJson.decodeFromString(SyncEnvelope.serializer(), text) }
                    .getOrElse { e ->
                        throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Malformed encrypted sync envelope", e)
                    }
            val keyPass =
                passphrase?.takeIf { it.isNotEmpty() }
                    ?: throw SyncCryptoException(
                        SyncCryptoErrorCode.PASSPHRASE_REQUIRED,
                        "Remote snapshot is encrypted; passphrase required",
                    )
            val plainBytes = decryptBytes(envelope, keyPass)
            return runCatching { ExportBundle.fromJson(plainBytes.toString(Charsets.UTF_8)) }
                .getOrElse { e ->
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Decrypted snapshot JSON is invalid", e)
                }
        }
        if (!passphrase.isNullOrEmpty()) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.ENCRYPTION_REQUIRED,
                "Passphrase is configured; remote snapshot must be encrypted",
            )
        }
        val text = payload.toString(Charsets.UTF_8)
        return runCatching { ExportBundle.fromJson(text) }
            .getOrElse { e ->
                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid ExportBundle JSON", e)
            }
    }

    fun isEncryptedPayload(payload: ByteArray): Boolean = runCatching { probeEnvelopeHeader(payload).isEncryptedEnvelope }.getOrDefault(false)

    private fun probeEnvelopeHeader(payload: ByteArray): EnvelopeHeaderProbe {
        val reader =
            StreamingEnvelopeReader(
                input = ByteArrayInputStream(payload),
                bufferSize = minOf(STREAM_CHUNK_BYTES, payload.size.coerceAtLeast(1)),
            )
        reader.skipWhitespace()
        if (reader.nextByte() != '{'.code) {
            throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid sync payload JSON")
        }

        var format: String? = null
        var encrypted = false

        reader.skipWhitespace()
        var firstField = true
        while (true) {
            val peek = reader.peekByte()
            if (peek == '}'.code) {
                reader.nextByte()
                break
            }
            if (!firstField) {
                if (peek != ','.code) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid sync payload JSON")
                }
                reader.nextByte()
                reader.skipWhitespace()
            }
            firstField = false

            val key = reader.readJsonString(MAX_METADATA_STRING_CHARS)
            reader.skipWhitespace()
            if (reader.nextByte() != ':'.code) {
                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid sync payload JSON")
            }
            reader.skipWhitespace()

            when (key) {
                "format" -> {
                    format =
                        if (reader.peekByte() == '"'.code) {
                            reader.readJsonString(MAX_METADATA_STRING_CHARS)
                        } else {
                            reader.skipJsonValue(0)
                            null
                        }
                }

                "encrypted" -> {
                    encrypted =
                        when (reader.peekByte()) {
                            't'.code, 'f'.code -> {
                                reader.readNullableJsonBoolean() == true
                            }

                            else -> {
                                reader.skipJsonValue(0)
                                false
                            }
                        }
                }

                else -> {
                    reader.skipJsonValue(0)
                }
            }
            reader.skipWhitespace()
        }

        reader.skipWhitespace()
        if (reader.peekByte() != -1) {
            throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid sync payload JSON")
        }

        return EnvelopeHeaderProbe(format = format, encrypted = encrypted)
    }

    /**
     * Exact UTF-8 byte length of the `SyncEnvelope` v1 JSON produced by [encodeAttachmentBlobFromStream]
     * or [encodeAttachmentBlobToStream] for a plaintext payload of [plaintextSize] bytes.
     */
    fun encodedAttachmentBlobLength(
        plaintextSize: Int,
        iterations: Int = SyncEnvelope.DEFAULT_ITERATIONS,
    ): Long = encodedAttachmentBlobLength(plaintextSize.toLong(), iterations)

    /**
     * Exact UTF-8 byte length of the `SyncEnvelope` v1 JSON produced by [encodeAttachmentBlobFromStream]
     * or [encodeAttachmentBlobToStream] for a plaintext payload of [plaintextSize] bytes.
     */
    fun encodedAttachmentBlobLength(
        plaintextSize: Long,
        iterations: Int = SyncEnvelope.DEFAULT_ITERATIONS,
    ): Long {
        require(plaintextSize >= 0L) { "plaintextSize must be non-negative" }
        require(iterations in SyncEnvelope.MIN_ITERATIONS..SyncEnvelope.MAX_ITERATIONS) {
            "Iterations out of range: $iterations"
        }
        val prefixLength =
            """{"format":"${SyncEnvelope.FORMAT}","version":${SyncEnvelope.VERSION},"encrypted":true,"kdf":"${SyncEnvelope.KDF_PBKDF2_SHA256}","iterations":$iterations,"salt":""""
                .length +
                SALT_B64_LENGTH +
                """","cipher":"${SyncEnvelope.CIPHER_AES_256_GCM}","nonce":"""".length +
                NONCE_B64_LENGTH +
                """","ciphertext":"""".length
        val cipherBytes = plaintextSize + GCM_TAG_BYTES
        val cipherB64Length = ((cipherBytes + 2L) / 3L) * 4L
        return prefixLength.toLong() + cipherB64Length + 2L // closing `"}`
    }

    /**
     * Streams a `SyncEnvelope` v1 encrypted attachment blob directly from [input] to [output] in 64 KiB
     * chunks without allocating full-file plaintext or ciphertext `ByteArray` buffers.
     */
    fun encodeAttachmentBlobFromStream(
        input: InputStream,
        passphrase: String?,
        output: OutputStream,
        iterations: Int = SyncEnvelope.DEFAULT_ITERATIONS,
    ) {
        val keyPass =
            passphrase?.takeIf { it.isNotEmpty() }
                ?: throw SyncCryptoException(
                    SyncCryptoErrorCode.PASSPHRASE_REQUIRED,
                    "Passphrase is required to encrypt attachment blobs",
                )
        val derivedKey = deriveBatchKey(keyPass, iterations)
        encodeAttachmentBlobFromStream(input, derivedKey, output)
    }

    /**
     * Streams a `SyncEnvelope` v1 encrypted attachment blob directly from [input] to [output] in 64 KiB
     * chunks using a pre-derived [derivedKey] (reusing its salt and PBKDF2 key while generating a fresh
     * random 12-byte GCM nonce).
     */
    fun encodeAttachmentBlobFromStream(
        input: InputStream,
        derivedKey: SyncDerivedKey,
        output: OutputStream,
    ) {
        val nonce = ByteArray(SyncEnvelope.NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, derivedKey.secretKey, GCMParameterSpec(SyncEnvelope.TAG_BITS, nonce))
        cipher.updateAAD(SyncEnvelope.AAD_BYTES)

        val b64 = Base64.getEncoder()
        val nonceB64 = b64.encodeToString(nonce)
        val prefix =
            """{"format":"${SyncEnvelope.FORMAT}","version":${SyncEnvelope.VERSION},"encrypted":true,"kdf":"${SyncEnvelope.KDF_PBKDF2_SHA256}","iterations":${derivedKey.iterations},"salt":"${derivedKey.saltBase64}","cipher":"${SyncEnvelope.CIPHER_AES_256_GCM}","nonce":"$nonceB64","ciphertext":""""
        output.write(prefix.toByteArray(Charsets.US_ASCII))

        val plainBuf = ByteArray(STREAM_CHUNK_BYTES)
        var cipherBuf = ByteArray(cipher.getOutputSize(STREAM_CHUNK_BYTES))
        var totalPlain = 0L
        b64.wrap(NonClosingOutputStream(output)).use { b64Out ->
            while (true) {
                val n = input.read(plainBuf)
                if (n == -1) break
                if (n == 0) continue
                totalPlain += n.toLong()
                if (totalPlain > MAX_ATTACHMENT_BYTES) {
                    throw SyncCryptoException(
                        SyncCryptoErrorCode.INVALID_PAYLOAD,
                        "Attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
                    )
                }
                val needed = cipher.getOutputSize(n)
                if (needed > cipherBuf.size) {
                    cipherBuf = ByteArray(needed)
                }
                val produced = cipher.update(plainBuf, 0, n, cipherBuf, 0)
                if (produced > 0) {
                    b64Out.write(cipherBuf, 0, produced)
                }
            }
            val finalBytes = cipher.doFinal()
            if (finalBytes.isNotEmpty()) {
                b64Out.write(finalBytes)
            }
        }
        output.write(ENVELOPE_SUFFIX_BYTES)
        output.flush()
    }

    /**
     * Streams a `SyncEnvelope` v1 encrypted attachment blob directly to [output] without allocating
     * intermediate Base64 or JSON `String` copies of the ciphertext.
     */
    fun encodeAttachmentBlobToStream(
        plaintext: ByteArray,
        passphrase: String?,
        output: OutputStream,
        iterations: Int = SyncEnvelope.DEFAULT_ITERATIONS,
    ) {
        val keyPass =
            passphrase?.takeIf { it.isNotEmpty() }
                ?: throw SyncCryptoException(
                    SyncCryptoErrorCode.PASSPHRASE_REQUIRED,
                    "Passphrase is required to encrypt attachment blobs",
                )
        if (plaintext.size.toLong() > MAX_ATTACHMENT_BYTES) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.INVALID_PAYLOAD,
                "Attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
            )
        }
        val derivedKey = deriveBatchKey(keyPass, iterations)
        encodeAttachmentBlobToStream(plaintext, derivedKey, output)
    }

    /**
     * Streams a `SyncEnvelope` v1 encrypted attachment blob directly to [output] using a pre-derived
     * [derivedKey] (reusing its salt and PBKDF2 key while generating a fresh random 12-byte GCM nonce).
     */
    fun encodeAttachmentBlobToStream(
        plaintext: ByteArray,
        derivedKey: SyncDerivedKey,
        output: OutputStream,
    ) {
        if (plaintext.size.toLong() > MAX_ATTACHMENT_BYTES) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.INVALID_PAYLOAD,
                "Attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
            )
        }
        encodeAttachmentBlobFromStream(ByteArrayInputStream(plaintext), derivedKey, output)
    }

    /**
     * Encrypts a raw attachment binary using [SyncEnvelope] (PBKDF2-HMAC-SHA256 + AES-256-GCM).
     * Never allows empty passphrases or payloads exceeding [MAX_ATTACHMENT_BYTES] (20 MB).
     */
    fun encodeAttachmentBlob(
        plaintext: ByteArray,
        passphrase: String?,
        iterations: Int = SyncEnvelope.DEFAULT_ITERATIONS,
    ): ByteArray {
        val keyPass =
            passphrase?.takeIf { it.isNotEmpty() }
                ?: throw SyncCryptoException(
                    SyncCryptoErrorCode.PASSPHRASE_REQUIRED,
                    "Passphrase is required to encrypt attachment blobs",
                )
        if (plaintext.size.toLong() > MAX_ATTACHMENT_BYTES) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.INVALID_PAYLOAD,
                "Attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
            )
        }
        val expectedLength = encodedAttachmentBlobLength(plaintext.size, iterations).toInt()
        val out = ByteArrayOutputStream(expectedLength)
        encodeAttachmentBlobToStream(plaintext, keyPass, out, iterations)
        return out.toByteArray()
    }

    /**
     * Decrypts a [SyncEnvelope] v1 attachment blob incrementally from [input] into [output] without
     * materializing the Base64 `ciphertext` JSON string in heap. Callers must only commit [output]
     * (for example via a temporary file renamed atomically on success) after this function returns
     * normally, which guarantees AES-GCM tag verification succeeded.
     *
     * @return total plaintext bytes written to [output].
     */
    fun decodeAttachmentBlobToStream(
        input: InputStream,
        passphrase: String?,
        output: OutputStream,
        keyCache: ConcurrentHashMap<Pair<String, Int>, SecretKeySpec>? = null,
    ): Long {
        val keyPass =
            passphrase?.takeIf { it.isNotEmpty() }
                ?: throw SyncCryptoException(
                    SyncCryptoErrorCode.PASSPHRASE_REQUIRED,
                    "Passphrase is required to decrypt attachment blobs",
                )

        val reader = StreamingEnvelopeReader(input)
        reader.skipWhitespace()
        if (reader.nextByte() != '{'.code) {
            throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
        }

        var format: String? = null
        var version: Int? = null
        var encrypted: Boolean? = null
        var kdf: String? = null
        var iterations: Int? = null
        var saltB64: String? = null
        var cipherName: String? = null
        var nonceB64: String? = null

        var sawCiphertext = false
        var directCipher: Cipher? = null
        var directPlainBuf = ByteArray(0)
        var totalCipherBytes = 0L
        var totalPlainBytes = 0L
        var spillFile: File? = null

        try {
            reader.skipWhitespace()
            var firstField = true
            while (true) {
                val peek = reader.peekByte()
                if (peek == '}'.code) {
                    reader.nextByte()
                    break
                }
                if (!firstField) {
                    if (peek != ','.code) {
                        throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
                    }
                    reader.nextByte()
                    reader.skipWhitespace()
                }
                firstField = false

                val key = reader.readJsonString(MAX_METADATA_STRING_CHARS)
                reader.skipWhitespace()
                if (reader.nextByte() != ':'.code) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
                }
                reader.skipWhitespace()

                when (key) {
                    "format" -> {
                        format = reader.readNullableJsonString(MAX_METADATA_STRING_CHARS)
                    }

                    "version" -> {
                        version = reader.readNullableJsonInt()
                    }

                    "encrypted" -> {
                        encrypted = reader.readNullableJsonBoolean()
                    }

                    "kdf" -> {
                        kdf = reader.readNullableJsonString(MAX_METADATA_STRING_CHARS)
                    }

                    "iterations" -> {
                        iterations = reader.readNullableJsonInt()
                    }

                    "salt" -> {
                        saltB64 = reader.readNullableJsonString(MAX_METADATA_STRING_CHARS)
                    }

                    "cipher" -> {
                        cipherName = reader.readNullableJsonString(MAX_METADATA_STRING_CHARS)
                    }

                    "nonce" -> {
                        nonceB64 = reader.readNullableJsonString(MAX_METADATA_STRING_CHARS)
                    }

                    "ciphertext" -> {
                        if (reader.peekByte() == 'n'.code) {
                            reader.readJsonNull()
                            sawCiphertext = false
                        } else {
                            sawCiphertext = true
                            val allMetadataPresent =
                                format != null &&
                                    version != null &&
                                    encrypted != null &&
                                    kdf != null &&
                                    iterations != null &&
                                    saltB64 != null &&
                                    cipherName != null &&
                                    nonceB64 != null
                            if (allMetadataPresent && format == SyncEnvelope.FORMAT && encrypted == true) {
                                val cipher =
                                    initAttachmentDecryptCipher(
                                        format = format,
                                        version = version,
                                        kdf = kdf,
                                        iterations = iterations,
                                        saltB64 = saltB64,
                                        cipherName = cipherName,
                                        nonceB64 = nonceB64,
                                        passphrase = keyPass,
                                        keyCache = keyCache,
                                    )
                                directCipher = cipher
                                directPlainBuf = ByteArray(cipher.getOutputSize(STREAM_CHUNK_BYTES))
                                totalCipherBytes = 0L
                                totalPlainBytes = 0L
                                reader.streamCiphertextBase64 { decodedChunk ->
                                    totalCipherBytes += decodedChunk.size.toLong()
                                    if (totalCipherBytes > MAX_ATTACHMENT_CIPHER_BYTES) {
                                        throw SyncCryptoException(
                                            SyncCryptoErrorCode.INVALID_PAYLOAD,
                                            "Encrypted attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
                                        )
                                    }
                                    val needed = cipher.getOutputSize(decodedChunk.size)
                                    if (needed > directPlainBuf.size) {
                                        directPlainBuf = ByteArray(needed)
                                    }
                                    val produced = cipher.update(decodedChunk, 0, decodedChunk.size, directPlainBuf, 0)
                                    if (produced > 0) {
                                        totalPlainBytes += produced.toLong()
                                        if (totalPlainBytes > MAX_ATTACHMENT_BYTES) {
                                            throw SyncCryptoException(
                                                SyncCryptoErrorCode.INVALID_PAYLOAD,
                                                "Decrypted attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
                                            )
                                        }
                                        output.write(directPlainBuf, 0, produced)
                                    }
                                }
                            } else {
                                // Out-of-order JSON fields or non-encrypted/partial header: spill decoded
                                // ciphertext bytes to a bounded temp file without materializing a heap String.
                                spillFile?.delete()
                                val tmp = File.createTempFile("goke-ct-", ".tmp")
                                spillFile = tmp
                                totalCipherBytes = 0L
                                BufferedOutputStream(FileOutputStream(tmp)).use { spillOut ->
                                    reader.streamCiphertextBase64 { decodedChunk ->
                                        totalCipherBytes += decodedChunk.size.toLong()
                                        if (totalCipherBytes > MAX_ATTACHMENT_CIPHER_BYTES) {
                                            throw SyncCryptoException(
                                                SyncCryptoErrorCode.INVALID_PAYLOAD,
                                                "Encrypted attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
                                            )
                                        }
                                        spillOut.write(decodedChunk)
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        reader.skipJsonValue(0)
                    }
                }
                reader.skipWhitespace()
            }

            reader.skipWhitespace()
            if (reader.peekByte() != -1) {
                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
            }

            if (format != SyncEnvelope.FORMAT || encrypted != true) {
                throw SyncCryptoException(
                    SyncCryptoErrorCode.ENCRYPTION_REQUIRED,
                    "Remote attachment blob must be encrypted",
                )
            }
            val finalSalt = saltB64
            val finalNonce = nonceB64
            if (finalSalt == null || finalNonce == null || !sawCiphertext) {
                throw SyncCryptoException(
                    SyncCryptoErrorCode.INVALID_PAYLOAD,
                    "Malformed encrypted attachment envelope",
                )
            }
            if (totalCipherBytes < GCM_TAG_BYTES) {
                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid salt/nonce/ciphertext length")
            }

            val activeCipher = directCipher
            if (activeCipher != null) {
                val finalPlain = finishGcmDecrypt(activeCipher)
                if (finalPlain.isNotEmpty()) {
                    totalPlainBytes += finalPlain.size.toLong()
                    if (totalPlainBytes > MAX_ATTACHMENT_BYTES) {
                        throw SyncCryptoException(
                            SyncCryptoErrorCode.INVALID_PAYLOAD,
                            "Decrypted attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
                        )
                    }
                    output.write(finalPlain)
                }
                output.flush()
                return totalPlainBytes
            }

            val cipher =
                initAttachmentDecryptCipher(
                    format = format,
                    version = version ?: SyncEnvelope.VERSION,
                    kdf = kdf ?: SyncEnvelope.KDF_PBKDF2_SHA256,
                    iterations = iterations ?: SyncEnvelope.DEFAULT_ITERATIONS,
                    saltB64 = finalSalt,
                    cipherName = cipherName ?: SyncEnvelope.CIPHER_AES_256_GCM,
                    nonceB64 = finalNonce,
                    passphrase = keyPass,
                    keyCache = keyCache,
                )
            val tmpFile = spillFile ?: throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Malformed encrypted attachment envelope")
            val readBuf = ByteArray(STREAM_CHUNK_BYTES)
            var outBuf = ByteArray(cipher.getOutputSize(STREAM_CHUNK_BYTES))
            var writtenPlain = 0L
            FileInputStream(tmpFile).use { ctIn ->
                while (true) {
                    val n = ctIn.read(readBuf)
                    if (n == -1) break
                    if (n == 0) continue
                    val needed = cipher.getOutputSize(n)
                    if (needed > outBuf.size) {
                        outBuf = ByteArray(needed)
                    }
                    val produced = cipher.update(readBuf, 0, n, outBuf, 0)
                    if (produced > 0) {
                        writtenPlain += produced.toLong()
                        if (writtenPlain > MAX_ATTACHMENT_BYTES) {
                            throw SyncCryptoException(
                                SyncCryptoErrorCode.INVALID_PAYLOAD,
                                "Decrypted attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
                            )
                        }
                        output.write(outBuf, 0, produced)
                    }
                }
            }
            val finalPlain = finishGcmDecrypt(cipher)
            if (finalPlain.isNotEmpty()) {
                writtenPlain += finalPlain.size.toLong()
                if (writtenPlain > MAX_ATTACHMENT_BYTES) {
                    throw SyncCryptoException(
                        SyncCryptoErrorCode.INVALID_PAYLOAD,
                        "Decrypted attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
                    )
                }
                output.write(finalPlain)
            }
            output.flush()
            return writtenPlain
        } finally {
            spillFile?.delete()
        }
    }

    private fun initAttachmentDecryptCipher(
        format: String,
        version: Int,
        kdf: String,
        iterations: Int,
        saltB64: String,
        cipherName: String,
        nonceB64: String,
        passphrase: String,
        keyCache: ConcurrentHashMap<Pair<String, Int>, SecretKeySpec>?,
    ): Cipher {
        if (format != SyncEnvelope.FORMAT ||
            version != SyncEnvelope.VERSION ||
            kdf != SyncEnvelope.KDF_PBKDF2_SHA256 ||
            cipherName != SyncEnvelope.CIPHER_AES_256_GCM
        ) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.UNSUPPORTED_FORMAT,
                "Unsupported sync envelope format or version ($format v$version)",
            )
        }
        if (iterations !in SyncEnvelope.MIN_ITERATIONS..SyncEnvelope.MAX_ITERATIONS) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.UNSUPPORTED_FORMAT,
                "Unsupported KDF iteration count: $iterations",
            )
        }
        val b64 = Base64.getDecoder()
        val salt =
            runCatching { b64.decode(saltB64) }
                .getOrElse { throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid base64 salt", it) }
        val nonce =
            runCatching { b64.decode(nonceB64) }
                .getOrElse { throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid base64 nonce", it) }
        if (salt.size != SyncEnvelope.SALT_BYTES || nonce.size != SyncEnvelope.NONCE_BYTES) {
            throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid salt/nonce/ciphertext length")
        }
        val key =
            if (keyCache != null) {
                val cacheKey = Base64.getEncoder().encodeToString(salt) to iterations
                keyCache.computeIfAbsent(cacheKey) { deriveKey(passphrase, salt, iterations) }
            } else {
                getOrDeriveCachedKey(passphrase, salt, iterations)
            }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(SyncEnvelope.TAG_BITS, nonce))
        cipher.updateAAD(SyncEnvelope.AAD_BYTES)
        return cipher
    }

    private fun finishGcmDecrypt(cipher: Cipher): ByteArray =
        try {
            cipher.doFinal()
        } catch (e: AEADBadTagException) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED,
                "Wrong sync passphrase or corrupted ciphertext",
                e,
            )
        } catch (e: GeneralSecurityException) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED,
                "Decryption failed",
                e,
            )
        }

    /**
     * Decrypts a [SyncEnvelope]-wrapped attachment binary directly from [input] without building an
     * intermediate `JsonObject` DOM tree, and enforces [MAX_ATTACHMENT_BYTES] (20 MB).
     */
    fun decodeAttachmentBlob(
        input: InputStream,
        passphrase: String?,
    ): ByteArray = decodeAttachmentBlob(input, passphrase, keyCache = null)

    /**
     * Decrypts a [SyncEnvelope]-wrapped attachment binary directly from [input], reusing PBKDF2 keys
     * cached by `(salt, iterations)` in [keyCache] for the duration of a single sync pass.
     */
    fun decodeAttachmentBlob(
        input: InputStream,
        passphrase: String?,
        keyCache: ConcurrentHashMap<Pair<String, Int>, SecretKeySpec>?,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        decodeAttachmentBlobToStream(input, passphrase, out, keyCache)
        return out.toByteArray()
    }

    /**
     * Decrypts a [SyncEnvelope]-wrapped attachment binary and enforces [MAX_ATTACHMENT_BYTES] (20 MB).
     */
    fun decodeAttachmentBlob(
        payload: ByteArray,
        passphrase: String?,
    ): ByteArray = decodeAttachmentBlob(ByteArrayInputStream(payload), passphrase, keyCache = null)

    /**
     * Decrypts a [SyncEnvelope]-wrapped attachment binary, reusing PBKDF2 keys cached by
     * `(salt, iterations)` in [keyCache] for the duration of a single sync pass.
     */
    fun decodeAttachmentBlob(
        payload: ByteArray,
        passphrase: String?,
        keyCache: ConcurrentHashMap<Pair<String, Int>, SecretKeySpec>?,
    ): ByteArray = decodeAttachmentBlob(ByteArrayInputStream(payload), passphrase, keyCache)

    private val ENVELOPE_SUFFIX_BYTES: ByteArray = "\"}".toByteArray(Charsets.US_ASCII)

    internal fun encryptBytes(
        plaintext: ByteArray,
        passphrase: String,
        salt: ByteArray,
        nonce: ByteArray,
        iterations: Int = SyncEnvelope.DEFAULT_ITERATIONS,
    ): SyncEnvelope {
        require(salt.size == SyncEnvelope.SALT_BYTES) { "Salt must be ${SyncEnvelope.SALT_BYTES} bytes" }
        require(nonce.size == SyncEnvelope.NONCE_BYTES) { "Nonce must be ${SyncEnvelope.NONCE_BYTES} bytes" }
        require(iterations in SyncEnvelope.MIN_ITERATIONS..SyncEnvelope.MAX_ITERATIONS) {
            "Iterations out of range: $iterations"
        }
        val key = deriveKey(passphrase, salt, iterations)
        val derivedKey =
            SyncDerivedKey(
                secretKey = key,
                saltBase64 = Base64.getEncoder().encodeToString(salt),
                iterations = iterations,
            )
        return encryptBytes(plaintext, derivedKey, nonce)
    }

    internal fun encryptBytes(
        plaintext: ByteArray,
        derivedKey: SyncDerivedKey,
        nonce: ByteArray,
    ): SyncEnvelope {
        require(nonce.size == SyncEnvelope.NONCE_BYTES) { "Nonce must be ${SyncEnvelope.NONCE_BYTES} bytes" }
        require(derivedKey.iterations in SyncEnvelope.MIN_ITERATIONS..SyncEnvelope.MAX_ITERATIONS) {
            "Iterations out of range: ${derivedKey.iterations}"
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, derivedKey.secretKey, GCMParameterSpec(SyncEnvelope.TAG_BITS, nonce))
        cipher.updateAAD(SyncEnvelope.AAD_BYTES)
        val ciphertext = cipher.doFinal(plaintext)
        val b64 = Base64.getEncoder()
        return SyncEnvelope(
            format = SyncEnvelope.FORMAT,
            version = SyncEnvelope.VERSION,
            encrypted = true,
            kdf = SyncEnvelope.KDF_PBKDF2_SHA256,
            iterations = derivedKey.iterations,
            salt = derivedKey.saltBase64,
            cipher = SyncEnvelope.CIPHER_AES_256_GCM,
            nonce = b64.encodeToString(nonce),
            ciphertext = b64.encodeToString(ciphertext),
        )
    }

    internal fun decryptBytes(
        envelope: SyncEnvelope,
        passphrase: String,
        keyCache: ConcurrentHashMap<Pair<String, Int>, SecretKeySpec>? = null,
    ): ByteArray {
        if (envelope.format != SyncEnvelope.FORMAT ||
            envelope.version != SyncEnvelope.VERSION ||
            envelope.kdf != SyncEnvelope.KDF_PBKDF2_SHA256 ||
            envelope.cipher != SyncEnvelope.CIPHER_AES_256_GCM
        ) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.UNSUPPORTED_FORMAT,
                "Unsupported sync envelope format or version (${envelope.format} v${envelope.version})",
            )
        }
        if (envelope.iterations !in SyncEnvelope.MIN_ITERATIONS..SyncEnvelope.MAX_ITERATIONS) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.UNSUPPORTED_FORMAT,
                "Unsupported KDF iteration count: ${envelope.iterations}",
            )
        }
        val b64 = Base64.getDecoder()
        val salt =
            runCatching { b64.decode(envelope.salt) }
                .getOrElse { throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid base64 salt", it) }
        val nonce =
            runCatching { b64.decode(envelope.nonce) }
                .getOrElse { throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid base64 nonce", it) }
        val ciphertext =
            runCatching { b64.decode(envelope.ciphertext) }
                .getOrElse { throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid base64 ciphertext", it) }
        if (salt.size != SyncEnvelope.SALT_BYTES || nonce.size != SyncEnvelope.NONCE_BYTES || ciphertext.size < 16) {
            throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid salt/nonce/ciphertext length")
        }
        val key =
            if (keyCache != null) {
                val cacheKey = Base64.getEncoder().encodeToString(salt) to envelope.iterations
                keyCache.computeIfAbsent(cacheKey) { deriveKey(passphrase, salt, envelope.iterations) }
            } else {
                getOrDeriveCachedKey(passphrase, salt, envelope.iterations)
            }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(SyncEnvelope.TAG_BITS, nonce))
            cipher.updateAAD(SyncEnvelope.AAD_BYTES)
            cipher.doFinal(ciphertext)
        } catch (e: AEADBadTagException) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED,
                "Wrong sync passphrase or corrupted ciphertext",
                e,
            )
        } catch (e: GeneralSecurityException) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.WRONG_PASSPHRASE_OR_CORRUPTED,
                "Decryption failed",
                e,
            )
        }
    }

    /**
     * Derives a single AES-256 key with a fresh random 16-byte salt for encrypting a batch
     * of attachment blobs within one sync pass.
     */
    fun deriveBatchKey(
        passphrase: String?,
        iterations: Int = SyncEnvelope.DEFAULT_ITERATIONS,
    ): SyncDerivedKey {
        val keyPass =
            passphrase?.takeIf { it.isNotEmpty() }
                ?: throw SyncCryptoException(
                    SyncCryptoErrorCode.PASSPHRASE_REQUIRED,
                    "Passphrase is required to encrypt attachment blobs",
                )
        require(iterations in SyncEnvelope.MIN_ITERATIONS..SyncEnvelope.MAX_ITERATIONS) {
            "Iterations out of range: $iterations"
        }
        val salt = ByteArray(SyncEnvelope.SALT_BYTES).also(random::nextBytes)
        val key = deriveKey(keyPass, salt, iterations)
        return SyncDerivedKey(
            secretKey = key,
            saltBase64 = Base64.getEncoder().encodeToString(salt),
            iterations = iterations,
        )
    }

    private fun hashPassphrase(passphrase: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(passphrase.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest)
    }

    private fun getOrDeriveCachedKey(
        passphrase: String,
        salt: ByteArray,
        iterations: Int,
    ): SecretKeySpec {
        val cacheKey =
            DerivedKeyCacheKey(
                passphraseSha256 = hashPassphrase(passphrase),
                saltBase64 = Base64.getEncoder().encodeToString(salt),
                iterations = iterations,
            )
        val generation =
            synchronized(keyCacheLock) {
                derivedKeyCache[cacheKey]?.let { return it }
                keyCacheGeneration
            }
        val derived = deriveKey(passphrase, salt, iterations)
        synchronized(keyCacheLock) {
            if (keyCacheGeneration == generation) {
                derivedKeyCache[cacheKey] = derived
            }
        }
        return derived
    }

    internal fun deriveKey(
        passphrase: String,
        salt: ByteArray,
        iterations: Int,
    ): SecretKeySpec {
        onPbkdf2DerivedForTest?.invoke()
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, SyncEnvelope.KEY_BITS)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val keyBytes = factory.generateSecret(spec).encoded
            return SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private class StreamingEnvelopeReader(
        private val input: InputStream,
        bufferSize: Int = STREAM_CHUNK_BYTES,
    ) {
        private val buf = ByteArray(bufferSize)
        private var bufPos = 0
        private var bufLen = 0
        private var eof = false

        private fun refill(): Boolean {
            if (eof) return false
            bufPos = 0
            val n = input.read(buf)
            if (n <= 0) {
                bufLen = 0
                eof = true
                return false
            }
            bufLen = n
            return true
        }

        fun peekByte(): Int {
            if (bufPos >= bufLen && !refill()) return -1
            return buf[bufPos].toInt() and 0xFF
        }

        fun nextByte(): Int {
            if (bufPos >= bufLen && !refill()) return -1
            return buf[bufPos++].toInt() and 0xFF
        }

        fun skipWhitespace() {
            while (true) {
                when (peekByte()) {
                    ' '.code, '\t'.code, '\r'.code, '\n'.code -> nextByte()
                    else -> return
                }
            }
        }

        fun readJsonNull() {
            expectLiteral("null")
        }

        fun readNullableJsonString(maxLen: Int): String? {
            if (peekByte() == 'n'.code) {
                readJsonNull()
                return null
            }
            return readJsonString(maxLen)
        }

        fun readNullableJsonInt(): Int? {
            if (peekByte() == 'n'.code) {
                readJsonNull()
                return null
            }
            val sb = StringBuilder(16)
            if (peekByte() == '-'.code) {
                sb.append(nextByte().toChar())
            }
            var digits = 0
            while (true) {
                val b = peekByte()
                if (b in '0'.code..'9'.code) {
                    sb.append(nextByte().toChar())
                    digits++
                    if (digits > 12) {
                        throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid integer in encrypted attachment JSON")
                    }
                } else {
                    break
                }
            }
            if (digits == 0) {
                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid integer in encrypted attachment JSON")
            }
            return sb.toString().toIntOrNull()
                ?: throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid integer in encrypted attachment JSON")
        }

        fun readNullableJsonBoolean(): Boolean? =
            when (peekByte()) {
                'n'.code -> {
                    readJsonNull()
                    null
                }

                't'.code -> {
                    expectLiteral("true")
                    true
                }

                'f'.code -> {
                    expectLiteral("false")
                    false
                }

                else -> {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid boolean in encrypted attachment JSON")
                }
            }

        fun readJsonString(maxLen: Int): String {
            if (nextByte() != '"'.code) {
                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
            }
            val sb = StringBuilder()
            while (true) {
                val b = nextByte()
                if (b == -1) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Unterminated string in encrypted attachment JSON")
                }
                if (b == '"'.code) {
                    return sb.toString()
                }
                if (b < 0x20) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid control character in JSON string")
                }
                if (b == '\\'.code) {
                    val esc = nextByte()
                    val ch =
                        when (esc) {
                            '"'.code -> '"'
                            '\\'.code -> '\\'
                            '/'.code -> '/'
                            'b'.code -> '\b'
                            'f'.code -> '\u000C'
                            'n'.code -> '\n'
                            'r'.code -> '\r'
                            't'.code -> '\t'
                            'u'.code -> readHexUnicode()
                            else -> throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid JSON escape")
                        }
                    sb.append(ch)
                } else if (b < 0x80) {
                    sb.append(b.toChar())
                } else {
                    // Decode UTF-8 multi-byte sequence for non-ASCII strings
                    val utf8 = ByteArrayOutputStream(8)
                    utf8.write(b)
                    val remaining =
                        when {
                            (b and 0xE0) == 0xC0 -> 1
                            (b and 0xF0) == 0xE0 -> 2
                            (b and 0xF8) == 0xF0 -> 3
                            else -> throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid UTF-8 in JSON string")
                        }
                    repeat(remaining) {
                        val cont = nextByte()
                        if (cont == -1 || (cont and 0xC0) != 0x80) {
                            throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid UTF-8 in JSON string")
                        }
                        utf8.write(cont)
                    }
                    sb.append(utf8.toString(Charsets.UTF_8.name()))
                }
                if (sb.length > maxLen) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Envelope metadata field exceeds maximum length")
                }
            }
        }

        fun streamCiphertextBase64(onDecodedChunk: (ByteArray) -> Unit) {
            if (nextByte() != '"'.code) {
                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid ciphertext field in encrypted attachment JSON")
            }
            val b64Decoder = Base64.getDecoder()
            val b64Buf = ByteArray(STREAM_CHUNK_BYTES)
            var pos = 0
            var totalB64Chars = 0L

            while (true) {
                var b = nextByte()
                if (b == -1) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Unterminated ciphertext in encrypted attachment JSON")
                }
                if (b == '"'.code) {
                    break
                }
                if (b == '\\'.code) {
                    val esc = nextByte()
                    if (esc != '/'.code) {
                        throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid base64 ciphertext")
                    }
                    b = '/'.code
                }
                if (!isBase64Char(b)) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid base64 ciphertext")
                }
                totalB64Chars++
                if (totalB64Chars > MAX_ATTACHMENT_BASE64_CHARS) {
                    throw SyncCryptoException(
                        SyncCryptoErrorCode.INVALID_PAYLOAD,
                        "Encrypted attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
                    )
                }
                b64Buf[pos++] = b.toByte()
                if (pos == b64Buf.size) {
                    if (peekByte() != '"'.code) {
                        if (b64Buf[pos - 1] == '='.code.toByte()) {
                            throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid base64 ciphertext")
                        }
                        val decoded =
                            try {
                                b64Decoder.decode(b64Buf)
                            } catch (e: IllegalArgumentException) {
                                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid base64 ciphertext", e)
                            }
                        onDecodedChunk(decoded)
                        pos = 0
                    }
                }
            }

            if (pos > 0) {
                val tail = if (pos == b64Buf.size) b64Buf else b64Buf.copyOf(pos)
                val decoded =
                    try {
                        b64Decoder.decode(tail)
                    } catch (e: IllegalArgumentException) {
                        throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid base64 ciphertext", e)
                    }
                onDecodedChunk(decoded)
            }
        }

        fun skipJsonValue(depth: Int) {
            if (depth > MAX_SKIP_DEPTH) {
                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "JSON nesting depth exceeded")
            }
            skipWhitespace()
            when (val b = peekByte()) {
                '"'.code -> {
                    skipJsonString()
                }

                '{'.code -> {
                    nextByte()
                    skipWhitespace()
                    if (peekByte() == '}'.code) {
                        nextByte()
                        return
                    }
                    while (true) {
                        skipJsonString()
                        skipWhitespace()
                        if (nextByte() != ':'.code) {
                            throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
                        }
                        skipJsonValue(depth + 1)
                        skipWhitespace()
                        when (nextByte()) {
                            ','.code -> skipWhitespace()
                            '}'.code -> return
                            else -> throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
                        }
                    }
                }

                '['.code -> {
                    nextByte()
                    skipWhitespace()
                    if (peekByte() == ']'.code) {
                        nextByte()
                        return
                    }
                    while (true) {
                        skipJsonValue(depth + 1)
                        skipWhitespace()
                        when (nextByte()) {
                            ','.code -> skipWhitespace()
                            ']'.code -> return
                            else -> throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
                        }
                    }
                }

                't'.code -> {
                    expectLiteral("true")
                }

                'f'.code -> {
                    expectLiteral("false")
                }

                'n'.code -> {
                    expectLiteral("null")
                }

                '-'.code, in '0'.code..'9'.code -> {
                    skipJsonNumber()
                }

                else -> {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
                }
            }
        }

        private fun skipJsonString() {
            if (nextByte() != '"'.code) {
                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
            }
            var chars = 0L
            while (true) {
                val b = nextByte()
                if (b == -1 || b < 0x20) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
                }
                if (b == '"'.code) return
                if (b == '\\'.code) {
                    val esc = nextByte()
                    if (esc == -1) {
                        throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
                    }
                    if (esc == 'u'.code) {
                        readHexUnicode()
                    }
                }
                chars++
                if (chars > MAX_ATTACHMENT_BASE64_CHARS) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "JSON string exceeds maximum length")
                }
            }
        }

        private fun skipJsonNumber() {
            if (peekByte() == '-'.code) nextByte()
            var digits = 0
            while (peekByte() in '0'.code..'9'.code) {
                nextByte()
                digits++
            }
            if (digits == 0) {
                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid number in encrypted attachment JSON")
            }
            if (peekByte() == '.'.code) {
                nextByte()
                var fracDigits = 0
                while (peekByte() in '0'.code..'9'.code) {
                    nextByte()
                    fracDigits++
                }
                if (fracDigits == 0) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid number in encrypted attachment JSON")
                }
            }
            val exp = peekByte()
            if (exp == 'e'.code || exp == 'E'.code) {
                nextByte()
                val sign = peekByte()
                if (sign == '+'.code || sign == '-'.code) nextByte()
                var expDigits = 0
                while (peekByte() in '0'.code..'9'.code) {
                    nextByte()
                    expDigits++
                }
                if (expDigits == 0) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid number in encrypted attachment JSON")
                }
            }
        }

        private fun expectLiteral(literal: String) {
            for (ch in literal) {
                if (nextByte() != ch.code) {
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON")
                }
            }
        }

        private fun readHexUnicode(): Char {
            var codePoint = 0
            repeat(4) {
                val b = nextByte()
                val digit =
                    when (b) {
                        in '0'.code..'9'.code -> b - '0'.code
                        in 'a'.code..'f'.code -> b - 'a'.code + 10
                        in 'A'.code..'F'.code -> b - 'A'.code + 10
                        else -> throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid unicode escape in JSON")
                    }
                codePoint = (codePoint shl 4) or digit
            }
            return codePoint.toChar()
        }

        private fun isBase64Char(b: Int): Boolean =
            (b in 'A'.code..'Z'.code) ||
                (b in 'a'.code..'z'.code) ||
                (b in '0'.code..'9'.code) ||
                b == '+'.code ||
                b == '/'.code ||
                b == '='.code
    }
}

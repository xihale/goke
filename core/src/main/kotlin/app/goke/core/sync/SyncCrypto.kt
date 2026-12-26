package app.goke.core.sync

import app.goke.core.export.ExportBundle
import app.goke.core.model.MAX_ATTACHMENT_BYTES
import app.goke.core.util.MintJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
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

/**
 * Cross-platform AES-256-GCM + PBKDF2-HMAC-SHA256 codec for `ExportBundle` WebDAV snapshots.
 * Wire-compatible with iOS `SyncCrypto.swift`.
 */
object SyncCrypto {
    private val random = SecureRandom()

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

    fun decodeBundle(
        payload: ByteArray,
        passphrase: String?,
    ): ExportBundle {
        val text = payload.toString(Charsets.UTF_8)
        val root =
            runCatching { MintJson.parseToJsonElement(text).jsonObject }
                .getOrElse { e ->
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid sync payload JSON", e)
                }
        val format = root["format"]?.jsonPrimitive?.contentOrNull
        val encrypted = root["encrypted"]?.jsonPrimitive?.booleanOrNull == true
        if (format == SyncEnvelope.FORMAT && encrypted) {
            val envelope =
                runCatching { MintJson.decodeFromJsonElement(SyncEnvelope.serializer(), root) }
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
        return runCatching { ExportBundle.fromJson(text) }
            .getOrElse { e ->
                throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid ExportBundle JSON", e)
            }
    }

    fun isEncryptedPayload(payload: ByteArray): Boolean {
        val text = payload.toString(Charsets.UTF_8)
        val root = runCatching { MintJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return false
        return root["format"]?.jsonPrimitive?.contentOrNull == SyncEnvelope.FORMAT &&
            root["encrypted"]?.jsonPrimitive?.booleanOrNull == true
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
        val salt = ByteArray(SyncEnvelope.SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(SyncEnvelope.NONCE_BYTES).also(random::nextBytes)
        val envelope = encryptBytes(plaintext, keyPass, salt, nonce, iterations)
        return MintJson.encodeToString(SyncEnvelope.serializer(), envelope).toByteArray(Charsets.UTF_8)
    }

    /**
     * Decrypts a [SyncEnvelope]-wrapped attachment binary and enforces [MAX_ATTACHMENT_BYTES] (20 MB).
     */
    fun decodeAttachmentBlob(
        payload: ByteArray,
        passphrase: String?,
    ): ByteArray {
        val keyPass =
            passphrase?.takeIf { it.isNotEmpty() }
                ?: throw SyncCryptoException(
                    SyncCryptoErrorCode.PASSPHRASE_REQUIRED,
                    "Passphrase is required to decrypt attachment blobs",
                )
        val text = payload.toString(Charsets.UTF_8)
        val root =
            runCatching { MintJson.parseToJsonElement(text).jsonObject }
                .getOrElse { e ->
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Invalid encrypted attachment JSON", e)
                }
        val format = root["format"]?.jsonPrimitive?.contentOrNull
        val encrypted = root["encrypted"]?.jsonPrimitive?.booleanOrNull == true
        if (format != SyncEnvelope.FORMAT || !encrypted) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.ENCRYPTION_REQUIRED,
                "Remote attachment blob must be encrypted",
            )
        }
        val envelope =
            runCatching { MintJson.decodeFromJsonElement(SyncEnvelope.serializer(), root) }
                .getOrElse { e ->
                    throw SyncCryptoException(SyncCryptoErrorCode.INVALID_PAYLOAD, "Malformed encrypted attachment envelope", e)
                }
        val plain = decryptBytes(envelope, keyPass)
        if (plain.size.toLong() > MAX_ATTACHMENT_BYTES) {
            throw SyncCryptoException(
                SyncCryptoErrorCode.INVALID_PAYLOAD,
                "Decrypted attachment exceeds maximum allowed size ($MAX_ATTACHMENT_BYTES bytes)",
            )
        }
        return plain
    }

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
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(SyncEnvelope.TAG_BITS, nonce))
        cipher.updateAAD(SyncEnvelope.AAD_BYTES)
        val ciphertext = cipher.doFinal(plaintext)
        val b64 = Base64.getEncoder()
        return SyncEnvelope(
            format = SyncEnvelope.FORMAT,
            version = SyncEnvelope.VERSION,
            encrypted = true,
            kdf = SyncEnvelope.KDF_PBKDF2_SHA256,
            iterations = iterations,
            salt = b64.encodeToString(salt),
            cipher = SyncEnvelope.CIPHER_AES_256_GCM,
            nonce = b64.encodeToString(nonce),
            ciphertext = b64.encodeToString(ciphertext),
        )
    }

    internal fun decryptBytes(
        envelope: SyncEnvelope,
        passphrase: String,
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
        val key = deriveKey(passphrase, salt, envelope.iterations)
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

    internal fun deriveKey(
        passphrase: String,
        salt: ByteArray,
        iterations: Int,
    ): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, SyncEnvelope.KEY_BITS)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val keyBytes = factory.generateSecret(spec).encoded
            return SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}

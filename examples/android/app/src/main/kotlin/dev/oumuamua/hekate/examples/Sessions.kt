// SPDX-FileCopyrightText: 2026 Andrei Kochergin <andrei@oumuamua.dev>
// SPDX-FileCopyrightText: 2026 Oumuamua Labs <info@oumuamua.dev>
// SPDX-License-Identifier: MIT OR Apache-2.0

package dev.oumuamua.hekate.examples

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Log
import dev.oumuamua.hekate.HekateProver
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.PrivateKey
import java.security.ProviderException
import java.security.PublicKey
import java.security.Security
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAKeyGenParameterSpec
import java.time.Duration
import uniffi.example_prover.CodeRate
import uniffi.example_prover.MessageInputs
import uniffi.example_prover.MlDsaInputs
import uniffi.example_prover.Proof
import uniffi.example_prover.RsaInputs
import uniffi.example_prover.keccak256
import uniffi.example_prover.mldsaKeyHash
import uniffi.example_prover.verifyKeccak
import uniffi.example_prover.verifyMldsa
import uniffi.example_prover.verifyRsa
import uniffi.example_prover.verifySha256

private const val KEYSTORE = "AndroidKeyStore"
private const val LOG_TAG = "HekateExamples"

class SignerException(message: String) : Exception(message)

object Message {
    private const val DIGEST = "SHA-256"

    fun expand(seed: ByteArray, count: Int): ByteArray {
        val sha = MessageDigest.getInstance(DIGEST)
        val counter = ByteBuffer.allocate(Long.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        val message = ByteArray(count)

        var offset = 0
        var index = 0L

        while (offset < count) {
            sha.update(seed)
            sha.update(counter.putLong(0, index).array())

            val block = sha.digest()
            val take = minOf(block.size, count - offset)

            block.copyInto(message, offset, 0, take)

            offset += take
            index += 1
        }

        return message
    }

    fun sha256(message: ByteArray): ByteArray = MessageDigest.getInstance(DIGEST).digest(message)
}

interface StatementSession<Inputs> {
    val prover: HekateProver<Inputs, Proof, ProverToken>
    val keyStorage: String

    fun inputs(challenge: ByteArray): Inputs

    fun verify(proof: Proof, challenge: ByteArray): Duration
}

class KeccakSession(
    private val messageBytes: Int,
    private val codeRate: CodeRate,
) : StatementSession<MessageInputs> {
    override val prover = KeccakProver
    override val keyStorage = "none, the witness is a message"

    override fun inputs(challenge: ByteArray): MessageInputs =
        MessageInputs(message = Message.expand(challenge, messageBytes), codeRate = codeRate)

    override fun verify(proof: Proof, challenge: ByteArray): Duration =
        verifyKeccak(
            proof.programId,
            proof.proofBytes,
            keccak256(Message.expand(challenge, messageBytes)),
            messageBytes.toULong(),
            codeRate,
        )
}

class Sha256Session(
    private val messageBytes: Int,
    private val codeRate: CodeRate,
) : StatementSession<MessageInputs> {
    override val prover = Sha256Prover
    override val keyStorage = "none, the witness is a message"

    override fun inputs(challenge: ByteArray): MessageInputs =
        MessageInputs(message = Message.expand(challenge, messageBytes), codeRate = codeRate)

    override fun verify(proof: Proof, challenge: ByteArray): Duration =
        verifySha256(
            proof.programId,
            proof.proofBytes,
            Message.sha256(Message.expand(challenge, messageBytes)),
            messageBytes.toULong(),
            codeRate,
        )
}

class RsaSession(private val codeRate: CodeRate) : StatementSession<RsaInputs> {
    override val prover = RsaProver
    override val keyStorage: String

    private val key: PrivateKey
    private val modulus: ByteArray

    init {
        val pair = loadKeyPair(ALIAS) ?: generate()
        val publicKey = pair.public as? RSAPublicKey
            ?: throw SignerException("the Keystore returned a public key that is not RSA")

        if (publicKey.publicExponent != RSAKeyGenParameterSpec.F4) {
            throw SignerException("the public exponent is not 65537, the only one the statement proves")
        }

        key = pair.private
        modulus = unsignedBytes(publicKey)
        keyStorage = "Keystore, ${securityLevel(key)}"
    }

    override fun inputs(challenge: ByteArray): RsaInputs {
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(key)
            update(challenge)
            sign()
        }

        return RsaInputs(
            modulus = modulus,
            message = challenge,
            signature = signature,
            codeRate = codeRate,
        )
    }

    override fun verify(proof: Proof, challenge: ByteArray): Duration =
        verifyRsa(proof.programId, proof.proofBytes, modulus, codeRate)

    private fun generate(): KeyPair {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(RSAKeyGenParameterSpec(MODULUS_BITS, RSAKeyGenParameterSpec.F4))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
            .build()

        return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, KEYSTORE).run {
            initialize(spec)
            generateKeyPair()
        }
    }

    private fun unsignedBytes(publicKey: RSAPublicKey): ByteArray {
        if (publicKey.modulus.bitLength() != MODULUS_BITS) {
            throw SignerException("the modulus is ${publicKey.modulus.bitLength()} bits, not $MODULUS_BITS")
        }

        return publicKey.modulus.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
    }

    private companion object {
        const val ALIAS = "hekate-example-rsa-2048"
        const val MODULUS_BITS = 2048
    }
}

class MlDsaSession(private val codeRate: CodeRate) : StatementSession<MlDsaInputs> {
    override val prover = MlDsaProver
    override val keyStorage: String

    private val key: PrivateKey
    private val publicKey: ByteArray
    private val keyHash: ByteArray

    init {
        val keystorePair = loadKeyPair(ALIAS) ?: generateInKeystore()

        val pair = keystorePair ?: KeyPairGenerator.getInstance(ALGORITHM, PLATFORM_PROVIDER).generateKeyPair()

        key = pair.private
        publicKey = rawPublicKey(pair.public)
        keyHash = mldsaKeyHash(publicKey)

        keyStorage = when (keystorePair) {
            null -> "platform software key in memory, the Keystore made no ML-DSA-65 key"
            else -> "Keystore, ${securityLevel(key)}"
        }
    }

    override fun inputs(challenge: ByteArray): MlDsaInputs {
        val signature = Signature.getInstance(ALGORITHM).run {
            initSign(key)
            update(challenge)
            sign()
        }

        return MlDsaInputs(
            publicKey = publicKey,
            message = challenge,
            signature = signature,
            codeRate = codeRate,
        )
    }

    override fun verify(proof: Proof, challenge: ByteArray): Duration =
        verifyMldsa(proof.programId, proof.proofBytes, challenge, keyHash, codeRate)

    private fun generateInKeystore(): KeyPair? {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN).build()

        return try {
            KeyPairGenerator.getInstance(ALGORITHM, KEYSTORE).run {
                initialize(spec)
                generateKeyPair()
            }
        } catch (e: NoSuchAlgorithmException) {
            Log.w(LOG_TAG, "the Keystore has no ML-DSA-65 key generator", e)

            null
        } catch (e: ProviderException) {
            Log.w(LOG_TAG, "the Keystore made no ML-DSA-65 key", e)

            null
        }
    }

    private fun rawPublicKey(publicKey: PublicKey): ByteArray {
        val encoded = publicKey.encoded
            ?: throw SignerException("the ML-DSA-65 public key has no encoding")

        val prefix = encoded.take(SPKI_PREFIX.size)

        if (encoded.size != SPKI_PREFIX.size + PUBLIC_KEY_BYTES || prefix != SPKI_PREFIX.toList()) {
            throw SignerException("the public key is not an ML-DSA-65 SubjectPublicKeyInfo")
        }

        return encoded.copyOfRange(SPKI_PREFIX.size, encoded.size)
    }

    companion object {
        private const val ALIAS = "hekate-example-ml-dsa-65"
        private const val ALGORITHM = "ML-DSA-65"
        private const val PLATFORM_PROVIDER = "AndroidOpenSSL"
        private const val PUBLIC_KEY_BYTES = 1952

        private val SPKI_PREFIX = intArrayOf(
            0x30, 0x82, 0x07, 0xb2, 0x30, 0x0b, 0x06, 0x09, 0x60, 0x86, 0x48,
            0x01, 0x65, 0x03, 0x04, 0x03, 0x12, 0x03, 0x82, 0x07, 0xa1, 0x00,
        ).map(Int::toByte).toByteArray()

        fun isSupported(): Boolean =
            Security.getProvider(PLATFORM_PROVIDER)?.getService("Signature", ALGORITHM) != null
    }
}

private fun loadKeyPair(alias: String): KeyPair? {
    val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    val key = store.getKey(alias, null) as? PrivateKey ?: return null
    val certificate = store.getCertificate(alias)
        ?: throw SignerException("the Keystore has the key $alias without its certificate")

    return KeyPair(certificate.publicKey, key)
}

private fun securityLevel(key: PrivateKey): String {
    val info = KeyFactory.getInstance(key.algorithm, KEYSTORE).getKeySpec(key, KeyInfo::class.java)

    return when (info.securityLevel) {
        KeyProperties.SECURITY_LEVEL_STRONGBOX -> "StrongBox"
        KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "trusted execution environment"
        KeyProperties.SECURITY_LEVEL_SOFTWARE -> "software"
        else -> "security level ${info.securityLevel}"
    }
}
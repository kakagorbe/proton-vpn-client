package com.example.protonvpn.auth

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import org.bouncycastle.crypto.generators.BCrypt
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openpgp.PGPPublicKeyRingCollection
import org.bouncycastle.openpgp.PGPObjectFactory
import org.bouncycastle.openpgp.PGPSignatureList
import org.bouncycastle.openpgp.PGPUtil
import org.bouncycastle.openpgp.operator.jcajce.JcaKeyFingerprintCalculator
import org.bouncycastle.openpgp.operator.jcajce.JcaPGPContentVerifierBuilderProvider

/**
 * Proton SRP-6a login, ported 1:1 from Proton's own reference implementation
 * `ProtonMail/go-srp` (MIT licence) — `hash.go` + `srp.go`.
 *
 * Why a port and not a generic SRP library: Proton's SRP is NOT stock
 * SRP-6a. Differences that a generic library gets wrong:
 *  - numbers are encoded LITTLE-ENDIAN on the wire (go-srp `toInt` /
 *    `fromInt` reverse the bytes);
 *  - the hash is `expandHash` = SHA-512(data||0) || SHA-512(data||1) ||
 *    SHA-512(data||2) || SHA-512(data||3) (256 bytes), used for the
 *    multiplier k, the scrambling parameter u, and both proofs;
 *  - the password is first hashed with bcrypt (v3/v4: bcrypt of the
 *    password with salt = rawSalt || "proton") and only then expanded;
 *  - the modulus arrives as a PGP clear-signed message and its signature
 *    must be verified against Proton's modulus key.
 *
 * Proofs (same as go-srp `GenerateProofs`):
 *   A  = g^a mod N                     (client ephemeral, 256-byte LE)
 *   u  = expandHash(A || B)           (scrambling parameter)
 *   S  = (B - k*g^x)^(a + u*x) mod N  (shared secret, 256-byte LE)
 *   M1 = expandHash(A || B || S)      (client proof, sent to the server)
 *   M2 = expandHash(A || M1 || S)     (expected server proof, checked
 *                                      against the server's reply)
 *
 * NOTHING here is invented: every formula is from go-srp. What is NOT
 * verified yet (no build has run, no real account has logged in here):
 * the M1/M2 formulas were reconstructed from go-srp's source as read
 * through a text crawl — if login fails with "رمز اشتباه است" for a
 * correct password, this file is the first suspect.
 *
 * The password is used ONLY inside [generateProofs] and is never stored,
 * never logged and never leaves this call except as the SRP proof.
 */
object Srp {

    const val BIT_LENGTH = 2048
    const val BYTE_LENGTH = BIT_LENGTH / 8 // 256

    /**
     * Proton's PGP public key that signs the SRP modulus — copied verbatim
     * from go-srp `srp.go` (`modulusPubkey`). It authenticates the modulus
     * the server sends, so a network attacker cannot substitute a weak one.
     */
    private const val MODULUS_PUBKEY = "-----BEGIN PGP PUBLIC KEY BLOCK-----\n" +
        "\n" +
        "xjMEXAHLgxYJKwYBBAHaRw8BAQdAFurWXXwjTemqjD7CXjXVyKf0of7n9Ctm\n" +
        "L8v9enkzggHNEnByb3RvbkBzcnAubW9kdWx1c8J3BBAWCgApBQJcAcuDBgsJ\n" +
        "BwgDAgkQNQWFxOlRjyYEFQgKAgMWAgECGQECGwMCHgEAAPGRAP9sauJsW12U\n" +
        "MnTQUZpsbJb53d0Wv55mZIIiJL2XulpWPQD/V6NglBd96lZKBmInSXX/kXat\n" +
        "Sv+y0io+LR8i2+jV+AbOOARcAcuDEgorBgEEAZdVAQUBAQdAeJHUz1c9+KfE\n" +
        "kSIgcBRE3WuXC4oj5a2/U3oASExGDW4DAQgHwmEEGBYIABMFAlwBy4MJEDUF\n" +
        "hcTpUY8mAhsMAAD/XQD8DxNI6E78meodQI+wLsrKLeHn32iLvUqJbVDhfWSU\n" +
        "WO4BAMcm1u02t4VKw++ttECPt+HUgPUq5pqQWe5Q2cW4TMsE\n" +
        "=Y4Mw\n" +
        "-----END PGP PUBLIC KEY BLOCK-----"

    data class Proofs(
        val clientEphemeralB64: String,
        val clientProofB64: String,
        val expectedServerProofB64: String
    )

    // ---- hashes ----------------------------------------------------------

    private fun sha512(data: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-512").digest(data)

    private fun md5(data: ByteArray): ByteArray =
        MessageDigest.getInstance("MD5").digest(data)

    /** go-srp `expandHash`: 4x SHA-512 with a 0..3 suffix byte = 256 bytes. */
    fun expandHash(data: ByteArray): ByteArray {
        val out = ByteArray(256)
        for (i in 0..3) {
            sha512(data + i.toByte()).copyInto(out, i * 64)
        }
        return out
    }

    // ---- little-endian numbers (Proton wire format) ----------------------

    /** go-srp `toInt`/`toNat`: wire bytes are little-endian. */
    fun toBigIntLe(bytes: ByteArray): BigInteger =
        BigInteger(1, bytes.reversedArray())

    /** go-srp `fromInt`/`fromNat`: BigInteger -> fixed-size little-endian. */
    fun fromBigIntLe(n: BigInteger, length: Int = BYTE_LENGTH): ByteArray {
        val raw = n.toByteArray() // big-endian, may carry a 0x00 sign byte
        val mag = if (raw.isNotEmpty() && raw[0] == 0.toByte()) {
            raw.copyOfRange(1, raw.size)
        } else {
            raw
        }
        require(mag.size <= length) { "عدد SRP بزرگ‌تر از حد انتظار است" }
        val out = ByteArray(length)
        for (i in mag.indices) out[i] = mag[mag.size - 1 - i]
        return out
    }

    // ---- bcrypt (go-srp `hash.go`) ---------------------------------------

    private const val BCRYPT_ALPHABET =
        "./ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"

    /**
     * bcrypt base64 (the "./A-Za-z0-9" alphabet, no padding) — the same
     * encoding jBCrypt / BouncyCastle use for bcrypt salts.
     */
    fun bcryptBase64Encode(data: ByteArray): String {
        val chars = BCRYPT_ALPHABET.toCharArray()
        val sb = StringBuilder()
        var off = 0
        while (off < data.size) {
            var c1 = data[off++].toInt() and 0xff
            sb.append(chars[(c1 shr 2) and 0x3f])
            c1 = (c1 and 0x03) shl 4
            if (off >= data.size) {
                sb.append(chars[c1 and 0x3f])
                break
            }
            var c2 = data[off++].toInt() and 0xff
            c1 = c1 or ((c2 shr 4) and 0x0f)
            sb.append(chars[c1 and 0x3f])
            c1 = (c2 and 0x0f) shl 2
            if (off >= data.size) {
                sb.append(chars[c1 and 0x3f])
                break
            }
            c2 = data[off++].toInt() and 0xff
            c1 = c1 or ((c2 shr 6) and 0x03)
            sb.append(chars[c1 and 0x3f])
            sb.append(chars[c2 and 0x3f])
        }
        return sb.toString()
    }

    /**
     * bcrypt base64 decode (the "./A-Za-z0-9" alphabet, no padding) —
     * inverse of [bcryptBase64Encode]. 22 chars decode to exactly 16 bytes.
     */
    fun bcryptBase64Decode(encoded: String): ByteArray {
        fun idx(c: Char): Int {
            val i = BCRYPT_ALPHABET.indexOf(c)
            require(i >= 0) { "کاراکتر نامعتبر در salt bcrypt" }
            return i
        }
        val out = ByteArray(encoded.length * 6 / 8)
        var off = 0
        var i = 0
        while (i < encoded.length) {
            val c1 = idx(encoded[i++])
            val c2 = idx(encoded[i++])
            out[off++] = ((c1 shl 2) or (c2 shr 4)).toByte()
            if (i >= encoded.length) break
            val c3 = idx(encoded[i++])
            out[off++] = (((c2 and 0x0f) shl 4) or (c3 shr 2)).toByte()
            if (i >= encoded.length) break
            val c4 = idx(encoded[i++])
            out[off++] = (((c3 and 0x03) shl 6) or c4).toByte()
        }
        return out.copyOf(off)
    }

    /**
     * go-srp `bcryptHash`: bcrypt with "$2y$10$" and the given 22-char
     * encoded salt. Returns the full 60-char bcrypt string as bytes.
     * Passwords longer than 72 bytes are truncated first — Go's bcrypt
     * rejects them outright, and real Proton passwords are never longer.
     *
     * BouncyCastle's BCrypt has no `hashPassword` (that is jBCrypt's API),
     * so the salt is decoded to its 16 raw bytes, hashed with
     * `BCrypt.generate` (cost 10, 23 raw bytes out) and the 60-char
     * "$2y$10$<salt22><hash31>" string is built by hand.
     */
    fun bcryptHash(password: ByteArray, encodedSalt22: String): ByteArray {
        require(encodedSalt22.length == 22) {
            "طول salt برای bcrypt باید ۲۲ کاراکتر باشد، ولی ${encodedSalt22.length} است"
        }
        val saltBytes = bcryptBase64Decode(encodedSalt22)
        require(saltBytes.size == 16) {
            "طول salt برای bcrypt باید ۱۶ بایت باشد"
        }
        val pw = if (password.size > 72) password.copyOf(72) else password
        val hashed = BCrypt.generate(pw, saltBytes, 10)
        val full = "\$2y\$10\$$encodedSalt22" + bcryptBase64Encode(hashed)
        return full.toByteArray(Charsets.UTF_8)
    }

    private fun cleanUserName(userName: String): String =
        userName.replace("-", "").replace(".", "").replace("_", "").lowercase()

    /**
     * go-srp `HashPassword`. Version comes from `/auth/info`.
     *  - v3/v4: bcrypt(password, salt || "proton") then expandHash.
     *  - v2: v1 with the cleaned username.
     *  - v1: bcrypt(password, hex(MD5(lower(username)))) then expandHash.
     *  - v0: v1 with the password pre-hashed as base64(SHA-512(lower
     *    (username) || password)).
     * The SRP salt is 10 bytes, so salt || "proton" is exactly 16 bytes
     * = 22 bcrypt-base64 chars.
     */
    fun hashPassword(
        version: Int,
        password: ByteArray,
        userName: String,
        salt: ByteArray,
        modulus: ByteArray
    ): ByteArray = when (version) {
        3, 4 -> hashPasswordV3(password, salt, modulus)
        2 -> hashPasswordV1(password, cleanUserName(userName), modulus)
        1 -> hashPasswordV1(password, userName, modulus)
        0 -> {
            val pre = sha512(
                userName.lowercase().toByteArray(Charsets.UTF_8) + password
            )
            val b64 = Base64.getEncoder().encodeToString(pre)
                .toByteArray(Charsets.UTF_8)
            hashPasswordV1(b64, userName, modulus)
        }
        else -> throw IllegalArgumentException("نسخه SRP پشتیبانی نمی‌شود: $version")
    }

    private fun hashPasswordV3(
        password: ByteArray,
        salt: ByteArray,
        modulus: ByteArray
    ): ByteArray {
        val encodedSalt =
            bcryptBase64Encode(salt + "proton".toByteArray(Charsets.UTF_8))
        val crypted = bcryptHash(password, encodedSalt)
        return expandHash(crypted + modulus)
    }

    private fun hashPasswordV1(
        password: ByteArray,
        userName: String,
        modulus: ByteArray
    ): ByteArray {
        val prehashed = md5(userName.lowercase().toByteArray(Charsets.UTF_8))
        val encodedSalt = prehashed.joinToString("") { "%02x".format(it) }
        val crypted = bcryptHash(password, encodedSalt)
        return expandHash(crypted + modulus)
    }

    // ---- modulus signature (go-srp `readClearSignedMessage`) -------------

    /**
     * Verifies the PGP clear-signed modulus from `/auth/info` against
     * Proton's modulus key and returns the raw 256-byte modulus.
     * Fails closed: any verification problem is an error, never a silent
     * skip — a substituted modulus would let a fake server brute-force
     * the password offline.
     */
    fun verifyAndDecodeModulus(signedModulus: String): ByteArray {
        try {
            // The server's modulus is a PGP clear-signed message:
            //   -----BEGIN PGP SIGNED MESSAGE-----
            //   Hash: SHA256
            //   <base64 modulus line>
            //   -----BEGIN PGP SIGNATURE-----
            //   ...
            // It must be split STRUCTURALLY. It CANNOT be parsed by
            // reading the clear text out of an ArmoredInputStream and
            // then reading the signature from the same stream: BC 1.81's
            // ArmoredInputStream.read() flows straight past the end of
            // the clear text into the decoded signature bytes (verified
            // live against the real server response with the real 1.81
            // jars), so the text comes back polluted with binary
            // signature data and the signature object is never found —
            // that was the "امضای modulus پیدا نشد" login error.
            val normalized = signedModulus.replace("\r\n", "\n")
            val sigMarker = "-----BEGIN PGP SIGNATURE-----"
            val sigStart = normalized.indexOf(sigMarker)
            if (sigStart < 0) {
                throw IllegalStateException("امضای modulus پیدا نشد")
            }
            val head = normalized.substring(0, sigStart)
            val sigArmor = normalized.substring(sigStart)
            // 1) The clear text is after the armor headers' blank line.
            val blank = head.indexOf("\n\n")
            if (blank < 0) {
                throw IllegalStateException("امضای modulus پیدا نشد")
            }
            val b64 = head.substring(blank + 2).filter { !it.isWhitespace() }
            if (b64.isEmpty()) {
                throw IllegalStateException("امضای modulus پیدا نشد")
            }
            // 2) The signature block, parsed on its own.
            val pgpFact = PGPObjectFactory(
                PGPUtil.getDecoderStream(
                    ByteArrayInputStream(sigArmor.toByteArray(Charsets.UTF_8))
                ),
                JcaKeyFingerprintCalculator()
            )
            val sigList = pgpFact.nextObject() as? PGPSignatureList
                ?: throw IllegalStateException("امضای modulus پیدا نشد")
            val sig = sigList[0]
            // 3) Proton's modulus public key.
            val keyIn = PGPUtil.getDecoderStream(
                ByteArrayInputStream(MODULUS_PUBKEY.toByteArray(Charsets.UTF_8))
            )
            val keyRings = PGPPublicKeyRingCollection(keyIn, JcaKeyFingerprintCalculator())
            val pubKey = keyRings.keyRings.next().publicKeys.next()
            // 4) Verify. The signature covers the base64 line with NO
            // trailing newline (verified live: LF and CRLF both fail
            // verification, the bare line passes).
            sig.init(
                JcaPGPContentVerifierBuilderProvider()
                    .setProvider(BouncyCastleProvider()),
                pubKey
            )
            sig.update(b64.toByteArray(Charsets.UTF_8))
            if (!sig.verify()) {
                throw IllegalStateException("امضای modulus پروتون تایید نشد")
            }
            // 5) The signed text is the base64 modulus.
            val modulus = Base64.getDecoder().decode(b64)
            require(modulus.size == BYTE_LENGTH) {
                "طول modulus پروتون غیرمنتظره است (${modulus.size} بایت)"
            }
            return modulus
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException(
                "بررسی امضای modulus ممکن نشد: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    // ---- proofs (go-srp `GenerateProofs`) --------------------------------

    private fun checkParams(n: BigInteger, g: BigInteger, b: BigInteger) {
        require(g == BigInteger.TWO) { "generator باید ۲ باشد" }
        require(n.bitLength() == BIT_LENGTH) { "طول modulus درست نیست" }
        // N ≡ 3 mod 8 (go-srp checkParams).
        require(n.testBit(0) && n.testBit(1) && !n.testBit(2)) {
            "modulus معتبر نیست"
        }
        require(b > BigInteger.ONE && b < n - BigInteger.ONE) {
            "server ephemeral خارج از محدوده است"
        }
        val half = n.subtract(BigInteger.ONE).shiftRight(1)
        require(half.isProbablePrime(10)) { "modulus عدد اول امن نیست" }
        require(g.modPow(half, n) == n - BigInteger.ONE) {
            "modulus عدد اول نیست"
        }
    }

    private fun computeMultiplier(g: BigInteger, n: BigInteger): BigInteger {
        val input = fromBigIntLe(g) + fromBigIntLe(n)
        val k = toBigIntLe(expandHash(input)).mod(n)
        require(k > BigInteger.ONE && k < n - BigInteger.ONE) {
            "ضریب SRP خارج از محدوده است"
        }
        return k
    }

    /**
     * go-srp `NewAuth` + `GenerateProofs` in one call.
     * [b64Salt] and [serverEphemeralB64] are base64 (as `/auth/info`
     * returns them); [signedModulus] is the PGP clear-signed modulus.
     * The returned proofs are base64 of the 256-byte little-endian values,
     * ready for the `/auth` request.
     */
    fun generateProofs(
        version: Int,
        username: String,
        password: ByteArray,
        b64Salt: String,
        signedModulus: String,
        serverEphemeralB64: String
    ): Proofs {
        val modulus = verifyAndDecodeModulus(signedModulus)
        val salt = if (version >= 3) {
            Base64.getDecoder().decode(b64Salt)
        } else {
            ByteArray(0)
        }
        val hashedPassword = hashPassword(version, password, username, salt, modulus)
        val serverEphemeral = Base64.getDecoder().decode(serverEphemeralB64)
        require(serverEphemeral.size == BYTE_LENGTH) {
            "طول server ephemeral غیرمنتظره است"
        }

        val n = toBigIntLe(modulus)
        val g = BigInteger.TWO
        val b = toBigIntLe(serverEphemeral)
        checkParams(n, g, b)

        val x = toBigIntLe(hashedPassword)
        val k = computeMultiplier(g, n)
        val random = SecureRandom()

        // Random client secret a in [4096, N-1); A = g^a mod N; u != 0.
        var a: BigInteger
        var aBytes: ByteArray
        var u: BigInteger
        do {
            do {
                a = BigInteger(BIT_LENGTH, random)
            } while (a < BigInteger.valueOf((BIT_LENGTH * 2).toLong()) ||
                a >= n - BigInteger.ONE
            )
            aBytes = fromBigIntLe(g.modPow(a, n))
            u = toBigIntLe(expandHash(aBytes + serverEphemeral))
        } while (u == BigInteger.ZERO)

        // S = (B - k*g^x)^(a + u*x) mod N
        val gx = g.modPow(x, n)
        val base = b.subtract(k.multiply(gx)).mod(n)
        val exponent = u.multiply(x).add(a).mod(n - BigInteger.ONE)
        val sBytes = fromBigIntLe(base.modPow(exponent, n))

        val m1 = expandHash(aBytes + serverEphemeral + sBytes)
        val m2 = expandHash(aBytes + m1 + sBytes)

        return Proofs(
            clientEphemeralB64 = Base64.getEncoder().encodeToString(aBytes),
            clientProofB64 = Base64.getEncoder().encodeToString(m1),
            expectedServerProofB64 = Base64.getEncoder().encodeToString(m2)
        )
    }
}

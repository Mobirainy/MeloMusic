package com.melo.music

import java.net.URLEncoder
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** NetEase Cloud Music weapi: AES(AES(json, preset), randomKey) + RSA(randomKey reversed). */
internal object NeteaseCrypto {
    private const val IV = "0102030405060708"
    private const val PRESET_KEY = "0CoJUm6Qyw8W8jud"
    private const val BASE62 = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    private const val PUBLIC_KEY = "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDgtQn2JZ34ZC28NWYpAUd98iZ37BUrX/aKzmFbt7clFSs6sXqHauqKWqdtLkF2KexO40H1YTX8z2lSgBBOAxLsvaklV8k4cBFK9snQXE9/DDaFt6Rr7iVZMldczhC0JNgTz+SHXT6CBHuX3e9SdB1Ua44oncaTWz7OBGLbCiK45wIDAQAB"

    private val publicKey: RSAPublicKey by lazy {
        val decoded = Base64.getDecoder().decode(PUBLIC_KEY)
        KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(decoded)) as RSAPublicKey
    }

    private fun randomSecretKey(): String =
        buildString(16) { repeat(16) { append(BASE62[SecureRandom().nextInt(BASE62.length)]) } }

    internal fun aesEncrypt(plain: String, key: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val secret = key.toByteArray(Charsets.UTF_8)
        require(secret.size == 16) { "AES-128 key required" }
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(secret, "AES"), IvParameterSpec(IV.toByteArray(Charsets.UTF_8)))
        return Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    private fun rsaEncryptNoPadding(text: String): String {
        val input = java.math.BigInteger(1, text.toByteArray(Charsets.UTF_8))
        val encrypted = input.modPow(publicKey.publicExponent, publicKey.modulus)
        return encrypted.toString(16).padStart(256, '0')
    }

    internal fun encryptParams(json: String, secretKey: String): Pair<String, String> {
        val first = aesEncrypt(json, PRESET_KEY)
        val params = aesEncrypt(first, secretKey)
        val encSecKey = rsaEncryptNoPadding(secretKey.reversed())
        return params to encSecKey
    }

    internal fun weapi(params: org.json.JSONObject): String {
        val (encrypted, key) = encryptParams(params.toString(), randomSecretKey())
        return "params=" + URLEncoder.encode(encrypted, "UTF-8") + "&encSecKey=" + key
    }
}

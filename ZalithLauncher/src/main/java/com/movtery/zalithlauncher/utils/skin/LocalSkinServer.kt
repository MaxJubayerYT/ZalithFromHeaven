package com.movtery.zalithlauncher.utils.skin

import android.graphics.BitmapFactory
import android.util.Base64
import com.movtery.zalithlauncher.feature.log.Logging
import com.movtery.zalithlauncher.ui.view.SkinPreviewView
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Tiny loopback Yggdrasil-compatible server for offline/local accounts,
 * adapted from CopperLauncher's LocalSkinServer (Copper-Android, LGPL-3.0).
 *
 * When a local account with a selected skin/cape launches, authlib-injector
 * is pointed at this server so the game receives the launcher-local skin
 * and cape even though there is no real account behind the name.
 *
 * [prepare] blocks (file IO + first-time RSA key generation): call from a
 * background thread or accept first-launch warmup cost in the launch path.
 */
object LocalSkinServer {
    private const val TAG = "LocalSkinServer"
    private const val MAX_BODY_BYTES = 64 * 1024

    private data class Character(
        val uuid: String,
        val name: String,
        val skinHash: String?,
        val slim: Boolean,
        val capeHash: String?
    )

    private val byUuid = ConcurrentHashMap<String, Character>()
    private val byName = ConcurrentHashMap<String, Character>()
    private val textures = ConcurrentHashMap<String, ByteArray>()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var keyPair: KeyPair? = null

    /**
     * Registers the skin/cape stored for [account] and starts the server if
     * needed.
     * @return the authlib-injector API root, or null when the account has no
     * local skin/cape to serve (or serving failed).
     */
    @Synchronized
    fun prepare(account: MinecraftAccount): String? {
        return try {
            val skinFile: File = account.skinFile
            val capeFile: File = account.capeFile
            val skinBytes = if (skinFile.isFile) skinFile.readBytes() else null
            val capeBytes = if (capeFile.isFile) capeFile.readBytes() else null
            if (skinBytes == null && capeBytes == null) return null

            val slim = skinBytes?.let { bytes ->
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                bitmap != null && SkinPreviewView.detectSlimModel(bitmap)
            } ?: false

            val port = ensureStarted()
            register(account, skinBytes, slim, capeBytes)
            "http://127.0.0.1:$port"
        } catch (e: Exception) {
            Logging.e(TAG, "Could not start the local skin server", e)
            null
        }
    }

    private fun register(account: MinecraftAccount, skin: ByteArray?, slim: Boolean, cape: ByteArray?) {
        byUuid.clear()
        byName.clear()
        textures.clear()
        val skinHash = skin?.let { store(it) }
        val capeHash = cape?.let { store(it) }
        val uuid = account.profileId.replace("-", "").lowercase(Locale.ROOT)
        val character = Character(uuid, account.username, skinHash, slim, capeHash)
        byUuid[uuid] = character
        byName[account.username.lowercase(Locale.ROOT)] = character
    }

    private fun store(png: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(png)
        val hash = digest.joinToString("") { byte -> String.format(Locale.ROOT, "%02x", byte) }
        textures[hash] = png
        return hash
    }

    private fun ensureStarted(): Int {
        val existing = serverSocket
        if (existing != null && !existing.isClosed) return existing.localPort

        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048)
        keyPair = generator.generateKeyPair()

        val socket = ServerSocket()
        socket.bind(InetSocketAddress("127.0.0.1", 0), 16)
        serverSocket = socket

        val acceptor = Thread({
            while (!socket.isClosed) {
                try {
                    val client = socket.accept()
                    val worker = Thread({ handle(client) }, "LocalSkinServer-worker")
                    worker.isDaemon = true
                    worker.start()
                } catch (e: IOException) {
                    if (!socket.isClosed) {
                        Logging.w(TAG, "accept failed", e)
                    }
                }
            }
        }, "LocalSkinServer")
        acceptor.isDaemon = true
        acceptor.start()
        return socket.localPort
    }

    // ------------------------------------------------------------------ http

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 10_000
            val input: InputStream = socket.getInputStream()
            val output: OutputStream = socket.getOutputStream()

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            var contentLength = 0
            while (true) {
                val header = readLine(input)
                if (header == null || header.isEmpty()) break
                if (header.regionMatches(true, 0, "content-length:", 0, 15)) {
                    contentLength = runCatching {
                        header.substring(15).trim().toInt()
                    }.getOrDefault(0)
                }
            }
            val body = ByteArray(minOf(maxOf(contentLength, 0), MAX_BODY_BYTES))
            var read = 0
            while (read < body.size) {
                val count = input.read(body, read, body.size - read)
                if (count < 0) break
                read += count
            }

            route(output, parts[0], parts[1], body)
        } catch (e: IOException) {
            Logging.w(TAG, "request failed", e)
        } catch (e: RuntimeException) {
            Logging.w(TAG, "request failed", e)
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun readLine(input: InputStream): String? {
        val line = ByteArrayOutputStream()
        var current: Int
        while (input.read().also { current = it } != -1) {
            if (current == '\n'.code) break
            if (current != '\r'.code) line.write(current)
            if (line.size() > 8192) throw IOException("Line too long")
        }
        if (current == -1 && line.size() == 0) return null
        return line.toString(StandardCharsets.UTF_8.name())
    }

    private fun route(output: OutputStream, method: String, target: String, body: ByteArray) {
        var path = target
        var query = ""
        val queryIndex = target.indexOf('?')
        if (queryIndex >= 0) {
            path = target.substring(0, queryIndex)
            query = target.substring(queryIndex + 1)
        }

        try {
            when {
                method == "GET" && (path == "/" || path == "/api") -> {
                    respond(output, 200, "application/json", rootJson().toString().toByteArray(StandardCharsets.UTF_8))
                }
                method == "POST" && path == "/api/profiles/minecraft" -> {
                    respond(output, 200, "application/json", lookupJson(body).toString().toByteArray(StandardCharsets.UTF_8))
                }
                method == "GET" && path == "/sessionserver/session/minecraft/hasJoined" -> {
                    val username = queryParam(query, "username")
                    profile(output, username?.let { byName[it.lowercase(Locale.ROOT)] })
                }
                method == "POST" && path == "/sessionserver/session/minecraft/join" -> {
                    respond(output, 204, null, ByteArray(0))
                }
                method == "GET" && path.startsWith("/sessionserver/session/minecraft/profile/") -> {
                    val uuid = path.substringAfterLast('/')
                        .replace("-", "").lowercase(Locale.ROOT)
                    profile(output, byUuid[uuid])
                }
                method == "GET" && path.startsWith("/textures/") -> {
                    val texture = textures[path.substring("/textures/".length)]
                    if (texture == null) {
                        respond(output, 404, null, ByteArray(0))
                    } else {
                        respond(output, 200, "image/png", texture)
                    }
                }
                else -> respond(output, 404, null, ByteArray(0))
            }
        } catch (e: Exception) {
            Logging.w(TAG, "could not answer $path", e)
            respond(output, 500, null, ByteArray(0))
        }
    }

    private fun profile(output: OutputStream, character: Character?) {
        if (character == null) {
            respond(output, 204, null, ByteArray(0))
            return
        }
        respond(
            output, 200, "application/json",
            profileJson(character).toString().toByteArray(StandardCharsets.UTF_8)
        )
    }

    private fun respond(output: OutputStream, code: Int, type: String?, body: ByteArray) {
        val reason = when (code) {
            200 -> "OK"
            204 -> "No Content"
            404 -> "Not Found"
            else -> "Error"
        }
        val head = StringBuilder()
            .append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        if (type != null) head.append("Content-Type: ").append(type).append("\r\n")
        head.append("Content-Length: ").append(body.size).append("\r\n")
        head.append("Connection: close\r\n\r\n")
        output.write(head.toString().toByteArray(StandardCharsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun queryParam(query: String, name: String): String? {
        for (pair in query.split("&")) {
            val eq = pair.indexOf('=')
            if (eq > 0 && pair.substring(0, eq) == name) {
                return runCatching {
                    URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                }.getOrNull()
            }
        }
        return null
    }

    // ------------------------------------------------------------------ yggdrasil payloads

    private fun rootJson(): JSONObject {
        val meta = JSONObject()
        meta.put("serverName", "ZalithFromHeaven")
        meta.put("implementationName", "zalithfromheaven-local-skins")
        meta.put("implementationVersion", "1.0")
        meta.put("feature.non_email_login", true)
        meta.put("feature.legacy_skin_api", true)

        val publicKey = keyPair?.public?.encoded
            ?.let { Base64.encodeToString(it, Base64.DEFAULT).trim() } ?: ""

        return JSONObject()
            .put("skinDomains", JSONArray().put("127.0.0.1").put("localhost"))
            .put("meta", meta)
            .put("signaturePublickey", "-----BEGIN PUBLIC KEY-----\n$publicKey\n-----END PUBLIC KEY-----")
    }

    private fun lookupJson(body: ByteArray): JSONArray {
        val result = JSONArray()
        val names = JSONArray(String(body, StandardCharsets.UTF_8))
        for (i in 0 until names.length()) {
            val character = byName[names.optString(i).lowercase(Locale.ROOT)] ?: continue
            result.put(JSONObject().put("id", character.uuid).put("name", character.name))
        }
        return result
    }

    private fun profileJson(character: Character): JSONObject {
        val port = serverSocket?.localPort ?: 0
        val base = "http://127.0.0.1:$port/textures/"
        val texturesJson = JSONObject()
        if (character.skinHash != null) {
            val skin = JSONObject().put("url", base + character.skinHash)
            if (character.slim) {
                skin.put("metadata", JSONObject().put("model", "slim"))
            }
            texturesJson.put("SKIN", skin)
        }
        if (character.capeHash != null) {
            texturesJson.put("CAPE", JSONObject().put("url", base + character.capeHash))
        }

        val payload = JSONObject()
        payload.put("timestamp", System.currentTimeMillis())
        payload.put("profileId", character.uuid)
        payload.put("profileName", character.name)
        payload.put("textures", texturesJson)

        val value = Base64.encodeToString(
            payload.toString().toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP
        )
        val signature = Signature.getInstance("SHA1withRSA")
        signature.initSign(keyPair?.private)
        signature.update(value.toByteArray(StandardCharsets.UTF_8))

        val property = JSONObject()
        property.put("name", "textures")
        property.put("value", value)
        property.put("signature", Base64.encodeToString(signature.sign(), Base64.NO_WRAP))

        return JSONObject()
            .put("id", character.uuid)
            .put("name", character.name)
            .put("properties", JSONArray().put(property))
    }
}

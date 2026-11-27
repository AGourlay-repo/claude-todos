package com.andrew.claudetodos

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Talks to PinShot on the Mac over the home Wi-Fi. No setup: PinShot advertises "_cltodo-mac._tcp"
 * with Bonjour and we find it with NSD.
 * Request and reply are one frame each: "PSNP" + 8-byte big-endian length + JSON.
 * Request {"op":"list"} or {"op":"done","id":...}; reply is the current to-do list (JSON array).
 */
class MacLink(ctx: Context) {
    private val nsd = ctx.getSystemService(NsdManager::class.java)
    private var discovery: NsdManager.DiscoveryListener? = null
    @Volatile var mac: InetSocketAddress? = null
        private set
    var onFound: (() -> Unit)? = null

    fun start() {
        if (discovery != null) return
        val d = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) {}
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { resolve(info) }
            override fun onServiceLost(info: NsdServiceInfo) {}
        }
        nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, d)
        discovery = d
    }

    fun stop() {
        discovery?.let { try { nsd.stopServiceDiscovery(it) } catch (_: Exception) {} }
        discovery = null
    }

    @Suppress("DEPRECATION")
    private fun resolve(info: NsdServiceInfo) {
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(i: NsdServiceInfo, code: Int) {}
            override fun onServiceResolved(i: NsdServiceInfo) {
                val host = i.host ?: return
                mac = InetSocketAddress(host, i.port)
                onFound?.invoke()
            }
        })
    }

    /** Blocking: call off the main thread. Returns the list, or throws with a readable message. */
    fun request(op: String, id: String? = null): JSONArray {
        var target = mac
        var waited = 0
        while (target == null && waited < 5000) { Thread.sleep(250); waited += 250; target = mac }
        if (target == null) throw Exception("Can't find your Mac. Is PinShot running, and are you on the home Wi-Fi?")
        val body = JSONObject().put("op", op).apply { if (id != null) put("id", id) }.toString().toByteArray()
        try {
            Socket().use { s ->
                s.connect(target, 4000)
                s.soTimeout = 8000
                DataOutputStream(s.getOutputStream()).apply { write(MAGIC); writeLong(body.size.toLong()); write(body); flush() }
                val inp = DataInputStream(s.getInputStream())
                val magic = ByteArray(4); inp.readFully(magic)
                if (!magic.contentEquals(MAGIC)) throw Exception("Unexpected reply from the Mac")
                val len = inp.readLong()
                if (len < 0 || len > 5_000_000) throw Exception("Unexpected reply from the Mac")
                val buf = ByteArray(len.toInt()); inp.readFully(buf)
                return JSONArray(String(buf))
            }
        } catch (e: java.io.IOException) {
            mac = null  // address may have changed; look again next time
            throw Exception("Can't reach your Mac right now (${e.javaClass.simpleName}).")
        }
    }

    companion object {
        const val TYPE = "_cltodo-mac._tcp"
        private val MAGIC = "PSNP".toByteArray()
    }
}

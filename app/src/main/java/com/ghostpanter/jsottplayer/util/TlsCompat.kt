package com.ghostpanter.jsottplayer.util

import android.os.Build
import android.util.Log
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Android 4.4 includes TLS 1.2 but does not enable it for client sockets by default.
 * Newer devices already negotiate TLS 1.2 / 1.3, so this is a no-op there.
 */
object TlsCompat {
    private const val TAG = "TlsCompat"

    fun install() {
        if (Build.VERSION.SDK_INT >= 21) return
        try {
            val context = SSLContext.getInstance("TLSv1.2")
            context.init(null, null, null)
            HttpsURLConnection.setDefaultSSLSocketFactory(
                Tls12SocketFactory(context.socketFactory)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Unable to enable TLS 1.2", e)
        }
    }
}

class Tls12SocketFactory(private val delegate: SSLSocketFactory) : SSLSocketFactory() {
    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket =
        patch(delegate.createSocket(s, host, port, autoClose))

    override fun createSocket(host: String, port: Int): Socket =
        patch(delegate.createSocket(host, port))

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        patch(delegate.createSocket(host, port, localHost, localPort))

    override fun createSocket(host: InetAddress, port: Int): Socket =
        patch(delegate.createSocket(host, port))

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
        patch(delegate.createSocket(address, port, localAddress, localPort))

    private fun patch(socket: Socket): Socket {
        if (socket is SSLSocket) {
            val supported = socket.supportedProtocols.toSet()
            val enabled = LinkedHashSet<String>()
            if (supported.contains("TLSv1.2")) enabled.add("TLSv1.2")
            if (supported.contains("TLSv1.1")) enabled.add("TLSv1.1")
            if (enabled.isEmpty()) {
                enabled.addAll(socket.enabledProtocols.toList())
            }
            try {
                socket.enabledProtocols = enabled.toTypedArray()
            } catch (e: IOException) {
                // Keep the platform defaults if the device rejects the change.
            }
        }
        return socket
    }
}
